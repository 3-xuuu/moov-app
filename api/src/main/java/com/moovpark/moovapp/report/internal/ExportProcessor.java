package com.moovpark.moovapp.report.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentReports;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Worker dựng báo cáo Excel (plan mục 4.12, tuần 6, lát B6b). Nhận MỘT job một lần bằng {@code FOR UPDATE SKIP LOCKED} (hai instance không
 * bao giờ dựng trùng một job), dựng file vào thư mục tạm theo từng trang 500 dòng (bộ nhớ không tăng theo cỡ báo cáo), rồi đẩy lên storage
 * riêng tư NGOÀI transaction DB (bản GCS là lời gọi mạng).
 *
 * <p>Lịch chỉ chạy một luồng nên một instance dựng một file cùng lúc: VM 1 vCPU không chịu nổi hai. Lỗi thì thử lại tối đa 3 lần (chờ 2, 4
 * phút), quá cỡ ({@code report.max_export_rows}) thì thất bại ngay vì thử lại không đổi được gì.</p>
 */
@Component
class ExportProcessor {

    private static final Logger log = LoggerFactory.getLogger(ExportProcessor.class);

    static final int MAX_ATTEMPTS = 3;
    static final int PAGE = 500;
    static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private record Claimed(UUID id, UUID centerId, String params, int attempts) {
    }

    /** Quá {@code report.max_export_rows}: không thử lại. */
    private static final class TooLarge extends RuntimeException {
        TooLarge(long rows, int max) {
            super(rows + " dòng, tối đa " + max);
        }
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final StudentEnrollments enrollments;
    private final ReportService reports;
    private final StudentReports studentReports;
    private final PublishedCourses published;
    private final CenterLookup centers;
    private final PlatformSettings settings;
    private final FileStorage storage;
    private final ExportWriter writer;

    ExportProcessor(JdbcClient jdbc, ObjectMapper json, StudentEnrollments enrollments, ReportService reports, StudentReports studentReports,
                    PublishedCourses published, CenterLookup centers, PlatformSettings settings, FileStorage storage, ExportWriter writer) {
        this.jdbc = jdbc;
        this.json = json;
        this.enrollments = enrollments;
        this.reports = reports;
        this.studentReports = studentReports;
        this.published = published;
        this.centers = centers;
        this.settings = settings;
        this.storage = storage;
        this.writer = writer;
    }

