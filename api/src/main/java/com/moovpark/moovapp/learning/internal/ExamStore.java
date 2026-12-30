package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Bảng {@code exam_attempts} (plan mục 4.9): các bước ghi ngắn của một lần thi, mỗi bước một transaction. Giờ luôn lấy từ đồng hồ
 * của DB ({@code clock_timestamp()}), không từ Java hay client: hai instance api lệch giờ nhau vẫn thấy cùng một deadline.
 *
 * <p>{@link #finalizeAttempt} khoá dòng rồi chấm và ghi kết quả trong CÙNG transaction. Không có lời gọi mạng nào trong đó (chấm
 * chỉ tính trên snapshot đã cache), nên giữ khoá dòng không nguy hiểm; lưu nháp đang chờ khoá sẽ thấy lần thi đã nộp.</p>
 */
@Service
class ExamStore {

    /**
     * @param serverNow giờ của DB lúc đọc, để app căn đồng hồ đếm ngược theo server
     * @param overdue quá deadline cộng dung sai: không nhận lưu hay nộp nữa, chỉ còn tự nộp phần đã lưu
     * @param answers câu trả lời lưu nháp; {@code result} chỉ có khi đã nộp
     * @param sectionsClosed phần học sinh đã bấm sang phần kế sớm (chỉ số phần sang giờ DB); xem {@link ExamSections}
     * @param language ngôn ngữ chữ của đề, chốt lúc bắt đầu lần thi (V84); null là ngôn ngữ gốc. Đổi ngôn ngữ giữa chừng không đổi đề đang làm
     */
    record Attempt(UUID id, UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID versionId, String status, Instant startedAt,
                   Instant deadlineAt, Instant serverNow, boolean overdue, boolean autoSubmitted, Map<UUID, JsonNode> answers, JsonNode result, Map<Integer, Instant> sectionsClosed, Instant submittedAt,
                   String language, java.util.Set<UUID> activityIds) {

        boolean submitted() {
            return "SUBMITTED".equals(status);
        }
    }

    private static final String SELECT = """
            SELECT id, student_id, center_id, course_id, lesson_id, version_id, status, started_at, deadline_at, clock_timestamp() AS server_now,
                   (clock_timestamp() > deadline_at + make_interval(secs => CAST(:grace AS double precision))) AS overdue,
                   auto_submitted, answers::text AS answers, result::text AS result, sections_closed::text AS sections_closed, submitted_at, language, activity_ids::text AS activity_ids
              FROM exam_attempts\s""";

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    private final PublishedCourses published;
    private final AttemptStore attempts;
    private final Gamification gamification;
    private final SpeakingScoreStore speaking;
    private final com.moovpark.moovapp.learning.ExamProjects projects;
    private final com.moovpark.moovapp.shared.crypto.PiiCipher pii;

    private final org.springframework.context.ApplicationEventPublisher events;

    ExamStore(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings, PublishedCourses published, AttemptStore attempts, Gamification gamification,
              SpeakingScoreStore speaking, com.moovpark.moovapp.learning.ExamProjects projects, com.moovpark.moovapp.shared.crypto.PiiCipher pii, org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.pii = pii;
        this.speaking = speaking;
        this.projects = projects;
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.published = published;
        this.attempts = attempts;
        this.gamification = gamification;
    }

    @Transactional(readOnly = true)
    Optional<Attempt> find(UUID attemptId, UUID studentId, UUID centerId) {
        return jdbc.sql(SELECT + "WHERE id = :id AND student_id = :student AND center_id = :center")
                .param("grace", grace()).param("id", attemptId).param("student", studentId).param("center", centerId)
                .query(this::map).optional();
    }

    @Transactional(readOnly = true)
    Optional<Attempt> findOpen(UUID studentId, UUID centerId, UUID lessonId) {
        return jdbc.sql(SELECT + "WHERE student_id = :student AND center_id = :center AND lesson_id = :lesson AND status = 'IN_PROGRESS'")
                .param("grace", grace()).param("student", studentId).param("center", centerId).param("lesson", lessonId)
                .query(this::map).optional();
    }

