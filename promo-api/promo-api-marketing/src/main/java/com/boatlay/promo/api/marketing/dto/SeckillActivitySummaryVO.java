package com.boatlay.promo.api.marketing.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 秒杀活动概况：状态与剩余额度取查询当刻的真实值，供消费方（当前是 AI 服务）基于事实作答。
 *
 * <p>statusText / grabbable / grabTip 由营销服务算好带出——状态编码的含义、能否开抢的时间窗口
 * 与售罄判定都归营销侧，消费方各自复刻一遍，规则一改两边就对不齐。
 */
@Data
public class SeckillActivitySummaryVO {

    private Long activityId;

    private String activityName;

    /** 活动状态原始编码：1 进行中 2 已结束 3 已取消 */
    private Integer status;

    /** 状态的可读文案，与 status 编码一一对应，省去消费方各存一份映射表 */
    private String statusText;

    private Long skuId;

    /** 商品标题快照，建活动那一刻定版，之后商品改名不回刷 */
    private String productTitle;

    /** 商品原价快照，与秒杀价并排体现让利幅度 */
    private BigDecimal originalPrice;

    /** 秒杀价，落单金额以此计算 */
    private BigDecimal seckillPrice;

    /** 活动圈定的总额度 */
    private Integer totalStock;

    /** 当前剩余额度，直读 Redis 额度键；键不存在按 0 给出（未预热或已结束） */
    private Integer availableStock;

    /** 每人限购件数 */
    private Integer perUserLimit;

    private LocalDateTime startAt;

    private LocalDateTime endAt;

    /**
     * 此刻这一场整体是否开放抢购：状态为进行中、在时间窗口内且仍有额度。
     * 不含"该用户是否已抢过"这类按人的判定——那是具体买家的事，概况接口不带用户身份无从判断。
     */
    private Boolean grabbable;

    /** 一句话说明当前能否抢购的缘由，grabbable 为真时给出余量提示 */
    private String grabTip;
}
