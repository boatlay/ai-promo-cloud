package com.boatlay.promo.sys.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 租户列表视图：只暴露运营需要看的字段。
 * tenantId 是雪花，Jackson 全局按字符串序列化，前端当字符串用。
 */
@Data
public class TenantVO {

    private Long tenantId;

    private String tenantCode;

    private String tenantName;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    private LocalDateTime createdAt;
}
