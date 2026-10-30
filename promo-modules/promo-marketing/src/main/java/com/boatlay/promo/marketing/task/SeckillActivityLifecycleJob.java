package com.boatlay.promo.marketing.task;

import com.boatlay.promo.marketing.service.SeckillActivityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 秒杀活动的生命周期收口：到期结束与中断创建清理。
 *
 * <p>为什么用本地定时扫描而不是延迟消息：活动窗口经常跨天，延迟消息的级别排不到那么远，
 * 消息丢了也没有兜底。以"状态 + 时间"为准去扫，进程重启、重复执行都不会漏，
 * 代价只是最多晚一个扫描周期才收口。
 *
 * <p>多实例部署时每个实例都会扫到同一批行，重复执行由活动状态 CAS 与商品侧的圈量台账幂等兜住，
 * 不需要再引入分布式锁。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeckillActivityLifecycleJob {

    private final SeckillActivityService activityService;

    /**
     * 到期收口：把过了结束时间还在进行中的活动结束掉，没卖完的额度还给商品。
     * 一分钟一扫，活动结束后最多一分钟库存就回到货架。
     */
    @Scheduled(initialDelay = 30_000, fixedDelay = 60_000)
    public void closeExpiredActivities() {
        try {
            int closed = activityService.closeExpired();
            if (closed > 0) {
                log.info("秒杀活动到期收口完成 closed={}", closed);
            }
        } catch (RuntimeException e) {
            // 抛给调度器只会被吞掉，这里自己记一笔，下一轮照常扫
            log.error("秒杀活动到期收口任务异常", e);
        }
    }

    /**
     * 中断创建清理：两分钟的判定阈值已经能挡住正常创建，间隔放宽到两分钟，不必扫得太勤。
     */
    @Scheduled(initialDelay = 120_000, fixedDelay = 120_000)
    public void cleanupAbandonedActivities() {
        try {
            int cleaned = activityService.cleanupAbandoned();
            if (cleaned > 0) {
                log.warn("秒杀中断创建清理完成 cleaned={}", cleaned);
            }
        } catch (RuntimeException e) {
            log.error("秒杀中断创建清理任务异常", e);
        }
    }
}
