package com.boatlay.promo.order.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 订单项：下单时冻结的商品快照，商品后续改价改标题都不追溯历史订单。
 */
@Data
public class OrderItemVO {

    private Long id;

    private Long spuId;

    private Long skuId;

    private String skuCode;

    private String productTitle;

    private String skuImage;

    /** 规格键值对，如 {"颜色":"红","内存":"8G"} */
    private Map<String, String> specs;

    /** 下单时单价 */
    private BigDecimal price;

    private Integer quantity;

    /** 本行小计 = price × quantity */
    private BigDecimal totalAmount;
}
