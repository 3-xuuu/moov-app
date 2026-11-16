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
import java.time.Instant;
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

    /** Khoá của job đã hết hạn và lần nhận khác đã tiếp quản. */
    private static final class LostClaim extends RuntimeException {
        LostClaim() {
            super("lost claim", null, false, false);
        }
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
        failPoisonJobs();
        Optional<Claimed> claimed = claim();
        if (claimed.isEmpty()) {
            return false;
        }
        Claimed job = claimed.get();
        Path temp = null;
        String key = fileKey(job.centerId(), job.id());
        boolean stored = false;
        try {
            temp = Files.createTempFile("moov-report-", ".xlsx");
            int rows = build(job, temp);
            long bytes = Files.size(temp);
            try (InputStream in = Files.newInputStream(temp)) {
                storage.putPrivate(key, in, bytes, XLSX);
            }
            stored = true;
            markDone(job, key, bytes, rows);
        } catch (LostClaim e) {
            // Khoá hết hạn và job đã thuộc về lần nhận khác: kết quả của lần này không được ghi (và cũng không đánh dấu lỗi hộ lần kia).
            log.warn("Báo cáo {} đã bị nhận lại ở lần khác, bỏ lần {}", job.id(), job.attempts());
        } catch (TooLarge e) {
            markFailed(job, "TOO_LARGE", e.getMessage(), true);
        } catch (Exception e) {
            // Không ghi nội dung báo cáo vào log lẫn vào last_error, chỉ id job và LOẠI lỗi: thông báo của JDBC hay giải mã có thể trích dữ liệu học sinh.
            log.warn("Dựng báo cáo {} lỗi (lần {}): {}", job.id(), job.attempts(), e.getClass().getSimpleName());
            markFailed(job, "FAILED", e.getClass().getSimpleName(), false);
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

        // Một mốc thời gian cho cả file: bộ lọc ACTIVE và EXPIRED không trôi giữa các trang khi có dòng hết hạn lúc đang dựng. Quét bằng con
        // trỏ (không OFFSET) nên thêm dòng giữa chừng cũng không làm bỏ sót hay lặp.
        Instant asOf = Instant.now();
        int max = settings.getInt("report.max_export_rows");
        long total = enrollments.count(job.centerId(), courseId, filter, asOf);
        if (total > max) {
            throw new TooLarge(total, max);
        }
        Map<UUID, Map<UUID, String>> lessonTitles = new HashMap<>();
        int[] count = {0};
        // Lượt 1: sheet học sinh. Lượt 2: sheet đề thi, chỉ đọc thêm liên hệ của những dòng có lần thi đã nộp. Mỗi lượt ghi thẳng từng trang
        // vào file, không giữ danh sách nào lớn theo cỡ báo cáo.
        Consumer<Consumer<ReportService.StudentRow>> students = sink -> scan(job, courseId, filter, asOf, items -> {
            List<ReportService.StudentRow> rows = reports.rows(job.centerId(), items);
            rows.forEach(sink);
            count[0] += rows.size();
        });
        int[] examCount = {0};
        Consumer<Consumer<ExportWriter.ExamRow>> exams = sink -> scan(job, courseId, filter, asOf, items -> {
            for (ExportWriter.ExamRow row : examRows(job.centerId(), items, lessonTitles)) {
                // Sheet Excel tối đa ~1 triệu dòng, và báo cáo có trần dòng: cùng trần với sheet học sinh.
                if (++examCount[0] > max) {
                    throw new TooLarge(examCount[0], max);
                }
                sink.accept(row);
            }
        });
        try (OutputStream out = Files.newOutputStream(temp)) {
            writer.write(out, zone, students, exams);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        return count[0];
    }

    /** Lật từng trang quyền học bằng con trỏ; mỗi trang gia hạn khoá job (nhịp sống) để job chạy lâu không bị nhận lại. */
    private void scan(Claimed job, UUID courseId, String filter, Instant asOf, Consumer<List<StudentEnrollments.ReportRow>> page) {
        UUID afterStudent = null;
        UUID afterCourse = null;
        while (true) {
            List<StudentEnrollments.ReportRow> items = enrollments.scan(job.centerId(), courseId, filter, asOf, afterStudent, afterCourse, PAGE);
            if (items.isEmpty()) {
                return;
            }
            heartbeat(job);
            page.accept(items);
            if (items.size() < PAGE) {
                return;
            }
            StudentEnrollments.ReportRow last = items.get(items.size() - 1);
            afterStudent = last.studentId();
            afterCourse = last.courseId();
        }
    }

    /**
     * Các dòng đề thi của một trang: chỉ những (học sinh, khoá) có lần thi đã nộp. Khoá theo CẶP (học sinh, khoá): một học sinh có hai khoá
     * trong cùng trang phải ra đúng tên khoá của từng lần thi.
     */
    private List<ExportWriter.ExamRow> examRows(UUID centerId, List<StudentEnrollments.ReportRow> items, Map<UUID, Map<UUID, String>> lessonTitles) {
        Map<UUID, Set<UUID>> studentsByCourse = new HashMap<>();
        items.forEach(item -> studentsByCourse.computeIfAbsent(item.courseId(), k -> new LinkedHashSet<>()).add(item.studentId()));
        List<StudentReports.ExamAttempt> attempts = new ArrayList<>();
        studentsByCourse.forEach((courseId, students) -> attempts.addAll(studentReports.submittedExams(centerId, students, courseId)));
        if (attempts.isEmpty()) {
            return List.of();
        }
        Set<StudentReports.StudentCourse> withExam = new LinkedHashSet<>();
        attempts.forEach(a -> withExam.add(new StudentReports.StudentCourse(a.studentId(), a.courseId())));
        Map<StudentReports.StudentCourse, ReportService.StudentRow> rowOf = new HashMap<>();
        reports.rows(centerId, items.stream().filter(i -> withExam.contains(new StudentReports.StudentCourse(i.studentId(), i.courseId()))).toList())
                .forEach(r -> rowOf.put(new StudentReports.StudentCourse(r.studentId(), r.courseId()), r));
        List<ExportWriter.ExamRow> out = new ArrayList<>();
        for (StudentReports.ExamAttempt attempt : attempts) {
            ReportService.StudentRow row = rowOf.get(new StudentReports.StudentCourse(attempt.studentId(), attempt.courseId()));
            Map<UUID, String> titles = lessonTitles.computeIfAbsent(attempt.courseId(), id -> {
                Map<UUID, String> map = new HashMap<>();
                published.outline(centerId, id).ifPresent(outline -> outline.modules().forEach(m -> m.lessons().forEach(l -> map.put(l.id(), l.title()))));
                return map;
            });
            ExportWriter.examRows(attempt, row.contact(), row.nickname(), row.courseTitle(), titles.getOrDefault(attempt.lessonId(), ""), out);
        }
        return out;
    }

    /** Gia hạn khoá 10 phút. 0 dòng nghĩa là lần nhận này không còn là của mình (đã bị nhận lại): dừng ngay, đừng dựng tiếp trên CPU ít ỏi. */
    private void heartbeat(Claimed job) {
        int renewed = jdbc.sql("UPDATE export_jobs SET locked_until = now() + interval '10 minutes' WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts")
                .param("id", job.id()).param("attempts", job.attempts()).update();
        if (renewed == 0) {
            throw new LostClaim();
        }
    }

    /**
     * Job RUNNING mà khoá đã hết hạn và đã đủ số lần thử: worker chết giữa chừng (hết RAM, bị kill) mà không kịp ghi lỗi. Cho FAILED thay vì
     * nhận lại mãi: một báo cáo làm sập api mỗi 10 phút, và nó còn giữ chỗ {@code ux_export_jobs_active} nên trung tâm không yêu cầu được nữa.
     */
    private void failPoisonJobs() {
        record Poisoned(UUID id, UUID centerId) {
        }
        List<Poisoned> poisoned = jdbc.sql("""
                        UPDATE export_jobs
                           SET status = 'FAILED', error_code = 'FAILED', last_error = 'WorkerStopped', locked_until = NULL, finished_at = now()
                         WHERE status = 'RUNNING' AND locked_until < now() AND attempts >= :max
                        RETURNING id, center_id""")
                .param("max", MAX_ATTEMPTS).query((rs, i) -> new Poisoned(rs.getObject("id", UUID.class), rs.getObject("center_id", UUID.class))).list();
        // Worker chết có thể đã tải file lên trước khi ghi DONE. Key suy ra từ id job nên xoá được mà không phải duyệt bucket;
        // các đường lỗi khác tự xoá file (runOnce), lần thử lại thì ghi đè cùng key.
        poisoned.forEach(job -> deleteQuietly(fileKey(job.centerId(), job.id())));
    }

    /** Key duy nhất của file báo cáo một job: mọi lần thử ghi đè cùng chỗ, và xoá được chỉ từ id job. */
    static String fileKey(UUID centerId, UUID jobId) {
        return "reports/" + centerId + "/" + jobId + ".xlsx";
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

    private void markDone(Claimed job, String key, long bytes, int rows) {
        // WHERE status = 'RUNNING' AND attempts = lần nhận của mình: job đã bị nhận lại bởi worker khác (khoá hết hạn) thì kết quả của lần này
        // không ghi đè.
        int updated = jdbc.sql("""
                        UPDATE export_jobs
                           SET status = 'DONE', file_key = :key, file_bytes = :bytes, row_count = :rows, finished_at = now(),
                               expires_at = now() + make_interval(hours => :ttl), locked_until = NULL, error_code = NULL, last_error = NULL
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("key", key).param("bytes", bytes).param("rows", rows).param("ttl", settings.getInt("report.export_ttl_hours")).param("id", job.id())
                .param("attempts", job.attempts()).update();
        if (updated == 0) {
            throw new LostClaim();
        }
    }

    /** Lần thứ n lỗi thì chờ 2^n phút rồi thử lại; quá {@link #MAX_ATTEMPTS} lần (hoặc lỗi không thử lại được) thì FAILED. */
    private void markFailed(Claimed job, String errorCode, String detail, boolean permanent) {
        boolean giveUp = permanent || job.attempts() >= MAX_ATTEMPTS;
        jdbc.sql("""
                        UPDATE export_jobs
                           SET status = :status, locked_until = NULL, last_error = :detail, error_code = :code,
                               next_attempt_at = now() + make_interval(mins => :wait), finished_at = CASE WHEN :giveUp THEN now() END
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("attempts", job.attempts()).param("status", giveUp ? "FAILED" : "PENDING").param("detail", detail.length() > 500 ? detail.substring(0, 500) : detail)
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
