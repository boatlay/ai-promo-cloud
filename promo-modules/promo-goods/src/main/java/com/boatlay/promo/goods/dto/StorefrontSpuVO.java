package com.boatlay.promo.goods.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * C 端商城列表项：比商家后台的 SpuVO 多带一个 tenantId。
 * 前端要靠它显示"某某商家"，也要靠它做"同店下单"的提示——买家跨租户逛，
 * 却一次只能下单给一个商家，没有这个字段前端就无从判断哪些商品能一起买。
 */
@Data
public class StorefrontSpuVO {

    private Long id;

    /** 商品归属租户，即商家标识 */
    private String tenantId;

    private Long categoryId;

    /** 类目名称：类目全局唯一，按 categoryId 批量回填，C 端卡片据此显示所属类目 */
    private String categoryName;

    private String title;

    private String subTitle;

    private String mainImage;

    /** 最低售价 */
    private BigDecimal price;

    /** 总库存 */
    private Integer stock;

    /** 状态：C 端只会见到 1 上架 */
    private Integer status;

    private LocalDateTime createdAt;
}
