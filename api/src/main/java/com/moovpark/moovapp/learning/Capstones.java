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
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code CAPSTONE_DESCRIPTION_INVALID}, 409 {@code CAPSTONE_APPROVED} hay {@code CAPSTONE_LOCKED} (lần đầu, chưa học đủ bài), 429
     */
    CapstoneSubmission submit(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID activityId, String activityType, String description, int projectVersion, String fingerprint);

    Optional<CapstoneSubmission> find(UUID studentId, UUID centerId, UUID courseId);

    /**
     * Còn bao nhiêu bài thường (không tính đề thi và bài dự án) em phải học xong thì mới được nộp lần đầu; 0 là đã mở. Đã nộp rồi thì không khoá lại (khoá có thêm bài mới không chặn em nộp lại).
     * Tỉ lệ lấy ở {@code platform_settings.capstone.unlock_percent}.
     */
    int lessonsNeeded(UUID studentId, UUID centerId, UUID courseId);

    /** Bài nộp là của em nào, ở bài dự án nào: {@code workshop} dùng để mở dự án cho giáo viên. Rỗng nếu không thuộc trung tâm này. */
    Optional<SubmittedProject> submittedProject(UUID centerId, UUID submissionId);

    /**
     * Mọi điều kiện nộp kiểm được trước khi tốn việc chép file: mô tả, chưa duyệt, đã mở khoá, còn hạn mức. Gọi NGOÀI giao dịch để lượt hạn mức được giữ cả khi bước sau hỏng; {@link #submit}
     * không tự tính hạn mức nên nơi nộp phải gọi hàm này trước.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code CAPSTONE_DESCRIPTION_INVALID}, 409 {@code CAPSTONE_APPROVED} hay {@code CAPSTONE_LOCKED}, 429 {@code RATE_LIMITED}
     */
    void checkSubmit(UUID studentId, UUID centerId, UUID courseId, String description);

    /** Bài nộp của nhiều em ở một khoá, một câu SELECT; em chưa nộp không có trong map. */
    java.util.Map<UUID, CapstoneSubmission> findAll(java.util.Collection<UUID> studentIds, UUID centerId, UUID courseId);

    /** Số bài chờ chấm chưa báo cho trung tâm, theo trung tâm; gọi là đánh dấu đã báo (trong giao dịch của người gọi). */
    java.util.Map<UUID, Integer> claimUnannounced();

    record SubmittedProject(UUID studentId, UUID activityId, String activityType, int projectVersion) {
    }

    /** Em đã được duyệt dự án tốt nghiệp ở khoá này chưa: điều kiện cấp chứng chỉ (cùng với thi chứng chỉ đạt). */
    boolean approved(UUID studentId, UUID centerId, UUID courseId);
}
