package com.boatlay.promo.sys.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户列表视图：只暴露可展示字段，密码哈希永不出现（实体里有 password，VO 里没有）。
 */
@Data
public class UserVO {

    private Long id;

    private String tenantId;

    private String username;

    private String nickname;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    private LocalDateTime createdAt;
}