    /**
     * Mở một lần thi, hoặc trả lần đang mở nếu hai request bắt đầu cùng lúc (chỉ mục duy nhất một phần
     * {@code ux_exam_attempts_open} chặn lần thứ hai).
     */
    @Transactional
    Attempt start(UUID studentId, UUID centerId, UUID courseId, UUID lessonId, UUID versionId, int minutes, String language, java.util.Set<UUID> activityIds) {
        jdbc.sql("""
                        INSERT INTO exam_attempts (student_id, center_id, course_id, lesson_id, version_id, deadline_at, language, activity_ids)
                        VALUES (:student, :center, :course, :lesson, :version, clock_timestamp() + make_interval(mins => :minutes), :language, CAST(:ids AS jsonb))
                        ON CONFLICT (student_id, center_id, lesson_id) WHERE status = 'IN_PROGRESS' DO NOTHING""")
                .param("student", studentId).param("center", centerId).param("course", courseId).param("lesson", lessonId)
                .param("version", versionId).param("minutes", minutes).param("language", language)
                .param("ids", activityIds == null ? null : text(json.valueToTree(activityIds.stream().map(UUID::toString).toList()))).update();
        return findOpen(studentId, centerId, lessonId).orElseThrow(() -> new IllegalStateException("Không mở được lần thi cho bài " + lessonId));
    }

    /**
     * Lưu một câu trả lời nháp bằng MỘT câu UPDATE có điều kiện (còn mở, chưa quá deadline cộng dung sai): không đọc rồi mới
     * ghi, nên không lọt qua deadline hay đè lên lần nộp đang chấm.
     *
     * @return true nếu đã lưu; false nếu lần thi đã nộp hoặc đã quá giờ (người gọi tra lý do)
     */
    @Transactional
    boolean saveAnswer(UUID attemptId, UUID studentId, UUID centerId, UUID activityId, JsonNode answer) {
        return jdbc.sql("""
                        UPDATE exam_attempts SET answers = jsonb_set(answers, ARRAY[CAST(:activity AS text)], CAST(:answer AS jsonb), true)
                         WHERE id = :id AND student_id = :student AND center_id = :center AND status = 'IN_PROGRESS'
                           AND clock_timestamp() <= deadline_at + make_interval(secs => CAST(:grace AS double precision))""")
                .param("activity", activityId.toString()).param("answer", text(answer)).param("grace", grace())
                .param("id", attemptId).param("student", studentId).param("center", centerId).update() == 1;
    }

    /**
     * Xoá câu trả lời nháp của một bài (học sinh bỏ hết lựa chọn, xoá trắng bài viết): cùng điều kiện như {@link #saveAnswer}.
     * Không có thì không đổi gì, vẫn coi là xong.
     *
     * @return true nếu lần thi còn mở; false nếu đã nộp hoặc đã quá giờ (người gọi tra lý do)
     */
    @Transactional
    boolean clearAnswer(UUID attemptId, UUID studentId, UUID centerId, UUID activityId) {
        return jdbc.sql("""
                        UPDATE exam_attempts SET answers = answers - CAST(:activity AS text)
                         WHERE id = :id AND student_id = :student AND center_id = :center AND status = 'IN_PROGRESS'
                           AND clock_timestamp() <= deadline_at + make_interval(secs => CAST(:grace AS double precision))""")
                .param("activity", activityId.toString()).param("grace", grace())
                .param("id", attemptId).param("student", studentId).param("center", centerId).update() == 1;
    }

    /**
     * Đóng phần {@code index} sớm (học sinh bấm "sang phần kế"): MỘT câu UPDATE có điều kiện (còn mở, chưa quá deadline cộng dung sai, phần này chưa được đóng), nên bấm đúp hay
     * hai máy cùng bấm chỉ ghi một lần. Giờ ghi là giờ DB.
     *
     * @return true nếu đã ghi; false nếu phần đã đóng trước đó hoặc lần thi đã nộp hay quá giờ (người gọi đọc lại trạng thái)
     */
    @Transactional
    boolean closeSection(UUID attemptId, UUID studentId, UUID centerId, int index) {
        return jdbc.sql("""
                        UPDATE exam_attempts
                           SET sections_closed = sections_closed || jsonb_build_object(CAST(:index AS text), to_char(clock_timestamp() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
                         WHERE id = :id AND student_id = :student AND center_id = :center AND status = 'IN_PROGRESS' AND NOT jsonb_exists(sections_closed, CAST(:index AS text))
                           AND clock_timestamp() <= deadline_at + make_interval(secs => CAST(:grace AS double precision))""")
                .param("index", index).param("grace", grace()).param("id", attemptId).param("student", studentId).param("center", centerId).update() == 1;
    }

