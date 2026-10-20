package com.boatlay.promo.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 订单项：下单时的商品快照。价格、标题、规格在落库一刻冻结，
 * 商品后续改价或下架都不影响已生成订单的展示与对账。
 * specs 为 JSON 列，读写经 JacksonTypeHandler 自动完成 Map 与 JSON 互转。
 */
@Data
@TableName(value = "order_item", autoResultMap = true)
public class OrderItem {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 所属订单 ID，关联 order_info.id */
    private Long orderId;

    /** 租户 ID：多租户数据隔离的根 */
    private String tenantId;

    /** 商品 SPU ID，跨库指向 promo_goods.goods_spu.id */
    private Long spuId;

    /** 商品 SKU ID，跨库指向 promo_goods.goods_sku.id */
    private Long skuId;

    /** SKU 编码快照 */
    private String skuCode;

    /** 商品标题快照 */
    private String productTitle;

    /** SKU 图片 URL 快照 */
    private String skuImage;

    /** 规格键值对快照，如 {"颜色":"红","内存":"8G"} */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, String> specs;

    /** 下单单价快照 */
    private BigDecimal price;

    /** 购买数量 */
    private Integer quantity;

    /** 小计金额 = 单价 * 数量 */
    private BigDecimal totalAmount;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
