package com.boatlay.promo.common.core.exception;

import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理器。
 *
 * <p>职责：把 Controller 抛出的异常统一翻译为 {@link Result} 响应，
 * 保证任何接口的返回结构一致；HTTP 状态码仍由 Spring 默认处理（异常映射返回 200）。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 参数校验失败异常：@Valid / @Validated 触发，取第一条校验错误提示用户 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Void> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(f -> f.getField() + " " + f.getDefaultMessage())
                .orElse(Code.PARAM_INVALID.getMessage());
        return Result.fail(Code.PARAM_INVALID.getCode(), message);
    }

    /** 业务异常：返回业务码与提示，属预期流程，只记 warn 不记 error */
    @ExceptionHandler(BizException.class)
    public Result<Void> handleBizException(BizException e) {
        log.warn("业务异常: code={}, message={}", e.getCode().getCode(), e.getMessage());
        return Result.fail(e.getCode().getCode(), e.getMessage());
    }

    /** 兜底：未预期异常。完整堆栈只进日志供排查，对调用方返回统一文案 */
    @ExceptionHandler(Exception.class)
    public Result<Void> handleException(Exception e) {
        log.error("接口发生未预期异常", e);
        return Result.fail(Code.SYSTEM_ERROR);
    }
}
