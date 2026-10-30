package com.boatlay.promo.common.core.result;

import lombok.Getter;

/**
 * 统一结果码表。
 *
 * <p>分段约定：2xx 成功；4xx 请求侧问题（可预期，可直接把 message 提示给用户）；
 * 5xx 服务端异常（预期外，message 仅作日志排查，对用户只展示统一文案）。
 */
@Getter
public enum Code {

    SUCCESS(200, "success"),
    PARAM_INVALID(400, "参数校验失败"),
    UNAUTHORIZED(401, "未登录或登录已过期"),
    FORBIDDEN(403, "无权限执行该操作"),
    NOT_FOUND(404, "接口不存在"),
    TOO_MANY_REQUESTS(429, "请求过于频繁，请稍后再试"),
    SYSTEM_ERROR(500, "系统繁忙，请稍后重试"),
    ;

    /** 业务状态码 */
    private final int code;

    /** 提示信息 */
    private final String message;

    Code(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
