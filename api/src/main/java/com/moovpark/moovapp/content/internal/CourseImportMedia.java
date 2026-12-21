package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Media của bản nháp khoá AI (lát I3): đối chiếu với thư viện của trung tâm và kéo phần còn thiếu từ ai-service. Chạy NGOÀI transaction dựng cây (file đã ghi không rollback được; mỗi file tự có
 * transaction của nó trong {@link MediaService}). Idempotent nhờ {@code source_ref = sha256}: gọi lại tiếp tục từ chỗ dừng, file đã có không kéo lại.
 *
 * <p>Khớp media theo (sha256, locale). Cùng sha256 mà khác locale hay {@code render_spec} với dòng có sẵn là XUNG ĐỘT báo ở {@code media[i]} (dòng nhập trước giữ spec của nó), không lặng lẽ dùng bản cũ.</p>
 */
@Service
class CourseImportMedia {

    /** {@code <jobId>:v<n>}: phần trước hậu tố phiên bản là job id của ai-service (đường kéo file theo job). Không có hậu tố thì cả {@code draftId} là job id. */
    private static final Pattern DRAFT_VERSION = Pattern.compile("^(.+):v\\d+$");
    /** Số file kéo song song: giới hạn kỹ thuật (kết nối tới ai-service), không phải số nghiệp vụ. */
    private static final int PARALLEL = 4;

    private final JdbcClient jdbc;
    private final MediaService media;
    private final AiMediaSource source;
    private final PlatformSettings settings;

    CourseImportMedia(JdbcClient jdbc, MediaService media, AiMediaSource source, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.media = media;
        this.source = source;
        this.settings = settings;
    }

    /**
     * @param rows      id media của bản nháp, rồi locale ({@code ""} là không locale), ra id {@code media_assets} (chỉ những cái ĐÃ có và khớp)
     * @param missing   chỉ số {@code media[i]} chưa có trong thư viện
     * @param conflicts lỗi {@code MEDIA_CONFLICT} theo {@code media[i]}: đã có dòng cùng sha256 nhưng khác locale hay render_spec
     */
    record State(Map<String, Map<String, UUID>> rows, List<Integer> missing, List<CourseImports.DraftError> conflicts) {
    }

    boolean canPull() {
        return source.available();
    }

    /** Nguồn kéo cho {@link CourseImportService#fetchDraft} (cùng ai-service, cùng khoá). */
    AiMediaSource draftSource() {
        return source;
    }

    /** Đối chiếu bản nháp với thư viện của trung tâm: một câu SELECT cho mọi sha256 của bản nháp. */
    State inspect(UUID centerId, CourseImports.Draft draft) {
        Set<String> hashes = new LinkedHashSet<>();
        draft.media().forEach(m -> hashes.add(m.sha256()));
        record Row(UUID id, String locale, String spec) {
        }
        Map<String, Row> bySha = new HashMap<>();
        if (!hashes.isEmpty()) {
            jdbc.sql("SELECT id, source_ref, COALESCE(locale, '') AS locale, render_spec::text AS spec FROM media_assets WHERE center_id = :center AND source = 'AI' AND source_ref IN (:hashes)")
                    .param("center", centerId).param("hashes", hashes)
                    .query((rs, i) -> {
                        bySha.put(rs.getString("source_ref"), new Row(rs.getObject("id", UUID.class), rs.getString("locale"), rs.getString("spec")));
                        return null;
                    }).list();
        }
        Map<String, Map<String, UUID>> rows = new LinkedHashMap<>();
        List<Integer> missing = new ArrayList<>();
        List<CourseImports.DraftError> conflicts = new ArrayList<>();
        for (int i = 0; i < draft.media().size(); i++) {
            CourseImports.MediaDraft m = draft.media().get(i);
            String locale = m.locale() == null ? "" : m.locale();
            Row row = bySha.get(m.sha256());
            if (row == null) {
                missing.add(i);
            } else if (!row.locale().equals(locale) || !sameSpec(row.spec(), m.source())) {
                conflicts.add(new CourseImports.DraftError("media[" + i + "]", "MEDIA_CONFLICT",
                        "Đã có media cùng sha256 ở thư viện của trung tâm nhưng khác ngôn ngữ hoặc mô tả dựng ảnh (dòng nhập trước giữ nguyên)."));
            } else {
                rows.computeIfAbsent(m.id(), k -> new HashMap<>()).put(locale, row.id());
            }
        }
        return new State(rows, missing, conflicts);
    }

