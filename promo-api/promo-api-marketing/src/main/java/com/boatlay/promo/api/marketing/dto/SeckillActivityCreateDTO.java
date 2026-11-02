package com.boatlay.promo.api.marketing.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 创建秒杀活动的传输体：字段与营销侧创建接口一一对应。
 *
 * <p>只在服务间使用——AI 服务把商家确认过的草稿整理成这份请求，交给营销服务落库。
 * 每人限购、原价、SPU 等字段都不在这里：它们分别由营销侧的脚本约定和商品快照决定，
 * 传进来也不会被采用。
 */
@Data
public class SeckillActivityCreateDTO {

    /** 活动绑定的 SKU，秒杀按 SKU 粒度圈量 */
    private Long skuId;

    /** 活动名称，营销侧限制 128 字 */
    private String activityName;

    /** 秒杀价：必须低于商品原价 */
    private BigDecimal seckillPrice;

    /** 活动圈定库存：建活动即从商品库存划走 */
    private Integer totalStock;

    /** 开始时间，ISO-8601 本地时间 */
    private LocalDateTime startAt;

    /** 结束时间，ISO-8601 本地时间 */
    private LocalDateTime endAt;
}
