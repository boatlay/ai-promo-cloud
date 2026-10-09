package com.boatlay.promo.sys.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改菜单请求：parentId 变更即调整层级，服务侧校验目标父节点合法且不成环。
 */
@Data
public class MenuUpdateRequest {

    /** 父节点ID：0 表示移动到根节点 */
    @NotNull(message = "父菜单ID不能为空")
    private Long parentId;

    @NotBlank(message = "菜单名称不能为空")
    @Size(max = 64, message = "菜单名称最长64个字符")
    private String menuName;

    /** 权限标识：目录节点留空 */
    @Size(max = 128, message = "权限标识最长128个字符")
    private String perms;

    @NotNull(message = "排序不能为空")
    private Integer sort;

    /** 状态：1 正常 0 停用 */
    @NotBlank(message = "状态不能为空")
    @Pattern(regexp = "[01]", message = "状态只能为1或0")
    private String status;
}
