package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CoursePublished;
import com.moovpark.moovapp.content.ReadAloudAudio;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.platform.RateLimiter;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Giọng đọc AI của khoá (Nhóm 11, K8; trả phí từ V147), phần báo giá và xếp việc. Trung tâm bật cho từng khoá (miễn phí, có tác dụng ngay với bản đã xuất bản); audio chỉ được dựng theo một đơn
 * ({@link ReadAloudOrders}): chủ trung tâm xác nhận giá ({@link #confirm}), hoặc phần còn thiếu nằm trọn trong ký tự dư của trung tâm (sau khi xuất bản lại, hay nút "Dựng lại"). {@link ReadAloudRunner}
 * dựng ở nền.
 *
 * <p>Xuất bản không bao giờ chờ hay hỏng vì chỗ này: người nghe {@link CoursePublished} chạy sau commit, tự bắt mọi lỗi và chỉ ghi log. Chữ chưa có audio thì máy của em đọc thay.</p>
 *
 * <p>Khác các job AI khác (V111): không giữ chỗ "mỗi trung tâm một job", thay vào đó mỗi KHOÁ một job TTS đang chờ hay chạy. Hạn mức {@code read_aloud.jobs_per_day} chỉ áp cho lượt KHÔNG trả
 * credit (tự chạy, "Dựng lại"): trung tâm trả tiền cho nhiều khoá trong một ngày không bị chặn.</p>
 */
@Service
class ReadAloudJobs {

    private static final Logger log = LoggerFactory.getLogger(ReadAloudJobs.class);
    private static final Duration DAY = Duration.ofDays(1);

    /**
     * Việc cần làm cho một tập ngôn ngữ, sau khi áp trần.
     *
     * @param todo chữ cần gọi TTS; @param tooLong chữ chưa có audio dài hơn trần một đoạn; @param overCap chữ chưa có audio vượt trần cả khoá
     */
    record Plan(List<ReadAloudAudio.Text> todo, int tooLong, int overCap) {

        int chars() {
            return todo.stream().mapToInt(text -> text.plain().length()).sum();
        }
    }

    /**
     * Một ngôn ngữ của khoá.
     *
     * @param voice     tên giọng AI (setting {@code read_aloud.voices}), null là ngôn ngữ chưa có giọng: không chọn được; @param selected trung tâm chọn tạo giọng; @param chars ký tự chưa có audio (đã áp trần, tính riêng ngôn ngữ này)
     * @param sentencesOnly không phải ngôn ngữ của khoá, chỉ có mặt vì khoá có câu luyện nói tiếng Anh
     */
    record VoiceLanguage(String code, String voice, boolean selected, int texts, int voiced, int chars, boolean sentencesOnly) {
    }

    /** Giá của một lượt tạo; {@code credits} là số client gửi lại khi xác nhận. */
    record VoiceQuote(int texts, int chars, int leftoverUsed, int credits, long leftoverAfter) {
    }

    /**
     * Trạng thái cho Studio.
     *
     * @param available dựng được không (AI bật, công tắc {@code read_aloud.enabled}, cổng có TTS, trung tâm dùng credit); @param readAloud khoá đang đọc to với học sinh
     * @param enabled   trung tâm đã bật Giọng đọc AI; @param narrated khoá cho em nhỏ: đọc to và tự đọc kể cả khi chưa bật
     * @param texts     số chữ trong phạm vi (ngôn ngữ đã chọn; mọi ngôn ngữ nếu chưa bật); @param voiced đã có audio; @param tooLong, overCap bị bỏ qua, không tính tiền
     * @param job       NONE, PENDING, RUNNING, DONE hay FAILED (job TTS gần nhất); @param errorCode chỉ khi FAILED
     * @param missing   giá tạo phần còn thiếu, null nếu không thiếu gì; @param renewal giá tạo lại mọi đoạn còn giọng cũ (kèm phần còn thiếu), null nếu không có đoạn giọng cũ
     * @param balance   số dư credit, chỉ chủ trung tâm thấy (null với giáo viên)
     */
    record VoiceStatus(boolean available, boolean readAloud, boolean enabled, boolean narrated, int texts, int voiced, int tooLong, int overCap, String job, String errorCode, Instant finishedAt,
                       List<VoiceLanguage> languages, int charsPerCredit, long leftoverChars, VoiceQuote missing, VoiceQuote renewal, Integer balance, ReadAloudOrders.VoiceOrder lastOrder) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final PlatformSettings settings;
    private final RateLimiter limiter;
    private final AuditLog audit;
    private final AiGateway gateway;
    private final ReadAloudAudio readAloud;
    private final ReadAloudOrders orders;
    private final CenterStatusGuard centerStatus;
    private final CreditQuery credits;
    private final TransactionTemplate requiresNew;
    private final StudioJobStore jobStore;

    ReadAloudJobs(JdbcClient jdbc, ObjectMapper json, PlatformSettings settings, RateLimiter limiter, AuditLog audit, AiGateway gateway, ReadAloudAudio readAloud, ReadAloudOrders orders,
                  CenterStatusGuard centerStatus, CreditQuery credits, PlatformTransactionManager txManager, StudioJobStore jobStore) {
        this.jobStore = jobStore;
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
        this.limiter = limiter;
        this.audit = audit;
        this.gateway = gateway;
        this.readAloud = readAloud;
        this.orders = orders;
        this.centerStatus = centerStatus;
        this.credits = credits;
        // Người nghe AFTER_COMMIT chạy khi transaction xuất bản đã commit nhưng còn gắn vào luồng: phải mở transaction MỚI, không thì ghi vào transaction đã xong và mất.
        this.requiresNew = new TransactionTemplate(txManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    boolean available() {
        return settings.getBoolean("ai.enabled") && settings.getBoolean("read_aloud.enabled") && gateway.canSynthesize();
    }

    /** Giọng theo ngôn ngữ (setting {@code read_aloud.voices}), chỉ các ngôn ngữ trong {@code languages}. */
    private Map<String, String> voices(Collection<String> languages) {
        Map<String, String> out = new LinkedHashMap<>();
        var configured = settings.get("read_aloud.voices");
        languages.forEach(language -> {
            if (configured.path(language).isTextual()) {
                out.put(language, configured.path(language).asText());
            }
        });
        return out;
    }

    /**
     * Các chữ cần gọi TTS trong {@code texts}, giữ thứ tự: ngôn ngữ có trong {@code voices}, nằm trong trần (mỗi đoạn {@code max_chars_per_text} ký tự; cả lượt {@code max_texts_per_course} đoạn và
     * {@code max_chars_per_course} ký tự, tính cả chữ đã có audio) và chưa có audio. {@code renew}: thêm các chữ có audio TTS khác giọng hiện tại; giọng thu thật không bao giờ bị thay. Báo giá và
     * worker cùng dùng method này nên không lệch nhau.
     */
    Plan plan(List<ReadAloudAudio.Text> texts, Map<String, ReadAloudAudio.Voiced> audio, Map<String, String> voices, boolean renew) {
        int perText = settings.getInt("read_aloud.max_chars_per_text");
        int maxTexts = settings.getInt("read_aloud.max_texts_per_course");
        long maxChars = settings.getInt("read_aloud.max_chars_per_course");
        List<ReadAloudAudio.Text> todo = new ArrayList<>();
        int tooLong = 0;
        int overCap = 0;
        int count = 0;
        long chars = 0;
        for (ReadAloudAudio.Text text : texts) {
            String voice = voices.get(text.language());
            if (voice == null) {
                continue;
            }
            int length = text.plain().length();
            ReadAloudAudio.Voiced have = audio.get(text.key());
            if (length > perText) {
                tooLong += have == null ? 1 : 0;
            } else if (count >= maxTexts || chars + length > maxChars) {
                overCap += have == null ? 1 : 0;
            } else {
                count++;
                chars += length;
                if (have == null || renew && !have.recorded() && !voice.equals(have.voice())) {
                    todo.add(text);
                }
            }
        }
        return new Plan(todo, tooLong, overCap);
    }

    // ── Đọc trạng thái và báo giá ─────────────────────────────────────────────

    /**
     * Trạng thái và giá của khoá (bản xuất bản mới nhất). Số liệu tính từ audio thật, không từ job, nên đúng cả khi job bị sót hay bị dọn. {@code owner}: kèm số dư credit.
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND} (chưa xuất bản hay khoá của trung tâm khác)
     */
    VoiceStatus status(UUID centerId, UUID courseId, boolean owner) {
        ReadAloudAudio.Course course = course(centerId, courseId);
        Map<String, ReadAloudAudio.Voiced> audio = readAloud.voiced(centerId, course.texts());
        Map<String, String> supported = voices(course.languages());
        Map<String, String> selected = selected(course);
        List<VoiceLanguage> languages = course.languages().stream().map(code -> {
            List<ReadAloudAudio.Text> texts = course.texts().stream().filter(text -> text.language().equals(code)).toList();
            int voiced = (int) texts.stream().filter(text -> audio.containsKey(text.key())).count();
            int chars = supported.containsKey(code) ? plan(texts, audio, Map.of(code, supported.get(code)), false).chars() : 0;
            return new VoiceLanguage(code, supported.get(code), course.chosen().contains(code), texts.size(), voiced, chars, code.equals(course.sentencesOnly()));
        }).toList();
        List<VoiceLanguage> scope = course.enabled() ? languages.stream().filter(language -> selected.containsKey(language.code())).toList() : languages;

        Plan missing = plan(course.texts(), audio, selected, false);
        Plan renewal = plan(course.texts(), audio, selected, true);
        long leftover = orders.leftover(centerId);
        Optional<CreditQuery.Issuing> wallet = credits.issuing(centerId);
        record Row(String status, String errorCode, Instant finishedAt) {
        }
        Row row = jdbc.sql("""
                        SELECT status, error_code, finished_at FROM ai_studio_jobs
                         WHERE course_id = :course AND center_id = :center AND kind = 'TTS' ORDER BY created_at DESC LIMIT 1""")
                .param("course", courseId).param("center", centerId)
                .query((rs, i) -> new Row(rs.getString("status"), rs.getString("error_code"), rs.getTimestamp("finished_at") == null ? null : rs.getTimestamp("finished_at").toInstant())).optional()
                .orElse(new Row("NONE", null, null));
        return new VoiceStatus(available() && wallet.isPresent(), course.narrated() || course.enabled(), course.enabled(), course.narrated(),
                scope.stream().mapToInt(VoiceLanguage::texts).sum(), scope.stream().mapToInt(VoiceLanguage::voiced).sum(), missing.tooLong(), missing.overCap(),
                row.status(), row.errorCode(), row.finishedAt(), languages, settings.getInt("read_aloud.chars_per_credit"), leftover,
                course.enabled() ? quote(missing, leftover) : null, course.enabled() && renewal.todo().size() > missing.todo().size() ? quote(renewal, leftover) : null,
                owner ? wallet.map(CreditQuery.Issuing::balance).orElse(null) : null, orders.latest(centerId, courseId).orElse(null));
    }

    private VoiceQuote quote(Plan plan, long leftover) {
        if (plan.todo().isEmpty()) {
            return null;
        }
        ReadAloudOrders.Price price = price(plan, leftover);
        return new VoiceQuote(plan.todo().size(), price.chars(), price.leftoverUsed(), price.credits(), price.leftoverAfter());
    }

    private ReadAloudOrders.Price price(Plan plan, long leftover) {
        return ReadAloudOrders.Price.of(plan.chars(), leftover, settings.getInt("read_aloud.chars_per_credit"));
    }

    /** Ngôn ngữ trung tâm chọn, còn trong bản xuất bản và đang có giọng, kèm tên giọng. */
    private Map<String, String> selected(ReadAloudAudio.Course course) {
        return voices(course.languages().stream().filter(course.chosen()::contains).toList());
    }

    private ReadAloudAudio.Course course(UUID centerId, UUID courseId) {
        return readAloud.course(centerId, courseId).orElseThrow(ReadAloudJobs::notFound);
    }

    // ── Bật và trả tiền ───────────────────────────────────────────────────────

    /**
     * Bật, tắt và chọn ngôn ngữ cho khoá (miễn phí, chưa tạo gì).
     *
     * @throws ApiException 404 {@code COURSE_NOT_FOUND}; 400 {@code READ_ALOUD_LANGUAGE_INVALID} (bật mà không chọn, hay chọn ngôn ngữ khoá không có hoặc chưa có giọng); 409 {@code CENTER_NOT_EDITABLE}
     */
    VoiceStatus configure(UUID centerId, UUID staffId, UUID courseId, boolean enabled, List<String> languages) {
        ReadAloudAudio.Course course = course(centerId, courseId);
        List<String> chosen = languages == null ? List.of() : languages.stream().distinct().toList();
        if (enabled && (chosen.isEmpty() || !course.languages().containsAll(chosen) || voices(chosen).size() != chosen.size())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "READ_ALOUD_LANGUAGE_INVALID", "Chọn ít nhất một ngôn ngữ của khoá đã có giọng đọc AI.");
        }
        // Tắt thì giữ lựa chọn cũ, để bật lại không phải chọn từ đầu.
        List<String> stored = enabled ? chosen : course.chosen();
        requiresNew.executeWithoutResult(status -> {
            if (!readAloud.configure(centerId, courseId, enabled, stored)) {
                throw notFound();
            }
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.read_aloud_settings", "course", courseId.toString(), Map.of("enabled", enabled, "languages", stored));
        });
        return status(centerId, courseId, true);
    }

    /**
     * Chủ trung tâm xác nhận giá: trừ credit và ký tự dư, ghi đơn, xếp job, tất cả trong một transaction. Gửi lại cùng {@code requestId} (bấm đúp, mạng lỗi) không trừ lần hai.
     *
     * @param expectedCredits số credit chủ trung tâm đã thấy: giá tính lại ở đây mà khác thì từ chối, không tự trừ số khác
     * @param renew           tạo lại cả các đoạn còn giọng cũ
     * @throws ApiException 503 {@code READ_ALOUD_OFF}; 404 {@code COURSE_NOT_FOUND}; 409 {@code READ_ALOUD_NOT_ENABLED}, {@code READ_ALOUD_NOTHING_TO_DO}, {@code READ_ALOUD_PRICE_CHANGED},
     *                      {@code READ_ALOUD_IN_PROGRESS}, {@code INSUFFICIENT_CREDIT}, {@code CENTER_NOT_ACTIVE}, {@code IDEMPOTENCY_KEY_REUSED}
     */
    VoiceStatus confirm(UUID centerId, UUID staffId, UUID courseId, UUID requestId, int expectedCredits, boolean renew) {
        requireAvailable(centerId);
        ReadAloudAudio.Course course = enabledCourse(centerId, courseId);
        requiresNew.executeWithoutResult(status -> {
            // Khoá dòng trung tâm trước mọi lần đọc: hai lần bấm hay hai khoá cùng lúc đi lần lượt.
            centerStatus.lockActive(centerId);
            Optional<ReadAloudOrders.Existing> existing = orders.byRequest(centerId, requestId);
            if (existing.isPresent()) {
                if (!existing.get().courseId().equals(courseId) || existing.get().renew() != renew) {
                    throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "requestId này đã được dùng cho một yêu cầu khác.");
                }
                return;
            }
            Map<String, String> voices = selected(course);
            Plan plan = plan(course.texts(), readAloud.voiced(centerId, course.texts()), voices, renew);
            requireWork(plan);
            ReadAloudOrders.Price price = price(plan, orders.leftover(centerId));
            // Job đang chạy vừa tạo thêm audio nên giá cũng vừa đổi: báo "đang tạo" thay vì "giá đổi".
            if (active(courseId)) {
                throw inProgress();
            }
            if (price.credits() != expectedCredits) {
                throw new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_PRICE_CHANGED", "Giá vừa thay đổi, xem lại trước khi xác nhận.", Map.of("credits", price.credits()));
            }
            place(centerId, staffId, courseId, course.versionId(), requestId, voices, renew, price).orElseThrow(ReadAloudJobs::inProgress);
        });
        return status(centerId, courseId, true);
    }

    /**
     * Nút "Dựng lại": tạo phần còn thiếu, CHỈ khi ký tự dư đủ trả (giáo viên bấm được nên không bao giờ trừ credit). Dùng sau một lượt lỗi: phần chưa tạo đã trả lại thành ký tự dư.
     *
     * @throws ApiException như {@link #confirm}, và 409 {@code READ_ALOUD_PAYMENT_REQUIRED} khi phải trả credit; 429 {@code RATE_LIMITED}
     */
    VoiceStatus rebuild(UUID centerId, UUID staffId, UUID courseId, boolean owner) {
        requireAvailable(centerId);
        ReadAloudAudio.Course course = enabledCourse(centerId, courseId);
        requiresNew.executeWithoutResult(status -> {
            centerStatus.lockActive(centerId);
            Map<String, String> voices = selected(course);
            Plan plan = plan(course.texts(), readAloud.voiced(centerId, course.texts()), voices, false);
            requireWork(plan);
            ReadAloudOrders.Price price = price(plan, orders.leftover(centerId));
            if (active(courseId)) {
                throw inProgress();
            }
            if (price.credits() > 0) {
                throw new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_PAYMENT_REQUIRED", "Phần còn thiếu phải trả code: chủ trung tâm xác nhận.", Map.of("credits", price.credits()));
            }
            place(centerId, staffId, courseId, course.versionId(), null, voices, false, price).orElseThrow(ReadAloudJobs::inProgress);
            limiter.check(limitKey(centerId), settings.getInt("read_aloud.jobs_per_day"), DAY);
        });
        return status(centerId, courseId, owner);
    }

    private void requireAvailable(UUID centerId) {
        if (!available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "READ_ALOUD_OFF", "Giọng đọc AI đang tắt.");
        }
        if (credits.issuing(centerId).isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_NOT_APPLICABLE", "Trung tâm kho Moov chưa dùng được Giọng đọc AI trả bằng code.");
        }
    }

    private ReadAloudAudio.Course enabledCourse(UUID centerId, UUID courseId) {
        ReadAloudAudio.Course course = course(centerId, courseId);
        if (!course.enabled()) {
            throw new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_NOT_ENABLED", "Khoá này chưa bật Giọng đọc AI.");
        }
        return course;
    }

    private static void requireWork(Plan plan) {
        if (plan.todo().isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_NOTHING_TO_DO", "Khoá không còn đoạn nào cần tạo giọng.");
        }
    }

    // ── Tự chạy ───────────────────────────────────────────────────────────────

    /** Sau commit của lần xuất bản: tạo giọng cho chữ mới nếu ký tự dư đủ trả. KHÔNG bao giờ trừ credit và KHÔNG ném lỗi (xem lớp). */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onPublished(CoursePublished event) {
        fillFromLeftover(event.centerId(), event.staffId(), event.courseId());
    }

    /**
     * Kết toán các đơn đã xong (hoàn tiền, trả ký tự dư), rồi tạo tiếp cho khoá đã xuất bản bản mới trong lúc job chạy: lúc xuất bản job cũ còn giữ chỗ nên {@link #onPublished} không xếp được.
     * Worker gọi trước mỗi lần nhận job, nên đơn nào kết thúc theo đường nào (kể cả bị dừng, worker chết) cũng được kết toán.
     */
    void settle() {
        for (ReadAloudOrders.Settled settled : orders.settleFinished()) {
            if (!readAloud.latestVersion(settled.centerId(), settled.courseId()).equals(Optional.of(settled.versionId()))) {
                fillFromLeftover(settled.centerId(), settled.staffId(), settled.courseId());
            }
        }
    }

    private void fillFromLeftover(UUID centerId, UUID staffId, UUID courseId) {
        try {
            if (!available()) {
                return;
            }
            ReadAloudAudio.Course course = readAloud.course(centerId, courseId).filter(ReadAloudAudio.Course::enabled).orElse(null);
            if (course == null) {
                return;
            }
            requiresNew.executeWithoutResult(status -> {
                centerStatus.lockActive(centerId);
                Map<String, String> voices = selected(course);
                Plan plan = plan(course.texts(), readAloud.voiced(centerId, course.texts()), voices, false);
                if (plan.todo().isEmpty() || active(courseId)) {
                    return;
                }
                ReadAloudOrders.Price price = price(plan, orders.leftover(centerId));
                if (price.credits() > 0) {
                    // Vượt ký tự dư: Studio báo giá, chủ trung tâm xác nhận.
                    return;
                }
                if (limiter.tryAcquire(limitKey(centerId), settings.getInt("read_aloud.jobs_per_day"), DAY)) {
                    place(centerId, staffId, courseId, course.versionId(), null, voices, false, price);
                } else {
                    // Hết hạn mức ngày: ghi job FAILED/DAILY_LIMIT để Studio báo được lý do, không có đơn và không gọi TTS.
                    insertJob(centerId, staffId, courseId, course.versionId(), json.createObjectNode()).ifPresent(job -> {
                        jdbc.sql("UPDATE ai_studio_jobs SET status = 'FAILED', error_code = 'DAILY_LIMIT', finished_at = now() WHERE id = :id").param("id", job).update();
                        jobStore.announceRejected(job, centerId, staffId, "TTS", courseId, "DAILY_LIMIT");
                    });
                }
            });
        } catch (RuntimeException e) {
            // Chỉ LOẠI lỗi: xuất bản đã xong, bấm "Dựng lại" ở Studio được.
            log.warn("Không xếp được job giọng đọc của khoá {}: {}", courseId, e.getClass().getSimpleName());
        }
    }

    // ── Xếp job ───────────────────────────────────────────────────────────────

    /** Job và đơn cùng một transaction (của người gọi, đã khoá dòng trung tâm). Rỗng nếu khoá vừa có job khác giữ chỗ: khi đó chưa ghi hay trừ gì. */
    private Optional<UUID> place(UUID centerId, UUID staffId, UUID courseId, UUID versionId, UUID requestId, Map<String, String> voices, boolean renew, ReadAloudOrders.Price price) {
        UUID orderId = UUID.randomUUID();
        // Giọng và số ký tự chốt vào job: Moov admin đổi giọng hay trần giữa chừng không làm job tạo khác với đơn đã trả.
        ObjectNode order = json.createObjectNode().put("orderId", orderId.toString()).put("renew", renew).put("chars", price.chars());
        order.set("voices", json.valueToTree(voices));
        Optional<UUID> job = insertJob(centerId, staffId, courseId, versionId, order);
        job.ifPresent(jobId -> {
            orders.open(orderId, centerId, courseId, versionId, jobId, requestId, staffId, List.copyOf(voices.keySet()), renew, price);
            // Nhật ký chỉ ghi id và số, không ghi chữ của khoá.
            audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.read_aloud", "read_aloud_order", orderId.toString(), Map.of("courseId", courseId.toString(), "versionId", versionId.toString(),
                    "chars", price.chars(), "credits", price.credits(), "leftoverUsed", price.leftoverUsed(), "renew", renew));
        });
        return job;
    }

    /**
     * @param params phần thêm vào params của job
     * @return id job mới, hay rỗng nếu khoá đã có job chờ hay chạy. Dùng {@code ON CONFLICT DO NOTHING} (không bắt {@code DuplicateKeyException}: bắt lỗi trong transaction làm transaction Postgres hỏng).
     */
    private Optional<UUID> insertJob(UUID centerId, UUID staffId, UUID courseId, UUID versionId, ObjectNode params) {
        return jdbc.sql("""
                        INSERT INTO ai_studio_jobs (center_id, requested_by, course_id, kind, params, status)
                        VALUES (:center, :staff, :course, 'TTS', CAST(:params AS jsonb), 'PENDING')
                        ON CONFLICT DO NOTHING RETURNING id""")
                .param("center", centerId).param("staff", staffId).param("course", courseId)
                .param("params", params.put("courseId", courseId.toString()).put("versionId", versionId.toString()).toString())
                .query(UUID.class).optional();
    }

    /** Khoá còn job, hoặc còn đơn chưa kết toán: phần chưa dựng của đơn đó sắp trả lại thành ký tự dư, báo giá lúc này sẽ thu thừa. */
    private boolean active(UUID courseId) {
        return jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM ai_studio_jobs WHERE course_id = :course AND kind = 'TTS' AND status IN ('PENDING', 'RUNNING'))
                            OR EXISTS (SELECT 1 FROM read_aloud_orders WHERE course_id = :course AND status = 'PENDING')""")
                .param("course", courseId).query(Boolean.class).single();
    }

    private static String limitKey(UUID centerId) {
        return RateLimiter.key("read-aloud:center", centerId.toString());
    }

    private static ApiException inProgress() {
        return new ApiException(HttpStatus.CONFLICT, "READ_ALOUD_IN_PROGRESS", "Đang tạo giọng đọc cho khoá này. Đợi xong rồi thử lại.");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá đã xuất bản.");
    }
}
