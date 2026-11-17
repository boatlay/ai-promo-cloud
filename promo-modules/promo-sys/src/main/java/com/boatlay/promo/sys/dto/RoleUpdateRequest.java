package com.boatlay.promo.sys.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改角色请求：编码是引用它的业务标识，建后不可改，只开放名称、备注与状态。
 */
@Data
public class RoleUpdateRequest {

    @NotBlank(message = "角色名称不能为空")
    @Size(max = 64, message = "角色名称最长64个字符")
    private String roleName;

    @Size(max = 255, message = "备注最长255个字符")
    private String remark;

    /** 状态：1 正常 0 停用 */
    @NotBlank(message = "状态不能为空")
    @Pattern(regexp = "[01]", message = "状态只能为1或0")
    private String status;
}
