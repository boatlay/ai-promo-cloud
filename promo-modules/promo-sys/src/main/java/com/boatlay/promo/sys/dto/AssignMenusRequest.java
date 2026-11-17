package com.boatlay.promo.sys.dto;

import lombok.Data;

import java.util.List;

/**
 * 分配菜单请求：全量覆盖式，传入该角色最终应拥有的菜单ID集合。
 */
@Data
public class AssignMenusRequest {

    /** 目标菜单ID列表，传空数组即清空该角色全部菜单授权 */
    private List<Long> menuIds;
}
