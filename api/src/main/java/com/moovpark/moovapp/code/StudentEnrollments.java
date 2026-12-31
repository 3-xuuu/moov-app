package com.moovpark.moovapp.code;

import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.student.StudentProfiles;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Quyền học của học sinh ở một trung tâm, cho module phục vụ app học (bảng {@code enrollments} thuộc module {@code code}).
 * Quyền học sinh có là do mã đã kích hoạt: một dòng cho mỗi (học sinh, trung tâm, khoá), có hạn {@code accessEnd}.
 */
@Service
public class StudentEnrollments {

    /**
     * @param accessEnd hết hạn lúc này; từ lúc đó học sinh không học được nữa nhưng tiến độ vẫn giữ
     * @param language ngôn ngữ học sinh đã chọn cho khoá (V84); null là chưa chọn
     * @param aiBuddyIncluded khoá kèm AI Buddy (V113, K4c): gợi ý, tìm lỗi mã và Buddy của khoá không trừ Kim cương; @param aiBuddyDailyCap trần ngày riêng của quyền học, null là theo setting
     */
    public record Entitlement(UUID courseId, Instant accessStart, Instant accessEnd, String language, boolean aiBuddyIncluded, Integer aiBuddyDailyCap) {

        public boolean activeAt(Instant now) {
            return accessEnd.isAfter(now);
        }
    }

    /**
     * Một trung tâm mà học sinh có khoá học.
     *
     * @param activeCourses số khoá còn hạn
     * @param accessEnd hạn xa nhất trong các khoá của trung tâm này
     */
    public record CenterEnrollment(UUID centerId, int activeCourses, Instant accessEnd) {
    }

    /**
     * Một dòng báo cáo: quyền học của một học sinh ở một khoá.
     *
     * @param classLabel nhãn của lô mã kích hoạt gần nhất của học sinh cho khoá này (thường là tên lớp giáo viên đặt khi tạo lô); null nếu không có
     */
    public record ReportRow(UUID studentId, UUID courseId, Instant accessStart, Instant accessEnd, String classLabel) {
    }

    public record ReportPage(List<ReportRow> items, long total) {
    }

    /**
     * Khoá em đang có và chưa tới lúc gia hạn: không mua thêm, không kích hoạt thêm mã của khoá này được.
     *
     * @param renewFrom từ lúc này thì gia hạn được
     */
    public record Held(UUID courseId, Instant accessEnd, Instant renewFrom) {
    }

    /** Lọc theo hạn: {@code ALL}, {@code ACTIVE} (còn hạn) hoặc {@code EXPIRED} (hết hạn). */
    public static final String ALL = "ALL";
    public static final String ACTIVE = "ACTIVE";
    public static final String EXPIRED = "EXPIRED";

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final CourseCatalog catalog;
    private final StudentProfiles profiles;

