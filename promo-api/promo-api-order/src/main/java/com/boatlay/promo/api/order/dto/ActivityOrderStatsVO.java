package com.boatlay.promo.api.order.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 活动维度的订单统计：一场秒杀卖了多少、收了多少钱、多少人买到、多少人弃单。
 * 供 AI 服务做活动复盘，字段都是计数与合计，不带买家明细。
 *
 * <p>只统计调用方租户名下的订单。活动是否存在不归订单服务判断——活动 ID 写错或跨租户时，
 * 这里就是一份全零的统计；活动归属由营销侧的活动概况接口把关，订单服务不维护活动表，
 * 也不该凭"查不到订单"反推活动是否存在。
 */
@Data
public class ActivityOrderStatsVO {

    private Long activityId;

    /** 下单总数：含待支付与已取消，代表这场活动的全部下单尝试 */
    private Integer orderCount;

    /** 待支付：超时或用户主动取消前的中转态 */
    private Integer unpaidCount;

    /** 支付成功（含已发货、已完成）：口径是钱到账了，退款单不计入 */
    private Integer paidCount;

    /** 已取消：多数是超时未付自动关单 */
    private Integer cancelledCount;

    /** 已退款 */
    private Integer refundedCount;

    /** 去重买家数，只数支付成功的单，用来判断是少数人扫货还是多人参与 */
    private Integer buyerCount;

    /** 成交额：支付成功订单的实付金额合计，无成交时为 0 */
    private BigDecimal gmv;

    /** 客单价：成交额 / 支付成功单数，无成交时为空 */
    private BigDecimal avgPayAmount;

    /** 首笔支付时间，无成交时为空 */
    private LocalDateTime firstPaidAt;

    /** 末笔支付时间，无成交时为空 */
    private LocalDateTime lastPaidAt;
}
