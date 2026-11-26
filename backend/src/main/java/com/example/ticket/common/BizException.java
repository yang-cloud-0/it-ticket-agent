package com.example.ticket.common;

import lombok.Getter;

/** 业务异常：Service 层直接抛，由 GlobalExceptionHandler 转成统一返回体。 */
@Getter
public class BizException extends RuntimeException {
    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.getMessage());
    }

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }
}
