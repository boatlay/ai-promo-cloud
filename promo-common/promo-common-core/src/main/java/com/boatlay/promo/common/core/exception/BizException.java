package com.boatlay.promo.common.core.exception;

import com.boatlay.promo.common.core.result.Code;
import lombok.Getter;

/**
 * 业务异常：携带结果码，由 GlobalExceptionHandler 统一翻译为 Result 响应。
 * 业务代码主动抛出，示例：throw new BizException(Code.FORBIDDEN)。
 * message 复用 Throwable 自带字段，避免与结果码中的文案重复定义。
 */
@Getter
public class BizException extends RuntimeException {

    /** 结果码，决定响应的 code 与默认文案 */
    private final Code code;

    /** 使用结果码自带的默认文案 */
    public BizException(Code code) {
        this(code, code.getMessage());
    }

    /** 调用方需要覆盖默认文案时使用，如拼接具体参数 */
    public BizException(Code code, String message) {
        super(message);
        this.code = code;
    }
}
