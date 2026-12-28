package com.moovpark.moovapp.quota;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

/**
 * Hạn mức của trung tâm: phần miễn phí (setting) cộng phần đã mua bằng credit (V148). Module cần hạn mức ({@code ai}, {@code content}) hỏi ở đây, không tự đọc bảng {@code quota_*}.
 */
@Service
public class CenterQuotas {

    private static final Duration MONTH_WINDOW = Duration.ofDays(32);

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final RateLimiter limiter;

    CenterQuotas(JdbcClient jdbc, PlatformSettings settings, RateLimiter limiter) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.limiter = limiter;
    }

    /** Một lượt AI đã được phép chạy. {@code extra}: hết lượt miễn phí, dùng lượt mua thêm. */
    public record AiRun(UUID centerId, AiRunKind kind, boolean extra, String limitKey) {
    }

    /** @param freePerDay lượt miễn phí mỗi 24 giờ; @param usedToday đã dùng trong đó; @param extra lượt mua thêm còn lại */
    public record AiRuns(int freePerDay, int usedToday, int extra) {
    }

    /** Số lượt một lần AI chấm nháp bài viết, theo hệ ({@code ai.writing_grade_runs_*}). */
    public record WritingGradeRuns(int ielts, int cambridge, int toeic) {

        /** @param rubric thang chấm đã qua kiểm tra dạng đề: {@code IELTS_*}, {@code CAMBRIDGE_*} hoặc {@code TOEIC_*} */
        public int of(String rubric) {
            if (rubric.startsWith("IELTS_")) {
                return ielts;
            }
            if (rubric.startsWith("CAMBRIDGE_")) {
                return cambridge;
            }
            if (rubric.startsWith("TOEIC_")) {
                return toeic;
            }
            throw new IllegalArgumentException("Chưa đặt số lượt chấm cho thang " + rubric);
        }
    }

    /** Dung lượng mua thêm còn hạn, cộng vào {@code storage.quota_bytes}. */
    @Transactional(readOnly = true)
    public long extraStorageBytes(UUID centerId) {
        return jdbc.sql("SELECT COALESCE(sum(storage_bytes), 0) FROM quota_purchases WHERE center_id = :center AND kind = 'STORAGE' AND expires_at > now()")
                .param("center", centerId).query(Long.class).single();
    }

    /**
     * Xin một lượt: lượt miễn phí tính NGAY; hết thì chỉ kiểm tra còn lượt mua thêm, và {@link #spend} mới trừ, trong transaction tạo job (việc hỏng trước đó không mất lượt nào).
     *
     * @throws ApiException 429 {@code AI_QUOTA_EXCEEDED} hết cả hai
     */
    public AiRun reserveAiRun(UUID centerId, AiRunKind kind) {
        String key = key(centerId, kind);
        int free = settings.getInt(kind.setting);
        // Hỏi trước rồi mới tính: lượt mua thêm không làm bộ đếm miễn phí vượt trần, nên trả lại một lượt miễn phí luôn có tác dụng.
        if (!limiter.isExceeded(key, free, MONTH_WINDOW) && limiter.tryAcquire(key, free, MONTH_WINDOW)) {
            return new AiRun(centerId, kind, false, key);
        }
        if (extra(centerId, kind) > 0) {
            return new AiRun(centerId, kind, true, key);
        }
        throw exceeded(kind);
    }

    /**
     * Trừ lượt mua thêm (lượt miễn phí: không làm gì). Một câu UPDATE có điều kiện nên hai yêu cầu song song không cùng tiêu một lượt.
     *
     * @throws ApiException 429 {@code AI_QUOTA_EXCEEDED}
     */
    @Transactional
    public void spend(AiRun run) {
        if (run.extra() && jdbc.sql("UPDATE quota_ai_balances SET " + run.kind().column + " = " + run.kind().column + " - 1, updated_at = now() WHERE center_id = :center AND "
                + run.kind().column + " > 0").param("center", run.centerId()).update() == 0) {
            throw exceeded(run.kind());
        }
    }

    /** Trả lượt miễn phí khi việc hỏng trước khi có job. Lượt mua thêm lúc đó chưa bị trừ nên không có gì để trả. */
    public void release(AiRun run) {
        if (!run.extra()) {
            limiter.release(run.limitKey());
        }
    }

    /** Trả một lượt mua thêm đã trừ, trong transaction của người gọi (nơi gọi bảo đảm chỉ trả một lần). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refund(UUID centerId, AiRunKind kind) {
        add(centerId, kind == AiRunKind.LESSON ? 1 : 0, kind == AiRunKind.COURSE ? 1 : 0);
    }

    /** Cộng lượt mua thêm, trong transaction của người gọi. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(UUID centerId, int lessonRuns, int courseRuns) {
        jdbc.sql("""
                        INSERT INTO quota_ai_balances (center_id, lesson_runs, course_runs) VALUES (:center, :lesson, :course)
                        ON CONFLICT (center_id) DO UPDATE SET lesson_runs = quota_ai_balances.lesson_runs + EXCLUDED.lesson_runs,
                               course_runs = quota_ai_balances.course_runs + EXCLUDED.course_runs, updated_at = now()""")
                .param("center", centerId).param("lesson", lessonRuns).param("course", courseRuns).update();
    }

    public WritingGradeRuns writingGradeRuns() {
        return new WritingGradeRuns(settings.getInt("ai.writing_grade_runs_ielts"), settings.getInt("ai.writing_grade_runs_cambridge"), settings.getInt("ai.writing_grade_runs_toeic"));
    }

    /** Lượt chấm viết còn lại. Không có phần miễn phí, không hết hạn. */
    public int writingRuns(UUID centerId) {
        return jdbc.sql("SELECT writing_runs FROM quota_ai_balances WHERE center_id = :center").param("center", centerId).query(Integer.class).optional().orElse(0);
    }

    /**
     * Trừ {@code runs} lượt chấm viết, đủ cả hoặc không trừ gì. Một câu UPDATE có điều kiện nên hai yêu cầu song song không làm âm số dư.
     *
     * @throws ApiException 402 {@code WRITING_DRAFT_NO_RUNS}, {@code details}: {@code needed}, {@code left}
     */
    @Transactional
    public void spendWritingRuns(UUID centerId, int runs) {
        if (jdbc.sql("UPDATE quota_ai_balances SET writing_runs = writing_runs - :runs, updated_at = now() WHERE center_id = :center AND writing_runs >= :runs")
                .param("center", centerId).param("runs", runs).update() == 0) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "WRITING_DRAFT_NO_RUNS", "Trung tâm không đủ lượt chấm viết.", Map.of("needed", runs, "left", writingRuns(centerId)));
        }
    }

    /** Cộng lượt chấm viết: mua gói, hoặc trả lại lượt đã trừ (nơi gọi bảo đảm chỉ trả một lần). */
    @Transactional
    public void addWritingRuns(UUID centerId, int runs) {
        jdbc.sql("""
                        INSERT INTO quota_ai_balances (center_id, writing_runs) VALUES (:center, :runs)
                        ON CONFLICT (center_id) DO UPDATE SET writing_runs = quota_ai_balances.writing_runs + EXCLUDED.writing_runs, updated_at = now()""")
                .param("center", centerId).param("runs", runs).update();
    }

    public AiRuns aiRuns(UUID centerId, AiRunKind kind) {
        int free = settings.getInt(kind.setting);
        return new AiRuns(free, Math.min(free, limiter.used(key(centerId, kind), MONTH_WINDOW)), extra(centerId, kind));
    }

    private int extra(UUID centerId, AiRunKind kind) {
        return jdbc.sql("SELECT " + kind.column + " FROM quota_ai_balances WHERE center_id = :center").param("center", centerId).query(Integer.class).optional().orElse(0);
    }

    private static String key(UUID centerId, AiRunKind kind) {
        // Khoá theo tháng để reset ngày 1, kể cả khi lượt đầu tiên dùng giữa tháng.
        return RateLimiter.key("ai-studio-month", kind + ":" + centerId + ":" + YearMonth.now(ZoneId.of("Asia/Ho_Chi_Minh")));
    }

    private static ApiException exceeded(AiRunKind kind) {
        if (kind == AiRunKind.COURSE) {
            return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "AI_COURSE_QUOTA_EXCEEDED", "Trung tâm đã hết lượt tạo khoá, dịch khoá và tạo đề tháng này.");
        }
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "AI_QUOTA_EXCEEDED", "Trung tâm đã dùng hết lượt soạn bài bằng AI tháng này. Chờ đến ngày 1 tháng sau hoặc mua thêm lượt ở Ví & Thanh toán.");
    }
}
