package com.boatlay.promo.sys.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 角色-菜单关联：联合主键 (role_id, menu_id)，
 * 与 UserRole 同理，增删查均按联合条件构造 Wrapper。
 */
@Data
@TableName("sys_role_menu")
public class RoleMenu {

    /** 角色ID，关联 sys_role.id */
    private Long roleId;

    /** 菜单ID，关联 sys_menu.id */
    private Long menuId;
}
