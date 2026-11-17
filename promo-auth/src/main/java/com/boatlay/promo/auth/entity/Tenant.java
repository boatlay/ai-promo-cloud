package com.boatlay.promo.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 租户：账号归属的顶层主体，与 sys_user 同库。
 * 注册只校验租户是否已开通，开通动作由运维 SQL 完成，不开放自助建租户。
 */
@Data
@TableName("tenant")
public class Tenant {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户标识：各业务库 tenant_id 列的取值，全局唯一 */
    private String tenantCode;

    /** 租户名称：后台展示用，不参与任何校验 */
    private String tenantName;

    /** 状态：1 正常 0 停用，与 sys_user.status 同一口径 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
