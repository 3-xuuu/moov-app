package com.moovpark.moovapp.content;

import java.util.UUID;

/**
 * Sự kiện "khoá vừa xuất bản" (K8), phát SAU khi transaction xuất bản commit. Người nghe (module {@code ai}: dựng audio đọc to) chạy sau commit nên không bao giờ làm hỏng hay chặn việc xuất bản.
 *
 * @param centerId trung tâm chủ khoá; @param staffId giáo viên bấm xuất bản; @param readAloud bản này đọc to (khoá có bài Sân khấu Bé)
 */
public record CoursePublished(UUID centerId, UUID courseId, UUID versionId, UUID staffId, boolean readAloud) {
}