    /** Điểm giáo viên đã chấm cho các bài viết của một lần thi, theo id bài. */
    @Transactional(readOnly = true)
    Map<UUID, Grade> grades(UUID attemptId) {
        Map<UUID, Grade> grades = new LinkedHashMap<>();
        jdbc.sql("SELECT activity_id, score, comment, graded_at, criteria::text AS criteria FROM exam_writing_grades WHERE attempt_id = :id ORDER BY graded_at")
                .param("id", attemptId)
                .query((rs, i) -> {
                    grades.put(rs.getObject("activity_id", UUID.class), new Grade(rs.getBigDecimal("score").doubleValue(), rs.getString("comment"), rs.getObject("graded_at", OffsetDateTime.class).toInstant(),
                            rs.getString("criteria") == null ? null : read(rs.getString("criteria"))));
                    return null;
                }).list();
        return grades;
    }

    /** @param criteria điểm từng tiêu chí; null nếu chấm bằng một điểm số */
    record Grade(double score, String comment, Instant gradedAt, JsonNode criteria) {
    }

    /**
     * Số lần đã nộp, lần nộp gần nhất và điểm phần trăm CAO NHẤT của học sinh ở một đề (K5a). Lần đang làm dở không tính. Điểm phần trăm = điểm đạt / điểm tối đa, tính trên điểm
     * của bài chấm tự động (bài viết giáo viên chấm sau không nằm trong {@code points_earned}); đề không có điểm tối đa không có điểm phần trăm.
     * Nhóm 12: thêm số câu đúng cao nhất, và điểm, số câu đúng của lần nộp GẦN NHẤT (luật {@code scoreCounts = LAST}); lần thi lưu trước E1 không có số câu đúng (null).
     */
    record Stats(int submitted, Instant lastSubmittedAt, Double bestPercent, Integer bestCorrect, Double lastPercent, Integer lastCorrect) {
        static final Stats NONE = new Stats(0, null, null, null, null, null);
    }

    @Transactional(readOnly = true)
    Map<UUID, Stats> statsByLesson(UUID studentId, UUID centerId, java.util.Collection<UUID> lessonIds) {
        if (lessonIds.isEmpty()) {
            return new HashMap<>();
        }
        return stats("lesson_id", jdbc.sql(statsSql("lesson_id", "student_id = :student AND center_id = :center AND lesson_id IN (:lessons)"))
                .param("student", studentId).param("center", centerId).param("lessons", lessonIds));
    }

    /** Như {@link #statsByLesson} nhưng một đề, nhiều em (khoá của map là học sinh): một câu SELECT. */
    @Transactional(readOnly = true)
    Map<UUID, Stats> statsByStudent(java.util.Collection<UUID> studentIds, UUID centerId, UUID lessonId) {
        if (studentIds.isEmpty()) {
            return new HashMap<>();
        }
        return stats("student_id", jdbc.sql(statsSql("student_id", "student_id IN (:students) AND center_id = :center AND lesson_id = :lesson"))
                .param("students", studentIds).param("center", centerId).param("lesson", lessonId));
    }

    /** {@code group} và {@code where} là chuỗi cố định của lớp này, không bao giờ từ request. */
    private static String statsSql(String group, String where) {
        return "SELECT " + group + ", count(*) AS submitted, max(submitted_at) AS last_at,"
                + " max(CASE WHEN points_possible > 0 THEN points_earned * 100.0 / points_possible END) AS best,"
                + " max((result ->> 'correctCount')::int) AS best_correct,"
                + " (array_agg(CASE WHEN points_possible > 0 THEN points_earned * 100.0 / points_possible END ORDER BY submitted_at DESC))[1] AS last_percent,"
                + " (array_agg((result ->> 'correctCount')::int ORDER BY submitted_at DESC))[1] AS last_correct"
                + " FROM exam_attempts WHERE " + where + " AND status = 'SUBMITTED' GROUP BY " + group;
    }

