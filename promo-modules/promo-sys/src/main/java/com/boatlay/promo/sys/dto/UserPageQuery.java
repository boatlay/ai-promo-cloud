package com.boatlay.promo.sys.dto;

import lombok.Data;

/**
 * 用户分页查询条件：全部可选，pageNum/pageSize 给默认值，
 * 越界值由 Service 钳制（上限 100），避免一次拉全表。
 */
@Data
public class UserPageQuery {

    /** 登录名关键字，模糊匹配 */
    private String username;

    /** 状态过滤：1 正常 0 停用，null 表示不过滤 */
    private Integer status;

    private Integer pageNum = 1;

    private Integer pageSize = 10;
}
