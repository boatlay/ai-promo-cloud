package com.boatlay.promo.sys.dto;

import lombok.Data;

/**
 * 开通租户结果：回传新建租户的关键标识，便于运营侧确认与后续跳转。
 * 不返回管理员密码（请求里明文进、BCrypt 哈希落库，出口一律不带出）。
 */
@Data
public class TenantProvisionVO {

    private Long tenantId;

    private String tenantCode;

    private String tenantName;

    /** 租户管理员用户ID（promo_auth.sys_user.id） */
    private Long adminUserId;

    /** 租户管理员角色ID（挂商家菜单模板的那个角色） */
    private Long adminRoleId;

    /** 管理员角色已克隆的菜单数量，便于核对模板是否落全 */
    private int assignedMenuCount;
}
