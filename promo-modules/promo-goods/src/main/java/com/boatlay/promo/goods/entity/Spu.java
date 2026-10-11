package com.boatlay.promo.goods.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商品SPU：商品聚合根，价格与库存是 SKU 汇总的冗余值，列表展示免联表。
 */
@Data
@TableName("goods_spu")
public class Spu {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：多租户数据隔离的根 */
    private String tenantId;

    /** 类目 ID，关联 goods_category.id */
    private Long categoryId;

    /** 商品标题 */
    private String title;

    /** 副标题，卖点简介 */
    private String subTitle;

    /** 主图 URL */
    private String mainImage;

    /** 商品详情，富文本 */
    private String detail;

    /** 最低售价：SKU 汇总冗余 */
    private BigDecimal price;

    /** 总库存：SKU 汇总冗余 */
    private Integer stock;

    /** 状态：0 草稿 1 上架 2 下架 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
