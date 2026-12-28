package com.moovpark.moovapp.learning;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.student.StudentProfiles;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Ngôn ngữ chữ của khoá nhiều ngôn ngữ (V83) mà một học sinh được phát (V84). Thứ tự: ngôn ngữ em đã chọn cho khoá (nếu khoá còn có nó), rồi ngôn ngữ app của em ({@code students.locale}) nếu khoá
 * có, rồi ngôn ngữ gốc. Kết quả {@code null} là ngôn ngữ gốc: các hàm của {@link PublishedCourses} coi null là chữ gốc.
 * <p>
 * Chỉ ĐỔI CHỮ: id bài, đáp án đúng, điểm và tiến độ giống hệt giữa các ngôn ngữ (khung bài được kiểm lúc lưu), nên đổi ngôn ngữ không làm mất gì.
 */
@Service
public class StudentLanguages {

    private final PublishedCourses published;
    private final StudentProfiles profiles;
    private final StudentEnrollments enrollments;

    StudentLanguages(PublishedCourses published, StudentProfiles profiles, StudentEnrollments enrollments) {
        this.published = published;
        this.profiles = profiles;
        this.enrollments = enrollments;
    }

    /**
     * Ngôn ngữ chữ phát cho em ở một khoá.
     *
     * @param lang ngôn ngữ để truyền cho {@link PublishedCourses} (null là chữ gốc)
     * @param code mã ngôn ngữ của chữ đang phát (ngôn ngữ gốc nếu phát chữ gốc); null nếu bản xuất bản cũ không ghi ngôn ngữ
     */
    public record Served(String lang, String code) {
    }

    /**
     * Ngôn ngữ phát cho em ở một khoá.
     *
     * @param chosen ngôn ngữ em đã chọn cho khoá ({@link StudentEnrollments.Entitlement#language()}), null nếu chưa chọn
     * @param requested ngôn ngữ app báo là đã phát cho em lúc mở bài (tuỳ chọn): chấm đúng bản em đã làm dù em vừa đổi ngôn ngữ ở máy khác; khoá không có ngôn ngữ đó thì bỏ qua
     */
    public Served served(UUID centerId, UUID studentId, UUID courseId, String chosen, String requested) {
        List<String> languages = published.languagesOf(centerId, courseId);
        if (languages.size() < 2) {
            return new Served(null, languages.isEmpty() ? null : languages.get(0));
        }
        String picked;
        if (requested != null && languages.contains(requested)) {
            picked = requested;
        } else if (chosen != null && languages.contains(chosen)) {
            picked = chosen;
        } else {
            // Chưa chọn, hay ngôn ngữ đã chọn nay khoá không còn: theo ngôn ngữ app của em nếu khoá có, không thì gốc.
            picked = profiles.localeOf(studentId);
        }
        String lang = PublishedCourses.choose(languages, PublishedCourses.preferredFor(picked));
        return new Served(lang, lang != null ? lang : languages.get(0));
    }

    /** Ngôn ngữ phát cho em ở một khoá; null là chữ gốc. */
    public String of(UUID centerId, UUID studentId, UUID courseId, String chosen) {
        return served(centerId, studentId, courseId, chosen, null).lang();
    }

    /** Như {@link #of} khi nơi gọi chưa có dòng quyền học trong tay: tra ngôn ngữ em đã chọn rồi quyết. */
    public String of(UUID centerId, UUID studentId, UUID courseId) {
        return served(centerId, studentId, courseId).lang();
    }

    /** Như {@link #served(UUID, UUID, UUID, String, String)} khi nơi gọi chưa có dòng quyền học trong tay; cần cả mã ngôn ngữ chữ đang phát (gợi ý AI viết theo nó). */
    public Served served(UUID centerId, UUID studentId, UUID courseId) {
        return served(centerId, studentId, courseId, enrollments.find(studentId, centerId, courseId).map(StudentEnrollments.Entitlement::language).orElse(null), null);
    }

    /**
     * Ngôn ngữ phát cho từng khoá của em, tính từ sườn gốc đã đọc (một lần đọc cho cả danh sách); khoá phát chữ gốc vắng trong kết quả.
     *
     * @param chosen ngôn ngữ em đã chọn theo khoá (khoá vắng là chưa chọn)
     * @param base sườn ngôn ngữ gốc của các khoá ({@link PublishedCourses#outlines})
     */
    public Map<UUID, String> forCourses(UUID studentId, Map<UUID, String> chosen, Map<UUID, PublishedCourses.Outline> base) {
        Map<UUID, String> perCourse = new HashMap<>();
        // Ngôn ngữ app chỉ hỏi khi có khoá nhiều ngôn ngữ mà em chưa chọn (hay đã chọn ngôn ngữ khoá không còn).
        String appLocale = null;
        for (Map.Entry<UUID, PublishedCourses.Outline> entry : base.entrySet()) {
            List<String> languages = entry.getValue().languages();
            if (languages.size() < 2) {
                continue;
            }
            String own = chosen.get(entry.getKey());
            String picked;
            if (own != null && languages.contains(own)) {
                picked = own;
            } else {
                if (appLocale == null) {
                    appLocale = profiles.localeOf(studentId);
                }
                picked = appLocale;
            }
            String language = PublishedCourses.choose(languages, PublishedCourses.preferredFor(picked));
            if (language != null) {
                perCourse.put(entry.getKey(), language);
            }
        }
        return perCourse;
    }

    /**
     * Sườn của nhiều khoá, mỗi khoá ở ngôn ngữ của em: MỘT câu đọc cho cả danh sách, thêm một câu nữa chỉ khi có khoá nào phát khác ngôn ngữ gốc (số câu không tăng theo số khoá).
     *
     * @param chosen ngôn ngữ em đã chọn theo khoá (khoá vắng là chưa chọn)
     */
    public Map<UUID, PublishedCourses.Outline> outlines(UUID centerId, UUID studentId, Collection<UUID> courseIds, Map<UUID, String> chosen) {
        Map<UUID, PublishedCourses.Outline> base = published.outlines(centerId, courseIds);
        if (base.isEmpty()) {
            return base;
        }
        Map<UUID, String> perCourse = forCourses(studentId, chosen, base);
        if (perCourse.isEmpty()) {
            return base;
        }
        Function<UUID, String> langOf = perCourse::get;
        Map<UUID, PublishedCourses.Outline> translated = published.outlines(centerId, perCourse.keySet(), langOf);
        Map<UUID, PublishedCourses.Outline> merged = new HashMap<>(base);
        merged.putAll(translated);
        return merged;
    }

    /** Như {@link #outlines(UUID, UUID, Collection, Map)} với ngôn ngữ đã chọn đọc từ quyền học của em ở trung tâm. */
    public Map<UUID, PublishedCourses.Outline> outlines(UUID centerId, UUID studentId, Collection<UUID> courseIds) {
        return outlines(centerId, studentId, courseIds, enrollments.languages(studentId, centerId));
    }
}
