package com.boatlay.promo.goods.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 商品详情：SPU 全字段 + SKU 列表。
 */
@Data
public class SpuDetailVO {

    private Long id;

    private Long categoryId;

    private String title;

    private String subTitle;

    private String mainImage;

    private String detail;

    /** 最低售价 */
    private BigDecimal price;

    /** 总库存 */
    private Integer stock;

    /** 状态：0 草稿 1 上架 2 下架 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private List<SkuVO> skus;
}
