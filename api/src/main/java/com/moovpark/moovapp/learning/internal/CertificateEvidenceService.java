package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.CertificateEvidence;
import com.moovpark.moovapp.platform.PlatformSettings;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.HashMap;
import java.util.Collection;
import java.util.UUID;

@Service
class CertificateEvidenceService implements CertificateEvidence {

    private final PublishedCourses published;
    private final ExamStore store;
    private final PlatformSettings settings;
    private final LearningService learning;

    CertificateEvidenceService(PublishedCourses published, ExamStore store, PlatformSettings settings, LearningService learning) {
        this.learning = learning;
        this.published = published;
        this.store = store;
        this.settings = settings;
    }

    @Override
    public Map<UUID, CertResult> certExams(Collection<UUID> studentIds, UUID centerId, UUID courseId) {
        Map<UUID, CertResult> out = new HashMap<>();
        published.outline(centerId, courseId).flatMap(outline -> outline.modules().stream().flatMap(m -> m.lessons().stream())
                .filter(l -> l.examConfig() != null && "CERT".equals(l.examConfig().role())).findFirst()).ifPresent(lesson -> {
            PublishedCourses.ExamRules rules = lesson.examConfig().rules();
            // Đề chưa đặt luật, hay luật thiếu điểm đạt (đọc ra 0: mọi lần nộp sẽ "đạt"), thì dùng điểm đạt mặc định của nền tảng, không hardcode.
            int pass = rules != null && rules.passScore() > 0 ? rules.passScore() : settings.getInt("exam.cert_pass_score");
            // Đề có luật hợp lệ: ExamPass quyết định, cùng một nơi với danh sách đề. Luật thiếu điểm đạt (dữ liệu trước khi có kiểm tra) dùng điểm đạt mặc định của nền tảng, như trên.
            boolean custom = rules != null && (rules.byCorrectCount() || rules.passScore() > 0);
            Map<UUID, ExamStore.Stats> byStudent = store.statsByStudent(studentIds, centerId, lesson.id());
            studentIds.forEach(id -> {
                ExamStore.Stats stats = byStudent.getOrDefault(id, ExamStore.Stats.NONE);
                out.put(id, new CertResult(lesson.id(), pass, stats.bestPercent(), stats.submitted(), custom ? ExamPass.passedByStats(rules, stats) : null));
            });
        });
        return out;
    }

    @Override
    public Map<UUID, LessonCount> lessons(Collection<UUID> studentIds, UUID centerId, UUID courseId) {
        Map<UUID, LessonCount> out = new HashMap<>();
        published.outline(centerId, courseId).ifPresent(outline -> {
            int total = (int) outline.modules().stream().flatMap(m -> m.lessons().stream()).filter(l -> !"EXAM".equals(l.kind()) && !l.capstone() && !l.activities().isEmpty()).count();
            learning.lessonsDone(studentIds, centerId, outline, false).forEach((id, done) -> out.put(id, new LessonCount(done, total)));
        });
        return out;
    }
}