    private Map<UUID, Stats> stats(String key, JdbcClient.StatementSpec query) {
        Map<UUID, Stats> out = new HashMap<>();
        query.query((rs, i) -> {
            java.sql.Timestamp last = rs.getTimestamp("last_at");
            java.math.BigDecimal best = rs.getBigDecimal("best");
            java.math.BigDecimal lastPercent = rs.getBigDecimal("last_percent");
            out.put(rs.getObject(key, UUID.class), new Stats(rs.getInt("submitted"), last == null ? null : last.toInstant(), best == null ? null : best.doubleValue(),
                    (Integer) rs.getObject("best_correct"), lastPercent == null ? null : lastPercent.doubleValue(), (Integer) rs.getObject("last_correct")));
            return null;
        }).list();
        return out;
    }

    /** Lần thi mới nhất của học sinh ở mỗi bài thi trong danh sách (đang làm hay đã nộp): danh sách đề của học sinh (U16). */
    @Transactional(readOnly = true)
    Map<UUID, Attempt> latestByLesson(UUID studentId, UUID centerId, java.util.Collection<UUID> lessonIds) {
        Map<UUID, Attempt> out = new HashMap<>();
        if (lessonIds.isEmpty()) {
            return out;
        }
        jdbc.sql("SELECT * FROM (" + SELECT + "WHERE student_id = :student AND center_id = :center AND lesson_id IN (:lessons)) x ORDER BY x.started_at DESC")
                .param("grace", grace()).param("student", studentId).param("center", centerId).param("lessons", lessonIds)
                .query(this::map).list().forEach(attempt -> out.putIfAbsent(attempt.lessonId(), attempt));
        return out;
    }

