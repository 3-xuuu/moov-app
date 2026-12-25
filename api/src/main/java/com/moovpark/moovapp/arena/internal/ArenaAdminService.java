package com.moovpark.moovapp.arena.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.web.PageResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Moov admin quản lý Đấu trường (A10): mùa, chủ đề và bộ câu hỏi. Quyền do {@code SecurityConfig} (MOOV_ADMIN) lo; mọi thay đổi ghi {@code audit_log} trong cùng
 * transaction.
 *
 * <p>Luật giữ cho Đấu trường chạy đúng: các mùa KHÔNG chồng nhau (mùa hiện tại là mùa chứa thời điểm bây giờ, chồng nhau thì không xác định); mùa đã có
 * trận hay điểm hạng không xoá được (điểm hạng tính theo mùa); chủ đề không xoá, chỉ ẩn (trận cũ trỏ vào nó); câu hỏi chỉ thuộc chủ đề BANK (chủ đề
 * GENERATED do server sinh câu); đáp án nằm ở cột {@code correct_index}, endpoint này là nơi DUY NHẤT trả đáp án ra ngoài và chỉ cho Moov admin.</p>
 */
@Service
class ArenaAdminService {

    static final int MAX_CSV_CHARS = 200_000;
    static final int PROMPT_MAX = 300;
    static final int OPTION_MAX = 100;

    record SeasonAdmin(UUID id, String name, Instant startsAt, Instant endsAt, boolean current, long matches, long players) {
    }

    record TopicAdmin(UUID id, String key, String name, String kind, boolean enabled, int sortOrder, long questions, long enabledQuestions) {
    }

    /** @param correctIndex 0 đến 3, chỉ số của đáp án đúng trong {@code options} */
    record QuestionAdmin(UUID id, String prompt, List<String> options, int correctIndex, boolean enabled, Instant createdAt, String kind, List<String> lefts, Integer slots) {
    }

    /** @param line số dòng trong file (từ 1); @param reason COLUMNS, PROMPT, OPTION, OPTIONS_DUPLICATE, CORRECT, DUPLICATE */
    record QuestionImportError(int line, String reason) {
    }

    /** Không có lỗi: {@code imported} là số câu đã thêm. Có lỗi: không thêm gì ({@code imported = 0}) và {@code errors} nói từng dòng sai. */
    record QuestionImportResult(int imported, List<QuestionImportError> errors) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final AuditLog audit;
    private final PlatformSettings settings;

    ArenaAdminService(JdbcClient jdbc, ObjectMapper json, AuditLog audit, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
        this.settings = settings;
    }

