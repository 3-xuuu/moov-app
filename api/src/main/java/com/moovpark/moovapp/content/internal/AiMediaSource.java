package com.moovpark.moovapp.content.internal;

/**
 * Nơi kéo file media của bản nháp khoá AI (lát I3): ai-service, theo hợp đồng đã chốt với dev AI (21/12): {@code GET /api/moov-app/courses/build/{jobId}/media/{sha256}}, header
 * {@code x-ai-service-key}. Là interface để test thay bằng bản giả; bản thật là {@link HttpAiMediaSource}.
 */
interface AiMediaSource {

    /** Có cấu hình để kéo không (base-url https và khoá). Không thì nhập thật báo {@code MEDIA_NOT_READY} thay vì thử. */
    boolean available();

    /**
     * @param maxBytes trần byte: file dài hơn bị từ chối ngay khi đọc, không đọc hết vào bộ nhớ
     * @throws Gone      ai-service không còn file (404, 410): hết hạn giữ hoặc sai {@code jobId}/{@code sha256}
     * @throws Transient lỗi tạm (mạng, 5xx, hết thời gian): gọi lại sau được
     */
    byte[] fetch(String jobId, String sha256, long maxBytes);

    /**
     * Bản nháp JSON của một lần dựng khoá: {@code GET /api/moov-app/courses/build/{jobId}/draft?version=<n>} (đề xuất với dev AI, cùng khuôn với đường media; {@code version} chỉ gửi khi
     * {@code draftId} có hậu tố {@code :v<n>}). Cùng ngoại lệ với {@link #fetch}.
     */
    byte[] fetchDraft(String jobId, Integer version, long maxBytes);

    class Gone extends RuntimeException {
        Gone(String message) {
            super(message);
        }
    }

    class Transient extends RuntimeException {
        Transient(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
