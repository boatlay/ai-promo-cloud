package com.boatlay.promo.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统用户：登录认证与 RBAC 的主体。
 * 字段名与表列名遵循 MyBatis-Plus 默认下划线转驼峰规则。
 */
@Data
@TableName("sys_user")
public class SysUser {

    /** 雪花 ID：insert 时由 MyBatis-Plus 生成，无序不泄露业务量，分库分表不冲突 */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户 ID：多租户数据隔离的根 */
    private String tenantId;

    /** 登录名，全局唯一 */
    private String username;

    /** BCrypt 哈希，绝不存明文 */
    private String password;

    private String nickname;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
