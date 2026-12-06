package com.boatlay.promo.marketing.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.boatlay.promo.api.order.dto.SeckillOrderMessage;
import com.boatlay.promo.api.order.dto.SeckillOrderReconcileMessage;
import com.boatlay.promo.api.order.mq.SeckillMq;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.marketing.cache.SeckillCacheKeys;
import com.boatlay.promo.marketing.dto.SeckillActivityVO;
import com.boatlay.promo.marketing.dto.SeckillGrabRequest;
import com.boatlay.promo.marketing.dto.SeckillGrabResultVO;
import com.boatlay.promo.marketing.enums.SeckillGrabStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendCallback;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 秒杀抢购：Redis 预扣额度 → 投递下单消息 → 结果写缓存供轮询。
 *
 * <p>MySQL 不在抢购路径上。峰值请求全部由 Redis 的原子脚本挡下，落单交给消息队列慢慢做，
 * 这是秒杀能扛量的前提；代价是抢到不等于有单，所以必须有结果查询与失败回补来收敛。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeckillGrabService {

    /** 活动状态：进行中 */
    private static final int STATUS_RUNNING = 1;

    /** 活动状态：待圈量（创建中），对外不可抢 */
    private static final int STATUS_INIT = 0;

    /** 活动状态：已结束 */
    private static final int STATUS_FINISHED = 2;

    /** 活动状态：已取消 */
    private static final int STATUS_CANCELLED = 3;

    /** 脚本返回：额度键不存在，含未预热与活动刚被结束 */
    private static final int RET_STOCK_MISSING = -1;

    /** 脚本返回：该用户不在已抢名单，这份额度此前已归还过 */
    private static final int RET_DUPLICATED_REFUND = -2;

    /** 脚本返回：额度已售罄 */
    private static final int RET_SOLD_OUT = -2;

    /** 脚本返回：该用户已在已抢名单里 */
    private static final int RET_DUPLICATED = -3;

    /** 结果缓存的存活时长：与订单 30 分钟未支付超时对齐，用户最迟在这个窗口内能查到终态 */
    private static final Duration RESULT_TTL = Duration.ofMinutes(30);

    /** 对账消息的发送超时：此刻已不在请求线程上，但回调线程也不该被 broker 拖住太久 */
    private static final long RECONCILE_SEND_TIMEOUT_MILLIS = 3000L;

    /**
     * 抢购预扣脚本：防重、判量、扣减、落名一次原子完成。
     *
     * <p>执行必须走 StringRedisTemplate，不能改用公共包的 LuaScriptExecutor：后者绑的是通用模板，
     * 值序列化器为 JSON，ARGV 会被写成带引号的字符串，脚本里 tonumber 读出 nil，
     * 表现是"永远库存不足"——一个不报错的失败，最难查。
     * 脚本只加载一次，Spring 提交时走 EVALSHA，全量文本不会每次都过网络。
     */
    private static final DefaultRedisScript<Long> GRAB_SCRIPT = grabScript();

    /**
     * 名额归还脚本，与预扣对称：判存在、加额、摘名一次原子完成。
     * 同样只能走 StringRedisTemplate，理由与上面一致。
     */
    private static final DefaultRedisScript<Long> RESTORE_SCRIPT = restoreScript();

    private final SeckillActivityService activityService;

    private final StringRedisTemplate stringRedisTemplate;

    private final RedisTemplate<String, Object> redisTemplate;

    private final RocketMQTemplate rocketMQTemplate;

    /**
     * 抢购：成功即返回排队中，订单是否落成由轮询结果接口给。
     * 200 只说明额度扣到了，不等于有单——这两件事之间隔着消息队列，不能对用户承诺得更满。
     *
     * <p>投递走异步：入口只等预扣脚本，不压着请求线程等 broker 应答。投递结果不明的，
     * 转延迟对账后再定终态，而不是当场回补——回调报异常不代表消息没进 broker。
     */
    public SeckillGrabResultVO grab(Long activityId, Long userId, String tenantId, SeckillGrabRequest request) {
        SeckillActivityVO activity = requireGrabbable(activityId);
        int quantity = activity.getPerUserLimit() == null ? 1 : activity.getPerUserLimit();

        Long remaining = stringRedisTemplate.execute(GRAB_SCRIPT,
                List.of(SeckillCacheKeys.stockKey(activityId), SeckillCacheKeys.boughtKey(activityId)),
                String.valueOf(userId),
                String.valueOf(quantity),
                // 已抢名单的 TTL 跟活动窗口对齐：名单比活动先过期，同一个人就能在过期后再抢一份
                String.valueOf(activityService.cacheTtl(activity.getEndAt()).toSeconds()));

        rejectIfFailed(remaining);

        // 订单号在这里就定下来：一是消费端靠它撞主键去重，二是用户抢完能立刻拿到凭证去查结果
        long orderId = IdWorker.getId();
        SeckillOrderMessage message = buildMessage(orderId, activity, userId, quantity, request);
        // 排队状态先落缓存：投递结果要等回调才知道，入口不能押着线程等 broker 应答
        SeckillGrabResultVO queued = writeResult(activityId, userId, SeckillGrabStatus.QUEUED,
                "抢购成功，正在排队下单", orderId);
        try {
            rocketMQTemplate.asyncSend(SeckillMq.TOPIC_ORDER_CREATE, message, new SendCallback() {

                @Override
                public void onSuccess(SendResult sendResult) {
                    // asyncSend 不抛异常也可能是 broker 拒收，应答状态不 OK 一样算没投出去
                    if (sendResult == null || sendResult.getSendStatus() != SendStatus.SEND_OK) {
                        scheduleReconcile(activityId, userId, quantity, orderId, activity, new IllegalStateException(
                                "broker 应答: " + (sendResult == null ? "null" : sendResult.getSendStatus())));
                        return;
                    }
                    log.info("秒杀下单消息已投递: activityId={} userId={} orderId={}",
                            activityId, userId, orderId);
                }

                @Override
                public void onException(Throwable e) {
                    scheduleReconcile(activityId, userId, quantity, orderId, activity, e);
                }
            });
        } catch (RuntimeException e) {
            // 发送动作本身没完成（producer 未就绪、序列化失败），消息确定没出客户端，名额已经扣了就地还掉
            compensateNow(activityId, userId, quantity, orderId, e);
            return SeckillGrabResultVO.of(SeckillGrabStatus.FAILED, "活动太火爆，请重新抢购", null);
        }

        log.info("秒杀预扣成功: activityId={} userId={} remaining={} orderId={}",
                activityId, userId, remaining, orderId);
        return queued;
    }

    /**
     * 结果轮询：只读 Redis，不落库也不查库。
     * 峰值时这个接口的调用量比抢购本身还高，任何一次查库都会把刚削掉的峰重新堆回 MySQL。
     */
    public SeckillGrabResultVO result(Long activityId, Long userId, String tenantId) {
        Object cached = redisTemplate.opsForValue().get(SeckillCacheKeys.resultKey(activityId, userId));
        if (cached instanceof SeckillGrabResultVO vo) {
            return vo;
        }
        return SeckillGrabResultVO.of(SeckillGrabStatus.NONE, "没有抢购记录或结果已过期", null);
    }

    /**
     * 投递结果不明：不判定成败，先投一条延迟对账消息。
     *
     * <p>异步回调报异常、应答非 SEND_OK，都不等于消息没进 broker——发送超时、流控都是这个现象，
     * 消息往往已经落盘。当场回补名额的话，订单稍后照样会被消费出来，一份额度就卖了两单，
     * 压测里 10% 的超发就是这么来的。所以把判定推到 2 分钟后：拿预生成的 orderId 问订单服务，
     * 在则名额保留，不在才回补摘名。
     *
     * <p>对账消息自己都发不出去，说明 broker 整体不可用，订单是否落成无从确认。
     * 此时宁可少卖不超发：名额不回补、结果保持排队中，记 error 留给人工按 orderId 收口。
     */
    private void scheduleReconcile(Long activityId, Long userId, int quantity, long orderId,
                                   SeckillActivityVO activity, Throwable cause) {
        log.error("秒杀下单消息投递结果不明，转延迟对账: activityId={} userId={} orderId={}",
                activityId, userId, orderId, cause);
        SeckillOrderReconcileMessage payload = new SeckillOrderReconcileMessage();
        payload.setOrderId(orderId);
        payload.setActivityId(activityId);
        payload.setTenantId(activity.getTenantId());
        payload.setUserId(userId);
        payload.setSkuId(activity.getSkuId());
        payload.setQuantity(quantity);
        try {
            rocketMQTemplate.syncSend(SeckillMq.TOPIC_ORDER_RECONCILE,
                    MessageBuilder.withPayload(payload).build(),
                    RECONCILE_SEND_TIMEOUT_MILLIS, SeckillMq.DELAY_LEVEL_2_MINUTES);
        } catch (RuntimeException e) {
            log.error("对账消息投递失败，名额未回补，需人工核对订单是否落成: activityId={} userId={} orderId={}",
                    activityId, userId, orderId, e);
        }
    }

    /**
     * 发送动作确定失败的补偿：消息没出客户端，当场还名额，再把结果改成失败。
     *
     * <p>回补自己再失败也只记日志：掩蔽掉投递失败这个主因，排查时就只剩下一个不相干的异常，
     * 对不上的账交给人工按 activityId/userId 核对。
     */
    private void compensateNow(Long activityId, Long userId, int quantity, long orderId, Throwable cause) {
        try {
            refundQuota(activityId, userId, quantity);
        } catch (RuntimeException refundFailure) {
            log.error("名额回补失败，需人工对账: activityId={} userId={} quantity={}",
                    activityId, userId, quantity, refundFailure);
        }
        log.error("秒杀下单消息发送失败: activityId={} userId={} orderId={}", activityId, userId, orderId, cause);
        writeResult(activityId, userId, SeckillGrabStatus.FAILED, "活动太火爆，请重新抢购", null);
    }

    /**
     * 预扣脚本的失败码翻译成用户能懂的话。
     * 三个码都在脚本内一次判出，不存在"先告诉用户成功再改口"的中间态。
     */
    private void rejectIfFailed(Long remaining) {
        if (remaining == null) {
            throw new BizException(Code.SYSTEM_ERROR, "活动太火爆，请稍后重试");
        }
        switch (remaining.intValue()) {
            case RET_STOCK_MISSING -> throw new BizException(Code.PARAM_INVALID, "活动已结束或未开始");
            case RET_SOLD_OUT -> throw new BizException(Code.PARAM_INVALID, "手慢了，本场商品已售罄");
            case RET_DUPLICATED -> throw new BizException(Code.PARAM_INVALID, "你已经抢过了，每人限购 1 件");
            default -> {
            }
        }
    }

    private SeckillActivityVO requireGrabbable(Long activityId) {
        SeckillActivityVO activity = activityService.cachedSnapshot(activityId);
        // 平台商城下买家跨商家抢购，不再校验活动归属租户；能否抢只看状态与时间窗口
        if (activity.getStatus() == null || activity.getStatus() != STATUS_RUNNING) {
            throw new BizException(Code.PARAM_INVALID, notRunningTip(activity.getStatus()));
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(activity.getStartAt())) {
            throw new BizException(Code.PARAM_INVALID, "活动还未开始");
        }
        if (now.isAfter(activity.getEndAt())) {
            throw new BizException(Code.PARAM_INVALID, "活动已结束");
        }
        return activity;
    }

    /**
     * 非进行中状态的可读提示。
     * 全按"已结束"回会把还在创建中的活动说成结束，冲着现象排查容易被带偏。
     */
    private String notRunningTip(Integer status) {
        if (status == null) {
            return "活动不可抢购";
        }
        return switch (status) {
            case STATUS_INIT -> "活动创建中，暂不可抢购";
            case STATUS_FINISHED -> "活动已结束";
            case STATUS_CANCELLED -> "活动已取消";
            default -> "活动不可抢购";
        };
    }

    /**
     * 归还名额：额度加回、用户从已抢名单里摘掉，他还能重抢这一场。
     *
     * <p>活动若刚被结束、额度键已摘走，脚本返回 -1，本轮就不还了——往一个不存在的键上加数
     * 等于造出一份谁都不认的额度。调用方按返回值决定下一步：投递失败的补偿只留日志，
     * 订单取消那条路要退一步把库存直接还给商品。
     *
     * <p>归还按名单幂等：脚本先摘名、摘不到就不再加额度。同一条归还被执行两遍的场景不缺——
     * 消息重投、producer 重发、对账与取消两边各退一次都会命中，第二次直接按已归还应答，
     * 不会把一份额度加回两遍，调用方也不会再往商品侧退一份。
     *
     * <p>Redis 异常原样抛出，不在这里吞：消费者要靠它重投，抢单补偿则由调用方按场景兜住。
     *
     * @return true 名额已还给活动（含此前已归还的重复请求）；false 额度键已不存在，需由调用方另行处置
     */
    public boolean refundQuota(Long activityId, Long userId, int quantity) {
        Long remaining = stringRedisTemplate.execute(RESTORE_SCRIPT,
                List.of(SeckillCacheKeys.stockKey(activityId), SeckillCacheKeys.boughtKey(activityId)),
                String.valueOf(quantity), String.valueOf(userId));
        if (remaining == null) {
            // 脚本每条分支都有返回值，拿到 null 只可能是连接中途出问题
            throw new IllegalStateException("名额归还脚本无返回: activityId=" + activityId);
        }
        if (remaining == RET_STOCK_MISSING) {
            log.warn("活动额度键已不存在，名额未还给活动: activityId={} userId={}", activityId, userId);
            return false;
        }
        if (remaining == RET_DUPLICATED_REFUND) {
            log.info("名单里已无此人，按重复归还忽略: activityId={} userId={}", activityId, userId);
            return true;
        }
        log.info("秒杀名额已归还: activityId={} userId={} quantity={} remaining={}",
                activityId, userId, quantity, remaining);
        return true;
    }

    /**
     * 写结果缓存。
     * 缓存只承担读加速，写失败不影响抢购本身：真实凭证是 order 侧那条订单，
     * 用户还能从"我的订单"里看到，所以这里只记日志，不把一次缓存抖动报成抢购失败。
     *
     * <p>公开是给建单结果消费者复用的：同一个键、同一个 TTL、同一套"写失败只留日志"的取舍，
     * 在两处各写一遍迟早会写成两个样子。
     */
    public SeckillGrabResultVO writeResult(Long activityId, Long userId, SeckillGrabStatus status, String message,
                                           Long orderId) {
        SeckillGrabResultVO vo = SeckillGrabResultVO.of(status, message, orderId);
        try {
            redisTemplate.opsForValue().set(SeckillCacheKeys.resultKey(activityId, userId), vo, RESULT_TTL);
        } catch (DataAccessException e) {
            log.warn("抢购结果缓存写入失败: activityId={} userId={}", activityId, userId, e);
        }
        return vo;
    }

    /**
     * 下单消息：商品字段取活动自带的快照，订单侧凭它直接落订单项，不再回查商品服务。
     */
    private SeckillOrderMessage buildMessage(long orderId, SeckillActivityVO activity, Long userId, int quantity,
                                             SeckillGrabRequest request) {
        SeckillOrderMessage message = new SeckillOrderMessage();
        message.setOrderId(orderId);
        message.setActivityId(activity.getId());
        message.setTenantId(activity.getTenantId());
        message.setUserId(userId);
        message.setSpuId(activity.getSpuId());
        message.setSkuId(activity.getSkuId());
        message.setSkuCode(activity.getSkuCode());
        message.setProductTitle(activity.getProductTitle());
        message.setSkuImage(activity.getSkuImage());
        message.setSpecs(activity.getSpecs());
        message.setQuantity(quantity);
        message.setOriginalPrice(activity.getOriginalPrice());
        message.setSeckillPrice(activity.getSeckillPrice());
        message.setReceiverName(request.getReceiverName());
        message.setReceiverPhone(request.getReceiverPhone());
        message.setReceiverAddress(request.getReceiverAddress());
        return message;
    }

    private static DefaultRedisScript<Long> grabScript() {
        return loadScript("lua/seckill_grab.lua");
    }

    private static DefaultRedisScript<Long> restoreScript() {
        return loadScript("lua/seckill_restore.lua");
    }

    private static DefaultRedisScript<Long> loadScript(String location) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(location));
        script.setResultType(Long.class);
        try {
            // 脚本正文与 SHA1 都在 afterPropertiesSet 里算。本脚本是静态字段不是 Bean，
            // 容器不会回调这一步；不手动调就取不到 SHA1，每次执行都只能把全量脚本文本发一次 EVAL
            script.afterPropertiesSet();
        } catch (Exception e) {
            throw new IllegalStateException("加载秒杀脚本失败: " + location, e);
        }
        return script;
    }
}
