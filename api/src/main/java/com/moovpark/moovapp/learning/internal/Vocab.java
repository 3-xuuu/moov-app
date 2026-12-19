package com.moovpark.moovapp.learning.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.content.PublishedCourses;
import com.moovpark.moovapp.learning.StudentLanguages;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.FreeTextPolicy;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.text.Normalizer;
import java.time.Duration;
import java.util.Locale;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Sổ tay từ vựng của học sinh (V43, plan GĐ2 B14, Figma V2-05). Mỗi từ em gặp ở bài thẻ (FLASHCARD) là một dòng {@code vocab_entries}
 * theo (học sinh, trung tâm, khoá, từ đã chuẩn hoá).
 *
 * <p>Có hai nguồn cập nhật, cùng một luật chuyển trạng thái ({@link #NEXT}, viết MỘT lần): em nộp bài thẻ ({@link #record}, trong transaction
 * nộp bài, mỗi lần nộp mới là một lượt gặp; bấm "Ôn lại" thì tính sai) và em ôn nhanh từ sổ ({@link #review}). Nhớ đúng
 * {@code vocab.mastery_streak} lần liên tiếp thì "đã thuộc"; một lần "Ôn lại" đưa streak về 0 và bỏ trạng thái đã thuộc.</p>
 *
 * <p>Nhiệm vụ "ôn từ hay sai" (B12) chỉ tính ở {@link #review}, mỗi từ một lần mỗi ngày ({@code last_quest_day}), để không cày được bằng
 * cách ôn lặp một từ.</p>
 */
@Service
class Vocab {

    enum Filter {
        ALL, WRONG, MASTERED
    }

    enum Result {
        REMEMBERED, AGAIN
    }

    /**
     * @param imageUrl URL ký, null nếu thẻ không có hình hoặc hình đã bị gỡ; @param audioUrl như vậy
     * @param mastered đã thuộc; "hay sai" là {@code wrongCount > 0 && !mastered}
     */
    record VocabItem(String termKey, UUID courseId, String term, String meaning, String phonetic, String example, String imageUrl, String audioUrl,
                     int seenCount, int wrongCount, int streak, boolean mastered) {
    }

    /** Tóm tắt của một khoá có từ trong sổ. {@code title} và {@code world} null nếu khoá đã bị gỡ. */
    record VocabCourse(UUID courseId, String title, String world, int total, int wrong, int mastered) {
    }

    record VocabBook(List<VocabCourse> courses, PageResponse<VocabItem> entries) {
    }

    record VocabReview(String termKey, int streak, boolean mastered, int wrongCount) {
    }

    /**
     * Đoạn SET của câu upsert và câu ôn: một nơi định nghĩa luật. {@code %1$s} là biểu thức boolean "lần này em bấm Ôn lại".
     * {@code :mastery} là số nhớ đúng liên tiếp để thành đã thuộc.
     */
    private static final String NEXT = """
            seen_count = vocab_entries.seen_count + 1,
            wrong_count = vocab_entries.wrong_count + CASE WHEN %1$s THEN 1 ELSE 0 END,
            streak = CASE WHEN %1$s THEN 0 ELSE vocab_entries.streak + 1 END,
            mastered_at = CASE WHEN %1$s THEN NULL
                               WHEN vocab_entries.mastered_at IS NOT NULL THEN vocab_entries.mastered_at
                               WHEN vocab_entries.streak + 1 >= :mastery THEN now() END,
            updated_at = now()""";

    private static final int QUERY_MAX = 100;

    /**
     * {@code course_id} giả của từ em TỰ thêm (không thuộc khoá nào: không có khoá trong bảng nào mang id này). Từ tự thêm không tính vào nhiệm vụ "ôn từ hay sai" (em tự thêm rồi cố tình
     * trả lời sai sẽ cày được thưởng) và không có hình hay tiếng.
     */
    static final UUID OWN_COURSE = new UUID(0L, 0L);
    static final int OWN_TERM_MAX = 60;
    static final int OWN_TEXT_MAX = 200;

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    private final PublishedCourses published;
    private final StudentLanguages languages;
    private final Quests quests;
    private final CenterLookup centers;
    private final StudentEnrollments enrollments;
    private final RateLimiter limiter;

    Vocab(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings, PublishedCourses published, Quests quests, CenterLookup centers,
          StudentEnrollments enrollments, StudentLanguages languages, RateLimiter limiter) {
        this.limiter = limiter;
        this.languages = languages;
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.published = published;
        this.quests = quests;
        this.centers = centers;
        this.enrollments = enrollments;
    }

    // ── Ghi: gọi trong transaction của AttemptStore.record ────────────────────

    /**
     * Ghi các từ của một lần nộp bài thẻ MỚI (không phải gửi lại). MỘT câu INSERT ... ON CONFLICT cho cả bài (tối đa 60 thẻ), không câu
     * theo từng thẻ: đây là đường nóng.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void record(UUID studentId, UUID centerId, UUID courseId, List<PublishedCourses.VocabTerm> terms) {
        if (terms.isEmpty()) {
            return;
        }
        // Gộp theo khoá phòng bản xuất bản cũ có hai thẻ cùng từ: một câu ON CONFLICT không được đụng một dòng hai lần.
        // Sắp theo khoá: mọi lần nộp khoá các dòng theo CÙNG thứ tự, nên hai lần nộp song song hai bài có từ chung không khoá chéo (deadlock).
        Map<String, PublishedCourses.VocabTerm> byKey = new java.util.TreeMap<>();
        for (PublishedCourses.VocabTerm term : terms) {
            byKey.merge(term.key(), term, (a, b) -> new PublishedCourses.VocabTerm(b.key(), b.term(), b.meaning(), b.phonetic(), b.example(),
                    b.imageMediaId(), b.audioMediaId(), a.again() || b.again()));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PublishedCourses.VocabTerm term : byKey.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("term_key", term.key());
            row.put("term", term.term());
            row.put("meaning", term.meaning());
            row.put("phonetic", term.phonetic());
            row.put("example", term.example());
            row.put("image_media_id", term.imageMediaId());
            row.put("audio_media_id", term.audioMediaId());
            row.put("again", term.again());
            rows.add(row);
        }
        String cards;
        try {
            cards = json.writeValueAsString(rows);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Không dựng được JSON các từ", e);
        }
        int mastery = settings.getInt("vocab.mastery_streak");
        jdbc.sql("""
                        INSERT INTO vocab_entries (student_id, center_id, course_id, term_key, term, meaning, phonetic, example, image_media_id, audio_media_id,
                                                   seen_count, wrong_count, streak, mastered_at)
                        SELECT :student, :center, :course, t.term_key, t.term, t.meaning, t.phonetic, t.example, t.image_media_id, t.audio_media_id,
                               1, CASE WHEN t.again THEN 1 ELSE 0 END, CASE WHEN t.again THEN 0 ELSE 1 END,
                               CASE WHEN NOT t.again AND 1 >= :mastery THEN now() END
                          FROM jsonb_to_recordset(CAST(:cards AS jsonb)) AS t(term_key text, term text, meaning text, phonetic text, example text,
                                                                              image_media_id uuid, audio_media_id uuid, again boolean)
                        ON CONFLICT (student_id, center_id, course_id, term_key) DO UPDATE SET
                            term = EXCLUDED.term, meaning = EXCLUDED.meaning, phonetic = EXCLUDED.phonetic, example = EXCLUDED.example,
                            image_media_id = EXCLUDED.image_media_id, audio_media_id = EXCLUDED.audio_media_id,
                            """ + NEXT.formatted("EXCLUDED.wrong_count > 0"))
                .param("student", studentId).param("center", centerId).param("course", courseId).param("cards", cards).param("mastery", mastery).update();
    }

    // ── Từ em tự thêm ─────────────────────────────────────────────────────────

    /**
     * Em tự thêm một từ vào Sổ tay. Chữ do em gõ nên qua {@link FreeTextPolicy#accept} như tên con hay câu hỏi Buddy (không đường dẫn, email, số điện thoại). Thêm lại đúng từ đó (không
     * phân biệt hoa thường) là SỬA nghĩa và ví dụ, giữ nguyên số lần ôn. Trần {@code vocab.own_max} từ mỗi em mỗi trung tâm.
     *
     * @throws ApiException 404 {@code PROFILE_NOT_FOUND} (chưa có khoá nào ở trung tâm), 400 {@code VOCAB_TEXT_INVALID}, 409 {@code VOCAB_OWN_FULL}
     */
    @Transactional
    VocabItem addOwn(UUID studentId, UUID centerId, String rawTerm, String rawMeaning, String rawExample) {
        limitOwnWrites(studentId);
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
        String term = FreeTextPolicy.accept(rawTerm, 1, OWN_TERM_MAX);
        String meaning = FreeTextPolicy.accept(rawMeaning, 1, OWN_TEXT_MAX);
        boolean hasExample = rawExample != null && !rawExample.isBlank();
        String example = hasExample ? FreeTextPolicy.accept(rawExample, 1, OWN_TEXT_MAX) : null;
        if (term == null || meaning == null || (hasExample && example == null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VOCAB_TEXT_INVALID",
                    "Từ, nghĩa hay ví dụ chưa hợp lệ. Em đừng ghi số điện thoại, email hay đường link nhé.");
        }
        String key = Normalizer.normalize(term, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
        // Khoá theo em để hai lần thêm song song không cùng vượt trần.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:lock, 0))").param("lock", "vocab-own:" + studentId + ":" + centerId).query().singleValue();
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM vocab_entries WHERE student_id = :student AND center_id = :center AND course_id = :course AND term_key = :key)")
                .param("student", studentId).param("center", centerId).param("course", OWN_COURSE).param("key", key).query(Boolean.class).single();
        if (!exists) {
            long count = jdbc.sql("SELECT count(*) FROM vocab_entries WHERE student_id = :student AND center_id = :center AND course_id = :course")
                    .param("student", studentId).param("center", centerId).param("course", OWN_COURSE).query(Long.class).single();
            if (count >= settings.getInt("vocab.own_max")) {
                throw new ApiException(HttpStatus.CONFLICT, "VOCAB_OWN_FULL", "Sổ tay đã đầy từ em tự thêm. Em xoá bớt từ cũ rồi thêm tiếp nhé.");
            }
        }
        return jdbc.sql("""
                        INSERT INTO vocab_entries (student_id, center_id, course_id, term_key, term, meaning, example, seen_count, wrong_count, streak)
                        VALUES (:student, :center, :course, :key, :term, :meaning, :example, 1, 0, 0)
                        ON CONFLICT (student_id, center_id, course_id, term_key) DO UPDATE SET
                            term = EXCLUDED.term, meaning = EXCLUDED.meaning, example = EXCLUDED.example, updated_at = now()
                        RETURNING term_key, course_id, term, meaning, phonetic, example, seen_count, wrong_count, streak, mastered_at IS NOT NULL AS mastered""")
                .param("student", studentId).param("center", centerId).param("course", OWN_COURSE).param("key", key)
                .param("term", term).param("meaning", meaning).param("example", example)
                .query((rs, i) -> new VocabItem(rs.getString("term_key"), rs.getObject("course_id", UUID.class), rs.getString("term"), rs.getString("meaning"), rs.getString("phonetic"),
                        rs.getString("example"), null, null, rs.getInt("seen_count"), rs.getInt("wrong_count"), rs.getInt("streak"), rs.getBoolean("mastered")))
                .single();
    }

    /** Thêm, sửa và xoá từ tự thêm dùng chung một hạn mức mỗi giờ (tự động hoá không đổ ghi vào DB mãi: trần số từ chỉ chặn số dòng, không chặn thêm rồi xoá lặp lại). */
    private void limitOwnWrites(UUID studentId) {
        limiter.check(RateLimiter.key("vocab-own:student", studentId.toString()), settings.getInt("vocab.own_writes_per_hour"), Duration.ofHours(1));
    }

    /** Em xoá một từ mình tự thêm. Từ của khoá học không xoá được (chỉ từ có {@link #OWN_COURSE}). @throws ApiException 404 {@code VOCAB_NOT_FOUND} */
    @Transactional
    void deleteOwn(UUID studentId, UUID centerId, String termKey) {
        limitOwnWrites(studentId);
        int removed = jdbc.sql("DELETE FROM vocab_entries WHERE student_id = :student AND center_id = :center AND course_id = :course AND term_key = :key")
                .param("student", studentId).param("center", centerId).param("course", OWN_COURSE).param("key", termKey).update();
        if (removed == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "VOCAB_NOT_FOUND", "Không tìm thấy từ này trong sổ.");
        }
    }

    // ── Ôn nhanh ──────────────────────────────────────────────────────────────

    /**
     * Em ôn một từ trong sổ ("Đã nhớ" hay "Ôn lại"). Khoá dòng, đọc trạng thái "hay sai" TRƯỚC khi đổi, rồi tính nhiệm vụ nếu từ đang hay
     * sai và chưa tính hôm nay.
     *
     * @throws ApiException 404 {@code VOCAB_NOT_FOUND}
     */
    @Transactional
    VocabReview review(UUID studentId, UUID centerId, UUID courseId, String termKey, Result result) {
        record Before(boolean hot, LocalDate questDay) {
        }
        Before before = jdbc.sql("""
                        SELECT wrong_count > 0 AND mastered_at IS NULL AS hot, last_quest_day FROM vocab_entries
                         WHERE student_id = :student AND center_id = :center AND course_id = :course AND term_key = :key FOR UPDATE""")
                .param("student", studentId).param("center", centerId).param("course", courseId).param("key", termKey)
                .query((rs, i) -> new Before(rs.getBoolean("hot"), rs.getObject("last_quest_day", LocalDate.class)))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "VOCAB_NOT_FOUND", "Không tìm thấy từ này trong sổ."));
        LocalDate today = LocalDate.now(centers.learningSettings(centerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone());
        boolean countsForQuest = before.hot() && !today.equals(before.questDay()) && !OWN_COURSE.equals(courseId);
        record After(int streak, boolean mastered, int wrong) {
        }
        After after = jdbc.sql("UPDATE vocab_entries SET " + NEXT.formatted("CAST(:again AS boolean)")
                        + ", last_quest_day = CASE WHEN :count THEN :today ELSE last_quest_day END"
                        + " WHERE student_id = :student AND center_id = :center AND course_id = :course AND term_key = :key"
                        + " RETURNING streak, mastered_at IS NOT NULL AS mastered, wrong_count")
                .param("again", result == Result.AGAIN).param("mastery", settings.getInt("vocab.mastery_streak")).param("count", countsForQuest).param("today", today)
                .param("student", studentId).param("center", centerId).param("course", courseId).param("key", termKey)
                .query((rs, i) -> new After(rs.getInt("streak"), rs.getBoolean("mastered"), rs.getInt("wrong_count"))).single();
        if (countsForQuest) {
            quests.add(studentId, centerId, today, Quests.Kind.REVIEW_WRONG_WORDS, 1);
        }
        return new VocabReview(termKey, after.streak(), after.mastered(), after.wrong());
    }

    // ── Đọc ───────────────────────────────────────────────────────────────────

    private record Row(VocabItem item, UUID imageId, UUID audioId, long total) {
    }

    private List<Row> rows(UUID studentId, UUID centerId, UUID courseId, Filter filter, String query, String like, int limit, long offset) {
        return jdbc.sql("""
                        SELECT term_key, course_id, term, meaning, phonetic, example, image_media_id, audio_media_id, seen_count, wrong_count, streak,
                               mastered_at IS NOT NULL AS mastered, count(*) OVER () AS total
                          FROM vocab_entries
                         WHERE student_id = :student AND center_id = :center
                           AND (CAST(:course AS uuid) IS NULL OR course_id = :course)
                           AND (:filter = 'ALL' OR (:filter = 'WRONG' AND wrong_count > 0 AND mastered_at IS NULL) OR (:filter = 'MASTERED' AND mastered_at IS NOT NULL))
                           AND (:query = '' OR vn_fold(term) LIKE vn_fold(:like) ESCAPE '\\' OR vn_fold(meaning) LIKE vn_fold(:like) ESCAPE '\\')
                         ORDER BY CASE WHEN :filter = 'WRONG' THEN -wrong_count ELSE 0 END, term_key, course_id
                         LIMIT :limit OFFSET :offset""")
                .param("student", studentId).param("center", centerId).param("course", courseId).param("filter", filter.name())
                .param("query", query).param("like", like).param("limit", limit).param("offset", offset)
                .query((rs, i) -> new Row(new VocabItem(rs.getString("term_key"), rs.getObject("course_id", UUID.class), rs.getString("term"), rs.getString("meaning"),
                        rs.getString("phonetic"), rs.getString("example"), null, null, rs.getInt("seen_count"), rs.getInt("wrong_count"), rs.getInt("streak"),
                        rs.getBoolean("mastered")), rs.getObject("image_media_id", UUID.class), rs.getObject("audio_media_id", UUID.class), rs.getLong("total")))
                .list();
    }


    /**
     * Sổ tay: tóm tắt theo khoá (cả sổ, không theo bộ lọc) và một trang các từ. Số câu SQL cố định: tóm tắt, trang từ, tên khoá, ký URL.
     *
     * @param courseId null là mọi khoá; @param query tìm trong từ và nghĩa, không phân biệt dấu và hoa thường
     */
    @Transactional(readOnly = true)
    VocabBook book(UUID studentId, UUID centerId, UUID courseId, Filter filter, String query, Paging paging) {
        List<VocabCourse> summary = jdbc.sql("""
                        SELECT course_id, count(*) AS total,
                               count(*) FILTER (WHERE wrong_count > 0 AND mastered_at IS NULL) AS wrong,
                               count(*) FILTER (WHERE mastered_at IS NOT NULL) AS mastered
                          FROM vocab_entries WHERE student_id = :student AND center_id = :center
                         GROUP BY course_id ORDER BY max(updated_at) DESC, course_id""")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> new VocabCourse(rs.getObject("course_id", UUID.class), null, null, rs.getInt("total"), rs.getInt("wrong"), rs.getInt("mastered")))
                .list();
        Map<UUID, PublishedCourses.Outline> outlines = languages.outlines(centerId, studentId, summary.stream().map(VocabCourse::courseId).toList());
        List<VocabCourse> courses = summary.stream().map(c -> {
            PublishedCourses.Outline outline = outlines.get(c.courseId());
            return new VocabCourse(c.courseId(), outline == null ? null : outline.title(), outline == null ? null : outline.world(), c.total(), c.wrong(), c.mastered());
        }).toList();

        String trimmed = query == null ? "" : query.strip();
        if (trimmed.length() > QUERY_MAX) {
            trimmed = trimmed.substring(0, QUERY_MAX);
        }
        // Escape ký tự đặc biệt của LIKE: em gõ "50%" tìm đúng chữ đó, không phải mẫu.
        String like = "%" + trimmed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        List<Row> rows = rows(studentId, centerId, courseId, filter, trimmed, like, paging.size(), paging.offset());
        long total = rows.isEmpty() ? 0 : rows.get(0).total();
        if (rows.isEmpty() && paging.page() > 0) {
            // Trang quá cuối (liên kết cũ, vừa thuộc hết từ): cửa sổ đếm không có dòng nào để đọc, nên hỏi lại một dòng đầu để biết tổng.
            List<Row> first = rows(studentId, centerId, courseId, filter, trimmed, like, 1, 0);
            total = first.isEmpty() ? 0 : first.get(0).total();
        }
        // Chỉ ký cho khoá còn được dạy (có bản xuất bản) và em còn hạn: hết hạn hay bị gỡ thì sổ vẫn hiện chữ, không còn hình và tiếng của khoá trả phí.
        // Chỉ id media của các dòng thuộc khoá được ký mới đi vào câu ký: ký theo trung tâm soạn nên id của khoá hết hạn cùng trung tâm cũng ra URL.
        Instant now = Instant.now();
        Set<UUID> active = enrollments.list(studentId, centerId).stream().filter(e -> e.activeAt(now)).map(StudentEnrollments.Entitlement::courseId)
                .filter(outlines::containsKey).collect(java.util.stream.Collectors.toSet());
        Set<UUID> signable = rows.stream().map(r -> r.item().courseId()).filter(active::contains).collect(java.util.stream.Collectors.toSet());
        Set<UUID> mediaIds = new HashSet<>();
        for (Row row : rows) {
            if (!signable.contains(row.item().courseId())) {
                continue;
            }
            if (row.imageId() != null) {
                mediaIds.add(row.imageId());
            }
            if (row.audioId() != null) {
                mediaIds.add(row.audioId());
            }
        }
        Map<UUID, String> urls = published.mediaUrls(signable, mediaIds);
        List<VocabItem> items = rows.stream().map(r -> {
            VocabItem i = r.item();
            boolean sign = signable.contains(i.courseId());
            return new VocabItem(i.termKey(), i.courseId(), i.term(), i.meaning(), i.phonetic(), i.example(), sign && r.imageId() != null ? urls.get(r.imageId()) : null,
                    sign && r.audioId() != null ? urls.get(r.audioId()) : null, i.seenCount(), i.wrongCount(), i.streak(), i.mastered());
        }).toList();
        return new VocabBook(courses, new PageResponse<>(items, paging.page(), paging.size(), total));
    }
}
