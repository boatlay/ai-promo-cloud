package com.boatlay.promo.common.core.result;

import lombok.Data;

/**
 * 统一返回结果包装类。
 *
 * <p>约定：HTTP 状态码始终为 200，业务状态统一由 {@code code} 表达，
 * 取值见 {@link Code}。
 *
 * <p>注：setter 由 Lombok 生成，仅供 Jackson 反序列化（Feign 解析响应）使用，
 * 业务代码应只通过工厂方法创建并只读取。
 *
 * @param <T> 业务数据类型
 */
@Data
public class Result<T> {

    /** 业务状态码 */
    private int code;

    /** 提示信息 */
    private String message;

    /** 业务数据载荷 */
    private T data;

    /** 供 Jackson 反序列化使用 */
    public Result() {
    }

    private Result(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    public static <T> Result<T> ok() {
        return ok(null);
    }

    public static <T> Result<T> ok(T data) {
        return new Result<>(Code.SUCCESS.getCode(), Code.SUCCESS.getMessage(), data);
    }

    public static <T> Result<T> fail(int code, String message) {
        return new Result<>(code, message, null);
    }

    /** 按结果码枚举快速构造失败结果 */
    public static <T> Result<T> fail(Code code) {
        return fail(code.getCode(), code.getMessage());
    }
}
