package com.boatlay.promo.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.api.goods.GoodsStockClient;
import com.boatlay.promo.api.goods.dto.SkuQuantityItem;
import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
import com.boatlay.promo.api.goods.dto.SkuTenantQueryRequest;
import com.boatlay.promo.api.goods.dto.SkuTenantVO;
import com.boatlay.promo.api.goods.dto.StockChangeRequest;
import com.boatlay.promo.api.order.dto.ActivityOrderStatsVO;
import com.boatlay.promo.api.order.dto.OrderBriefVO;
import com.boatlay.promo.api.order.dto.SeckillOrderMessage;
import com.boatlay.promo.api.order.dto.SeckillOrderResultMessage;
import com.boatlay.promo.api.order.dto.SeckillOrderTimeoutMessage;
import com.boatlay.promo.api.order.dto.SeckillStockRestoreMessage;
import com.boatlay.promo.api.order.mq.SeckillMq;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.order.dto.OrderCreateRequest;
import com.boatlay.promo.order.dto.OrderDetailVO;
import com.boatlay.promo.order.dto.OrderItemRequest;
import com.boatlay.promo.order.dto.OrderItemVO;
import com.boatlay.promo.order.dto.OrderPageQuery;
import com.boatlay.promo.order.dto.OrderPayRequest;
import com.boatlay.promo.order.dto.OrderPayVO;
import com.boatlay.promo.order.dto.OrderStatusLogVO;
import com.boatlay.promo.order.dto.OrderVO;
import com.boatlay.promo.order.dto.PayNotifyRequest;
import com.boatlay.promo.order.dto.ReceiverRequest;
import com.boatlay.promo.order.security.PaySignVerifier;
import com.boatlay.promo.order.entity.Order;
import com.boatlay.promo.order.entity.OrderItem;
import com.boatlay.promo.order.entity.OrderStatusLog;
import com.boatlay.promo.order.mapper.OrderItemMapper;
import com.boatlay.promo.order.mapper.OrderMapper;
import com.boatlay.promo.order.mapper.OrderStatusLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.BeanUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 订单：下单落库与订单查询。
 * 普通下单先扣库存拿快照、再本地落单、落库失败回补库存；秒杀下单由消息驱动，库存早在抢购时扣定，本服务只落单。
 * 查询按租户与买家两个视角分别收敛可见范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    /** 待支付：下单后的初始状态 */
    private static final int STATUS_UNPAID = 0;

    /** 已支付 */
    private static final int STATUS_PAID = 1;

    /** 已发货 */
    private static final int STATUS_SHIPPED = 2;

    /** 已完成 */
    private static final int STATUS_FINISHED = 3;

    /** 已取消 */
    private static final int STATUS_CANCELLED = 4;

    /** 已退款：资金已退回，不计入成交额，但活动统计要与取消分开数 */
    private static final int STATUS_REFUNDED = 5;

    /** 订单号日期段，前缀 OD 便于人工识别与对账排查 */
    private static final DateTimeFormatter ORDER_NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 沙箱交易号前缀，与订单号同样带日期段，日志里两串号不至于混淆 */
    private static final String PAY_NO_PREFIX = "PAY";

    /** 分页每页上限，与商品、系统模块同一约定，防止前端传个 pageSize=100000 拖垮服务 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 延迟消息发送超时，本地事务已提交，这条发不出去也不值得把线程压住太久 */
    private static final long SEND_TIMEOUT_MILLIS = 3000L;

    /** 超时关单写进取消原因与状态轨迹，与用户主动取消区分开，事后能分清是谁动的 */
    private static final String TIMEOUT_CANCEL_REASON = "超时未支付，系统自动取消";

    private final OrderMapper orderMapper;

    private final OrderItemMapper orderItemMapper;

    private final OrderStatusLogMapper orderStatusLogMapper;

    private final GoodsStockClient goodsStockClient;

    private final TransactionTemplate transactionTemplate;

    private final PaySignVerifier paySignVerifier;

    private final RocketMQTemplate rocketMQTemplate;

    /**
     * 创建订单：明细合并 → 定商家 → 扣库存取快照 → 本地事务落单，任一步失败即终止。
     *
     * <p>平台商城下买家和被买的商品常常不同租户，所以扣库存、落单用的都是"商家租户"而非买家租户：
     * 先按 SKU 反查出这批货属于哪个商家（resolveSellerTenant），拿它去扣减和写 order.tenant_id，
     * 商家后台才看得到这笔单。买家租户只留作日志排查，不参与扣减与落单。
     *
     * <p>顺序上先定商家、再扣库存：反过来先扣了才发现是跨商家的组合，就得把两边库存都回补一遍。
     * 事务边界仍只圈本地写，RPC 不进事务，跨服务扣减靠反向补偿——因此用编程式事务而非 @Transactional。
     */
    public Long create(String buyerTenantId, Long buyerId, OrderCreateRequest request) {
        Map<Long, Integer> quantities = mergeItems(request.getItems());
        String sellerTenantId = resolveSellerTenant(quantities.keySet());
        log.info("下单 buyerTenantId={} buyerId={} sellerTenantId={} skuCount={}",
                buyerTenantId, buyerId, sellerTenantId, quantities.size());

        List<SkuSnapshotVO> snapshots = deductStock(sellerTenantId, quantities);
        try {
            return saveOrder(sellerTenantId, buyerId, request, snapshots);
        } catch (RuntimeException e) {
            // 订单没落成，库存得还回去——还得按当初扣它的那个商家租户还
            restoreStock(sellerTenantId, quantities);
            throw e;
        }
    }

    /**
     * 定商家：拿这批 skuId 反查归属，收敛出唯一的商家租户。
     *
     * <p>三条判定：有 SKU 查不到 → 商品不存在；去重后不止一个租户 → 一次只能买同一商家；正好一个 → 用它。
     * 先判缺失再判跨商家，顺序不能反：查不到的 SKU 若先被并进租户集合，"商品不存在"会被误报成"跨商家"。
     * 当前前端"立即购买"只送单个 SKU，跨商家那条不会触发，是为将来做购物车同店拆单预留的拦截。
     */
    private String resolveSellerTenant(Set<Long> skuIds) {
        SkuTenantQueryRequest query = new SkuTenantQueryRequest();
        query.setSkuIds(new ArrayList<>(skuIds));

        Result<List<SkuTenantVO>> result = goodsStockClient.resolveSkuTenants(query);
        if (result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID,
                    StringUtils.isNotBlank(result.getMessage()) ? result.getMessage() : "商品不存在");
        }

        Set<Long> foundSkuIds = result.getData().stream()
                .map(SkuTenantVO::getSkuId).collect(Collectors.toCollection(LinkedHashSet::new));
        for (Long skuId : skuIds) {
            if (!foundSkuIds.contains(skuId)) {
                throw new BizException(Code.PARAM_INVALID, "商品不存在");
            }
        }

        Set<String> sellerTenantIds = result.getData().stream()
                .map(SkuTenantVO::getTenantId).collect(Collectors.toCollection(LinkedHashSet::new));
        if (sellerTenantIds.size() > 1) {
            throw new BizException(Code.PARAM_INVALID, "一次只能购买同一商家的商品");
        }
        return sellerTenantIds.iterator().next();
    }

    /** 同一 SKU 重复提交按累加合并，避免同一 SKU 被拆成多行扣减与展示 */
    private Map<Long, Integer> mergeItems(List<OrderItemRequest> items) {
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (OrderItemRequest item : items) {
            merged.merge(item.getSkuId(), item.getQuantity(), Integer::sum);
        }
        return merged;
    }

    /**
     * 扣减库存并取回商品快照。
     * 服务间约定 HTTP 状态码恒 200、成败看业务码，所以这里按 code 判定，
     * 商品服务给出的原因（库存不足、商品不在售等）原样透传给下单方。
     */
    private List<SkuSnapshotVO> deductStock(String tenantId, Map<Long, Integer> quantities) {
        Result<List<SkuSnapshotVO>> result = goodsStockClient.deduct(buildStockRequest(tenantId, quantities));
        if (result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID, result.getMessage());
        }
        return result.getData();
    }

    private StockChangeRequest buildStockRequest(String tenantId, Map<Long, Integer> quantities) {
        StockChangeRequest request = new StockChangeRequest();
        request.setTenantId(tenantId);
        List<SkuQuantityItem> items = new ArrayList<>(quantities.size());
        quantities.forEach((skuId, quantity) -> {
            SkuQuantityItem item = new SkuQuantityItem();
            item.setSkuId(skuId);
            item.setQuantity(quantity);
            items.add(item);
        });
        request.setItems(items);
        return request;
    }

    /** 回补失败只记日志：订单已回滚，再抛出会掩蔽下单失败的真实原因，库存差额留给对账兜底 */
    private void restoreStock(String tenantId, Map<Long, Integer> quantities) {
        try {
            goodsStockClient.restore(buildStockRequest(tenantId, quantities));
        } catch (RuntimeException e) {
            log.error("下单失败后回补库存失败 tenantId={} skuCount={}", tenantId, quantities.size(), e);
        }
    }

    /**
     * 本地落单：订单、订单项、状态轨迹同一事务。
     * 订单 ID 先取雪花号，order_no 由前缀 + 日期 + ID 拼出，天然唯一且可人工追溯。
     */
    private Long saveOrder(String tenantId, Long buyerId, OrderCreateRequest request,
                           List<SkuSnapshotVO> snapshots) {
        long orderId = IdWorker.getId();
        BigDecimal goodsAmount = snapshots.stream()
                .map(snapshot -> snapshot.getPrice().multiply(BigDecimal.valueOf(snapshot.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        ReceiverRequest receiver = request.getReceiver();
        Order order = new Order();
        order.setId(orderId);
        order.setOrderNo("OD" + LocalDateTime.now().format(ORDER_NO_DATE) + orderId);
        order.setTenantId(tenantId);
        order.setBuyerId(buyerId);
        order.setGoodsAmount(goodsAmount);
        // 运费与优惠暂固定 0：运费策略、营销优惠各自是独立一期，字段先留在表上
        order.setFreightAmount(BigDecimal.ZERO);
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setPayAmount(goodsAmount);
        order.setStatus(STATUS_UNPAID);
        order.setReceiverName(receiver.getName());
        order.setReceiverPhone(receiver.getPhone());
        order.setReceiverAddress(receiver.getAddress());
        order.setRemark(request.getRemark());

        transactionTemplate.executeWithoutResult(status -> {
            orderMapper.insert(order);
            for (SkuSnapshotVO snapshot : snapshots) {
                orderItemMapper.insert(buildItem(orderId, tenantId, snapshot));
            }
            orderStatusLogMapper.insert(buildLog(orderId, null, STATUS_UNPAID, "CREATE", buyerId, null));
        });

        log.info("创建订单 orderId={} orderNo={} buyerId={} skuCount={} payAmount={}",
                orderId, order.getOrderNo(), buyerId, snapshots.size(), goodsAmount);
        return orderId;
    }

    /** 订单项直接取商品服务返回的快照，价格与规格不再回查、不采信请求体 */
    private OrderItem buildItem(Long orderId, String tenantId, SkuSnapshotVO snapshot) {
        OrderItem item = new OrderItem();
        item.setOrderId(orderId);
        item.setTenantId(tenantId);
        item.setSpuId(snapshot.getSpuId());
        item.setSkuId(snapshot.getSkuId());
        item.setSkuCode(snapshot.getSkuCode());
        item.setProductTitle(snapshot.getSpuTitle());
        item.setSkuImage(snapshot.getImage());
        item.setSpecs(snapshot.getSpecs());
        item.setPrice(snapshot.getPrice());
        item.setQuantity(snapshot.getQuantity());
        item.setTotalAmount(snapshot.getPrice().multiply(BigDecimal.valueOf(snapshot.getQuantity())));
        return item;
    }

    /** 状态轨迹只追加：创建时 fromStatus 为空，系统触发（如回调）时 operatorId 可为空 */
    private OrderStatusLog buildLog(Long orderId, Integer fromStatus, int toStatus,
                                    String operateType, Long operatorId, String detail) {
        OrderStatusLog statusLog = new OrderStatusLog();
        statusLog.setOrderId(orderId);
        statusLog.setFromStatus(fromStatus);
        statusLog.setToStatus(toStatus);
        statusLog.setOperateType(operateType);
        statusLog.setOperatorId(operatorId);
        statusLog.setDetail(detail);
        return statusLog;
    }

    /**
     * 秒杀建单：消费营销侧投递的下单消息。与普通下单的三点差别——
     *
     * <p>① 不调 goods 扣库存。抢购那一刻 Redis 脚本已把额度扣定，商品侧的份数也在创建活动时圈走，
     * 这里再扣一次就是双扣，退款时还得扯清该退哪一边；
     * ② 订单 ID 用消息里预生成的号，同一条消息重投第二次会撞主键，据此幂等跳过，无需去重表；
     * ③ 落单成功后自发一条延迟消息，到点仍未支付就自动取消并归还活动名额。
     *
     * <p>返回 false 表示重复投递，调用方（消费者）据此正常 ACK 即可。
     */
    public boolean createSeckillOrder(SeckillOrderMessage message) {
        long orderId = message.getOrderId();
        BigDecimal goodsAmount = message.getOriginalPrice().multiply(BigDecimal.valueOf(message.getQuantity()));
        BigDecimal payAmount = message.getSeckillPrice().multiply(BigDecimal.valueOf(message.getQuantity()));
        // 让利额 = 原价 - 秒杀价。创建活动时已校验秒杀价低于原价，这里再夹一层下限，
        // 免得脏消息把优惠算成负数，反而让实付金额被抬高
        BigDecimal discountAmount = goodsAmount.subtract(payAmount).max(BigDecimal.ZERO);

        Order order = new Order();
        order.setId(orderId);
        order.setOrderNo("OD" + LocalDateTime.now().format(ORDER_NO_DATE) + orderId);
        order.setTenantId(message.getTenantId());
        order.setBuyerId(message.getUserId());
        order.setActivityId(message.getActivityId());
        order.setGoodsAmount(goodsAmount);
        order.setFreightAmount(BigDecimal.ZERO);
        order.setDiscountAmount(discountAmount);
        order.setPayAmount(payAmount);
        order.setStatus(STATUS_UNPAID);
        order.setReceiverName(message.getReceiverName());
        order.setReceiverPhone(message.getReceiverPhone());
        order.setReceiverAddress(message.getReceiverAddress());

        try {
            transactionTemplate.executeWithoutResult(status -> {
                orderMapper.insert(order);
                orderItemMapper.insert(buildItem(orderId, message.getTenantId(), toSeckillSnapshot(message)));
                orderStatusLogMapper.insert(buildLog(orderId, null, STATUS_UNPAID,
                        "CREATE", message.getUserId(), "秒杀活动下单"));
            });
        } catch (DuplicateKeyException e) {
            log.info("秒杀下单消息重复投递，订单已存在 orderId={} activityId={}", orderId, message.getActivityId());
            return false;
        }

        log.info("秒杀建单成功 orderId={} orderNo={} activityId={} userId={} payAmount={}",
                orderId, order.getOrderNo(), message.getActivityId(), message.getUserId(), payAmount);
        sendGrabResult(message);
        sendTimeoutCheck(orderId);
        return true;
    }

    /** 消息里的商品快照字段转成订单项所需的载体，与普通下单共用一份 buildItem 映射 */
    private SkuSnapshotVO toSeckillSnapshot(SeckillOrderMessage message) {
        SkuSnapshotVO snapshot = new SkuSnapshotVO();
        snapshot.setSpuId(message.getSpuId());
        snapshot.setSkuId(message.getSkuId());
        snapshot.setSkuCode(message.getSkuCode());
        snapshot.setSpuTitle(message.getProductTitle());
        snapshot.setImage(message.getSkuImage());
        snapshot.setSpecs(message.getSpecs());
        snapshot.setPrice(message.getSeckillPrice());
        snapshot.setQuantity(message.getQuantity());
        return snapshot;
    }

    /**
     * 回填抢购结果，让前端轮询从"排队中"变成"下单成功"。
     *
     * <p>与超时消息一样只记日志不外抛：订单已经落成，那才是真实凭证，
     * 这条没送出去最坏是用户多等一会儿、从"我的订单"里也能看到，不值得让它把消费线程拖进重投。
     */
    private void sendGrabResult(SeckillOrderMessage message) {
        try {
            SeckillOrderResultMessage payload = new SeckillOrderResultMessage();
            payload.setOrderId(message.getOrderId());
            payload.setActivityId(message.getActivityId());
            payload.setUserId(message.getUserId());
            rocketMQTemplate.syncSend(SeckillMq.TOPIC_ORDER_RESULT, payload);
        } catch (RuntimeException e) {
            log.error("秒杀建单结果回写消息发送失败 orderId={} activityId={}",
                    message.getOrderId(), message.getActivityId(), e);
        }
    }

    /**
     * 挂 30 分钟超时检查。延迟用的是 broker 内置第 16 档（30m），开源版只认固定档位、不认任意时刻。
     *
     * <p>这条发不出去，订单就没有系统兜底的超时：用户仍能从"我的订单"主动取消，
     * 取消路径照样归还活动名额，所以失败只记日志，不把已经建成的订单报成失败引发消息重投——
     * 重投只会撞主键，反而把正常的单反复走一遍。
     */
    private void sendTimeoutCheck(long orderId) {
        try {
            SeckillOrderTimeoutMessage payload = new SeckillOrderTimeoutMessage();
            payload.setOrderId(orderId);
            rocketMQTemplate.syncSend(SeckillMq.TOPIC_ORDER_TIMEOUT,
                    MessageBuilder.withPayload(payload).build(), SEND_TIMEOUT_MILLIS, SeckillMq.DELAY_LEVEL_30_MINUTES);
        } catch (RuntimeException e) {
            log.error("秒杀订单超时延迟消息发送失败，该单需用户主动取消或人工处理 orderId={}", orderId, e);
        }
    }

    /**
     * 商家侧列表：按租户隔离，只看本租户成交的订单。
     * 不做超管跨租户全量——本服务只信网关透传的 X-Tenant-Id，
     * 一旦给某个 userId 开后门绕开租户条件，隔离边界就有了第二个例外。
     */
    public PageResult<OrderVO> pageForTenant(String tenantId, OrderPageQuery query) {
        return pageOrders(tenantFilter(tenantId, query), query);
    }

    /** 买家侧列表：强制按下单人过滤，buyerId 取自 Header 而非查询参数，改不了别人的单 */
    public PageResult<OrderVO> pageForBuyer(Long buyerId, OrderPageQuery query) {
        return pageOrders(buyerFilter(buyerId, query), query);
    }

    private LambdaQueryWrapper<Order> tenantFilter(String tenantId, OrderPageQuery query) {
        return commonFilter(query).eq(Order::getTenantId, tenantId);
    }

    private LambdaQueryWrapper<Order> buyerFilter(Long buyerId, OrderPageQuery query) {
        return commonFilter(query).eq(Order::getBuyerId, buyerId);
    }

    private LambdaQueryWrapper<Order> commonFilter(OrderPageQuery query) {
        String orderNo = query.getOrderNo();
        return new LambdaQueryWrapper<Order>()
                .eq(query.getStatus() != null, Order::getStatus, query.getStatus())
                .eq(StringUtils.isNotBlank(orderNo), Order::getOrderNo, orderNo);
    }

    /**
     * 分页主体：先取订单本页，再一次 in 查询补齐本页明细做摘要。
     * 逐单查明细会按页大小打出 N 条 SQL，批量取回后在内存分组，每页固定两条查询。
     */
    private PageResult<OrderVO> pageOrders(LambdaQueryWrapper<Order> wrapper, OrderPageQuery query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        // createdAt 由 DB 默认值维护，同一秒落的多单靠它排不出稳定次序，追加 id 兜底
        IPage<Order> page = orderMapper.selectPage(new Page<>(pageNum, pageSize),
                wrapper.orderByDesc(Order::getCreatedAt).orderByDesc(Order::getId));

        List<Order> orders = page.getRecords();
        Map<Long, List<OrderItem>> itemsByOrder = loadItems(orders);
        List<OrderVO> records = orders.stream()
                .map(order -> toVO(order, itemsByOrder.getOrDefault(order.getId(), List.of())))
                .toList();

        log.info("订单分页 pageNum={} pageSize={} total={}", pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /** 一次 in 查询取回本页全部明细并按订单分组；明细按 id 升序，摘要里的"首条"才稳定 */
    private Map<Long, List<OrderItem>> loadItems(List<Order> orders) {
        if (orders.isEmpty()) {
            return Map.of();
        }
        Set<Long> orderIds = orders.stream()
                .map(Order::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .in(OrderItem::getOrderId, orderIds)
                .orderByAsc(OrderItem::getId));
        return items.stream().collect(Collectors.groupingBy(OrderItem::getOrderId,
                LinkedHashMap::new, Collectors.toList()));
    }

    private OrderVO toVO(Order order, List<OrderItem> items) {
        OrderVO vo = new OrderVO();
        BeanUtils.copyProperties(order, vo);
        vo.setItemCount(items.size());
        vo.setTotalQuantity(items.stream().mapToInt(OrderItem::getQuantity).sum());
        if (!items.isEmpty()) {
            OrderItem first = items.get(0);
            vo.setFirstTitle(first.getProductTitle());
            vo.setFirstImage(first.getSkuImage());
        }
        return vo;
    }

    /**
     * 详情：订单、明细快照、状态轨迹三块聚合返回。
     * 可见范围是"本租户的卖家"或"下单本人"二者之一；都不满足按订单不存在处理——
     * 区分"不存在"与"无权查看"等于告诉试探者这个订单号确实存在。
     */
    public OrderDetailVO detail(Long id, Long userId, String tenantId) {
        Order order = requireVisibleOrder(id, userId, tenantId);

        List<OrderItem> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, id)
                .orderByAsc(OrderItem::getId));
        List<OrderStatusLog> statusLogs = orderStatusLogMapper.selectList(new LambdaQueryWrapper<OrderStatusLog>()
                .eq(OrderStatusLog::getOrderId, id)
                .orderByAsc(OrderStatusLog::getCreatedAt)
                .orderByAsc(OrderStatusLog::getId));

        OrderDetailVO vo = new OrderDetailVO();
        BeanUtils.copyProperties(order, vo);
        vo.setItems(items.stream().map(this::toItemVO).toList());
        vo.setStatusLogs(statusLogs.stream().map(this::toStatusLogVO).toList());
        return vo;
    }

    private OrderItemVO toItemVO(OrderItem item) {
        OrderItemVO vo = new OrderItemVO();
        BeanUtils.copyProperties(item, vo);
        return vo;
    }

    private OrderStatusLogVO toStatusLogVO(OrderStatusLog statusLog) {
        OrderStatusLogVO vo = new OrderStatusLogVO();
        BeanUtils.copyProperties(statusLog, vo);
        return vo;
    }

    /**
     * 订单简报（内部只读，供 AI 服务答疑）：按订单号 + 买家定位，返回状态与关键时间点。
     *
     * <p>两个条件一起下推：只按订单号查出来再在内存里比对，等于先把别人的单读进内存才做判断；
     * 不是本人订单，应答与不存在一致，避免订单号被当成探测探针。
     */
    public OrderBriefVO briefByOrderNo(String orderNo, Long buyerId) {
        List<Order> matches = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .eq(Order::getOrderNo, orderNo)
                .eq(Order::getBuyerId, buyerId));
        Order order = matches.isEmpty() ? null : matches.get(0);
        if (order == null) {
            throw new BizException(Code.PARAM_INVALID, "订单不存在");
        }
        OrderBriefVO vo = new OrderBriefVO();
        BeanUtils.copyProperties(order, vo);
        vo.setStatusText(statusText(order.getStatus()));
        return vo;
    }

    /**
     * 按订单 ID 查简报（内部只读，供营销侧抢购对账）：存在性判定就靠它。
     *
     * <p>秒杀订单的 ID 是抢购时预生成、随下单消息带过来的，营销侧手里没有订单号，
     * 所以这里只能按 ID 查。同样把买家条件一起下推：对账消息里的 userId 对不上时，
     * 应答与不存在一致，避免拿别人的订单 ID 反推出存在性。
     */
    public OrderBriefVO briefByOrderId(Long orderId, Long buyerId) {
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getBuyerId, buyerId));
        if (order == null) {
            throw new BizException(Code.PARAM_INVALID, "订单不存在");
        }
        OrderBriefVO vo = new OrderBriefVO();
        BeanUtils.copyProperties(order, vo);
        vo.setStatusText(statusText(order.getStatus()));
        return vo;
    }

    /**
     * 商家侧订单简报（内部只读，供 AI 服务答疑）：按订单号 + 租户定位，同样返回状态与关键时间点。
     *
     * <p>与 briefByOrderNo 的区别只在判定维度：买家自助问答必须落到本人单，
     * 商家看的是自己店里的单，归属由租户判定——订单在本租户名下，店铺客服就能看，
     * 不再拿登录人 id 去比 buyer_id（商家不是下单人，那样永远查不到）。
     * 订单不属本租户时应答与不存在一致，避免订单号被当成探测探针。
     */
    public OrderBriefVO briefByOrderNoForMerchant(String orderNo, String tenantId) {
        List<Order> matches = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .eq(Order::getOrderNo, orderNo)
                .eq(Order::getTenantId, tenantId));
        Order order = matches.isEmpty() ? null : matches.get(0);
        if (order == null) {
            throw new BizException(Code.PARAM_INVALID, "订单不存在");
        }
        OrderBriefVO vo = new OrderBriefVO();
        BeanUtils.copyProperties(order, vo);
        vo.setStatusText(statusText(order.getStatus()));
        return vo;
    }

    /** 状态编码到可读文案的映射只留这一处，AI 与前端共用同一口径 */
    private String statusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case STATUS_UNPAID -> "待支付";
            case STATUS_PAID -> "已支付";
            case STATUS_SHIPPED -> "已发货";
            case STATUS_FINISHED -> "已完成";
            case STATUS_CANCELLED -> "已取消";
            case STATUS_REFUNDED -> "已退款";
            default -> "未知";
        };
    }

    /**
     * 活动维度的订单统计（内部只读，供 AI 服务做活动复盘）：按租户 + 活动聚合成交与弃单。
     *
     * <p>只取统计需要的列：复盘不看收货信息，没必要把敏感字段一并读出来。成交口径取
     * 已支付/已发货/已完成三类，退款单单列，否则"成交额"会把退回去的钱也算成业绩。
     *
     * <p>没有订单时返回全零而不报错：活动 ID 写错与真没成交在订单侧看起来一样，
     * 活动归属由营销侧的活动概况接口把关，不在这里凭订单数反推活动是否存在。
     */
    public ActivityOrderStatsVO activityStats(Long activityId, String tenantId) {
        List<Order> orders = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .select(Order::getId, Order::getBuyerId, Order::getStatus, Order::getPayAmount, Order::getPaidAt)
                .eq(Order::getTenantId, tenantId)
                .eq(Order::getActivityId, activityId));

        int unpaid = 0;
        int paid = 0;
        int cancelled = 0;
        int refunded = 0;
        BigDecimal gmv = BigDecimal.ZERO;
        Set<Long> buyers = new LinkedHashSet<>();
        LocalDateTime firstPaidAt = null;
        LocalDateTime lastPaidAt = null;
        for (Order order : orders) {
            Integer status = order.getStatus();
            if (status == null) {
                continue;
            }
            switch (status) {
                case STATUS_UNPAID -> unpaid++;
                case STATUS_PAID, STATUS_SHIPPED, STATUS_FINISHED -> {
                    paid++;
                    gmv = gmv.add(order.getPayAmount() == null ? BigDecimal.ZERO : order.getPayAmount());
                    if (order.getBuyerId() != null) {
                        buyers.add(order.getBuyerId());
                    }
                    if (order.getPaidAt() != null) {
                        if (firstPaidAt == null || order.getPaidAt().isBefore(firstPaidAt)) {
                            firstPaidAt = order.getPaidAt();
                        }
                        if (lastPaidAt == null || order.getPaidAt().isAfter(lastPaidAt)) {
                            lastPaidAt = order.getPaidAt();
                        }
                    }
                }
                case STATUS_CANCELLED -> cancelled++;
                case STATUS_REFUNDED -> refunded++;
                default -> {
                    // 未知状态不计入任一分类，只计入下单总数，避免口径静默漂移
                }
            }
        }

        ActivityOrderStatsVO vo = new ActivityOrderStatsVO();
        vo.setActivityId(activityId);
        vo.setOrderCount(orders.size());
        vo.setUnpaidCount(unpaid);
        vo.setPaidCount(paid);
        vo.setCancelledCount(cancelled);
        vo.setRefundedCount(refunded);
        vo.setBuyerCount(buyers.size());
        vo.setGmv(gmv);
        vo.setAvgPayAmount(paid == 0
                ? null
                : gmv.divide(BigDecimal.valueOf(paid), 2, RoundingMode.HALF_UP));
        vo.setFirstPaidAt(firstPaidAt);
        vo.setLastPaidAt(lastPaidAt);
        return vo;
    }

    /**
     * 取消订单：仅待支付可取消，取消后归还占用的量（归还对象按 activityId 分流，见 cancelUnpaid）。
     *
     * <p>可见范围与详情一致——本租户的卖家或下单本人，二者之一即可取消：平台商城下买家买的常是
     * 别家租户的商品，订单落在商家租户下，只按买家租户校验会把买家挡在自己订单之外。回补走的是订单
     * 归属的商家租户（order.tenant_id），不是买家租户。
     *
     * <p>顺序是"先本地改状态、后远端回补"。反过来做会更糟：量先还出去而本地取消失败，
     * 订单仍停在待支付，一旦被支付就变成货已发出而库存没扣，方向正好是超卖。
     * 回补失败只记日志——订单已取消，库存差额留给对账兜底。
     */
    public void cancel(Long orderId, Long userId, String tenantId, String reason) {
        Order order = requireVisibleOrder(orderId, userId, tenantId);
        if (order.getStatus() != STATUS_UNPAID) {
            throw new BizException(Code.PARAM_INVALID, "仅待支付订单可以取消");
        }
        if (!cancelUnpaid(order, userId, reason)) {
            throw new BizException(Code.PARAM_INVALID, "订单状态已变更，请刷新后重试");
        }
    }

    /**
     * 超时未支付自动关单，由 30 分钟延迟消息驱动。
     *
     * <p>消息里没有操作人也没有租户，定位订单只能按主键。到点时这一单多半已被支付或已被
     * 用户自己取消，两种都属正常结果，跳过即可不必告警：延迟消息只负责"到期看一眼"，
     * 该不该关以数据库状态为准，消息本身不是事实源。
     */
    public void cancelByTimeout(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            log.warn("超时关单遇到不存在的订单 orderId={}", orderId);
            return;
        }
        if (order.getStatus() != STATUS_UNPAID) {
            log.info("超时关单跳过，订单已进入后续状态 orderId={} status={}", orderId, order.getStatus());
            return;
        }
        // 返回 false 是并发：同一刻用户自己点了取消，名额由那一路归还，这里再补就是补两份
        cancelUnpaid(order, null, TIMEOUT_CANCEL_REASON);
    }

    /**
     * 待支付转已取消的公共流转，返回 false 表示状态已被并发请求推走、本轮没做成。
     *
     * <p>状态更新在事务内，归还在事务外：归还要跨服务（商品或营销），把它圈进事务等于
     * 拿一次 RPC 的耗时占着数据库连接；反过来先归还再改状态，则可能出现"库存已还、
     * 订单仍待支付"，用户随后一付就变成超卖。
     */
    private boolean cancelUnpaid(Order order, Long operatorId, String reason) {
        Long orderId = order.getId();
        Map<Long, Integer> quantities = loadItemQuantities(orderId);

        Integer affected = transactionTemplate.execute(tx -> {
            int rows = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, orderId)
                    .eq(Order::getStatus, STATUS_UNPAID)
                    .set(Order::getStatus, STATUS_CANCELLED)
                    .set(Order::getCancelReason, reason)
                    .set(Order::getCancelledAt, LocalDateTime.now()));
            if (rows > 0) {
                orderStatusLogMapper.insert(buildLog(orderId, STATUS_UNPAID, STATUS_CANCELLED, "CANCEL", operatorId, reason));
            }
            return rows;
        });
        if (affected == null || affected == 0) {
            log.info("取消未生效，状态已被并发请求推走 orderId={} operatorId={}", orderId, operatorId);
            return false;
        }

        if (order.getActivityId() == null) {
            restoreStock(order.getTenantId(), quantities);
        } else {
            sendStockRestore(order, quantities);
        }
        log.info("取消订单 orderId={} orderNo={} operatorId={} activityId={} skuCount={}",
                orderId, order.getOrderNo(), operatorId, order.getActivityId(), quantities.size());
        return true;
    }

    /**
     * 秒杀单把归还动作交给营销侧：Redis 额度与已抢名单都在那边，order 既无权也不该直接改。
     *
     * <p>直接调 goods 回补是错的——那份量当初是从活动池里圈的、没在 sku.stock 上扣过，
     * 还给商品等于凭空多出一件。发送失败只记日志，与回补库存同一套兜底口径：
     * 订单已取消是既成事实，差额留给对账，不能反过来把取消请求报失败。
     */
    private void sendStockRestore(Order order, Map<Long, Integer> quantities) {
        try {
            quantities.forEach((skuId, quantity) ->
                    rocketMQTemplate.syncSend(SeckillMq.TOPIC_STOCK_RESTORE,
                            buildRestoreMessage(order, skuId, quantity)));
        } catch (RuntimeException e) {
            log.error("秒杀名额回补消息发送失败，需人工对账 orderId={} activityId={}",
                    order.getId(), order.getActivityId(), e);
        }
    }

    /** 每个 SKU 一条消息，不复用同一个对象：发送方就地改字段，序列化时机一旦错开就会串数据 */
    private SeckillStockRestoreMessage buildRestoreMessage(Order order, Long skuId, Integer quantity) {
        SeckillStockRestoreMessage message = new SeckillStockRestoreMessage();
        message.setOrderId(order.getId());
        message.setActivityId(order.getActivityId());
        message.setTenantId(order.getTenantId());
        message.setUserId(order.getBuyerId());
        message.setSkuId(skuId);
        message.setQuantity(quantity);
        return message;
    }

    /** 发货：仅已支付可发货。库存在下单时就扣过了，这里只推进状态，不再动商品 */
    public void ship(Long orderId, Long userId, String tenantId) {
        Order order = requireTenantOrder(orderId, tenantId);
        if (order.getStatus() != STATUS_PAID) {
            throw new BizException(Code.PARAM_INVALID, "仅已支付订单可以发货");
        }

        transactionTemplate.executeWithoutResult(tx -> {
            int rows = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, orderId)
                    .eq(Order::getStatus, STATUS_PAID)
                    .set(Order::getStatus, STATUS_SHIPPED)
                    .set(Order::getShippedAt, LocalDateTime.now()));
            requireTransited(rows);
            orderStatusLogMapper.insert(buildLog(orderId, STATUS_PAID, STATUS_SHIPPED, "SHIP", userId, null));
        });

        log.info("订单发货 orderId={} userId={}", orderId, userId);
    }

    /** 确认收货：仅已发货可完成，完成后进终态，不再参与任何流转。可见范围同取消——卖家或买家本人 */
    public void receive(Long orderId, Long userId, String tenantId) {
        Order order = requireVisibleOrder(orderId, userId, tenantId);
        if (order.getStatus() != STATUS_SHIPPED) {
            throw new BizException(Code.PARAM_INVALID, "仅已发货订单可以确认收货");
        }

        transactionTemplate.executeWithoutResult(tx -> {
            int rows = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, orderId)
                    .eq(Order::getStatus, STATUS_SHIPPED)
                    .set(Order::getStatus, STATUS_FINISHED)
                    .set(Order::getFinishedAt, LocalDateTime.now()));
            requireTransited(rows);
            orderStatusLogMapper.insert(buildLog(orderId, STATUS_SHIPPED, STATUS_FINISHED, "RECEIVE", userId, null));
        });

        log.info("确认收货 orderId={} userId={}", orderId, userId);
    }

    /**
     * 发起支付（沙箱收银台）：校订单归属与状态 → 签一个交易号 → 组出回调要用的报文原样返回。
     *
     * <p>本方法全程只读，一行不写：订单状态推进是回调的职责，收银台点一次就改一次状态，
     * 等于把"发起支付"做成了"支付成功"。状态轨迹同理不记，未支付期间的反复进出不是流转。
     *
     * <p>交易号只签发、不回写订单行。一旦提前占住 out_trade_no，回调那步"交易号是否已结过单"
     * 的查重会撞上本订单自己那一行，首次通知被当成重复通知静默吞掉，这一单反而永远结不掉。
     * 每发起一次就新签一个号也带来一个后果：同一订单手里可能同时握着好几个有效交易号，
     * 但回调有 status = 0 守卫，只有第一个到达的那笔能落地，其余一律按重复通知应答。
     */
    public OrderPayVO payStart(Long orderId, Long userId, OrderPayRequest request) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || !userId.equals(order.getBuyerId())) {
            // "没这一单"与"不是你的单"回同一个文案：分开报就成了探测订单号是否存在的探针
            throw new BizException(Code.PARAM_INVALID, "订单不存在");
        }
        if (order.getStatus() != STATUS_UNPAID) {
            throw new BizException(Code.PARAM_INVALID, "仅待支付订单可以发起支付");
        }

        String outTradeNo = PAY_NO_PREFIX + LocalDateTime.now().format(ORDER_NO_DATE) + IdWorker.getId();
        OrderPayVO vo = new OrderPayVO();
        vo.setOrderId(order.getId());
        vo.setOrderNo(order.getOrderNo());
        vo.setOutTradeNo(outTradeNo);
        vo.setPayType(request.getPayType());
        // 金额取订单应付，不接受前端传值；交易号与金额一起进签，改动任一字段都过不了验签
        vo.setAmount(order.getPayAmount());
        vo.setSign(paySignVerifier.sign(order.getOrderNo(), outTradeNo,
                request.getPayType(), order.getPayAmount()));

        log.info("发起支付 orderId={} orderNo={} userId={} outTradeNo={} payType={} amount={}",
                orderId, order.getOrderNo(), userId, outTradeNo, request.getPayType(), order.getPayAmount());
        return vo;
    }

    /**
     * 支付回调：验签 → 定位订单 → 交易号去重 → 金额对齐 → 条件更新。
     *
     * <p>幂等分两层：状态非待支付即视为重复通知直接应答；真正更新时用 status = 0 守卫，
     * 影响行数为 0 说明并发回调已被另一条处理，同样应答成功。支付平台收不到成功应答会持续重发，
     * 把已经落成的请求报成失败只会制造重试。
     */
    public void payNotify(PayNotifyRequest request) {
        paySignVerifier.verify(request);

        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getOrderNo, request.getOrderNo()));
        if (order == null) {
            throw new BizException(Code.PARAM_INVALID, "订单不存在");
        }
        if (order.getStatus() != STATUS_UNPAID) {
            log.info("支付回调重复通知 orderNo={} outTradeNo={} status={}",
                    request.getOrderNo(), request.getOutTradeNo(), order.getStatus());
            return;
        }
        // 一个交易号只能结一单：换单重放到这一步会直接撞上唯一键冲突，提前挡掉
        if (orderMapper.selectCount(new LambdaQueryWrapper<Order>()
                .eq(Order::getOutTradeNo, request.getOutTradeNo())) > 0) {
            log.warn("交易号已绑定其他订单，按重复通知应答 orderNo={} outTradeNo={}",
                    request.getOrderNo(), request.getOutTradeNo());
            return;
        }
        if (order.getPayAmount().compareTo(request.getAmount()) != 0) {
            // 签名对了但金额对不上，是报文被改或串单，绝不能按低价结掉
            log.warn("回调金额与订单应付不符 orderNo={} payAmount={} notifyAmount={}",
                    order.getOrderNo(), order.getPayAmount(), request.getAmount());
            throw new BizException(Code.PARAM_INVALID, "回调金额与订单应付金额不一致");
        }

        Integer rows = transactionTemplate.execute(tx -> {
            int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .eq(Order::getStatus, STATUS_UNPAID)
                    .set(Order::getStatus, STATUS_PAID)
                    .set(Order::getPayType, request.getPayType())
                    .set(Order::getOutTradeNo, request.getOutTradeNo())
                    .set(Order::getPaidAt, LocalDateTime.now()));
            if (affected > 0) {
                // 回调是系统行为，没有操作人，交易号进 detail 便于事后按流水反查
                orderStatusLogMapper.insert(buildLog(order.getId(), STATUS_UNPAID, STATUS_PAID,
                        "PAY_NOTIFY", null, request.getOutTradeNo()));
            }
            return affected;
        });

        log.info("支付回调落地 orderNo={} orderId={} affected={}",
                request.getOrderNo(), order.getId(), rows);
    }

    /** 商家侧发货只按租户定位：不属于本租户一律按订单不存在处理，不暴露他租户订单的存在性 */
    private Order requireTenantOrder(Long orderId, String tenantId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || !tenantId.equals(order.getTenantId())) {
            throw new BizException(Code.PARAM_INVALID, "订单不存在");
        }
        return order;
    }

    /**
     * 买家与卖家共见的订单定位：本租户的卖家、或下单本人，二者之一才看得见，都不满足按不存在处理。
     *
     * <p>详情、取消、确认收货共用这一条，避免各处又各自写一遍租户判断而分叉。
     * 跨租户和不存在给同一句"订单不存在"，不单独返 403——分开报就成了探测订单号是否存在的探针。
     */
    private Order requireVisibleOrder(Long orderId, Long userId, String tenantId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || !(tenantId.equals(order.getTenantId()) || userId.equals(order.getBuyerId()))) {
            throw new BizException(Code.PARAM_INVALID, "订单不存在");
        }
        return order;
    }

    /** 影响行数为 0 说明状态已被并发请求推走，本轮不重复处理 */
    private void requireTransited(int rows) {
        if (rows == 0) {
            throw new BizException(Code.PARAM_INVALID, "订单状态已变更，请刷新后重试");
        }
    }

    /** 回补数量按订单项快照回算，不重新读商品——下单扣多少就还多少 */
    private Map<Long, Integer> loadItemQuantities(Long orderId) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                        .eq(OrderItem::getOrderId, orderId))
                .forEach(item -> quantities.merge(item.getSkuId(), item.getQuantity(), Integer::sum));
        return quantities;
    }
}
