package com.moovpark.moovapp.ai.internal;

/** Lượt gọi AI thất bại. {@code code} ngắn, an toàn để ghi vào nhật ký ({@code ai_requests.error_code}): không chứa nội dung của em hay của AI. */
class AiGatewayException extends RuntimeException {

    private final String code;

    AiGatewayException(String code, String message) {
        super(message);
        this.code = code;
    }

    AiGatewayException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    String code() {
        return code;
    }
}