    /**
     * Nộp: chấm cả đề theo bản đề lúc bắt đầu thi, ghi từng bài vào {@code activity_attempts} và {@code activity_progress}
     * (lần thi đầu của học sinh là lần tính điểm, như mọi bài tập), rồi đóng lần thi. Nộp lần hai (hay song song) trả đúng kết quả
     * đã lưu: dòng bị khoá nên chỉ một bên chấm.
     *
     * @param manual lệnh nộp của chính học sinh (false: server nộp thay vì hết giờ)
     *
     * @throws ApiException 404 {@code EXAM_NOT_FOUND}
     */
    @Transactional
    Attempt finalizeAttempt(UUID attemptId, UUID studentId, UUID centerId, boolean manual) {
        Attempt locked = jdbc.sql(SELECT + "WHERE id = :id AND student_id = :student AND center_id = :center FOR UPDATE")
                .param("grace", grace()).param("id", attemptId).param("student", studentId).param("center", centerId)
                .query(this::map).optional().orElseThrow(ExamStore::notFound);
        if (locked.submitted()) {
            return locked;
        }
        // Tự nộp khi server nộp thay (lần mở, lưu hay nộp trễ thấy quá hạn), hoặc khi lệnh nộp của học sinh đến sau cả dung sai.
        // Học sinh bấm nộp trong dung sai thì là nộp tay, dù đã quá deadline vài giây.
        boolean auto = !manual || locked.overdue();

        // Bài Nói của đề chấm theo điểm đã lưu lúc thi (SpeakingScoreStore), không gọi mạng ở đây.
        // Phần thực hành (K5c phần B): bài dự án chấm từ dự án em ĐÃ LƯU ở server (facts đọc lúc lưu file), không từ câu trả lời client. Câu trả lời client gửi cho loại bài này bị bỏ.
        Map<UUID, JsonNode> answers = new HashMap<>(locked.answers());
        List<PublishedCourses.ProjectActivity> practical = published.examProjectActivities(locked.versionId(), locked.courseId(), locked.lessonId()).stream()
                .filter(p -> locked.activityIds() == null || locked.activityIds().contains(p.id())).toList();
        for (PublishedCourses.ProjectActivity project : practical) {
            answers.remove(project.id());
            this.projects.answer(studentId, centerId, project.id(), project.type()).ifPresent(answer -> answers.put(project.id(), answer));
        }
        List<PublishedCourses.ExamScore> scores = speaking.applyToExam(published.scoreExam(locked.versionId(), locked.courseId(), locked.lessonId(), answers, locked.language(), locked.activityIds()),
                studentId, centerId, attemptId);
        ObjectNode result = json.createObjectNode();
        ArrayNode activities = result.putArray("activities");
        Map<String, int[]> sections = new LinkedHashMap<>();
        int earnedTotal = 0;
        int possibleTotal = 0;
        int xpGained = 0;
        Integer streak = null;
        boolean allGradedRight = true;
        int theoryEarned = 0;
        int theoryPossible = 0;
        int practicalEarned = 0;
        int practicalPossible = 0;
        int correctCount = 0;
        int gradableCount = 0;
        List<String> newBadges = new ArrayList<>();
        for (PublishedCourses.ExamScore score : scores) {
            // Chỉ bài ĐÃ TRẢ LỜI mới ghi lần nộp và tiến độ. Bài bỏ trống không được ghi: ghi thì nó đốt luôn "lần làm đầu" (XP về sau
            // của bài đó mất), tính vào số bài đã làm và huy hiệu khoá, và nộp trắng cũng thành một ngày học. Bài bỏ trống chỉ hiện trong
            // kết quả (0 điểm); bài học thi tính là xong khi mọi bài đã trả lời (bài chép, thẻ từ: app lưu `{}` khi học sinh đã xem).
            AttemptStore.Outcome outcome = null;
            if (score.answered()) {
                // Id lần nộp suy ra từ (lần thi, bài tập): chạy lại cũng ra đúng id đó, nên không bao giờ tính hai lần.
                // KHÔNG đoán được (HMAC của server): nếu suy ra được từ id lần thi và id bài, em gửi id đó vào đường nộp bài thường và `findReplay` trả lại kết quả đã lưu CÓ đáp án,
                // vượt luật `showAnswers` của đề (Nhóm 12). Vẫn tất định theo (lần thi, bài) nên chạy lại ra đúng id đó và không tính hai lần.
                UUID clientId = UUID.nameUUIDFromBytes(pii.blindIndex("exam-attempt", attemptId + ":" + score.activityId()).getBytes(StandardCharsets.UTF_8));
                outcome = attempts.record(studentId, centerId, locked.courseId(), score.activityId(), clientId,
                        answers.getOrDefault(score.activityId(), json.createObjectNode()), score.scored(), 0, false);
            }
            double fraction = outcome != null ? outcome.fraction() : 0;
            int pointsPossible = outcome != null ? outcome.pointsPossible() : score.scored().pointsPossible();
            int pointsEarned = outcome != null ? outcome.pointsEarned() : 0;

            ObjectNode node = activities.addObject();
            node.put("id", score.activityId().toString());
            node.put("type", score.scored().type());
            if (score.section() != null) {
                node.put("section", score.section());
            }
            node.put("answered", score.answered());
            node.put("graded", score.graded());
            node.put("fraction", fraction);
            node.put("correct", score.graded() && fraction >= 1.0);
            node.put("pointsPossible", pointsPossible);
            node.put("pointsEarned", pointsEarned);
            node.set("feedback", outcome != null ? outcome.feedback() : score.scored().feedback());
            if (outcome != null) {
                xpGained += outcome.gain().xp();
                streak = outcome.gain().streak() != null ? outcome.gain().streak() : streak;
                newBadges.addAll(outcome.gain().newBadges());
            }
            if (score.graded() && fraction < 1.0) {
                allGradedRight = false;
            }
            if (score.graded()) {
                // "Câu đúng" (E1): bài chấm tự động đạt điểm tối đa; bài PASSAGE và LISTENING tính TỪNG CÂU CON (đề IELTS/TOEIC đếm câu con, không đếm bài đọc).
                JsonNode results = node.path("feedback").path("results");
                if (("PASSAGE".equals(score.scored().type()) || "LISTENING".equals(score.scored().type())) && results.isObject() && results.size() > 0) {
                    gradableCount += results.size();
                    for (JsonNode sub : results) {
                        if (sub.asBoolean()) {
                            correctCount++;
                        }
                    }
                } else {
                    gradableCount++;
                    if (fraction >= 1.0) {
                        correctCount++;
                    }
                }
            }

            // Điểm phần: chỉ bài chấm được. Bài viết đã nộp đếm riêng (chờ giáo viên xem), không vào điểm.
            int[] totals = sections.computeIfAbsent(score.section() == null ? "" : score.section(), k -> new int[3]);
            if (score.graded()) {
                totals[0] += pointsEarned;
                totals[1] += pointsPossible;
                earnedTotal += pointsEarned;
                possibleTotal += pointsPossible;
                if (PublishedCourses.PROJECT_TYPES.contains(score.scored().type())) {
                    practicalEarned += pointsEarned;
                    practicalPossible += pointsPossible;
                } else {
                    theoryEarned += pointsEarned;
                    theoryPossible += pointsPossible;
                }
            } else if (score.answered()) {
                totals[2]++;
            }
        }
        // Thời gian làm đề cộng MỘT lần vào ngày học (B11): từ lúc bắt đầu tới lúc nộp, trần là giờ làm bài. Giờ lấy từ đồng hồ DB
        // (serverNow), như deadline. Chỉ khi học sinh tự nộp: đây là đồng hồ thật chứ không phải thời gian đang mở, nên khi server nộp
        // thay (em bỏ máy, hết giờ lúc không ai mở) thì không biết em có ở đó không, và số 180 phút sẽ rơi vào ngày nộp chứ không phải
        // ngày làm. Nộp trắng không tạo dòng ngày học (như không ghi lần nộp ở trên).
        if (!auto && scores.stream().anyMatch(PublishedCourses.ExamScore::answered)) {
            Instant end = locked.serverNow().isBefore(locked.deadlineAt()) ? locked.serverNow() : locked.deadlineAt();
            long elapsedMs = Math.max(0, Duration.between(locked.startedAt(), end).toMillis());
            gamification.examTime(studentId, centerId, locked.courseId(), locked.lessonId(), (int) Math.min(elapsedMs, Integer.MAX_VALUE));
        }
        ArrayNode sectionNodes = result.putArray("sections");
        sections.forEach((name, totals) -> {
            ObjectNode node = sectionNodes.addObject();
            if (!name.isEmpty()) {
                node.put("name", name);
            }
            node.put("pointsEarned", totals[0]);
            node.put("pointsPossible", totals[1]);
            node.put("ungradedAnswers", totals[2]);
        });
        // Đề có phần thực hành (K5c phần B): điểm = (100 - w)% phần lý thuyết + w% phần thực hành, w là setting exam.practical_weight (60). Lưu theo thang 10000 (hai số lẻ) để điểm đạt
        // so đúng (69,6 không làm tròn thành 70). Cột points_earned/points_possible của lần thi này nhờ vậy cho ra đúng điểm phần trăm ở mọi chỗ đọc (lần cao nhất, chứng chỉ, báo cáo).
        int weight = settings.getInt("exam.practical_weight");
        if (!practical.isEmpty() && practicalPossible > 0 && weight > 0 && weight < 100) {
            double theoryPercent = theoryPossible == 0 ? 0 : 100.0 * theoryEarned / theoryPossible;
            double practicalPercent = 100.0 * practicalEarned / practicalPossible;
            double percent = theoryPossible == 0 ? practicalPercent : (100 - weight) / 100.0 * theoryPercent + weight / 100.0 * practicalPercent;
            ObjectNode weighted = result.putObject("weighted");
            weighted.put("theoryPercent", Math.round(theoryPercent * 100) / 100.0);
            weighted.put("practicalPercent", Math.round(practicalPercent * 100) / 100.0);
            weighted.put("practicalWeight", weight);
            weighted.put("percent", Math.round(percent * 100) / 100.0);
            earnedTotal = (int) Math.round(percent * 100);
            possibleTotal = 10_000;
        }
        result.put("pointsEarned", earnedTotal);
        result.put("pointsPossible", possibleTotal);
        result.put("correctCount", correctCount);
        result.put("gradableCount", gradableCount);
        // Đề thi điểm tuyệt đối: có bài chấm điểm và đúng hết (bài bỏ trống tính là sai vì fraction 0).
        // Chỉ lần thi ĐẦU của bài này: sau lần đầu học sinh đã thấy đáp án, nên thi lại đúng hết không còn nói lên điều gì (như XP).
        boolean firstExam = jdbc.sql("SELECT NOT EXISTS (SELECT 1 FROM exam_attempts WHERE student_id = :student AND center_id = :center AND lesson_id = :lesson AND status = 'SUBMITTED')")
                .param("student", studentId).param("center", centerId).param("lesson", locked.lessonId()).query(Boolean.class).single();
        if (firstExam && possibleTotal > 0 && allGradedRight) {
            gamification.examPerfect(studentId, centerId, locked.lessonId()).ifPresent(newBadges::add);
        }
        result.put("xpGained", xpGained);
        if (streak != null) {
            result.put("streak", streak);
        }
        ArrayNode badgeNodes = result.putArray("newBadges");
        newBadges.forEach(badgeNodes::add);
        // Rương chặng (B12) cố ý KHÔNG vào kết quả này: kết quả được lưu và trả lại mỗi lần mở, nên "vừa có rương" sẽ hiện lại sau khi đã nhận.
        // Làm xong chặng nhờ bài thi thì rương vẫn được ghi (AttemptStore -> Gamification), app đọc `moduleChests` của GET /api/student/quests.

        jdbc.sql("""
                        UPDATE exam_attempts SET status = 'SUBMITTED', submitted_at = clock_timestamp(), auto_submitted = :auto,
                               result = CAST(:result AS jsonb), points_earned = :earned, points_possible = :possible
                         WHERE id = :id""")
                .param("auto", auto).param("result", text(result)).param("earned", earnedTotal).param("possible", possibleTotal).param("id", attemptId).update();
        // Module chứng chỉ nghe sau khi commit: đạt đề chứng chỉ có thể làm em đủ điều kiện.
        events.publishEvent(new com.moovpark.moovapp.learning.CourseResultChanged(studentId, centerId, locked.courseId()));
        events.publishEvent(new com.moovpark.moovapp.learning.ExamSubmitted(centerId, attemptId));
        return find(attemptId, studentId, centerId).orElseThrow(ExamStore::notFound);
    }

