package com.boatlay.promo.goods.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * C 端商品详情：全平台只读，额外带 tenantId 供前端标识商家。
 * SKU 只回在售的，停用的规格不给买家看到、也下不了单。
 */
@Data
public class StorefrontSpuDetailVO {

    private Long id;

    /** 商品归属租户，即商家标识 */
    private String tenantId;

    private Long categoryId;

    private String title;

    private String subTitle;

    private String mainImage;

    private String detail;

    /** 最低售价 */
    private BigDecimal price;

    /** 总库存 */
    private Integer stock;

    /** 状态：C 端只会见到 1 上架 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private List<SkuVO> skus;
}
