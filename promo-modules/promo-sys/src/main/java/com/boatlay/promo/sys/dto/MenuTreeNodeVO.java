package com.boatlay.promo.sys.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 菜单树节点：children 递归嵌套，空数组表示叶子节点。
 */
@Data
public class MenuTreeNodeVO {

    private Long id;

    private Long parentId;

    private String menuName;

    /** 权限标识，如 sys:user:list */
    private String perms;

    /** 同级排序：越小越靠前 */
    private Integer sort;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    /** 子节点：按 sort 升序 */
    private List<MenuTreeNodeVO> children = new ArrayList<>();
}
