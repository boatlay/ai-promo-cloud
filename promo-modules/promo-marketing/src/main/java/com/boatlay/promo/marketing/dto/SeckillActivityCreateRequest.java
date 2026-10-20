package com.boatlay.promo.marketing.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 创建秒杀活动：绑 SKU、定价、圈量、定时间窗口。
 * 时间按 ISO-8601 传入，如 2026-10-20T20:00:00，与订单模块一致。
 * 每人限购当前固定 1 件，不由请求指定——防重脚本按"一人一名"设计，放开数量要连同 Lua 一起改。
 */
@Data
public class SeckillActivityCreateRequest {

    /** 秒杀按 SKU 粒度抢，SPU 由商品侧快照带出，不接受前端传 */
    @NotNull(message = "SKU不能为空")
    private Long skuId;

    @NotBlank(message = "活动名称不能为空")
    @Size(max = 128, message = "活动名称最长128个字符")
    private String activityName;

    /** 秒杀价：必须低于商品原价，原价由商品侧快照取，不做前端传参 */
    @NotNull(message = "秒杀价不能为空")
    @DecimalMin(value = "0.01", message = "秒杀价必须大于0")
    @Digits(integer = 8, fraction = 2, message = "秒杀价最多两位小数")
    private BigDecimal seckillPrice;

    /** 活动圈定库存：建活动即从商品库存划走，不足直接失败 */
    @NotNull(message = "活动库存不能为空")
    @Min(value = 1, message = "活动库存至少1件")
    @Max(value = 100000, message = "单场活动库存不能超过100000件")
    private Integer totalStock;

    /** 允许早于当前时间，用于补建活动；是否真能抢由时间窗口判定 */
    @NotNull(message = "活动开始时间不能为空")
    private LocalDateTime startAt;

    @NotNull(message = "活动结束时间不能为空")
    private LocalDateTime endAt;
}
