package com.boatlay.promo.sys.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 开通租户请求：一步落齐租户主表、内置身份角色、租户管理员账号。
 * tenantCode 即各业务库 tenant_id 的取值，全局唯一；管理员用户名沿用全局唯一口径。
 */
@Data
public class TenantCreateRequest {

    @NotBlank(message = "租户编码不能为空")
    @Pattern(regexp = "^[a-zA-Z0-9_]{2,64}$", message = "租户编码只能由字母、数字、下划线组成，长度2-64")
    private String tenantCode;

    @NotBlank(message = "租户名称不能为空")
    @Size(max = 64, message = "租户名称最长64个字符")
    private String tenantName;

    @NotBlank(message = "管理员用户名不能为空")
    @Size(min = 4, max = 64, message = "管理员用户名长度须在4-64之间")
    private String adminUsername;

    @NotBlank(message = "管理员密码不能为空")
    @Size(min = 6, max = 32, message = "管理员密码长度须在6-32之间")
    private String adminPassword;

    /** 管理员昵称，缺省与用户名相同 */
    @Size(max = 64, message = "昵称最长64个字符")
    private String adminNickname;
}
