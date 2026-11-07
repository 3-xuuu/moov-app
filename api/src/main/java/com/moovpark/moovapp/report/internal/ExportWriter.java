package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.learning.StudentReports;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.Worksheet;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;

/**
 * Dựng file Excel báo cáo học sinh: sheet "Học sinh" (một dòng cho mỗi học sinh ở một khoá) và sheet "Đề thi theo phần" (điểm từng phần của
 * mọi lần thi đã nộp). Mọi ô là chuỗi hoặc số, KHÔNG BAO GIỜ công thức: tên khoá hay nhãn lớp do giáo viên đặt có thể bắt đầu bằng '='.
 * Giờ hiển thị theo múi giờ của trung tâm. Liên hệ chỉ ở dạng che.
 */
@Component
class ExportWriter {

    /** Một dòng của sheet đề thi theo phần. */
    record ExamRow(String contact, String nickname, String courseTitle, String lessonTitle, Instant submittedAt, boolean autoSubmitted,
                   String section, int pointsEarned, int pointsPossible, int ungradedAnswers) {
    }

    private static final String[] STUDENT_HEADERS = {"Liên hệ", "Biệt danh", "Lớp", "Khoá học", "Hạn", "Trạng thái", "Lần học cuối", "Bài đã làm", "Tổng bài",
            "Tiến độ (%)", "XP", "Chuỗi ngày", "Chuỗi dài nhất"};
    private static final String[] EXAM_HEADERS = {"Liên hệ", "Biệt danh", "Khoá học", "Bài thi", "Nộp lúc", "Tự nộp", "Phần", "Điểm", "Tổng điểm phần", "Bài viết chờ xem"};
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    // Số dòng ghi trước khi đẩy xuống file: giữ bộ nhớ không tăng theo cỡ báo cáo.
    private static final int FLUSH_EVERY = 500;

    /**
     * Ghi workbook ra {@code out}. Cả hai sheet đều là NGUỒN GỌI LẠI: người gọi lật trang và đưa từng dòng vào hàm nhận, nên không có danh sách
     * nào giữ cả báo cáo trong bộ nhớ (xem {@code ExportProcessor}). Sheet học sinh phải xong trước khi mở sheet đề thi (fastexcel ghi tuần tự
     * từng sheet), nên người gọi quét dữ liệu hai lượt.
     */
    void write(OutputStream out, ZoneId zone, Consumer<Consumer<ReportService.StudentRow>> studentRows, Consumer<Consumer<ExamRow>> examRows) throws IOException {
        try (Workbook workbook = new Workbook(out, "Moov App", "1.0")) {
            Worksheet students = workbook.newWorksheet("Học sinh");
            header(students, STUDENT_HEADERS);
            int[] row = {1};
            studentRows.accept(s -> {
                students.value(row[0], 0, s.contact());
                students.value(row[0], 1, nullToEmpty(s.nickname()));
                students.value(row[0], 2, nullToEmpty(s.classLabel()));
                students.value(row[0], 3, s.courseTitle());
                students.value(row[0], 4, time(s.accessEnd(), zone));
                students.value(row[0], 5, s.expired() ? "Hết hạn" : "Còn hạn");
                students.value(row[0], 6, time(s.lastActivityAt(), zone));
                students.value(row[0], 7, s.activitiesDone());
                students.value(row[0], 8, s.activitiesTotal());
                students.value(row[0], 9, s.activitiesTotal() == 0 ? 0 : s.activitiesDone() * 100 / s.activitiesTotal());
                students.value(row[0], 10, s.xp());
                students.value(row[0], 11, s.streak());
                students.value(row[0], 12, s.streakBest());
                row[0]++;
                flushEvery(students, row[0]);
            });
            students.finish();

            Worksheet exams = workbook.newWorksheet("Đề thi theo phần");
            header(exams, EXAM_HEADERS);
            int[] r = {1};
            examRows.accept(exam -> {
                exams.value(r[0], 0, exam.contact());
                exams.value(r[0], 1, nullToEmpty(exam.nickname()));
                exams.value(r[0], 2, exam.courseTitle());
                exams.value(r[0], 3, exam.lessonTitle());
                exams.value(r[0], 4, time(exam.submittedAt(), zone));
                exams.value(r[0], 5, exam.autoSubmitted() ? "Có" : "Không");
                exams.value(r[0], 6, exam.section() == null ? "Chung" : exam.section());
                exams.value(r[0], 7, exam.pointsEarned());
                exams.value(r[0], 8, exam.pointsPossible());
                exams.value(r[0], 9, exam.ungradedAnswers());
                r[0]++;
                flushEvery(exams, r[0]);
            });
        }
    }

    private static void flushEvery(Worksheet sheet, int row) {
        if (row % FLUSH_EVERY == 0) {
            try {
                sheet.flush();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    /** Một dòng cho mỗi phần của một lần thi đã nộp. */
    static void examRows(StudentReports.ExamAttempt attempt, String contact, String nickname, String courseTitle, String lessonTitle, List<ExamRow> out) {
        if (attempt.sections() == null) {
            return;
        }
        attempt.sections().forEach(section -> out.add(new ExamRow(contact, nickname, courseTitle, lessonTitle, attempt.submittedAt(), attempt.autoSubmitted(),
                section.hasNonNull("name") ? section.get("name").asText() : null, section.path("pointsEarned").asInt(), section.path("pointsPossible").asInt(),
                section.path("ungradedAnswers").asInt())));
    }

    private static void header(Worksheet sheet, String[] headers) {
        for (int c = 0; c < headers.length; c++) {
            sheet.value(0, c, headers[c]);
            sheet.style(0, c).bold().set();
        }
    }

    private static String time(Instant instant, ZoneId zone) {
        return instant == null ? "" : TIME.format(instant.atZone(zone));
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
