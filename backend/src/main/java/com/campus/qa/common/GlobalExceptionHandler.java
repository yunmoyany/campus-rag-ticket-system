package com.campus.qa.common;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.dao.ConcurrencyFailureException;
import lombok.extern.slf4j.Slf4j;
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler({org.springframework.web.servlet.resource.NoResourceFoundException.class,
        org.springframework.web.servlet.NoHandlerFoundException.class})
    public ResponseEntity<Result<Void>> notFound(Exception e) {
        return ResponseEntity.status(404).body(Result.fail(404, "接口不存在"));
    }
    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> method(org.springframework.web.HttpRequestMethodNotSupportedException e) {
        var response = ResponseEntity.status(405);
        if (e.getSupportedHttpMethods() != null) response.allow(e.getSupportedHttpMethods().toArray(org.springframework.http.HttpMethod[]::new));
        return response.body(Result.fail(405, "请求方法不受支持"));
    }
    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<Void>> mediaType(Exception e) {
        return ResponseEntity.status(415).body(Result.fail(415, "请求内容类型不受支持"));
    }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
    public ResponseEntity<Result<Void>> malformed(Exception e) {
        return ResponseEntity.badRequest().body(Result.fail(400, "请求格式或参数有误，请检查必填字段和数据类型"));
    }
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<Result<Void>> conflict(ConcurrencyFailureException e) {
        return ResponseEntity.status(409).body(Result.fail(409, "数据正在被更新，请刷新后重试"));
    }
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Result<Void>> api(ApiException e) {
        return ResponseEntity.status(e.getStatus()).body(Result.fail(e.getStatus(), e.getMessage()));
    }
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Result<Void>> bad(RuntimeException e) {
        return ResponseEntity.badRequest().body(Result.fail(400, e.getMessage()));
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> validation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getAllErrors().isEmpty() ? "参数校验失败" :
            e.getBindingResult().getAllErrors().get(0).getDefaultMessage();
        return ResponseEntity.badRequest().body(Result.fail(400, message));
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> size() {
        return ResponseEntity.badRequest().body(Result.fail(400, "文件不能超过 10MB"));
    }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> unexpected(Exception e) {
        log.error("请求处理失败", e);
        return ResponseEntity.internalServerError().body(Result.fail(500, "处理失败，请稍后重试或查看服务端日志"));
    }
}

