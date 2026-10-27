package com.moovpark.moovapp.shared.error;

import org.springframework.http.HttpStatus;

/**
 * Lỗi nghiệp vụ. {@code code} là mã cố định (ví dụ {@code OTHER_DEVICE_ACTIVE}): web dịch theo mã,
 * không so chuỗi {@code message} (message có thể đổi, không đa ngôn ngữ).
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
