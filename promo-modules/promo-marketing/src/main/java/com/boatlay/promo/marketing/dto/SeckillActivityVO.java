package com.boatlay.promo.marketing.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 秒杀活动出参：活动字段 + 商品快照字段。
 * 商品标题、图片、规格、原价来自建活动那一刻的商品侧快照，之后商品改价改图都不回刷——
 * 秒杀页展示的价格必须与落单价格一致，快照比实时值更诚实。
 *
 * <p>本类同时是 Redis 里那份活动快照的载体：抢购与异步落单都读它，峰值不回查商品库。
 */
@Data
public class SeckillActivityVO {

    private Long id;

    private String tenantId;

    /** 活动状态：1进行中 2已结束 3已取消 */
    private Integer status;

    private String activityName;

    private Long spuId;

    private Long skuId;

    private String skuCode;

    /** 商品标题快照，与订单项同名字段 */
    private String productTitle;

    /** SKU 图片 URL 快照 */
    private String skuImage;

    /** 规格键值对，如 {"颜色":"红","内存":"8G"} */
    private Map<String, String> specs;

    /** 商品原价：与秒杀价并排展示让利幅度 */
    private BigDecimal originalPrice;

    /** 秒杀价，落单金额以此计算 */
    private BigDecimal seckillPrice;

    /** 活动圈定库存 */
    private Integer totalStock;

    /**
     * 当前剩余额度，只在详情回填：列表页逐行读 Redis 会把一次分页打成 N 次往返，
     * 列表要看的只是排期与状态，余量进详情页再看。
     */
    private Integer availableStock;

    /** 每人限购件数 */
    private Integer perUserLimit;

    private LocalDateTime startAt;

    private LocalDateTime endAt;

    private LocalDateTime createdAt;
}
