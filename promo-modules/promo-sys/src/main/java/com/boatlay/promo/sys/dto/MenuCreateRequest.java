package com.boatlay.promo.sys.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 新增菜单请求：目录/菜单/按钮统一建模，parentId 为空按根节点处理。
 */
@Data
public class MenuCreateRequest {

    /** 父节点ID，为空挂根 */
    private Long parentId;

    @NotBlank(message = "菜单名称不能为空")
    @Size(max = 64, message = "菜单名称最长64个字符")
    private String menuName;

    /** 权限标识：菜单/按钮节点填写，目录节点留空 */
    @Size(max = 128, message = "权限标识最长128个字符")
    private String perms;

    /** 同级排序，为空默认 0 */
    private Integer sort;
}
