package com.boatlay.promo.auth.dto;

import lombok.Data;

/**
 * 登录结果：除访问凭证外，把调用方渲染首屏所需的身份字段一并带回。
 *
 * <p>前端登录后即可展示当前账号，不必再去解析 token；权限标识与菜单树不放在这里，
 * 由 sys 服务按当前身份实时下发，避免可变数据被固化进无状态凭证。
 */
@Data
public class LoginVO {

    /** 访问凭证，后续请求放 Authorization: Bearer 头 */
    private String token;

    /** 用户 ID，与 token 的 subject 一致 */
    private Long userId;

    private String username;

    private String nickname;

    /** 所属租户，多店铺数据隔离的基准 */
    private String tenantId;
}
