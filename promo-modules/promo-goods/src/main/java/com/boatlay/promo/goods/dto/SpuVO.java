package com.boatlay.promo.goods.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商品列表项：字段与实体同构，价格库存取冗余列，列表展示免联查 SKU。
 */
@Data
public class SpuVO {

    private Long id;

    private Long categoryId;

    /** 类目名称：由 categoryId 批量回填，前端列表直接展示，不必再查一次类目 */
    private String categoryName;

    private String title;

    private String subTitle;

    private String mainImage;

    /** 最低售价 */
    private BigDecimal price;

    /** 总库存 */
    private Integer stock;

    /** 状态：0 草稿 1 上架 2 下架 */
    private Integer status;

    private LocalDateTime createdAt;
}
