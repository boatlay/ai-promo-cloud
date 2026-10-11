package com.boatlay.promo.goods.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 新增类目请求：parentId 为空按根节点处理。
 */
@Data
public class CategoryCreateRequest {

    /** 父类目ID，为空挂根 */
    private Long parentId;

    @NotBlank(message = "类目名称不能为空")
    @Size(max = 64, message = "类目名称最长64个字符")
    private String name;

    /** 同级排序，为空默认 0 */
    private Integer sort;
}
