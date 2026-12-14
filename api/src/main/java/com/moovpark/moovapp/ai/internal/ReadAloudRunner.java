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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Worker dựng audio đọc to (Nhóm 11, K8), chạy trong {@link StudioJobProcessor} sau khi {@link StudioJobStore} đã nhận job {@code TTS}. Cùng nguyên tắc với sinh bài: lời gọi TTS (tới 30 giây)
 * nằm NGOÀI transaction DB, và việc làm tiếp được: audio của mỗi chữ là một dòng media ({@code ux_media_assets_source}), nên lần thử lại hay lần xuất bản lại chỉ gọi TTS cho các chữ CHƯA có
 * audio (không trả tiền hai lần), và hai worker song song không tạo hai bản.
 *
 * <p>Job dựng cho bản xuất bản MỚI NHẤT của khoá lúc chạy (không phải bản lúc xếp job): xuất bản liên tiếp không cần nhiều job, và job không dựng audio cho bản đã cũ. Giữa chừng có bản mới thì
 * làm thêm một lượt cho bản đó (tối đa {@value #MAX_PASSES} lượt).</p>
 *
 * <p><b>Làm từng phần.</b> Worker chỉ có MỘT luồng nên một job TTS lớn (tới 300 chữ, 30 giây mỗi chữ) không được giữ nó cả chục phút: mỗi lần nhận job chỉ dựng tối đa
 * {@code read_aloud.texts_per_run} chữ rồi {@link StudioJobStore#requeue trả job về hàng đợi} (không tính là một lần thử); hàng đợi nhận theo lúc sẵn sàng nên các job khác chen vào giữa các phần.</p>
 *
 * <p><b>Lỗi và tiền.</b> Chữ lỗi KHÔNG xác định (AI quá tải, quá giờ) thì bỏ qua trong lần thử này và cả job thử lại (chờ 2, 4 phút, tối đa {@value StudioJobStore#MAX_ATTEMPTS} lần). Chữ lỗi XÁC
 * ĐỊNH ({@link #PERMANENT_TEXT}: audio quá lớn, không phải audio, phản hồi hỏng) thử lại cũng cho kết quả y vậy nhưng tốn tiền TTS mỗi lần: ghi vào {@code result.permanent}, KHÔNG thử lại, và job
 * kết thúc DONE kèm danh sách chữ hỏng (máy đọc thay). Ngoài ra tổng ký tự gửi TTS của MỘT job (cộng mọi lượt, mọi lần thử lại) bị chặn bởi {@code read_aloud.max_chars_per_job}: hết thì job dừng
 * {@code FAILED/CHAR_BUDGET}. Audio đã dựng luôn còn lại.</p>
 */
@Component
class ReadAloudRunner {

    private static final Logger log = LoggerFactory.getLogger(ReadAloudRunner.class);
    static final int MAX_PASSES = 3;
    /** Lỗi thử lại không đổi được gì và dừng cả job (thiếu cấu hình, hết credit của Moov, trung tâm bị khoá, hết trần ký tự của job). */
    private static final Set<String> STOP = Set.of("AI_OFF", "NOT_CONFIGURED", "NO_CREDIT", "CENTER_NOT_EDITABLE", "QUOTA_EXCEEDED", "CHAR_BUDGET");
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

    /**
     * Tiến độ của job, ghi vào {@code result} sau mỗi chữ: số đếm, ký tự đã gửi TTS và mã lỗi của từng chữ (khoá {@code ngôn ngữ:hash}, KHÔNG có chữ của khoá).
     * {@code permanent}: chữ hỏng xác định (không bao giờ thử lại); {@code transientFailures}: chữ lỗi tạm ở lần thử {@code attempt} này (lần thử sau thử lại).
     */
    private static final class Progress {
        int created;
        long chars;
        final Map<String, String> permanent = new LinkedHashMap<>();
        final Map<String, String> transientFailures = new LinkedHashMap<>();

        static Progress read(JsonNode result, int attempt) {
            Progress progress = new Progress();
            progress.created = result.path("created").asInt(0);
            progress.chars = result.path("chars").asLong(0);
            result.path("permanent").fields().forEachRemaining(entry -> progress.permanent.put(entry.getKey(), entry.getValue().asText()));
            // Lỗi tạm chỉ có nghĩa trong lần thử đang chạy (các phần của cùng một lần thử dùng chung); sang lần thử khác thì thử lại.
            if (result.path("attempt").asInt(-1) == attempt) {
                result.path("transient").fields().forEachRemaining(entry -> progress.transientFailures.put(entry.getKey(), entry.getValue().asText()));
            }
            return progress;
        }

        boolean skip(String key) {
            return permanent.containsKey(key) || transientFailures.containsKey(key);
        }

        /** Số đếm và mã lỗi cho giáo viên và người vận hành: không có chữ của khoá. */
        ObjectNode toJson(com.fasterxml.jackson.databind.ObjectMapper json, int attempt) {
            ObjectNode out = json.createObjectNode();
            out.put("created", created).put("failed", permanent.size() + transientFailures.size()).put("chars", chars).put("attempt", attempt);
            Map<String, Integer> errors = new LinkedHashMap<>();
            permanent.values().forEach(code -> errors.merge(code, 1, Integer::sum));
            transientFailures.values().forEach(code -> errors.merge(code, 1, Integer::sum));
            ObjectNode byCode = out.putObject("errors");
            errors.forEach(byCode::put);
            ObjectNode permanentNode = out.putObject("permanent");
            permanent.forEach(permanentNode::put);
            ObjectNode transientNode = out.putObject("transient");
            transientFailures.forEach(transientNode::put);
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
        UUID courseId = UUID.fromString(params.path("courseId").asText());
        if (!jobs.available()) {
            store.retryOrFail(job, "AI_OFF", "AI_OFF", true);
            return;
        }
        Progress progress = Progress.read(store.parse(job.result()), job.attempts());
        long budget = settings.getInt("read_aloud.max_chars_per_job");
        int perRun = Math.max(1, settings.getInt("read_aloud.texts_per_run"));
        int processed = 0;
        String stop = null;
        boolean more = false;
        UUID lastVersion = null;
        passes:
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            Optional<UUID> latest = readAloud.latestVersion(job.centerId(), courseId);
            if (latest.isEmpty() || latest.get().equals(lastVersion)) {
                break;
            }
            lastVersion = latest.get();
            ReadAloudJobs.Plan plan = jobs.plan(readAloud.texts(job.centerId(), lastVersion));
            for (ReadAloudAudio.Text text : todo(job.centerId(), plan.eligible(), progress)) {
                if (processed >= perRun) {
                    more = true;
                    break passes;
                }
                int length = text.plain().length();
                if (progress.chars + length > budget) {
                    stop = "CHAR_BUDGET";
                    break passes;
                }
                processed++;
                // Ký tự tính TRƯỚC lời gọi: TTS tính tiền cả khi kết quả bị từ chối ở bước lưu.
                progress.chars += length;
                String code;
                try {
                    // Lời gọi TTS không giữ transaction; kết quả ghi ngay (media), tiến độ gia hạn khoá sau mỗi chữ.
                    AiGateway.SpeechAudio audio = gateway.synthesizeSpeech(UUID.randomUUID(), text.plain(), text.language(),
                            new AiGateway.SpeechOptions(null, settings.getInt("read_aloud.speed_percent")));
                    readAloud.save(job.centerId(), job.requestedBy(), text.language(), text.hash(), audio.bytes());
                    progress.created++;
                    code = null;
                } catch (AiGatewayException e) {
                    code = e.code();
                } catch (ApiException e) {
                    // Lưu bị từ chối (không phải audio, quá trần, trung tâm bị khoá): chữ này hỏng, không phải cả khoá.
                    code = e.code();
                } catch (RuntimeException e) {
                    log.warn("Job đọc to {} lỗi ở một chữ: {}", job.id(), e.getClass().getSimpleName());
                    code = "FAILED";
                }
                if (code != null) {
                    if (PERMANENT_TEXT.contains(code)) {
                        progress.permanent.put(text.key(), code);
                    } else {
                        progress.transientFailures.put(text.key(), code);
                    }
                    if (STOP.contains(code)) {
                        stop = code;
                        break passes;
                    }
                }
                store.save(job, progress.toJson(json, job.attempts()));
            }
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
            // Xong. Chữ hỏng xác định (result.permanent) không thử lại: máy đọc thay, giáo viên thấy ở "còn thiếu".
            store.finish(job, result, "DONE", null, false);
        }
    }

    /** Các chữ trong {@code eligible} CHƯA có audio và chưa bị bỏ (lỗi xác định, hay lỗi tạm ở lần thử này). Một câu SELECT cho mọi ngôn ngữ. */
    private List<ReadAloudAudio.Text> todo(UUID centerId, List<ReadAloudAudio.Text> eligible, Progress progress) {
        Set<String> have = readAloud.voicedKeys(centerId, eligible);
        return eligible.stream().filter(text -> !have.contains(text.key()) && !progress.skip(text.key())).toList();
    }
}
