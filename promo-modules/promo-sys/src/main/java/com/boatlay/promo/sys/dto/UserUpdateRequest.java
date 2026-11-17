package com.boatlay.promo.sys.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 修改用户请求：只开放昵称与状态，密码重置走独立流程，不在此暴露。
 */
@Data
public class UserUpdateRequest {

    @NotBlank(message = "昵称不能为空")
    private String nickname;

    /** 状态：1 正常 0 停用 */
    @NotBlank(message = "状态不能为空")
    @Pattern(regexp = "[01]", message = "状态只能为1或0")
    private String status;
}
