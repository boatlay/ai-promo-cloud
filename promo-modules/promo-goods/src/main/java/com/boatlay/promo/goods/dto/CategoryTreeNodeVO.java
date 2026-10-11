package com.boatlay.promo.goods.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 类目树节点：children 递归嵌套，空数组表示叶子节点。
 */
@Data
public class CategoryTreeNodeVO {

    private Long id;

    private Long parentId;

    private String name;

    /** 同级排序：越小越靠前 */
    private Integer sort;

    /** 状态：1 正常 0 停用 */
    private Integer status;

    /** 子节点：按 sort 升序 */
    private List<CategoryTreeNodeVO> children = new ArrayList<>();
}