    // ── Mùa ──────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    List<SeasonAdmin> seasons() {
        return jdbc.sql("""
                        SELECT s.id, s.name, s.starts_at, s.ends_at, (s.starts_at <= now() AND s.ends_at > now()) AS current,
                               (SELECT count(*) FROM arena_matches m WHERE m.season_id = s.id) AS matches,
                               (SELECT count(*) FROM arena_ratings r WHERE r.season_id = s.id) AS players
                          FROM arena_seasons s ORDER BY s.starts_at DESC""")
                .query((rs, i) -> season(rs)).list();
    }

    @Transactional
    SeasonAdmin createSeason(String name, Instant startsAt, Instant endsAt, UUID actor) {
        checkRange(startsAt, endsAt);
        lockSeasons();
        checkNoOverlap(null, startsAt, endsAt);
        UUID id = jdbc.sql("INSERT INTO arena_seasons (name, starts_at, ends_at) VALUES (:name, :starts, :ends) RETURNING id")
                .param("name", name).param("starts", at(startsAt)).param("ends", at(endsAt)).query(UUID.class).single();
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.season_create", "arena_season", id.toString(), Map.of("name", name, "startsAt", startsAt.toString(), "endsAt", endsAt.toString()));
        return season(id);
    }

    /**
     * Sửa mùa. Mùa đã bắt đầu thì KHÔNG đổi được ngày bắt đầu (trận và điểm hạng đã tính từ mốc đó); ngày kết thúc đổi được (kéo dài hay rút ngắn,
     * kể cả rút về quá khứ để kết thúc sớm).
     */
    @Transactional
    SeasonAdmin updateSeason(UUID id, String name, Instant startsAt, Instant endsAt, UUID actor) {
        checkRange(startsAt, endsAt);
        lockSeasons();
        SeasonAdmin before = seasonOrThrow(id);
        if (!before.startsAt().equals(startsAt) && !before.startsAt().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "SEASON_STARTED", "Mùa đã bắt đầu nên không đổi được ngày bắt đầu.");
        }
        checkNoOverlap(id, startsAt, endsAt);
        jdbc.sql("UPDATE arena_seasons SET name = :name, starts_at = :starts, ends_at = :ends WHERE id = :id")
                .param("name", name).param("starts", at(startsAt)).param("ends", at(endsAt)).param("id", id).update();
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.season_update", "arena_season", id.toString(),
                Map.of("name", name, "startsAt", startsAt.toString(), "endsAt", endsAt.toString(), "beforeEndsAt", before.endsAt().toString()));
        return season(id);
    }

    @Transactional
    void deleteSeason(UUID id, UUID actor) {
        lockSeasons();
        SeasonAdmin season = seasonOrThrow(id);
        if (season.matches() > 0 || season.players() > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "SEASON_IN_USE", "Mùa đã có trận hoặc điểm hạng nên không xoá được.");
        }
        jdbc.sql("DELETE FROM arena_seasons WHERE id = :id").param("id", id).update();
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.season_delete", "arena_season", id.toString(), Map.of("name", season.name()));
    }

    // ── Chủ đề ───────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    List<TopicAdmin> topics() {
        return jdbc.sql("""
                        SELECT t.id, t.key, t.name, t.kind, t.enabled, t.sort_order,
                               (SELECT count(*) FROM arena_questions q WHERE q.topic_id = t.id) AS questions,
                               (SELECT count(*) FROM arena_questions q WHERE q.topic_id = t.id AND q.enabled) AS enabled_questions
                          FROM arena_topics t ORDER BY t.sort_order, t.key""")
                .query((rs, i) -> topic(rs)).list();
    }

    /** Chủ đề mới luôn là BANK (chủ đề GENERATED cần code sinh câu, thêm bằng migration). */
    @Transactional
    TopicAdmin createTopic(String key, String name, UUID actor) {
        UUID id;
        try {
            id = jdbc.sql("""
                            INSERT INTO arena_topics (key, name, kind, sort_order)
                            VALUES (:key, :name, 'BANK', COALESCE((SELECT max(sort_order) + 1 FROM arena_topics), 0)) RETURNING id""")
                    .param("key", key).param("name", name).query(UUID.class).single();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "TOPIC_KEY_TAKEN", "Mã chủ đề này đã có.");
        }
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.topic_create", "arena_topic", id.toString(), Map.of("key", key, "name", name));
        return topic(id);
    }

    /** Sửa tên, ẩn hiện và thứ tự (trường null là giữ nguyên). Ẩn chủ đề thì sảnh không hiện nữa; trận cũ vẫn giữ. */
    @Transactional
    TopicAdmin updateTopic(UUID id, String name, Boolean enabled, Integer sortOrder, UUID actor) {
        TopicAdmin before = topicOrThrow(id);
        jdbc.sql("UPDATE arena_topics SET name = COALESCE(:name, name), enabled = COALESCE(:enabled, enabled), sort_order = COALESCE(:sort, sort_order) WHERE id = :id")
                .param("name", name).param("enabled", enabled).param("sort", sortOrder).param("id", id).update();
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.topic_update", "arena_topic", id.toString(),
                Map.of("key", before.key(), "name", name == null ? before.name() : name, "enabled", enabled == null ? before.enabled() : enabled));
        return topic(id);
    }

    // ── Câu hỏi ──────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    PageResponse<QuestionAdmin> questions(UUID topicId, String query, int page, int size) {
        topicOrThrow(topicId);
        String like = query == null || query.isBlank() ? null : "%" + query.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        long total = jdbc.sql("SELECT count(*) FROM arena_questions WHERE topic_id = :topic AND (CAST(:like AS text) IS NULL OR lower(prompt) LIKE :like)")
                .param("topic", topicId).param("like", like).query(Long.class).single();
        List<QuestionAdmin> items = jdbc.sql("""
                        SELECT id, prompt, options, correct_index, enabled, created_at, kind, lefts, slots FROM arena_questions
                         WHERE topic_id = :topic AND (CAST(:like AS text) IS NULL OR lower(prompt) LIKE :like)
                         ORDER BY created_at DESC, id LIMIT :size OFFSET :offset""")
                .param("topic", topicId).param("like", like).param("size", size).param("offset", (long) page * size)
                .query((rs, i) -> question(rs)).list();
        return new PageResponse<>(items, page, size, total);
    }

    @Transactional
    QuestionAdmin createQuestion(UUID topicId, String kind, String prompt, List<String> options, int correctIndex, List<String> lefts, Integer slots, UUID actor) {
        TopicAdmin topic = bankTopicForUpdate(topicId);
        ValidQuestion question = validate(kind, prompt, options, correctIndex, lefts, slots);
        if (topic.questions() >= settings.getInt("arena.max_questions_per_topic")) {
            throw new ApiException(HttpStatus.CONFLICT, "TOPIC_FULL", "Chủ đề đã đủ số câu tối đa.");
        }
        UUID id = jdbc.sql("INSERT INTO arena_questions (topic_id, prompt, options, correct_index, kind, lefts, slots) VALUES (:topic, :prompt, CAST(:options AS jsonb), :correct, :kind, CAST(:lefts AS jsonb), :slots) RETURNING id")
                .param("topic", topicId).param("prompt", question.prompt()).param("options", write(question.options())).param("correct", question.correctIndex()).param("kind", question.kind())
                .param("lefts", question.lefts() == null ? null : write(question.lefts())).param("slots", question.slots()).query(UUID.class).single();
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.question_create", "arena_question", id.toString(), Map.of("topic", topic.key()));
        return questionById(id);
    }

    @Transactional
    QuestionAdmin updateQuestion(UUID id, String kind, String prompt, List<String> options, int correctIndex, List<String> lefts, Integer slots, boolean enabled, UUID actor) {
        ValidQuestion question = validate(kind, prompt, options, correctIndex, lefts, slots);
        int updated = jdbc.sql("UPDATE arena_questions SET prompt = :prompt, options = CAST(:options AS jsonb), correct_index = :correct, kind = :kind, lefts = CAST(:lefts AS jsonb), slots = :slots, enabled = :enabled WHERE id = :id")
                .param("prompt", question.prompt()).param("options", write(question.options())).param("correct", question.correctIndex()).param("kind", question.kind())
                .param("lefts", question.lefts() == null ? null : write(question.lefts())).param("slots", question.slots()).param("enabled", enabled).param("id", id).update();
        if (updated == 0) {
            throw questionNotFound();
        }
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.question_update", "arena_question", id.toString(), Map.of("enabled", enabled));
        return questionById(id);
    }

    /** Xoá thật: trận cũ giữ bản chép bộ câu của chính nó ({@code arena_matches.questions}), không trỏ vào bảng này. */
    @Transactional
    void deleteQuestion(UUID id, UUID actor) {
        if (jdbc.sql("DELETE FROM arena_questions WHERE id = :id").param("id", id).update() == 0) {
            throw questionNotFound();
        }
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.question_delete", "arena_question", id.toString(), Map.of());
    }

    /**
     * Nhập CSV vào một chủ đề BANK: TẤT CẢ HOẶC KHÔNG GÌ. Mọi dòng được kiểm trước; có dòng sai thì không thêm gì và trả danh sách dòng sai (người soạn sửa
     * file một lần rồi nhập lại, không phải lần theo câu nào đã vào câu nào chưa). Câu trùng nội dung với câu đã có trong chủ đề, hoặc trùng ngay trong
     * file, là dòng sai {@code DUPLICATE}.
     */
    @Transactional
    QuestionImportResult importQuestions(UUID topicId, String csv, UUID actor) {
        TopicAdmin topic = bankTopicForUpdate(topicId);
        if (csv.length() > MAX_CSV_CHARS) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "CSV_TOO_LARGE", "File quá lớn.");
        }
        List<ArenaCsv.Row> rows = ArenaCsv.parse(csv);
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CSV_EMPTY", "File không có câu hỏi nào.");
        }
        int maxRows = settings.getInt("arena.import_max_rows");
        if (rows.size() > maxRows) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CSV_TOO_MANY_ROWS", "Mỗi lần nhập tối đa " + maxRows + " câu.");
        }
        Set<String> seen = new HashSet<>(jdbc.sql("SELECT prompt FROM arena_questions WHERE topic_id = :topic").param("topic", topicId).query(String.class).list().stream().map(ArenaAdminService::fold).toList());
        List<QuestionImportError> errors = new ArrayList<>();
        List<ValidQuestion> valid = new ArrayList<>();
        for (ArenaCsv.Row row : rows) {
            String reason = null;
            ValidQuestion question = null;
            List<String> cells = withoutTrailingBlanks(row.cells());
            if (cells.size() != 6) {
                reason = "COLUMNS";
            } else {
                Integer correct = correctOf(cells.get(5));
                if (correct == null) {
                    reason = "CORRECT";
                } else {
                    try {
                        question = check(cells.get(0), cells.subList(1, 5), correct);
                    } catch (QuestionInvalid e) {
                        reason = e.reason();
                    }
                }
            }
            if (reason == null && !seen.add(fold(question.prompt()))) {
                reason = "DUPLICATE";
            }
            if (reason != null) {
                errors.add(new QuestionImportError(row.line(), reason));
            } else {
                valid.add(question);
            }
        }
        if (!errors.isEmpty()) {
            return new QuestionImportResult(0, errors);
        }
        if (topic.questions() + valid.size() > settings.getInt("arena.max_questions_per_topic")) {
            throw new ApiException(HttpStatus.CONFLICT, "TOPIC_FULL", "Chủ đề sẽ vượt số câu tối đa.");
        }
        for (ValidQuestion question : valid) {
            jdbc.sql("INSERT INTO arena_questions (topic_id, prompt, options, correct_index) VALUES (:topic, :prompt, CAST(:options AS jsonb), :correct)")
                    .param("topic", topicId).param("prompt", question.prompt()).param("options", write(question.options())).param("correct", question.correctIndex()).update();
        }
        audit.record(AuditLog.ACTOR_STAFF, actor, null, "arena.question_import", "arena_topic", topicId.toString(), Map.of("topic", topic.key(), "count", valid.size()));
        return new QuestionImportResult(valid.size(), List.of());
    }

    // ── Kiểm tra ─────────────────────────────────────────────────────────────

    /** Excel hay xuất thêm dấu phân cách cuối dòng ({@code ...;1;}): bỏ các ô trống thừa ở cuối, giữ nguyên ô trống ở giữa (đó mới là lỗi). */
    private static List<String> withoutTrailingBlanks(List<String> cells) {
        int end = cells.size();
        while (end > 6 && cells.get(end - 1).isBlank()) {
            end--;
        }
        return cells.subList(0, end);
    }

    private record ValidQuestion(String kind, String prompt, List<String> options, int correctIndex, List<String> lefts, Integer slots) {
        ValidQuestion(String prompt, List<String> options, int correctIndex) {
            this("CHOICE", prompt, options, correctIndex, null, null);
        }
    }

    /** {@code reason} dùng chung mã với {@link QuestionImportError}. */
    private static final class QuestionInvalid extends RuntimeException {
        private final String reason;

        QuestionInvalid(String reason) {
            super(reason, null, false, false);
            this.reason = reason;
        }

        String reason() {
            return reason;
        }
    }

    private ValidQuestion validate(String kind, String prompt, List<String> options, int correctIndex, List<String> lefts, Integer slots) {
        try {
            return checkKind(kind, prompt, options, correctIndex, lefts, slots);
        } catch (QuestionInvalid e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUESTION_" + e.reason(), "Câu hỏi không hợp lệ (" + e.reason() + ").");
        }
    }

    /** Mỗi loại câu có luật riêng (xem V130); trắc nghiệm đi đường {@link #check} như trước (cũng là đường của nhập CSV). */
    private static ValidQuestion checkKind(String rawKind, String prompt, List<String> options, int correctIndex, List<String> lefts, Integer slots) {
        String kind = rawKind == null || rawKind.isBlank() ? "CHOICE" : rawKind;
        if ("CHOICE".equals(kind)) {
            return check(prompt, options, correctIndex);
        }
        String cleanPrompt = clean(prompt);
        if (cleanPrompt.isEmpty() || cleanPrompt.length() > PROMPT_MAX) {
            throw new QuestionInvalid("PROMPT");
        }
        return switch (kind) {
            case "ORDER" -> new ValidQuestion(kind, cleanPrompt, distinctTexts(options, 3, 5), 0, null, null);
            case "MATCH" -> {
                List<String> rights = distinctTexts(options, 3, 4);
                List<String> cleanLefts = distinctTexts(lefts, rights.size(), rights.size());
                yield new ValidQuestion(kind, cleanPrompt, rights, 0, cleanLefts, null);
            }
            case "FILL" -> {
                List<String> bank = distinctTexts(options, 3, 6);
                if (slots == null || slots < 1 || slots > 3 || slots >= bank.size()) {
                    throw new QuestionInvalid("SLOTS");
                }
                // Số chỗ trống ghi trong câu phải đúng bằng số đáp án (ba gạch dưới liền nhau là một chỗ).
                int blanks = (cleanPrompt.length() - cleanPrompt.replace("___", "").length()) / 3;
                if (blanks != slots) {
                    throw new QuestionInvalid("BLANKS");
                }
                yield new ValidQuestion(kind, cleanPrompt, bank, 0, null, slots);
            }
            default -> throw new QuestionInvalid("KIND");
        };
    }

    /** Danh sách chữ đã làm sạch: {@code min} đến {@code max} mục, mỗi mục không trống, không quá {@link #OPTION_MAX} ký tự, không trùng nhau (so không phân biệt dấu và hoa thường). */
    private static List<String> distinctTexts(List<String> raw, int min, int max) {
        if (raw == null || raw.size() < min || raw.size() > max) {
            throw new QuestionInvalid("OPTION");
        }
        List<String> out = new ArrayList<>(raw.size());
        Set<String> distinct = new HashSet<>();
        for (String item : raw) {
            String cleaned = clean(item);
            if (cleaned.isEmpty() || cleaned.length() > OPTION_MAX) {
                throw new QuestionInvalid("OPTION");
            }
            if (!distinct.add(fold(cleaned))) {
                throw new QuestionInvalid("OPTIONS_DUPLICATE");
            }
            out.add(cleaned);
        }
        return List.copyOf(out);
    }

    private static ValidQuestion check(String prompt, List<String> options, int correctIndex) {
        String cleanPrompt = clean(prompt);
        if (cleanPrompt.isEmpty() || cleanPrompt.length() > PROMPT_MAX) {
            throw new QuestionInvalid("PROMPT");
        }
        if (options == null || options.size() != 4 || correctIndex < 0 || correctIndex > 3) {
            throw new QuestionInvalid("OPTION");
        }
        List<String> cleanOptions = new ArrayList<>(4);
        Set<String> distinct = new HashSet<>();
        for (String option : options) {
            String cleaned = clean(option);
            if (cleaned.isEmpty() || cleaned.length() > OPTION_MAX) {
                throw new QuestionInvalid("OPTION");
            }
            cleanOptions.add(cleaned);
            if (!distinct.add(fold(cleaned))) {
                throw new QuestionInvalid("OPTIONS_DUPLICATE");
            }
        }
        return new ValidQuestion(cleanPrompt, List.copyOf(cleanOptions), correctIndex);
    }

    /** Cắt khoảng trắng hai đầu, gộp khoảng trắng và xuống dòng thành một dấu cách; ký tự điều khiển khác bị bỏ (em đọc chữ thuần). */
    private static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFC);
        StringBuilder out = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isWhitespace(c)) {
                out.append(' ');
            } else if (!Character.isISOControl(c)) {
                out.append(c);
            }
        }
        return out.toString().replaceAll(" {2,}", " ").trim();
    }

    private static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).trim();
    }

    /** A đến D hoặc 1 đến 4 (không phân biệt hoa thường) thành chỉ số 0 đến 3; sai thì null. */
    private static Integer correctOf(String raw) {
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (value.length() != 1) {
            return null;
        }
        char c = value.charAt(0);
        if (c >= 'A' && c <= 'D') {
            return c - 'A';
        }
        if (c >= '1' && c <= '4') {
            return c - '1';
        }
        return null;
    }

    private static void checkRange(Instant startsAt, Instant endsAt) {
        if (!endsAt.isAfter(startsAt)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SEASON_RANGE_INVALID", "Ngày kết thúc phải sau ngày bắt đầu.");
        }
    }

    /** Khoá advisory theo giao dịch: hai Moov admin cùng tạo mùa không cùng lọt qua phép kiểm "không chồng nhau". */
    private void lockSeasons() {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)").param("key", 0x4152534EL).query().singleRow();
    }

    private void checkNoOverlap(UUID selfId, Instant startsAt, Instant endsAt) {
        boolean overlap = jdbc.sql("SELECT EXISTS (SELECT 1 FROM arena_seasons WHERE starts_at < :ends AND ends_at > :starts AND (CAST(:self AS uuid) IS NULL OR id <> :self))")
                .param("starts", at(startsAt)).param("ends", at(endsAt)).param("self", selfId).query(Boolean.class).single();
        if (overlap) {
            throw new ApiException(HttpStatus.CONFLICT, "SEASON_OVERLAP", "Mùa này chồng lên một mùa khác.");
        }
    }

    // ── Đọc ──────────────────────────────────────────────────────────────────

    private SeasonAdmin season(UUID id) {
        return seasons().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    private SeasonAdmin seasonOrThrow(UUID id) {
        return seasons().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ARENA_SEASON_NOT_FOUND", "Không tìm thấy mùa."));
    }

    private TopicAdmin topic(UUID id) {
        return topics().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
    }

    private TopicAdmin topicOrThrow(UUID id) {
        return topics().stream().filter(t -> t.id().equals(id)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ARENA_TOPIC_NOT_FOUND", "Không tìm thấy chủ đề."));
    }

    /** Chủ đề BANK, khoá dòng chủ đề để hai lần thêm câu cùng lúc không cùng vượt trần. */
    private TopicAdmin bankTopicForUpdate(UUID id) {
        jdbc.sql("SELECT 1 FROM arena_topics WHERE id = :id FOR UPDATE").param("id", id).query(Integer.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ARENA_TOPIC_NOT_FOUND", "Không tìm thấy chủ đề."));
        TopicAdmin topic = topicOrThrow(id);
        if (!"BANK".equals(topic.kind())) {
            throw new ApiException(HttpStatus.CONFLICT, "TOPIC_NOT_BANK", "Chủ đề này do hệ thống tự sinh câu, không soạn câu hỏi.");
        }
        return topic;
    }

    private QuestionAdmin questionById(UUID id) {
        return jdbc.sql("SELECT id, prompt, options, correct_index, enabled, created_at, kind, lefts, slots FROM arena_questions WHERE id = :id").param("id", id).query((rs, i) -> question(rs)).optional()
                .orElseThrow(ArenaAdminService::questionNotFound);
    }

    private static ApiException questionNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ARENA_QUESTION_NOT_FOUND", "Không tìm thấy câu hỏi.");
    }

    private static OffsetDateTime at(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static SeasonAdmin season(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new SeasonAdmin(rs.getObject("id", UUID.class), rs.getString("name"), rs.getObject("starts_at", OffsetDateTime.class).toInstant(),
                rs.getObject("ends_at", OffsetDateTime.class).toInstant(), rs.getBoolean("current"), rs.getLong("matches"), rs.getLong("players"));
    }

    private static TopicAdmin topic(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new TopicAdmin(rs.getObject("id", UUID.class), rs.getString("key"), rs.getString("name"), rs.getString("kind"), rs.getBoolean("enabled"), rs.getInt("sort_order"),
                rs.getLong("questions"), rs.getLong("enabled_questions"));
    }

    private QuestionAdmin question(java.sql.ResultSet rs) throws java.sql.SQLException {
        try {
            List<String> options = json.readValue(rs.getString("options"), json.getTypeFactory().constructCollectionType(List.class, String.class));
            String rawLefts = rs.getString("lefts");
            List<String> lefts = rawLefts == null ? null : json.readValue(rawLefts, json.getTypeFactory().constructCollectionType(List.class, String.class));
            int slots = rs.getInt("slots");
            return new QuestionAdmin(rs.getObject("id", UUID.class), rs.getString("prompt"), options, rs.getInt("correct_index"), rs.getBoolean("enabled"),
                    rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("kind"), lefts, rs.wasNull() ? null : slots);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Câu hỏi Đấu trường có options không đọc được", e);
        }
    }

    private String write(List<String> options) {
        try {
            return json.writeValueAsString(options);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