    /** @return true nếu đã nhận và xử lý một job (thành công hay không) */
    boolean runOnce() {
        Optional<Claimed> claimed = claim();
        if (claimed.isEmpty()) {
            return false;
        }
        Claimed job = claimed.get();
        Path temp = null;
        String key = "reports/" + job.centerId() + "/" + job.id() + ".xlsx";
        boolean stored = false;
        try {
            temp = Files.createTempFile("moov-report-", ".xlsx");
            int rows = build(job, temp);
            long bytes = Files.size(temp);
            try (InputStream in = Files.newInputStream(temp)) {
                storage.putPrivate(key, in, bytes, XLSX);
            }
            stored = true;
            markDone(job.id(), key, bytes, rows);
        } catch (TooLarge e) {
            markFailed(job, "TOO_LARGE", e.getMessage(), true);
        } catch (Exception e) {
            // Không ghi nội dung báo cáo vào log, chỉ id job và loại lỗi.
            log.warn("Dựng báo cáo {} lỗi (lần {}): {}", job.id(), job.attempts(), e.getClass().getSimpleName());
            markFailed(job, "FAILED", e.getClass().getSimpleName() + ": " + e.getMessage(), false);
            // File đã lên storage mà việc ghi nhận lỗi: không để mồ côi (không dòng nào trỏ tới nó, purger không thấy). Lần thử sau ghi lại cùng key.
            if (stored) {
                deleteQuietly(key);
            }
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // File tạm mồ côi trong thư mục tạm của hệ điều hành: không che lỗi gốc bằng lỗi dọn.
                }
            }
        }
        return true;
    }

    private void deleteQuietly(String key) {
        try {
            storage.deletePrivate(key);
        } catch (RuntimeException e) {
            log.warn("Xoá file báo cáo dở {} lỗi: {}", key, e.getClass().getSimpleName());
        }
    }

    private int build(Claimed job, Path temp) throws IOException {
        JsonNode params = parse(job.params());
        UUID courseId = params.hasNonNull("courseId") ? UUID.fromString(params.get("courseId").asText()) : null;
        String filter = params.path("filter").asText(StudentEnrollments.ALL);
        ZoneId zone = centers.learningSettings(job.centerId()).map(CenterLookup.LearningSettings::zone).orElse(ZoneId.of("UTC"));

        int max = settings.getInt("report.max_export_rows");
        long total = enrollments.page(job.centerId(), courseId, filter, 1, 0).total();
        if (total > max) {
            throw new TooLarge(total, max);
        }
        List<ExportWriter.ExamRow> examRows = new ArrayList<>();
        Map<UUID, Map<UUID, String>> lessonTitles = new HashMap<>();
        int[] count = {0};
        Consumer<Consumer<ReportService.StudentRow>> source = sink -> {
            for (int offset = 0; ; offset += PAGE) {
                StudentEnrollments.ReportPage page = enrollments.page(job.centerId(), courseId, filter, PAGE, offset);
                if (page.items().isEmpty()) {
                    return;
                }
                List<ReportService.StudentRow> rows = reports.rows(job.centerId(), page.items());
                rows.forEach(sink);
                count[0] += rows.size();
                collectExams(job.centerId(), rows, examRows, lessonTitles);
                if (page.items().size() < PAGE) {
                    return;
                }
            }
        };
        try (OutputStream out = Files.newOutputStream(temp)) {
            writer.write(out, zone, source, examRows);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        return count[0];
    }

    /** Các lần thi đã nộp của học sinh trong trang này, gom theo khoá: một câu SELECT cho mỗi khoá khác nhau trong trang. */
    private void collectExams(UUID centerId, List<ReportService.StudentRow> rows, List<ExportWriter.ExamRow> out, Map<UUID, Map<UUID, String>> lessonTitles) {
        Map<UUID, Set<UUID>> studentsByCourse = new HashMap<>();
        Map<UUID, ReportService.StudentRow> byKey = new HashMap<>();
        for (ReportService.StudentRow row : rows) {
            studentsByCourse.computeIfAbsent(row.courseId(), k -> new LinkedHashSet<>()).add(row.studentId());
            byKey.put(row.studentId(), row);
        }
        studentsByCourse.forEach((courseId, students) -> {
            Map<UUID, String> titles = lessonTitles.computeIfAbsent(courseId, id -> {
                Map<UUID, String> map = new HashMap<>();
                published.outline(centerId, id).ifPresent(outline -> outline.modules().forEach(m -> m.lessons().forEach(l -> map.put(l.id(), l.title()))));
                return map;
            });
            for (StudentReports.ExamAttempt attempt : studentReports.submittedExams(centerId, students, courseId)) {
                ReportService.StudentRow row = byKey.get(attempt.studentId());
                ExportWriter.examRows(attempt, row.contact(), row.nickname(), row.courseTitle(), titles.getOrDefault(attempt.lessonId(), ""), out);
            }
        });
    }

    private Optional<Claimed> claim() {
        return jdbc.sql("""
                        UPDATE export_jobs
                           SET status = 'RUNNING', attempts = attempts + 1, locked_until = now() + interval '10 minutes'
                         WHERE id = (SELECT id FROM export_jobs
                                      WHERE (status = 'PENDING' AND next_attempt_at <= now())
                                         OR (status = 'RUNNING' AND locked_until < now())
                                      ORDER BY created_at
                                      LIMIT 1
                                      FOR UPDATE SKIP LOCKED)
                        RETURNING id, center_id, params::text AS params, attempts""")
                .query((rs, i) -> new Claimed(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class), rs.getString("params"), rs.getInt("attempts")))
                .optional();
    }

    private void markDone(UUID id, String key, long bytes, int rows) {
        // WHERE status = 'RUNNING': job đã bị nhận lại bởi worker khác (khoá hết hạn) thì kết quả của lần này không ghi đè.
        jdbc.sql("""
                        UPDATE export_jobs
                           SET status = 'DONE', file_key = :key, file_bytes = :bytes, row_count = :rows, finished_at = now(),
                               expires_at = now() + make_interval(hours => :ttl), locked_until = NULL, error_code = NULL, last_error = NULL
                         WHERE id = :id AND status = 'RUNNING'""")
                .param("key", key).param("bytes", bytes).param("rows", rows).param("ttl", settings.getInt("report.export_ttl_hours")).param("id", id).update();
    }

    /** Lần thứ n lỗi thì chờ 2^n phút rồi thử lại; quá {@link #MAX_ATTEMPTS} lần (hoặc lỗi không thử lại được) thì FAILED. */
    private void markFailed(Claimed job, String errorCode, String detail, boolean permanent) {
        boolean giveUp = permanent || job.attempts() >= MAX_ATTEMPTS;
        jdbc.sql("""
                        UPDATE export_jobs
                           SET status = :status, locked_until = NULL, last_error = :detail, error_code = :code,
                               next_attempt_at = now() + make_interval(mins => :wait), finished_at = CASE WHEN :giveUp THEN now() END
                         WHERE id = :id AND status = 'RUNNING'""")
                .param("status", giveUp ? "FAILED" : "PENDING").param("detail", detail.length() > 500 ? detail.substring(0, 500) : detail)
                .param("code", giveUp ? errorCode : null).param("wait", 1 << job.attempts()).param("giveUp", giveUp).param("id", job.id()).update();
    }

    private JsonNode parse(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("params của job xuất không phải JSON", e);
        }
    }
}
