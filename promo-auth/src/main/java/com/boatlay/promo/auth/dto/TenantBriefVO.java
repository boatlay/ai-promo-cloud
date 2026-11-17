package com.boatlay.promo.auth.dto;

import lombok.Data;

/**
 * 商家名出参：只回租户编码、名称与状态，不带任何账号信息。
 * C 端拿到商品或活动列表后按 tenantId 批量查一次并缓存，用来把商家编码显示成"某某商家"。
 * 这三项本就是对外可见的店铺招牌信息，不敏感；账号、联系方式一概不出现在这里。
 */
@Data
public class TenantBriefVO {

    /** 租户编码，即商品上的 tenantId */
    private String tenantCode;

    /** 租户名称，前端展示为商家名 */
    private String tenantName;

    /** 状态：1 正常 0 停用，前端可据此标注歇业的商家 */
    private Integer status;
}