    StudentEnrollments(JdbcClient jdbc, PlatformSettings settings, CourseCatalog catalog, StudentProfiles profiles) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.catalog = catalog;
        this.profiles = profiles;
    }

    /**
     * Tên khoá như MỘT học sinh đọc trong app ({@link CourseCatalog.Localized#studentLocale}), cho màn kích hoạt, màn phụ huynh và chuông. Số câu SELECT không tăng theo số khoá.
     * Id không tồn tại thì vắng. Chỗ phải giữ tên gốc (chứng chỉ, sổ, đơn, báo cáo) dùng {@code CourseCatalog.titles(ids)}.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> courseTitles(UUID studentId, UUID centerId, Collection<UUID> courseIds) {
        Map<UUID, String> titles = new java.util.HashMap<>();
        if (courseIds.isEmpty()) {
            return titles;
        }
        Map<UUID, String> chosen = languages(studentId, centerId);
        String appLocale = profiles.localeOf(studentId);
        catalog.publishedTexts(courseIds).forEach((id, course) -> titles.put(id, course.title(course.studentLocale(chosen.get(id), appLocale))));
        return titles;
    }

    /**
     * Số mã có trả tiền em đã kích hoạt, ở MỌI trung tâm. Lượt AI miễn phí của em tính theo số này. Lô giá 0 credit không tính, trừ mã của đơn mua ở trung tâm
     * bán lẻ của Moov: phụ huynh trả thẳng cho Moov nên lô ghi 0 credit; mã học thử thì không ai trả.
     */
    @Transactional(readOnly = true)
    public int paidCodes(UUID studentId) {
        return jdbc.sql("""
                        SELECT count(*) FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                         WHERE c.activated_by = :student AND c.status = 'ACTIVATED'
                           AND (b.credit_per_code > 0 OR (b.source_ref LIKE 'shop-order:%' AND NOT b.trial))""")
                .param("student", studentId).query(Integer.class).single();
    }

    /**
     * Các khoá em đang có mà còn hạn dài hơn cửa sổ gia hạn. Cửa sổ là mốc nhắc sớm nhất của {@code enrollment.expiry_reminder_days} (7 ngày): thư nhắc
     * mời nhập mã gia hạn, nên ai nhận được thư thì phải gia hạn được. Quyền học thử (V166) không tính: học thử xong thấy hợp là mua ngay được.
     */
    @Transactional(readOnly = true)
    public List<Held> held(UUID studentId, UUID centerId) {
        return held(studentId, centerId, false);
    }

    private List<Held> held(UUID studentId, UUID centerId, boolean withTrials) {
        // Danh sách giảm dần, ít nhất một mốc (SettingValidator.reminderDays).
        int renewDays = settings.get("enrollment.expiry_reminder_days").get(0).intValue();
        return jdbc.sql("""
                        SELECT course_id, access_end FROM enrollments
                         WHERE student_id = :student AND center_id = :center AND access_end > now() + make_interval(days => :days) AND (:trials OR NOT trial)""")
                .param("student", studentId).param("center", centerId).param("days", renewDays).param("trials", withTrials)
                .query((rs, i) -> {
                    Instant end = rs.getObject("access_end", OffsetDateTime.class).toInstant();
                    return new Held(rs.getObject("course_id", UUID.class), end, end.minus(Duration.ofDays(renewDays)));
                })
                .list();
    }

    /**
     * Chặn mua hay kích hoạt thứ em đã có. Gói nhiều khoá (Combo) chỉ bị chặn khi em có ĐỦ mọi khoá của gói: còn một khoá chưa có thì gói vẫn mở thêm được.
     *
     * @throws ApiException 409 {@code COURSE_ALREADY_OWNED}, kèm {@code details} {{@code courseTitle}, {@code currentEnd}, {@code renewFrom}} của khoá tới hạn sớm nhất
     */
    @Transactional(readOnly = true)
    public void requireNotHeld(UUID studentId, UUID centerId, List<UUID> courseIds) {
        requireNotHeld(studentId, centerId, courseIds, false);
    }

    /** @param trialCode mã sắp kích hoạt là mã học thử: đang học thử thì không cộng thêm lượt học thử nữa, nên quyền học thử cũng tính là đã có */
    @Transactional(readOnly = true)
    public void requireNotHeld(UUID studentId, UUID centerId, List<UUID> courseIds, boolean trialCode) {
        Map<UUID, Held> held = held(studentId, centerId, trialCode).stream().collect(Collectors.toMap(Held::courseId, h -> h));
        if (!held.keySet().containsAll(courseIds)) {
            return;
        }
        Held first = courseIds.stream().map(held::get).min(Comparator.comparing(Held::accessEnd)).orElseThrow();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("courseTitle", courseTitles(studentId, centerId, List.of(first.courseId())).get(first.courseId()));
        details.put("currentEnd", first.accessEnd());
        details.put("renewFrom", first.renewFrom());
        throw new ApiException(HttpStatus.CONFLICT, "COURSE_ALREADY_OWNED", "Tài khoản này đã có khoá học và còn hạn.", details);
    }

    /** Mọi khoá học sinh có quyền ở trung tâm này, kể cả đã hết hạn (người gọi tự xét {@link Entitlement#activeAt}). */
    @Transactional(readOnly = true)
    public List<Entitlement> list(UUID studentId, UUID centerId) {
        return jdbc.sql("""
                        SELECT course_id, access_start, access_end, language, ai_buddy_included, ai_buddy_daily_cap FROM enrollments
                         WHERE student_id = :student AND center_id = :center ORDER BY access_end DESC LIMIT 100""")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> entitlement(rs))
                .list();
    }

    /**
     * Các trung tâm mà từng em trong danh sách có quyền học (kể cả hết hạn), một câu SELECT cho cả danh sách: job báo cáo tuần (B16) duyệt từng
     * trang học sinh mà không hỏi từng em một. Em chưa kích hoạt khoá nào vắng trong kết quả.
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<UUID>> centerIdsOf(Collection<UUID> studentIds) {
        Map<UUID, List<UUID>> out = new java.util.LinkedHashMap<>();
        if (studentIds.isEmpty()) {
            return out;
        }
        jdbc.sql("SELECT DISTINCT student_id, center_id FROM enrollments WHERE student_id IN (:ids) ORDER BY student_id, center_id").param("ids", studentIds)
                .query((rs, i) -> out.computeIfAbsent(rs.getObject("student_id", UUID.class), k -> new java.util.ArrayList<>()).add(rs.getObject("center_id", UUID.class))).list();
        return out;
    }

    /**
     * Một em đang học một khoá ở một trung tâm. {@code id} là id dòng quyền học: con trỏ quét keyset của {@link #activeLearners}.
     *
     * @param language ngôn ngữ em đã chọn cho khoá, null nếu chưa chọn
     */
    public record Learner(UUID id, UUID studentId, UUID centerId, String language) {
    }

    /**
     * Những em còn hạn học khoá này ở MỌI trung tâm (khoá kho Moov được nhiều trung tâm dạy), theo id dòng quyền học tăng dần, quét keyset
     * bằng {@code afterId} (null là trang đầu): job báo nội dung mới (B15) đọc từng trang nhỏ, không offset, không nạp cả khoá vào RAM.
     *
     * @param startedBefore chỉ em bắt đầu quyền học trước mốc này: em kích hoạt sau khi bản mới được xuất bản chưa từng thiếu gì
     */
    @Transactional(readOnly = true)
    public List<Learner> activeLearners(UUID courseId, Instant startedBefore, UUID afterId, int limit) {
        return jdbc.sql("""
                        SELECT id, student_id, center_id, language FROM enrollments
                         WHERE course_id = :course AND access_end > now() AND access_start < :before AND (CAST(:after AS uuid) IS NULL OR id > :after)
                         ORDER BY id LIMIT :limit""")
                .param("course", courseId).param("before", OffsetDateTime.ofInstant(startedBefore, java.time.ZoneOffset.UTC)).param("after", afterId).param("limit", limit)
                .query((rs, i) -> new Learner(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class), rs.getString("language")))
                .list();
    }

    /**
     * Mọi trung tâm học sinh từng kích hoạt khoá, hạn xa nhất trước: cho menu chuyển trung tâm. Chỉ dòng của chính học sinh;
     * tối đa 50 trung tâm (một em học ở vài trung tâm là nhiều).
     */
    @Transactional(readOnly = true)
    public List<CenterEnrollment> centers(UUID studentId) {
        return jdbc.sql("""
                        SELECT center_id, count(*) FILTER (WHERE access_end > now()) AS active_courses, max(access_end) AS access_end
                          FROM enrollments WHERE student_id = :student
                         GROUP BY center_id ORDER BY max(access_end) DESC LIMIT 50""")
                .param("student", studentId)
                .query((rs, i) -> new CenterEnrollment(rs.getObject("center_id", UUID.class), rs.getInt("active_courses"),
                        rs.getObject("access_end", OffsetDateTime.class).toInstant()))
                .list();
    }

    /**
     * Mọi quyền học của trung tâm (báo cáo giáo viên), hạn xa nhất trước, phân trang. Chỉ đọc dòng của chính trung tâm này; dùng
     * {@code ix_enrollments_center}. Nhãn lớp lấy bằng một truy vấn con trên mã đã kích hoạt, nên số câu SELECT không tăng theo số dòng.
     *
     * @param courseId null là mọi khoá
     * @param status {@link #ALL}, {@link #ACTIVE} hoặc {@link #EXPIRED}
     */
    @Transactional(readOnly = true)
    public ReportPage page(UUID centerId, UUID courseId, String status, int limit, int offset) {
        String where = " WHERE e.center_id = :center AND (CAST(:course AS uuid) IS NULL OR e.course_id = :course)"
                + " AND (:status = 'ALL' OR (:status = 'ACTIVE' AND e.access_end > now()) OR (:status = 'EXPIRED' AND e.access_end <= now()))";
        long total = jdbc.sql("SELECT count(*) FROM enrollments e" + where)
                .param("center", centerId).param("course", courseId).param("status", status).query(Long.class).single();
        List<ReportRow> items = jdbc.sql("""
                        SELECT e.student_id, e.course_id, e.access_start, e.access_end,
                               (SELECT b.label FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                                 WHERE c.activated_by = e.student_id AND c.center_id = e.center_id AND b.course_id = e.course_id AND c.status = 'ACTIVATED'
                                 ORDER BY c.activated_at DESC LIMIT 1) AS class_label
                          FROM enrollments e""" + where + " ORDER BY e.access_end DESC, e.student_id, e.course_id LIMIT :limit OFFSET :offset")
                .param("center", centerId).param("course", courseId).param("status", status).param("limit", limit).param("offset", offset)
                .query((rs, i) -> new ReportRow(rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class),
                        rs.getObject("access_start", OffsetDateTime.class).toInstant(), rs.getObject("access_end", OffsetDateTime.class).toInstant(),
                        rs.getString("class_label")))
                .list();
        return new ReportPage(items, total);
    }

    /** @param students số học sinh còn hạn của khoá ở trung tâm này */
    public record CourseSize(UUID courseId, long students) {
    }

    /** @param learning học sinh còn ít nhất một khoá trong hạn; @param newcomers học sinh lần đầu có khoá ở trung tâm này từ mốc {@code since} */
    public record LearnerCounts(long learning, long newcomers) {
    }

    /** Học sinh đang học và học sinh mới của một trung tâm (Tổng quan quản trị). Một câu SELECT, lọc theo {@code ix_enrollments_center}. */
    @Transactional(readOnly = true)
    public LearnerCounts learnerCounts(UUID centerId, Instant now, Instant since) {
        return jdbc.sql("""
                        SELECT count(DISTINCT student_id) FILTER (WHERE access_end > :now) AS learning,
                               (SELECT count(*) FROM (SELECT student_id FROM enrollments WHERE center_id = :center
                                                       GROUP BY student_id HAVING min(created_at) >= :since) n) AS newcomers
                          FROM enrollments WHERE center_id = :center""")
                .param("center", centerId).param("now", utc(now)).param("since", utc(since))
                .query((rs, i) -> new LearnerCounts(rs.getLong("learning"), rs.getLong("newcomers")))
                .single();
    }

    /** Các khoá nhiều học sinh còn hạn nhất của trung tâm, nhiều trước (hoà thì theo id khoá cho ổn định). */
    @Transactional(readOnly = true)
    public List<CourseSize> topCourses(UUID centerId, Instant now, int limit) {
        return jdbc.sql("""
                        SELECT course_id, count(DISTINCT student_id) AS students FROM enrollments
                         WHERE center_id = :center AND access_end > :now
                         GROUP BY course_id ORDER BY students DESC, course_id LIMIT :limit""")
                .param("center", centerId).param("now", utc(now)).param("limit", limit)
                .query((rs, i) -> new CourseSize(rs.getObject("course_id", UUID.class), rs.getLong("students")))
                .list();
    }

    /** Học sinh còn hạn của một khoá ở trung tâm này, tối đa {@code limit} (tính tiến độ trung bình). */
    @Transactional(readOnly = true)
    public List<UUID> activeStudents(UUID centerId, UUID courseId, Instant now, int limit) {
        return jdbc.sql("""
                        SELECT DISTINCT student_id FROM enrollments
                         WHERE center_id = :center AND course_id = :course AND access_end > :now LIMIT :limit""")
                .param("center", centerId).param("course", courseId).param("now", utc(now)).param("limit", limit)
                .query((rs, i) -> rs.getObject("student_id", UUID.class))
                .list();
    }

    /**
     * Người nhận thông báo tự soạn (V187): học sinh còn hạn ở CHÍNH trung tâm này (khoá kho Moov thì không lấy em học khoá đó ở trung tâm
     * khác), mỗi em một lần dù có nhiều quyền học. Theo id học sinh tăng dần, quét keyset. Gồm cả hồ sơ phụ huynh đã khoá: người gọi lọc bằng
     * {@code student.StudentProfiles#unlocked}.
     *
     * @param courseId null là mọi khoá
     * @param afterStudentId con trỏ: em cuối của trang trước, null là trang đầu
     */
    @Transactional(readOnly = true)
    public List<UUID> activeStudents(UUID centerId, UUID courseId, UUID afterStudentId, int limit) {
        return jdbc.sql("""
                        SELECT DISTINCT student_id FROM enrollments
                         WHERE center_id = :center AND access_end > now() AND (CAST(:course AS uuid) IS NULL OR course_id = :course)
                           AND (CAST(:after AS uuid) IS NULL OR student_id > :after)
                         ORDER BY student_id LIMIT :limit""")
                .param("center", centerId).param("course", courseId).param("after", afterStudentId).param("limit", limit)
                .query((rs, i) -> rs.getObject("student_id", UUID.class))
                .list();
    }

    /**
     * Số quyền học khớp bộ lọc tại thời điểm {@code asOf} (xuất báo cáo dùng MỘT {@code asOf} cho cả file, để bộ lọc ACTIVE và EXPIRED không
     * trôi giữa các trang). Tách khỏi {@link #scan} để file lớn chỉ đếm một lần.
     */
    @Transactional(readOnly = true)
    public long count(UUID centerId, UUID courseId, String status, Instant asOf) {
        return jdbc.sql("SELECT count(*) FROM enrollments e WHERE e.center_id = :center AND (CAST(:course AS uuid) IS NULL OR e.course_id = :course)"
                        + " AND (:status = 'ALL' OR (:status = 'ACTIVE' AND e.access_end > :asOf) OR (:status = 'EXPIRED' AND e.access_end <= :asOf))")
                .param("center", centerId).param("course", courseId).param("status", status).param("asOf", utc(asOf)).query(Long.class).single();
    }

    /**
     * Quét quyền học theo khoá chính (học sinh, khoá) bằng con trỏ, không dùng OFFSET: thêm hay hết hạn dòng giữa chừng không làm bỏ sót hay
     * lặp dòng. Dùng cho xuất báo cáo; danh sách phân trang cho giao diện vẫn là {@link #page}.
     *
     * @param afterStudent con trỏ: dòng cuối của trang trước (null cho trang đầu); {@code afterCourse} đi cùng
     */
    @Transactional(readOnly = true)
    public List<ReportRow> scan(UUID centerId, UUID courseId, String status, Instant asOf, UUID afterStudent, UUID afterCourse, int limit) {
        return jdbc.sql("""
                        SELECT e.student_id, e.course_id, e.access_start, e.access_end,
                               (SELECT b.label FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                                 WHERE c.activated_by = e.student_id AND c.center_id = e.center_id AND b.course_id = e.course_id AND c.status = 'ACTIVATED'
                                 ORDER BY c.activated_at DESC LIMIT 1) AS class_label
                          FROM enrollments e
                         WHERE e.center_id = :center AND (CAST(:course AS uuid) IS NULL OR e.course_id = :course)
                           AND (:status = 'ALL' OR (:status = 'ACTIVE' AND e.access_end > :asOf) OR (:status = 'EXPIRED' AND e.access_end <= :asOf))
                           AND (CAST(:afterStudent AS uuid) IS NULL OR (e.student_id, e.course_id) > (CAST(:afterStudent AS uuid), CAST(:afterCourse AS uuid)))
                         ORDER BY e.student_id, e.course_id LIMIT :limit""")
                .param("center", centerId).param("course", courseId).param("status", status).param("asOf", utc(asOf))
                .param("afterStudent", afterStudent).param("afterCourse", afterCourse).param("limit", limit)
                .query((rs, i) -> new ReportRow(rs.getObject("student_id", UUID.class), rs.getObject("course_id", UUID.class),
                        rs.getObject("access_start", OffsetDateTime.class).toInstant(), rs.getObject("access_end", OffsetDateTime.class).toInstant(),
                        rs.getString("class_label")))
                .list();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
    }

    /** Rỗng nếu học sinh chưa từng kích hoạt khoá này ở trung tâm này. Khoá của trung tâm khác cũng rỗng. */
    @Transactional(readOnly = true)
    public Optional<Entitlement> find(UUID studentId, UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT course_id, access_start, access_end, language, ai_buddy_included, ai_buddy_daily_cap FROM enrollments
                         WHERE student_id = :student AND center_id = :center AND course_id = :course""")
                .param("student", studentId).param("center", centerId).param("course", courseId)
                .query((rs, i) -> entitlement(rs))
                .optional();
    }

    private static Entitlement entitlement(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Entitlement(rs.getObject("course_id", UUID.class), rs.getObject("access_start", OffsetDateTime.class).toInstant(),
                rs.getObject("access_end", OffsetDateTime.class).toInstant(), rs.getString("language"),
                rs.getBoolean("ai_buddy_included"), (Integer) rs.getObject("ai_buddy_daily_cap"));
    }

    /**
     * Ngôn ngữ đã chọn của từng khoá của em ở trung tâm này (chỉ khoá đã chọn), cho nơi chỉ có danh sách id khoá: một câu SELECT, không hỏi từng khoá.
     */
    @Transactional(readOnly = true)
    public Map<UUID, String> languages(UUID studentId, UUID centerId) {
        Map<UUID, String> out = new java.util.HashMap<>();
        jdbc.sql("SELECT course_id, language FROM enrollments WHERE student_id = :student AND center_id = :center AND language IS NOT NULL")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> out.put(rs.getObject("course_id", UUID.class), rs.getString("language"))).list();
        return out;
    }

    /**
     * Ghi ngôn ngữ học sinh chọn cho khoá (một câu UPDATE, chỉ dòng của chính em ở trung tâm này). Không đụng mã, hạn hay tiến độ. Người gọi tự kiểm khoá có ngôn ngữ đó.
     *
     * @return false nếu em chưa từng kích hoạt khoá này ở trung tâm này
     */
    @Transactional
    public boolean setLanguage(UUID studentId, UUID centerId, UUID courseId, String language) {
        return jdbc.sql("UPDATE enrollments SET language = :language WHERE student_id = :student AND center_id = :center AND course_id = :course")
                .param("language", language).param("student", studentId).param("center", centerId).param("course", courseId).update() > 0;
    }
}
