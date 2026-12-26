package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.ReadAloudAudio;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Worker dựng audio đọc to (Nhóm 11, K8), chạy trong {@link StudioJobProcessor} sau khi {@link StudioJobStore} đã nhận job {@code TTS}. Cùng nguyên tắc với sinh bài: lời gọi TTS (tới 30 giây)
 * nằm NGOÀI transaction DB, và việc làm tiếp được: audio của mỗi chữ là một dòng media ({@code ux_media_assets_source}), nên lần thử lại hay lần xuất bản lại chỉ gọi TTS cho các chữ CHƯA có
 * audio (không trả tiền hai lần), và hai worker song song không tạo hai bản.
 *
 * <p>Job thuộc một ĐƠN đã trả tiền (V147, {@link ReadAloudOrders}): dựng đúng bản xuất bản, ngôn ngữ và giọng ghi trong {@code params}, không quá số ký tự của đơn. Bản xuất bản mới hơn trong lúc chạy
 * là việc của một đơn khác ({@link ReadAloudJobs#settle}). {@code result.createdChars} là số ký tự đã thật sự có audio: kết toán đơn tính theo nó.</p>
 *
 * <p><b>Làm từng phần.</b> Worker chỉ có MỘT luồng nên một job TTS lớn (tới 2000 chữ, 30 giây mỗi chữ) không được giữ nó hàng giờ: mỗi lần nhận job chỉ dựng tối đa
 * {@code read_aloud.texts_per_run} chữ rồi {@link StudioJobStore#requeue trả job về hàng đợi} (không tính là một lần thử); hàng đợi nhận theo lúc sẵn sàng nên các job khác chen vào giữa các phần.</p>
 *
 * <p><b>Lỗi và tiền.</b> Chữ lỗi KHÔNG xác định (AI quá tải, quá giờ) thì bỏ qua trong lần thử này và cả job thử lại (chờ 2, 4 phút, tối đa {@value StudioJobStore#MAX_ATTEMPTS} lần). Chữ lỗi XÁC
 * ĐỊNH ({@link #PERMANENT_TEXT}: audio quá lớn, không phải audio, phản hồi hỏng) thử lại cũng cho kết quả y vậy nhưng tốn tiền TTS mỗi lần: ghi vào {@code result.permanent}, KHÔNG thử lại, và job
 * kết thúc DONE kèm danh sách chữ hỏng (chữ đó không có giọng). Ngoài ra tổng ký tự gửi TTS của MỘT job (cộng mọi lượt, mọi lần thử lại) bị chặn bởi {@code read_aloud.max_chars_per_job}: hết thì job dừng
 * {@code FAILED/CHAR_BUDGET}. Audio đã dựng luôn còn lại.</p>
 */
@Component
class ReadAloudRunner {

    private static final Logger log = LoggerFactory.getLogger(ReadAloudRunner.class);
    /** Lỗi thử lại không đổi được gì và dừng cả job (thiếu cấu hình, tên giọng dịch vụ không có, hết credit của Moov, trung tâm bị khoá, hết trần ký tự của job). */
    private static final Set<String> STOP = Set.of("AI_OFF", "NOT_CONFIGURED", "NO_CREDIT", "VOICE_NOT_FOUND", "CENTER_NOT_EDITABLE", "QUOTA_EXCEEDED", "CHAR_BUDGET");
    /** Lỗi của MỘT chữ mà thử lại cho kết quả y hệt (và tốn tiền): chữ đó bị bỏ, không thử lại. */
    static final Set<String> PERMANENT_TEXT = Set.of("MEDIA_TOO_LARGE", "MEDIA_UNSUPPORTED", "MEDIA_EMPTY", "BAD_RESPONSE", "TTS_FAILED");

    private final StudioJobStore store;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final AiGateway gateway;
    private final ReadAloudAudio readAloud;
    private final ReadAloudJobs jobs;
    private final PlatformSettings settings;

    ReadAloudRunner(StudioJobStore store, com.fasterxml.jackson.databind.ObjectMapper json, AiGateway gateway, ReadAloudAudio readAloud, ReadAloudJobs jobs, PlatformSettings settings) {
        this.store = store;
        this.json = json;
        this.gateway = gateway;
        this.readAloud = readAloud;
        this.jobs = jobs;
        this.settings = settings;
    }

    /** Số chữ liền nhau hỏng cùng một mã lỗi tạm thì dừng lần thử, như lúc AI tạo đề. */
    private static final int MAX_SAME_FAILURES = 3;

    /**
     * Tiến độ của job, ghi vào {@code result} sau mỗi chữ: số đếm, ký tự đã gửi TTS và mã lỗi của từng chữ (khoá {@code ngôn ngữ:hash}, KHÔNG có chữ của khoá).
     * {@code permanent}: chữ hỏng xác định (không bao giờ thử lại); {@code transientFailures}: chữ lỗi tạm ở lần thử {@code attempt} này (lần thử sau thử lại).
     * {@code pending}: chữ sắp gửi TTS, ghi TRƯỚC lời gọi: api chết giữa lúc audio đã lưu và lúc ghi tiến độ thì lần sau vẫn tính chữ đó vào đơn (không hoàn nhầm tiền của audio đã có).
     * {@code streak}: số chữ liền nhau hỏng cùng mã lỗi tạm {@code lastCode}, tính qua cả các phần của một lần thử.
     */
    private static final class Progress {
        String pending;
        int streak;
        String lastCode;
        int created;
        long createdChars;
        long chars;
        final Map<String, String> permanent = new LinkedHashMap<>();
        final Map<String, String> transientFailures = new LinkedHashMap<>();

        static Progress read(JsonNode result, int attempt) {
            Progress progress = new Progress();
            progress.created = result.path("created").asInt(0);
            progress.createdChars = result.path("createdChars").asLong(0);
            progress.chars = result.path("chars").asLong(0);
            progress.pending = result.path("pending").asText(null);
            result.path("permanent").fields().forEachRemaining(entry -> progress.permanent.put(entry.getKey(), entry.getValue().asText()));
            // Lỗi tạm chỉ có nghĩa trong lần thử đang chạy (các phần của cùng một lần thử dùng chung); sang lần thử khác thì thử lại.
            if (result.path("attempt").asInt(-1) == attempt) {
                result.path("transient").fields().forEachRemaining(entry -> progress.transientFailures.put(entry.getKey(), entry.getValue().asText()));
                progress.streak = result.path("streak").asInt(0);
                progress.lastCode = result.path("lastCode").asText(null);
            }
            return progress;
        }

        void failed(String code) {
            streak = code.equals(lastCode) ? streak + 1 : 1;
            lastCode = code;
        }

        void succeeded() {
            streak = 0;
            lastCode = null;
        }

        boolean skip(String key) {
            return permanent.containsKey(key) || transientFailures.containsKey(key);
        }

        /** Số đếm và mã lỗi cho giáo viên và người vận hành: không có chữ của khoá. */
        ObjectNode toJson(com.fasterxml.jackson.databind.ObjectMapper json, int attempt) {
            ObjectNode out = json.createObjectNode();
            out.put("created", created).put("createdChars", createdChars).put("failed", permanent.size() + transientFailures.size()).put("chars", chars).put("attempt", attempt);
            Map<String, Integer> errors = new LinkedHashMap<>();
            permanent.values().forEach(code -> errors.merge(code, 1, Integer::sum));
            transientFailures.values().forEach(code -> errors.merge(code, 1, Integer::sum));
            ObjectNode byCode = out.putObject("errors");
            errors.forEach(byCode::put);
            ObjectNode permanentNode = out.putObject("permanent");
            permanent.forEach(permanentNode::put);
            ObjectNode transientNode = out.putObject("transient");
            transientFailures.forEach(transientNode::put);
            if (pending != null) {
                out.put("pending", pending);
            }
            if (streak > 0) {
                out.put("streak", streak).put("lastCode", lastCode);
            }
            return out;
        }

        String topTransientCode() {
            Map<String, Integer> counts = new LinkedHashMap<>();
            transientFailures.values().forEach(code -> counts.merge(code, 1, Integer::sum));
            return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("FAILED");
        }
    }

    void run(StudioJobStore.Claimed job) {
        JsonNode params = store.parse(job.params());
        if (!jobs.available()) {
            store.retryOrFail(job, "AI_OFF", "AI_OFF", true);
            return;
        }
        if (!params.hasNonNull("orderId")) {
            // Job xếp trước V147 (Moov trả tiền, dựng miễn phí): không còn dựng nữa.
            store.retryOrFail(job, "CANCELLED", "NoOrder", true);
            return;
        }
        Map<String, String> voices = new LinkedHashMap<>();
        params.path("voices").fields().forEachRemaining(entry -> voices.put(entry.getKey(), entry.getValue().asText()));
        boolean renew = params.path("renew").asBoolean(false);
        long paid = params.path("chars").asLong();
        Progress progress = Progress.read(store.parse(job.result()), job.attempts());
        long budget = settings.getInt("read_aloud.max_chars_per_job");
        int perRun = Math.max(1, settings.getInt("read_aloud.texts_per_run"));
        int processed = 0;
        String stop = null;
        boolean more = false;
        List<ReadAloudAudio.Text> texts = readAloud.texts(job.centerId(), UUID.fromString(params.path("versionId").asText()));
        Map<String, ReadAloudAudio.Voiced> voiced = readAloud.voiced(job.centerId(), texts);
        countInterrupted(progress, texts, voiced, voices);
        // Chỉ các chữ chưa có audio (hay còn giọng cũ khi renew): lần thử lại làm tiếp chỗ dở, không trả tiền TTS hai lần.
        for (ReadAloudAudio.Text text : jobs.plan(texts, voiced, voices, renew).todo()) {
            if (progress.skip(text.key())) {
                continue;
            }
            int length = text.plain().length();
            if (progress.createdChars + length > paid) {
                // Trần vừa được nới sau khi đơn chốt giá: phần thêm không thuộc đơn này.
                continue;
            }
            if (progress.streak >= MAX_SAME_FAILURES) {
                // Dịch vụ TTS đang hỏng: dừng lần thử này, không gọi nốt hàng nghìn chữ (mỗi lần chờ tới 30 giây, giữ worker và tiền của trung tâm). Nhánh "lỗi tạm" ở dưới hẹn thử lại.
                break;
            }
            if (processed >= perRun) {
                more = true;
                break;
            }
            if (progress.chars + length > budget) {
                stop = "CHAR_BUDGET";
                break;
            }
            processed++;
            // Ký tự tính TRƯỚC lời gọi: TTS tính tiền cả khi kết quả bị từ chối ở bước lưu.
            progress.chars += length;
            progress.pending = text.key();
            store.save(job, progress.toJson(json, job.attempts()));
            String voice = voices.get(text.language());
            String code = null;
            try {
                // Lời gọi TTS không giữ transaction; kết quả ghi ngay (media), tiến độ gia hạn khoá sau mỗi chữ.
                AiGateway.SpeechAudio audio = gateway.synthesizeSpeech(UUID.randomUUID(), text.plain(), text.language(),
                        new AiGateway.SpeechOptions(voice, settings.getInt("read_aloud.speed_percent")));
                if (readAloud.save(job.centerId(), job.requestedBy(), text.language(), text.hash(), audio.bytes(), voice, renew)) {
                    progress.created++;
                    progress.createdChars += length;
                }
            } catch (AiGatewayException e) {
                code = e.code();
            } catch (ApiException e) {
                // Lưu bị từ chối (không phải audio, quá trần, trung tâm bị khoá): chữ này hỏng, không phải cả khoá.
                code = e.code();
            } catch (RuntimeException e) {
                log.warn("Job đọc to {} lỗi ở một chữ: {}", job.id(), e.getClass().getSimpleName());
                code = "FAILED";
            }
            progress.pending = null;
            if (code == null) {
                progress.succeeded();
            } else {
                if (PERMANENT_TEXT.contains(code)) {
                    progress.permanent.put(text.key(), code);
                } else {
                    progress.transientFailures.put(text.key(), code);
                    progress.failed(code);
                }
                if (STOP.contains(code)) {
                    stop = code;
                    break;
                }
            }
            store.save(job, progress.toJson(json, job.attempts()));
        }
        ObjectNode result = progress.toJson(json, job.attempts());
        if (stop != null) {
            store.save(job, result);
            store.retryOrFail(job, stop, stop, true);
        } else if (more) {
            // Còn chữ: ghi tiến độ rồi nhường worker (job xếp sau các job đã chờ), nhận tiếp ở lần sau.
            store.save(job, result);
            store.requeue(job);
        } else if (!progress.transientFailures.isEmpty()) {
            store.save(job, result);
            // Chữ lỗi tạm (AI quá tải, quá giờ): chờ rồi thử lại; hết số lần thì FAILED với mã lỗi nhiều nhất.
            String top = progress.topTransientCode();
            store.retryOrFail(job, top, top, StudioJobStore.PERMANENT.contains(top));
        } else {
            // Xong. Chữ hỏng xác định (result.permanent) không thử lại: chữ đó không có giọng, giáo viên thấy ở "còn thiếu".
            store.finish(job, result, "DONE", null, false);
        }
    }

    /** Chữ đang gửi TTS lúc lần chạy trước bị ngắt ({@code pending}): đã có audio đúng giọng của đơn thì tính là đã dựng. */
    private static void countInterrupted(Progress progress, List<ReadAloudAudio.Text> texts, Map<String, ReadAloudAudio.Voiced> voiced, Map<String, String> voices) {
        String key = progress.pending;
        progress.pending = null;
        if (key == null) {
            return;
        }
        texts.stream().filter(text -> text.key().equals(key)).findFirst().ifPresent(text -> {
            ReadAloudAudio.Voiced have = voiced.get(key);
            if (have != null && !have.recorded() && have.voice() != null && have.voice().equals(voices.get(text.language()))) {
                progress.created++;
                progress.createdChars += text.plain().length();
            }
        });
    }
}
