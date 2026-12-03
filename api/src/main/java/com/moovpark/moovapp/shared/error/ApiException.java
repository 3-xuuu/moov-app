package com.moovpark.moovapp.shared.error;

import org.springframework.http.HttpStatus;

/**
 * Lỗi nghiệp vụ. {@code code} là mã cố định (ví dụ {@code OTHER_DEVICE_ACTIVE}): web dịch theo mã,
 * không so chuỗi {@code message} (message có thể đổi, không đa ngôn ngữ).
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final java.util.Map<String, Object> details;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, java.util.Map.of());
    }

    /** {@code details}: dữ liệu kèm theo cho client (ví dụ hạn học hiện tại ở {@code COURSE_ALREADY_ACTIVE}), trả ở trường {@code details} của lỗi. */
    public ApiException(HttpStatus status, String code, String message, java.util.Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = java.util.Map.copyOf(details);
    }

    public java.util.Map<String, Object> details() {
        return details;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
