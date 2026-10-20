package com.boatlay.promo.order.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单列表行：金额与状态取自订单本行，商品概要把订单项聚合成三个摘要字段。
 * 列表不返回明细数组——一单多商品时把整行 JSON 铺开会让分页体积不可控。
 */
@Data
public class OrderVO {

    private Long id;

    private String orderNo;

    private Long buyerId;

    /** 状态：0待支付 1已支付 2已发货 3已完成 4已取消 5已退款 */
    private Integer status;

    private BigDecimal goodsAmount;

    private BigDecimal freightAmount;

    private BigDecimal discountAmount;

    private BigDecimal payAmount;

    /** 明细行数，即本单涉及几个 SKU */
    private Integer itemCount;

    /** 商品件数合计，即各明细 quantity 之和 */
    private Integer totalQuantity;

    /** 首条明细的商品标题，按明细 ID 升序取，口径稳定 */
    private String firstTitle;

    /** 首条明细的商品图片 */
    private String firstImage;

    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime paidAt;
}
