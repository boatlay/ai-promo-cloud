package com.boatlay.promo.sys.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 角色视图：角色列表与用户角色关联展示共用。
 */
@Data
public class RoleVO {

    private Long id;

    private String roleCode;

    private String roleName;

    private String remark;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    private LocalDateTime createdAt;
}
