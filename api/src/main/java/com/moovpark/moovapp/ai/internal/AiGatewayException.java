package com.moovpark.moovapp.ai.internal;

/** Lượt gọi AI thất bại. {@code code} ngắn, an toàn để ghi vào nhật ký ({@code ai_requests.error_code}): không chứa nội dung của em hay của AI. */
class AiGatewayException extends RuntimeException {

    private final String code;
    /** Chi tiết kiểm tra đầu vào của ai-service (đường dẫn trường + luật, đã lọc, không chứa nội dung gửi đi); null khi không có. */
    private final String detail;
    /** Lý do và gợi ý của ai-service cho bài không soạn được; {@link FailureHelp#NONE} khi không có. Không bao giờ vào message hay log: chủ đề gợi ý là chữ rút từ tài liệu của trung tâm. */
    private final FailureHelp help;
    /** ai-service không có mặt (đang khởi động lại): chính yêu cầu này gọi lại sau ít giây thì được, khác với lỗi do ai-service trả về. */
    private final boolean unavailable;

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
        this.unavailable = false;
    }

    AiGatewayException(String code, String message, Throwable cause) {
        this(code, message, cause, false);
    }

    private AiGatewayException(String code, String message, Throwable cause, boolean unavailable) {
        super(message, cause);
        this.code = code;
        this.detail = null;
        this.help = FailureHelp.NONE;
        this.unavailable = unavailable;
    }

    /** Mã vẫn là {@code UPSTREAM_ERROR}: nơi không chờ được (học sinh đang đợi) xử lý như mọi lỗi của dịch vụ AI. */
    static AiGatewayException unavailable(String message, Throwable cause) {
        return new AiGatewayException("UPSTREAM_ERROR", message, cause, true);
    }

    boolean unavailable() {
        return unavailable;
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