    private Attempt map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        Map<UUID, JsonNode> answers = new HashMap<>();
        JsonNode stored = read(rs.getString("answers"));
        stored.fields().forEachRemaining(e -> answers.put(UUID.fromString(e.getKey()), e.getValue()));
        String result = rs.getString("result");
        OffsetDateTime deadline = rs.getObject("deadline_at", OffsetDateTime.class);
        return new Attempt(rs.getObject("id", UUID.class), rs.getObject("student_id", UUID.class), rs.getObject("center_id", UUID.class),
                rs.getObject("course_id", UUID.class), rs.getObject("lesson_id", UUID.class), rs.getObject("version_id", UUID.class),
                rs.getString("status"), rs.getObject("started_at", OffsetDateTime.class).toInstant(), deadline.toInstant(),
                rs.getObject("server_now", OffsetDateTime.class).toInstant(), rs.getBoolean("overdue"), rs.getBoolean("auto_submitted"),
                Map.copyOf(answers), result == null ? null : read(result), closedMap(rs.getString("sections_closed")),
                rs.getObject("submitted_at", OffsetDateTime.class) == null ? null : rs.getObject("submitted_at", OffsetDateTime.class).toInstant(), rs.getString("language"), idSet(rs.getString("activity_ids")));
    }

    private java.util.Set<UUID> idSet(String text) {
        if (text == null) {
            return null;
        }
        java.util.Set<UUID> ids = new java.util.LinkedHashSet<>();
        read(text).forEach(node -> ids.add(UUID.fromString(node.asText())));
        return java.util.Collections.unmodifiableSet(ids);
    }

    private Map<Integer, Instant> closedMap(String text) {
        Map<Integer, Instant> closed = new HashMap<>();
        read(text).fields().forEachRemaining(e -> closed.put(Integer.parseInt(e.getKey()), Instant.parse(e.getValue().asText())));
        return Map.copyOf(closed);
    }

    private BigDecimal grace() {
        return BigDecimal.valueOf(settings.getInt("exam.grace_seconds"));
    }

    private JsonNode read(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Dữ liệu lần thi không phải JSON", e);
        }
    }

    private String text(JsonNode node) {
        try {
            return json.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "EXAM_NOT_FOUND", "Không tìm thấy lần thi.");
    }
}
