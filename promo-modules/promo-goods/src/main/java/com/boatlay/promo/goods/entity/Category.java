package com.boatlay.promo.goods.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 商品类目：平台级共享的检索维度，全局唯一一份，商家只选用不自建。
 * 树形结构，parent_id 自关联成树；不再带租户列——类目是跨商家共用的治理数据。
 */
@Data
@TableName("goods_category")
public class Category {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 父类目 ID：0 表示根节点 */
    private Long parentId;

    /** 类目名称 */
    private String name;

    /** 同级排序：越小越靠前 */
    private Integer sort;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
