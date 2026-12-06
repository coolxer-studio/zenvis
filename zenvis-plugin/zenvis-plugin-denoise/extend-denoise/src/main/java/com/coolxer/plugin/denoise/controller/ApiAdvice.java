package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice(basePackages = "com.coolxer.plugin.denoise")
public class ApiAdvice {

    private static final Logger LOG = LoggerFactory.getLogger(ApiAdvice.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ResponseWrap<Map<String, Object>>> handleApiException(ApiException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(ResponseWrap.fail(exception.getStatus().value(), exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ResponseWrap<Map<String, Object>>> handleIllegalArgument(
            IllegalArgumentException exception) {
        String message = exception.getMessage() == null ? "请求参数不合法" : exception.getMessage();
        return ResponseEntity.badRequest()
                .body(ResponseWrap.fail(HttpStatus.BAD_REQUEST.value(), message));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ResponseWrap<Map<String, Object>>> handleUnexpected(Exception exception) {
        LOG.error("降噪插件处理请求失败", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ResponseWrap.fail(HttpStatus.INTERNAL_SERVER_ERROR.value(),
                        "服务器内部错误，请稍后重试"));
    }
}
