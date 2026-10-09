package com.boatlay.promo.sys.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 菜单权限：目录/菜单/按钮统一存放，parent_id 自关联成树。
 */
@Data
@TableName("sys_menu")
public class Menu {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 父菜单 ID：0 表示根节点 */
    private Long parentId;

    private String menuName;

    /** 权限标识，如 sys:user:list */
    private String perms;

    /** 同级排序：越小越靠前 */
    private Integer sort;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
