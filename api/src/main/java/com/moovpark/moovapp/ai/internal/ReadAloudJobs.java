package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.content.CoursePublished;
import com.moovpark.moovapp.content.ReadAloudAudio;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Đọc to cho khoá Scratch Jr (Nhóm 11, K8), phần xếp việc: SAU khi một khoá đọc to xuất bản (sự kiện {@link CoursePublished}, chạy sau commit) xếp MỘT job {@code TTS} vào {@code ai_studio_jobs}
 * ({@link ReadAloudRunner} dựng audio ở nền). Xuất bản không bao giờ chờ hay hỏng vì chỗ này: người nghe chạy sau commit, tự bắt mọi lỗi và chỉ ghi log. Việc bị sót (máy sập đúng khoảnh khắc đó)
 * được bù bằng nút "Dựng lại" của Studio ({@link #request}), đọc trạng thái bằng {@link #status}.
 *
 * <p>Khác các job AI khác ở hai điểm (V111): không giữ chỗ "mỗi trung tâm một job" (job TTS không được chặn giáo viên nhờ AI soạn bài và ngược lại), thay vào đó mỗi KHOÁ một job TTS đang chờ hay chạy;
 * và hạn mức theo ngày riêng ({@code read_aloud.jobs_per_day}), hết thì job ghi {@code FAILED/DAILY_LIMIT} để giáo viên thấy lý do và bấm lại hôm sau.</p>
 */
@Service
class ReadAloudJobs {

    private static final Logger log = LoggerFactory.getLogger(ReadAloudJobs.class);
    private static final Duration DAY = Duration.ofDays(1);

    /** @param eligible các chữ được dựng audio sau khi áp trần; @param skipped các chữ vượt trần độ dài hay số lượng (để máy tự đọc) */
    record Plan(List<ReadAloudAudio.Text> eligible, List<ReadAloudAudio.Text> skipped) {
    }

    /**
     * Trạng thái cho Studio.
     *
     * @param available dựng được không (AI bật, công tắc {@code read_aloud.enabled}, cổng có TTS); @param readAloud bản xuất bản mới nhất của khoá có đọc to không
     * @param texts số chữ cần audio (mọi ngôn ngữ); @param voiced đã có audio; @param skipped bị bỏ qua vì vượt trần (chưa có audio)
     * @param job NONE, PENDING, RUNNING, DONE hay FAILED (job TTS gần nhất); @param errorCode chỉ khi FAILED
     */
    record Status(boolean available, boolean readAloud, int texts, int voiced, int skipped, String job, String errorCode, Instant finishedAt) {
    }

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final AiGateway gateway;
    private final ReadAloudAudio readAloud;
    private final TransactionTemplate requiresNew;

    ReadAloudJobs(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter, AuditLog audit, AiGateway gateway, ReadAloudAudio readAloud, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.gateway = gateway;
        this.readAloud = readAloud;
        // Người nghe AFTER_COMMIT chạy khi transaction xuất bản đã commit nhưng còn gắn vào luồng: phải mở transaction MỚI, không thì ghi vào transaction đã xong và mất.
        this.requiresNew = new TransactionTemplate(txManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    boolean available() {
        return settings.getBoolean("ai.enabled") && settings.getBoolean("read_aloud.enabled") && gateway.canSynthesize();
    }

    /** Áp các trần (setting) lên danh sách chữ, giữ thứ tự: mỗi đoạn tối đa {@code max_chars_per_text} ký tự, cả khoá tối đa {@code max_texts_per_course} đoạn và {@code max_chars_per_course} ký tự. */
    Plan plan(List<ReadAloudAudio.Text> texts) {
        int perText = settings.getInt("read_aloud.max_chars_per_text");
        int maxTexts = settings.getInt("read_aloud.max_texts_per_course");
        long maxChars = settings.getInt("read_aloud.max_chars_per_course");
        List<ReadAloudAudio.Text> eligible = new ArrayList<>();
        List<ReadAloudAudio.Text> skipped = new ArrayList<>();
        long chars = 0;
        for (ReadAloudAudio.Text text : texts) {
            int length = text.plain().length();
            if (length > perText || eligible.size() >= maxTexts || chars + length > maxChars) {
                skipped.add(text);
            } else {
                eligible.add(text);
                chars += length;
            }
        }
        return new Plan(eligible, skipped);
    }

    /** Sau commit của lần xuất bản: xếp job dựng audio nếu khoá đọc to và dựng được. KHÔNG ném lỗi (xem lớp). */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onPublished(CoursePublished event) {
        if (!event.readAloud()) {
            return;
        }
        try {
            if (available()) {
                requiresNew.executeWithoutResult(status -> enqueue(event.centerId(), event.staffId(), event.courseId(), event.versionId()));
            }
        } catch (RuntimeException e) {
            // Chỉ LOẠI lỗi: xuất bản đã xong, giáo viên dựng lại được bằng nút trên Studio.
            log.warn("Không xếp được job đọc to của khoá {}: {}", event.courseId(), e.getClass().getSimpleName());
        }
    }

    /**
     * Nút "Dựng lại" của Studio: xếp job cho bản xuất bản mới nhất của khoá.
     *
     * @throws ApiException 503 {@code READ_ALOUD_OFF}; 404 {@code COURSE_NOT_FOUND} (chưa xuất bản hay khoá của trung tâm khác); 409 {@code READ_ALOUD_NOT_APPLICABLE}, {@code READ_ALOUD_IN_PROGRESS};
     *                      429 {@code RATE_LIMITED}
     */
    Status request(UUID centerId, UUID staffId, UUID courseId) {
        if (!available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "READ_ALOUD_OFF", "Đọc to bằng giọng AI đang tắt.");
        }
        UUID version = readAloud.latestVersion(centerId, courseId).orElseThrow(ReadAloudJobs::notFound);
        if (!readAloud.readAloud(centerId, version)) {
            throw new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_NOT_APPLICABLE", "Khoá này không đọc to (chỉ khoá có bài Sân khấu Bé).");
        }
        // Một transaction: chỗ trong job + lượt hạn mức ngày cùng thành công hay cùng rollback. Job đang chờ/chạy thì KHÔNG đốt lượt ngày (chỉ lấy lượt khi dòng thật sự được thêm).
        requiresNew.executeWithoutResult(status -> {
            UUID id = insertPending(centerId, staffId, courseId, version).orElseThrow(ReadAloudJobs::inProgress);
            limiter.check(RateLimiter.key("read-aloud:center", centerId.toString()), settings.getInt("read_aloud.jobs_per_day"), DAY);
            auditJob(centerId, staffId, courseId, version, id, "PENDING");
        });
        return status(centerId, courseId);
    }

    private static ApiException inProgress() {
        return new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_IN_PROGRESS", "Đang dựng audio cho khoá này. Đợi xong rồi bấm lại.");
    }

    /**
     * Xếp job (trong transaction của người gọi). Đã có job chờ hay chạy cho khoá thì thôi (job đó luôn dựng cho bản MỚI NHẤT khi chạy). Dùng {@code INSERT ... ON CONFLICT DO NOTHING} (không bắt
     * {@code DuplicateKeyException}: bắt lỗi trong transaction làm transaction Postgres hỏng, mất cả lượt hạn mức đã giữ) và chỉ giữ lượt hạn mức ngày khi dòng thật sự được thêm.
     */
    private void enqueue(UUID centerId, UUID staffId, UUID courseId, UUID versionId) {
        Optional<UUID> inserted = insertPending(centerId, staffId, courseId, versionId);
        if (inserted.isEmpty()) {
            // Đã có job (hai lần xuất bản gần nhau, hay job đang chạy): ux_ai_studio_jobs_tts_active giữ MỘT job; không tốn lượt ngày.
            log.debug("Job đọc to của khoá {} đã có", courseId);
            return;
        }
        UUID id = inserted.get();
        // Hết hạn mức ngày: vẫn ghi job FAILED/DAILY_LIMIT để Studio báo được lý do (không im lặng), không gọi TTS.
        boolean granted = limiter.tryAcquire(RateLimiter.key("read-aloud:center", centerId.toString()), settings.getInt("read_aloud.jobs_per_day"), DAY);
        if (!granted) {
            jdbc.sql("UPDATE ai_studio_jobs SET status = 'FAILED', error_code = 'DAILY_LIMIT', finished_at = now() WHERE id = :id").param("id", id).update();
        }
        auditJob(centerId, staffId, courseId, versionId, id, granted ? "PENDING" : "DAILY_LIMIT");
    }

    /** @return id job mới, hay rỗng nếu khoá đã có job chờ hay chạy (không có dòng nào được thêm, transaction vẫn dùng được) */
    private Optional<UUID> insertPending(UUID centerId, UUID staffId, UUID courseId, UUID versionId) {
        return jdbc.sql("""
                        INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, kind, params, status)
                        VALUES (:center, :staff, :course, 'TTS', CAST(:params AS jsonb), 'PENDING')
                        ON CONFLICT DO NOTHING RETURNING id""")
                .param("center", centerId).param("staff", staffId).param("course", courseId)
                .param("params", "{\"courseId\": \"" + courseId + "\", \"versionId\": \"" + versionId + "\"}")
                .query(UUID.class).optional();
    }

    /** Nhật ký chỉ ghi id và bản, không ghi chữ của khoá. */
    private void auditJob(UUID centerId, UUID staffId, UUID courseId, UUID versionId, UUID id, String outcome) {
        audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.read_aloud", "ai_studio_job", id.toString(), Map.of("courseId", courseId.toString(), "versionId", versionId.toString(),
                "status", outcome));
    }

    /**
     * Trạng thái dựng audio của khoá (bản xuất bản mới nhất), cho dòng trạng thái ở Studio. Số liệu tính từ dữ liệu thật (có audio hay chưa), không từ job, nên đúng cả khi job bị sót.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND} (chưa xuất bản hay khoá của trung tâm khác)
     */
    Status status(UUID centerId, UUID courseId) {
        UUID version = readAloud.latestVersion(centerId, courseId).orElseThrow(ReadAloudJobs::notFound);
        // MỘT lần đọc snapshot và MỘT câu SELECT audio cho mỗi lượt hỏi (Studio hỏi lại 5 giây một lần mỗi tab).
        Optional<List<ReadAloudAudio.Text>> all = readAloud.textsIfReadAloud(centerId, version);
        boolean applicable = all.isPresent();
        int texts = 0;
        int voiced = 0;
        int skipped = 0;
        if (applicable) {
            Plan plan = plan(all.get());
            Set<String> have = readAloud.voicedKeys(centerId, all.get());
            texts = all.get().size();
            voiced = (int) all.get().stream().filter(text -> have.contains(text.key())).count();
            skipped = (int) plan.skipped().stream().filter(text -> !have.contains(text.key())).count();
        }
        record Row(String status, String errorCode, Instant finishedAt) {
        }
        Row row = jdbc.sql("""
                        SELECT status, error_code, finished_at FROM ai_studio_jobs
                         WHERE course_id = :course AND center_id = :center AND kind = 'TTS' ORDER BY created_at DESC LIMIT 1""")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> new Row(rs.getString("status"), rs.getString("error_code"), rs.getTimestamp("finished_at") == null ? null : rs.getTimestamp("finished_at").toInstant())).optional().orElse(null);
        return new Status(available(), applicable, texts, voiced, skipped, row == null ? "NONE" : row.status(), row == null ? null : row.errorCode(), row == null ? null : row.finishedAt());
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá đã xuất bản.");
    }
}
