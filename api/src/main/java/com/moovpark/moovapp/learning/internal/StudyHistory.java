package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lịch sử học theo ngày (plan GĐ2 B11, màn V2-06): mỗi dòng là một bài học của một ngày. Đọc từ {@code study_days} (một câu SELECT)
 * rồi ghép tên khoá và bài học từ bản xuất bản mới nhất (một câu SELECT cho mọi khoá, không mỗi dòng một câu), nên số câu SQL cố định.
 * Không cần "máy đang học": xem lịch sử của mình chưa phải là đang học (như {@code /progress}).
 */
@Service
class StudyHistory {

    /**
     * @param courseTitle null nếu khoá đã bị gỡ hoặc chưa còn bản xuất bản; @param lessonTitle null nếu bài học đã bị xoá
     * @param activities số bài tập làm LẦN ĐẦU hôm đó (làm lại không tăng); @param seconds thời gian app đo, tính cả làm lại
     * @param scored số bài có chấm điểm trong {@code activities} (thẻ từ, bài đọc không có điểm): mẫu số của độ đúng
     * @param points điểm các bài lần đầu, @param pointsPossible điểm tối đa của chúng; @param correct số bài chấm điểm đúng hoàn toàn ngay lần đầu
     */
    record HistoryEntry(LocalDate day, UUID courseId, String courseTitle, UUID lessonId, String lessonTitle, int activities, int scored, int seconds, int points,
                 int pointsPossible, int correct, int xp) {
    }

    /** @param truncated quá {@link #MAX_ROWS} dòng nên các ngày CŨ NHẤT bị cắt: app phải báo, không được coi là đã đủ cả khoảng */
    record HistoryPage(LocalDate from, LocalDate to, boolean truncated, List<HistoryEntry> entries) {
    }

    /** Trần số dòng của một lần hỏi: 92 ngày x vài bài học mỗi ngày là đủ; quá thì lấy các ngày mới nhất. */
    private static final int MAX_ROWS = 1_000;
    private static final int DEFAULT_DAYS = 30;

    private final StudyDays days;
    private final CenterLookup centers;
    private final PublishedCourses published;
    private final StudentLanguages languages;
    private final PlatformSettings settings;

    StudyHistory(StudyDays days, CenterLookup centers, PublishedCourses published, PlatformSettings settings, StudentLanguages languages) {
        this.languages = languages;
        this.days = days;
        this.centers = centers;
        this.published = published;
        this.settings = settings;
    }

    /**
     * @param from null là 30 ngày trước {@code to}; @param to null là hôm nay theo múi giờ trung tâm
     * @throws ApiException 400 {@code RANGE_INVALID} khi {@code from} sau {@code to} hoặc dài quá {@code learning.history_max_days}
     */
    HistoryPage page(UUID studentId, UUID centerId, LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(centers.learningSettings(centerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone());
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS - 1);
        long length = ChronoUnit.DAYS.between(start, end) + 1;
        if (length < 1 || length > settings.getInt("learning.history_max_days")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RANGE_INVALID", "Khoảng ngày không hợp lệ hoặc dài quá mức cho phép.");
        }
        // Lấy dư một dòng để biết có bị cắt không.
        List<StudyDays.Row> fetched = days.between(studentId, centerId, start, end, MAX_ROWS + 1);
        boolean truncated = fetched.size() > MAX_ROWS;
        List<StudyDays.Row> rows = truncated ? fetched.subList(0, MAX_ROWS) : fetched;
        Set<UUID> courseIds = rows.stream().map(StudyDays.Row::courseId).collect(Collectors.toSet());
        Map<UUID, PublishedCourses.Outline> outlines = courseIds.isEmpty() ? Map.of() : languages.outlines(centerId, studentId, courseIds);
        Map<UUID, String> lessonTitles = new HashMap<>();
        outlines.values().forEach(o -> o.modules().forEach(m -> m.lessons().forEach(l -> lessonTitles.put(l.id(), l.title()))));
        List<HistoryEntry> entries = rows.stream().map(r -> {
            PublishedCourses.Outline outline = outlines.get(r.courseId());
            return new HistoryEntry(r.day(), r.courseId(), outline == null ? null : outline.title(), r.lessonId(), lessonTitles.get(r.lessonId()),
                    r.activitiesDone(), r.scoredDone(), (int) Math.round(r.activeMs() / 1000.0), r.firstPoints(), r.maxPoints(), r.firstCorrect(), r.xp());
        }).toList();
        return new HistoryPage(start, end, truncated, entries);
    }
}
