package com.example.workflow.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 统一响应结果
 */
@Data
public class ApiResult<T> {
    private Integer code;
    private String message;
    private T data;
    private LocalDateTime timestamp;

    public ApiResult() {
        this.timestamp = LocalDateTime.now();
    }

    public static <T> ApiResult<T> success(T data) {
        ApiResult<T> result = new ApiResult<>();
        result.setCode(200);
        result.setMessage("success");
        result.setData(data);
        return result;
    }

    public static <T> ApiResult<T> success() {
        return success(null);
    }

    public static <T> ApiResult<T> fail(Integer code, String message) {
        ApiResult<T> result = new ApiResult<>();
        result.setCode(code);
        result.setMessage(message);
        return result;
    }

    public static <T> ApiResult<T> fail(String message) {
        return fail(500, message);
    }
}
