package com.boatlay.promo.sys.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 创建用户请求：密码明文传入，落库前 BCrypt 哈希。
 * roleIds 可选，创建时可同时分配角色。
 */
@Data
public class UserCreateRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 4, max = 64, message = "用户名长度须在4-64之间")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度须在6-32之间")
    private String password;

    /** 昵称，缺省与用户名相同 */
    private String nickname;

    /** 初始角色ID列表，可为空 */
    private List<Long> roleIds;
}
