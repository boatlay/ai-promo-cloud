package com.boatlay.promo.sys.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 租户：账号归属的顶层主体，数据归属 promo_auth 库（与 sys_user 同库）。
 * 本服务数据源默认指向 promo_sys，故表名必须带库前缀跨库访问，与 SysUser 同一套约定。
 * 开通动作由 /sys/tenants 接口在单个事务内完成（同库写 tenant + 跨库写 sys_role/sys_user 等）。
 */
@Data
@TableName("promo_auth.tenant")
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
