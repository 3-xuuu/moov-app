package com.moovpark.moovapp.ai.internal;

/** Lượt gọi AI thất bại. {@code code} ngắn, an toàn để ghi vào nhật ký ({@code ai_requests.error_code}): không chứa nội dung của em hay của AI. */
class AiGatewayException extends RuntimeException {

    private final String code;
    /** Chi tiết kiểm tra đầu vào của ai-service (đường dẫn trường + luật, đã lọc, không chứa nội dung gửi đi); null khi không có. */
    private final String detail;
    /** Lý do và gợi ý của ai-service cho bài không soạn được; {@link FailureHelp#NONE} khi không có. Không bao giờ vào message hay log: chủ đề gợi ý là chữ rút từ tài liệu của trung tâm. */
    private final FailureHelp help;

    AiGatewayException(String code, String message) {
        this(code, message, (String) null);
    }

    AiGatewayException(String code, String message, String detail) {
        this(code, message, detail, FailureHelp.NONE);
    }

    AiGatewayException(String code, String message, String detail, FailureHelp help) {
        super(message);
        this.code = code;
        this.detail = detail;
        this.help = help;
    }

    AiGatewayException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.detail = null;
        this.help = FailureHelp.NONE;
    }

    FailureHelp help() {
        return help;
    }

    String code() {
        return code;
    }

    String detail() {
        return detail;
    }
}
