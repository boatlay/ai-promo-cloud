package com.boatlay.promo.sys.dto;

import lombok.Data;

/**
 * 租户分页查询条件：全部可选，pageNum/pageSize 给默认值，
 * 越界值由 Service 钳制（上限 100），与用户、角色列表同一约定。
 */
@Data
public class TenantPageQuery {

    /** 关键字：同时模糊匹配租户编码与名称 */
    private String keyword;

    /** 状态过滤：1 正常 0 停用，null 表示不过滤 */
    private Integer status;

    private Integer pageNum = 1;

    private Integer pageSize = 10;
}
