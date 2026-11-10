package com.boatlay.promo.goods.dto;

import lombok.Data;

/**
 * C 端商城浏览的过滤条件：跨租户，按标题关键字、商家、类目筛。
 *
 * <p>类目已改为平台级共享（全局唯一一份），所以可以放心按 categoryId 精确筛选——
 * 同一个类目 ID 下挂着所有商家的商品，不会再像每租户各一套那样按 ID 匹配必漏数据。
 * 这里只做精确匹配、不含子类目，与商家后台的 spuPage 保持同一口径。
 * status 也不开放：下架商品不能出现在 C 端，是否在售由服务端固定，不接受前端传值。
 */
@Data
public class StorefrontSpuQuery {

    /** 标题关键字，模糊匹配 */
    private String keyword;

    /** 商家过滤，传租户编码只看这一家；为空表示逛全平台 */
    private String tenantId;

    /** 类目过滤，精确匹配该类目下的商品（不含子类目）；为空表示不限类目 */
    private Long categoryId;

    private Integer pageNum = 1;

    private Integer pageSize = 10;
}
