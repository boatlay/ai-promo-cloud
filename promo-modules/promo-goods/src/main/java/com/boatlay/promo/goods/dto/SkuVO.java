package com.boatlay.promo.goods.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

/**
 * SKU 展示项：规格以 Map 形态直出，前端无需二次解析。
 */
@Data
public class SkuVO {

    private Long id;

    private String skuCode;

    /** 规格键值对 */
    private Map<String, String> specs;

    private BigDecimal price;

    private Integer stock;

    private Integer sales;

    private String image;

    /** 状态：1 正常 0 停用 */
    private Integer status;
}
