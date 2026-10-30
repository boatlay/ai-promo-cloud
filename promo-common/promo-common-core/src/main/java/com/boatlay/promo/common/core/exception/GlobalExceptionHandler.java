package com.boatlay.promo.common.core.exception;

import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;

/**
 * 全局异常处理器。
 *
 * <p>职责：把 Controller 抛出的异常统一翻译为 {@link Result} 响应，
 * 保证任何接口的返回结构一致；业务异常仍以 HTTP 200 返回，由 {@code code} 表达结果，
 * 只有"路由不存在"这类框架级错误保留 404，便于调用方区分地址错误与服务故障。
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

    /** 路径变量或查询参数类型不匹配：最常见的是 URL 粘贴时混入不可见字符（如不换行空格），导致 id 转 Long 失败 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public Result<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        log.warn("参数类型不匹配: name={}, value={}", e.getName(), e.getValue());
        return Result.fail(Code.PARAM_INVALID.getCode(), "参数 " + e.getName() + " 格式错误，请检查是否混入了空格或特殊字符");
    }

    /** 请求体读取失败：JSON 语法错误、字段类型无法转换等，多由手工构造请求引起 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public Result<Void> handleMessageNotReadable(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败: {}", e.getMessage());
        return Result.fail(Code.PARAM_INVALID.getCode(), "请求体格式错误，请检查是否为合法 JSON");
    }

    /** Content-Type 不支持：接口按 application/json 消费请求体时传入了其它类型 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public Result<Void> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        log.warn("不支持的 Content-Type: {}", e.getContentType());
        return Result.fail(Code.PARAM_INVALID.getCode(), "Content-Type 不支持，请使用 application/json");
    }

    /** 请求方法不支持：如把 GET 接口当 POST 调 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public Result<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持: {}", e.getMethod());
        return Result.fail(Code.PARAM_INVALID.getCode(), "请求方法不支持，请检查请求用的 GET/POST/PUT/DELETE");
    }

    /** 上传文件超过 multipart 大小上限：属请求侧问题，返回 400 而非兜底 500 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Void> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e) {
        log.warn("上传文件超限: size={}", e.getMaxUploadSize());
        return Result.fail(Code.PARAM_INVALID.getCode(), "上传文件超过大小限制");
    }

    /**
     * 路由不存在：DispatcherServlet 未匹配到任何 Handler 时抛出。
     * 不单独接住会落入 Exception 兜底被翻译成 500，把"路径写错"这个真实原因藏起来；
     * 这里保留 404 语义，让调用方一眼看出是地址问题而非服务故障。
     */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<Result<Void>> handleNoHandlerFound(NoHandlerFoundException e) {
        log.warn("接口不存在: {} {}", e.getHttpMethod(), e.getRequestURL());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.fail(Code.NOT_FOUND));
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
