package com.boatlay.promo.sys.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 用户-角色关联：联合主键 (user_id, role_id)，
 * 无自增/雪花主键，增删查均按联合条件构造 Wrapper。
 */
@Data
@TableName("sys_user_role")
public class UserRole {

    /** 用户ID，关联 promo_auth.sys_user.id */
    private Long userId;

    /** 角色ID，关联 sys_role.id */
    private Long roleId;
}
