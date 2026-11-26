package com.example.ticket.common;

/**
 * 统一返回体：code=0 表示成功，其余为业务错误码。
 * 前端只需要判断 code，不需要关心 HTTP 状态码以外的差异。
 */
public record Result<T>(int code, String message, T data) {

    public static <T> Result<T> ok(T data) {
        return new Result<>(0, "ok", data);
    }

    public static Result<Void> ok() {
        return new Result<>(0, "ok", null);
    }

    public static <T> Result<T> fail(ErrorCode code, String message) {
        return new Result<>(code.getCode(), message == null ? code.getMessage() : message, null);
    }
}
