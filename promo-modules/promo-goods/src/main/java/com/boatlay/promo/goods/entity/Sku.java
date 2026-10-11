package com.boatlay.promo.goods.entity;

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
 * 商品SKU：最小售卖单元，specs 为 JSON 列，读写经 JacksonTypeHandler 自动完成 Map 与 JSON 互转。
 */
@Data
@TableName(value = "goods_sku", autoResultMap = true)
public class Sku {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：多租户数据隔离的根 */
    private String tenantId;

    /** 所属 SPU ID，关联 goods_spu.id */
    private Long spuId;

    /** SKU 编码，租户内唯一 */
    private String skuCode;

    /** 规格键值对，如 {"颜色":"红","内存":"8G"} */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, String> specs;

    /** 售价 */
    private BigDecimal price;

    /** 库存 */
    private Integer stock;

    /** 销量 */
    private Integer sales;

    /** SKU 图片 URL */
    private String image;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
