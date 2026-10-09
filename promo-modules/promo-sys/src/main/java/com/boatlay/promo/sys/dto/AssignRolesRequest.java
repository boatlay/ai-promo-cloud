package com.boatlay.promo.sys.dto;

import lombok.Data;

import java.util.List;

/**
 * 分配角色请求：全量覆盖式，传入该用户最终应拥有的角色ID集合。
 */
@Data
public class AssignRolesRequest {

    /** 目标角色ID列表，传空数组即清空该用户全部角色 */
    private List<Long> roleIds;
}
