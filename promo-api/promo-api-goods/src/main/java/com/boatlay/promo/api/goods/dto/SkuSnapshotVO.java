package com.boatlay.promo.api.goods.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

/**
 * SKU 快照：库存扣减成功时一并返回，订单服务据此落订单项。
 * 快照与扣减出自商品服务的同一事务，金额与库存变更严格对应同一次动作。
 */
@Data
public class SkuSnapshotVO {

    /** SKU ID */
    private Long skuId;

    /** 所属 SPU ID */
    private Long spuId;

    /** SKU 编码 */
    private String skuCode;

    /** 商品标题，取自所属 SPU */
    private String spuTitle;

    /** SKU 图片 URL */
    private String image;

    /** 规格键值对，如 {"颜色":"红","内存":"8G"} */
    private Map<String, String> specs;

    /** 扣减时的售价，订单金额以此计算 */
    private BigDecimal price;

    /** 本次扣减数量 */
    private Integer quantity;
}
