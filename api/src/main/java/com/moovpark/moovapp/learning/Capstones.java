package com.moovpark.moovapp.learning;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Dự án tốt nghiệp (Nhóm 11, K5c): bài nộp của học sinh và kết quả chấm của giáo viên. Module {@code workshop} gọi {@link #submit} (nó giữ dự án của em); chứng chỉ (K6) hỏi {@link #approved}.
 * Em nộp kèm mô tả ngắn; giáo viên của trung tâm chấm bốn tiêu chí (ý tưởng, kỹ thuật, sáng tạo, trình bày, mỗi tiêu chí 1 đến 5) rồi duyệt hoặc trả về sửa.
 */
public interface Capstones {

    /**
     * @param status      {@code SUBMITTED} chờ chấm, {@code APPROVED} đã duyệt, {@code REVISION} giáo viên trả về, em sửa và nộp lại
     * @param revision    lần nộp thứ mấy (1 là lần đầu)
     * @param dueAt       hạn giáo viên trả kết quả (số ngày làm việc tính từ lúc nộp)
     * @param scores      điểm từng tiêu chí (khoá {@code idea}, {@code technique}, {@code creativity}, {@code presentation}); null khi chưa chấm
     * @param total       tổng bốn tiêu chí (4 đến 20); null khi chưa chấm
     */
    record CapstoneSubmission(UUID id, String status, String description, int revision, Instant submittedAt, Instant dueAt, Instant gradedAt, Map<String, Integer> scores, Integer total, String comment) {
    }

    /**
     * Nộp hoặc nộp lại. Em đã được duyệt thì không nộp nữa; đang chờ chấm thì sửa mô tả và version dự án (giữ nguyên hạn); bị trả về thì thành lần nộp mới (revision tăng, hạn mới).
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code CAPSTONE_DESCRIPTION_INVALID}, 409 {@code CAPSTONE_APPROVED}, 429
     */
    CapstoneSubmission submit(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID activityId, String activityType, String description, int projectVersion, String fingerprint);

    Optional<CapstoneSubmission> find(UUID studentId, UUID centerId, UUID courseId);

    /** Em đã được duyệt dự án tốt nghiệp ở khoá này chưa: điều kiện cấp chứng chỉ (cùng với thi chứng chỉ đạt). */
    boolean approved(UUID studentId, UUID centerId, UUID courseId);
}