    private static boolean sameSpec(String stored, JsonNode draftSpec) {
        if (stored == null || draftSpec == null || draftSpec.isNull()) {
            return stored == null && (draftSpec == null || draftSpec.isNull());
        }
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(stored).equals(draftSpec);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return false;
        }
    }

    /** Job id của ai-service suy từ {@code draftId}. */
    static String jobIdOf(String draftId) {
        Matcher m = DRAFT_VERSION.matcher(draftId);
        return m.matches() ? m.group(1) : draftId;
    }

    /**
     * Kéo các media còn thiếu rồi ghi vào thư viện. Mỗi (sha256, locale) kéo MỘT lần dù nhiều mục {@code media[]} dùng chung.
     *
     * @throws ApiException 400 {@code DRAFT_INVALID} (lỗi vĩnh viễn theo {@code media[i]}: sai sha256 hay độ dài, file hỏng, ai-service không còn file, xung đột, hết chỗ), 503 {@code MEDIA_PULL_INCOMPLETE}
     *                      (lỗi tạm hay hết {@code content.import_media_pull_seconds}: gọi lại, file đã kéo không kéo lại)
     */
    void pull(UUID centerId, UUID staffId, CourseImports.Draft draft, State state) {
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        for (int i : state.missing()) {
            CourseImports.MediaDraft m = draft.media().get(i);
            groups.computeIfAbsent(m.sha256() + "|" + (m.locale() == null ? "" : m.locale()), k -> new ArrayList<>()).add(i);
        }
        String jobId = jobIdOf(draft.draftId());
        List<Callable<Outcome>> tasks = new ArrayList<>();
        for (List<Integer> indexes : groups.values()) {
            tasks.add(() -> one(centerId, staffId, jobId, draft.media().get(indexes.get(0)), indexes));
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(PARALLEL, Math.max(1, tasks.size())));
        List<CourseImports.DraftError> permanent = new ArrayList<>();
        int transientFailures = 0;
        int notDone = 0;
        try {
            List<Future<Outcome>> futures = pool.invokeAll(tasks, settings.getInt("content.import_media_pull_seconds"), TimeUnit.SECONDS);
            for (Future<Outcome> f : futures) {
                if (f.isCancelled()) {
                    notDone++;
                    continue;
                }
                try {
                    Outcome o = f.get();
                    permanent.addAll(o.errors());
                    transientFailures += o.transientFailure() ? 1 : 0;
                } catch (java.util.concurrent.ExecutionException e) {
                    transientFailures++;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_PULL_INCOMPLETE", "Việc kéo media bị ngắt giữa chừng, gọi lại để tiếp tục.");
        } finally {
            pool.shutdownNow();
        }
        if (!permanent.isEmpty()) {
            List<Map<String, String>> errors = new ArrayList<>();
            permanent.forEach(e -> errors.add(Map.of("path", e.path(), "code", e.code(), "message", e.message())));
            throw new ApiException(HttpStatus.BAD_REQUEST, "DRAFT_INVALID", "Có " + errors.size() + " media không nhập được.", Map.of("errors", errors, "truncated", false));
        }
        if (transientFailures > 0 || notDone > 0) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_PULL_INCOMPLETE",
                    "Chưa kéo xong media (" + (transientFailures + notDone) + " nhóm file còn lại). File đã kéo được giữ lại: gọi lại để tiếp tục.",
                    Map.of("remaining", transientFailures + notDone, "pulled", groups.size() - transientFailures - notDone));
        }
    }

    private record Outcome(List<CourseImports.DraftError> errors, boolean transientFailure) {
    }

    /** Một nhóm media cùng (sha256, locale): kéo một lần, lỗi báo ở MỌI chỉ số của nhóm. */
    private Outcome one(UUID centerId, UUID staffId, String jobId, CourseImports.MediaDraft m, List<Integer> indexes) {
        try {
            String spec = m.source() == null || m.source().isNull() ? null : m.source().toString();
            MediaService.AiStored found = media.findAi(centerId, m.sha256(), m.locale(), spec);
            if (found == null) {
                byte[] bytes = source.fetch(jobId, m.sha256(), m.bytes());
                media.storeAi(centerId, staffId, m.kind(), m.sha256(), m.bytes(), m.locale(), spec, bytes);
            }
            return new Outcome(List.of(), false);
        } catch (AiMediaSource.Gone e) {
            return failed(indexes, "MEDIA_GONE", "ai-service không còn file này (hết hạn giữ hoặc sai job). Dựng lại bản nháp.");
        } catch (AiMediaSource.Transient e) {
            return new Outcome(List.of(), true);
        } catch (ApiException e) {
            return failed(indexes, e.code(), e.getMessage());
        }
    }

    private static Outcome failed(List<Integer> indexes, String code, String message) {
        List<CourseImports.DraftError> errors = new ArrayList<>();
        indexes.forEach(i -> errors.add(new CourseImports.DraftError("media[" + i + "]", code, message)));
        return new Outcome(errors, false);
    }
}
