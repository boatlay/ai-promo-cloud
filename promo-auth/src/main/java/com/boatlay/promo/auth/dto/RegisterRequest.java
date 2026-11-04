package com.boatlay.promo.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 注册请求参数：当前版本开放注册到默认租户，生产环境需加邀请码/审核环节。
 */
@Data
public class RegisterRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(min = 4, max = 64, message = "用户名长度须在4-64之间")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度须在6-32之间")
    private String password;

    /** 可选，缺省时与用户名相同 */
    private String nickname;

    /**
     * 可选，自助注册时选择的身份：BUYER（买家，缺省）或 MERCHANT（商家）。
     * 只认这两个值，其余一律按 BUYER 处理——管理员角色不允许自助获取，
     * 否则任何人调一次注册接口就能拿到全量权限。
     */
    private String roleCode;
}
