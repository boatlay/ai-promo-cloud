package com.boatlay.promo.order.controller;

import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import com.boatlay.promo.order.dto.OrderCancelRequest;
import com.boatlay.promo.order.dto.OrderCreateRequest;
import com.boatlay.promo.order.dto.OrderDetailVO;
import com.boatlay.promo.order.dto.OrderPageQuery;
import com.boatlay.promo.order.dto.OrderPayRequest;
import com.boatlay.promo.order.dto.OrderPayVO;
import com.boatlay.promo.order.dto.OrderVO;
import com.boatlay.promo.order.dto.PayNotifyRequest;
import com.boatlay.promo.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订单接口：路径以 /order 开头，与网关路由前缀保持一致。
 * 身份由网关解析 token 后经 X-User-Id / X-Tenant-Id 透传，本服务只信 Header。
 */
@Slf4j
@RestController
@RequestMapping("/order")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    /**
     * 创建订单：扣减库存并落单，明细中同一 SKU 自动合并。
     * 200    成功，data 为订单 ID
     * 400    参数非法、SKU 不存在、商品不在售或库存不足
     * 401    缺少身份信息 Header
     */
    @RequiresPerms("order:order:create")
    @PostMapping("/orders")
    public Result<Long> create(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                               @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @Valid @RequestBody OrderCreateRequest request) {
        requireIdentity(userId, tenantId);
        return Result.ok(orderService.create(tenantId, userId, request));
    }

    /**
     * 商家侧订单列表：只看本租户成交的订单，状态与订单号可选过滤。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 400    参数非法
     * 401    缺少身份信息 Header
     * 403    无 order:order:list 权限
     */
    @RequiresPerms("order:order:list")
    @GetMapping("/orders")
    public Result<PageResult<OrderVO>> page(@RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                            @ModelAttribute OrderPageQuery query) {
        requireTenant(tenantId);
        return Result.ok(orderService.pageForTenant(tenantId, query));
    }

    /**
     * 买家侧我的订单：按当前登录人过滤，不挂权限注解——登录即可查自己的单。
     * 200    成功，data 为 { records, total, pageNum, pageSize }
     * 401    缺少身份信息 Header
     */
    @GetMapping("/orders/my")
    public Result<PageResult<OrderVO>> myOrders(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                                                @ModelAttribute OrderPageQuery query) {
        if (userId == null) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
        return Result.ok(orderService.pageForBuyer(userId, query));
    }

    /**
     * 订单详情：订单全字段 + 明细快照 + 状态轨迹。
     * 同一个接口两种视角共用，不挂权限注解（挂商家码会把买家挡在外面），
     * 可见性由 Service 按"本租户 或 下单人"判定。
     * 200    成功
     * 400    订单不存在或不属于当前身份
     * 401    缺少身份信息 Header
     */
    @GetMapping("/orders/{id}")
    public Result<OrderDetailVO> detail(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                                        @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                        @PathVariable Long id) {
        requireIdentity(userId, tenantId);
        return Result.ok(orderService.detail(id, userId, tenantId));
    }

    /**
     * 取消订单：仅待支付可取消，取消后回补商品库存。
     * 200    成功
     * 400    订单不存在或不属于本租户、非待支付状态、参数非法
     * 401    缺少身份信息 Header
     * 403    无 order:order:cancel 权限
     */
    @RequiresPerms("order:order:cancel")
    @PutMapping("/orders/{id}/cancel")
    public Result<Void> cancel(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                               @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                               @PathVariable Long id,
                               @Valid @RequestBody OrderCancelRequest request) {
        requireIdentity(userId, tenantId);
        orderService.cancel(id, userId, tenantId, request.getReason());
        return Result.ok();
    }

    /**
     * 发货：仅已支付可发货，不动库存（下单时已扣）。
     * 200    成功
     * 400    订单不存在或不属于本租户、非已支付状态
     * 401    缺少身份信息 Header
     * 403    无 order:order:ship 权限
     */
    @RequiresPerms("order:order:ship")
    @PutMapping("/orders/{id}/ship")
    public Result<Void> ship(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                             @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                             @PathVariable Long id) {
        requireIdentity(userId, tenantId);
        orderService.ship(id, userId, tenantId);
        return Result.ok();
    }

    /**
     * 确认收货：仅已发货可完成，完成后订单进终态。
     * 200    成功
     * 400    订单不存在或不属于本租户、非已发货状态
     * 401    缺少身份信息 Header
     * 403    无 order:order:receive 权限
     */
    @RequiresPerms("order:order:receive")
    @PutMapping("/orders/{id}/receive")
    public Result<Void> receive(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                                @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                @PathVariable Long id) {
        requireIdentity(userId, tenantId);
        orderService.receive(id, userId, tenantId);
        return Result.ok();
    }

    /**
     * 发起支付：买家对自己的待支付订单唤起沙箱收银台，返回可直接提交给回调的报文。
     * 不挂权限码——这是买家的动作，挂商家权限码会把买家挡在外面，与"我的订单"同一口径。
     * 200    成功，data 为收银台报文（含交易号与签名）
     * 400    订单不存在或不是本人订单、非待支付状态、支付方式非法
     * 401    缺少身份信息 Header
     */
    @PostMapping("/orders/{id}/pay")
    public Result<OrderPayVO> pay(@RequestHeader(value = "X-User-Id", required = false) Long userId,
                                  @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
                                  @PathVariable Long id,
                                  @Valid @RequestBody OrderPayRequest request) {
        requireIdentity(userId, tenantId);
        return Result.ok(orderService.payStart(id, userId, request));
    }

    /**
     * 支付回调：网关白名单放行，本接口不鉴权也不信任何身份头，安全全靠在服务侧验签。
     * 重复通知幂等应答 200，不报错。
     * 200    落地成功或重复通知
     * 400    报文参数非法、订单不存在、回调金额与应付不符
     * 401    签名校验失败
     */
    @PostMapping("/pay/notify")
    public Result<Void> payNotify(@Valid @RequestBody PayNotifyRequest request) {
        orderService.payNotify(request);
        return Result.ok();
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。
     */
    private void requireIdentity(Long userId, String tenantId) {
        if (userId == null || StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }

    /** 商家侧列表只靠租户定位身份，userId 已由权限拦截器校过 */
    private void requireTenant(String tenantId) {
        if (StringUtils.isBlank(tenantId)) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }
}
