package com.moovpark.moovapp.ai.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.CourseSources;
import com.moovpark.moovapp.shared.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ảnh trong file giáo án vào bài tập (T6, T7). Request của giáo viên chỉ đọc chữ (nhanh, báo lỗi file ngay) và giữ tạm file; job dàn bài đọc lại kèm ảnh, lưu ảnh vào thư viện của trung tâm rồi thay chữ nguồn
 * bằng chữ có dấu {@code [ẢNH img-k]}. Ảnh là phần thêm: không lấy được thì khoá vẫn soạn từ chữ đã đọc.
 */
@Component
class SourceImages {

    private static final Logger log = LoggerFactory.getLogger(SourceImages.class);
    private static final Pattern MARK = Pattern.compile("\\[ẢNH (img-\\d{1,4})]");

    private final CourseSources files;
    private final AiGateway gateway;
    private final StudioJobStore store;
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    SourceImages(CourseSources files, AiGateway gateway, StudioJobStore store, JdbcClient jdbc, ObjectMapper json) {
        this.files = files;
        this.gateway = gateway;
        this.store = store;
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Giữ tạm các file có thể chứa ảnh. Trả {@code params.imageSources}, null nếu không file nào đáng đọc lại. {@code parts}: các file đứng đầu, đúng thứ tự {@code uploads}. */
    Map<String, Object> stash(UUID centerId, List<StudioJobService.SourceFile> uploads, List<StudioJobService.SourcePart> parts, int maxChars) {
        List<Map<String, Object>> out = new ArrayList<>();
        boolean any = false;
        for (int i = 0; i < parts.size(); i++) {
            Map<String, Object> part = new LinkedHashMap<>();
            part.put("header", parts.get(i).header());
            part.put("text", parts.get(i).text());
            if (i < uploads.size() && mayHaveImages(uploads.get(i).name())) {
                StudioJobService.SourceFile file = uploads.get(i);
                try {
                    part.put("key", files.stash(centerId, file.content().getInputStream(), file.size(), "application/octet-stream"));
                    part.put("name", file.name());
                    part.put("type", file.contentType());
                    any = true;
                } catch (IOException | RuntimeException e) {
                    log.warn("Không giữ được file để đọc ảnh: {}", e.getClass().getSimpleName());
                }
            }
            out.add(part);
        }
        return any ? Map.of("maxChars", maxChars, "parts", out) : null;
    }

    private static boolean mayHaveImages(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return !(lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv"));
    }

    /**
     * Đọc lại các file kèm ảnh, lưu ảnh và ghi chữ nguồn mới cùng {@code params.media} vào job. Chạy TRƯỚC mọi lời gọi AI của job: source_range của dàn bài là vị trí trong chữ có dấu ảnh.
     *
     * @return job với chữ nguồn và params mới (job không có file chờ đọc thì y nguyên); rỗng khi job đã trả về hàng đợi (máy đọc bận hay vắng) và người gọi phải dừng
     */
    Optional<StudioJobStore.Claimed> attach(StudioJobStore.Claimed job) {
        ObjectNode params = (ObjectNode) store.parse(job.params());
        if (!params.has("imageSources")) {
            return Optional.of(job);
        }
        ObjectNode result = (ObjectNode) store.parse(job.result());
        JsonNode sources = params.remove("imageSources");
        List<String> texts = new ArrayList<>();
        ArrayNode media = json.createArrayNode();
        List<String> keys = new ArrayList<>();
        int found = 0;
        for (JsonNode part : sources.path("parts")) {
            String text = part.path("text").asText();
            String key = part.path("key").asText(null);
            if (key != null) {
                keys.add(key);
                // Một file tới 300 giây: gia hạn khoá job trước mỗi file.
                store.save(job, result);
                try {
                    Optional<AiGateway.ImageText> read = read(key, part.path("name").asText(), part.path("type").asText(null));
                    if (read.isPresent()) {
                        // Mỗi file đánh số ảnh từ 1: đánh lại số chung cho cả nguồn đã ghép.
                        Map<String, String> renamed = new HashMap<>();
                        for (AiGateway.SourceImage image : read.get().images()) {
                            String ref = "img-" + (found + 1);
                            if (media.size() < AiGateway.MAX_MEDIA && save(job, media, image, ref)) {
                                renamed.put(image.id(), ref);
                                found++;
                            }
                        }
                        text = rename(read.get().text(), renamed);
                    }
                } catch (AiGatewayException e) {
                    if (("BUSY".equals(e.code()) || e.unavailable()) && !store.lastTry(job)) {
                        store.retryOrFail(job, e.code(), e.code(), false);
                        return Optional.empty();
                    }
                    log.warn("Job {}: không lấy được ảnh ({}), soạn từ chữ", job.id(), e.code());
                } catch (RuntimeException e) {
                    log.warn("Job {}: không lấy được ảnh ({}), soạn từ chữ", job.id(), e.getClass().getSimpleName());
                }
            }
            texts.add(part.path("header").asText() + text);
        }
        String source = StudioJobService.fitAll(texts, sources.path("maxChars").asInt());
        store.save(job, result);
        jdbc.sql("""
                        UPDATE ai_studio_jobs SET source_text = :source, params = (params - 'imageSources') || jsonb_build_object('media', CAST(:media AS jsonb))
                         WHERE id = :id AND status = 'RUNNING' AND attempts = :attempts""")
                .param("source", source).param("media", media.toString()).param("id", job.id()).param("attempts", job.attempts()).update();
        keys.forEach(files::discard);
        params.set("media", media);
        return Optional.of(new StudioJobStore.Claimed(job.id(), job.kind(), job.centerId(), job.requestedBy(), params.toString(), source, job.result(), job.attempts()));
    }

    /** Chép file tạm ra đĩa: gửi multipart cần biết độ dài và đọc lại được, không giữ 400MB trong heap. */
    private Optional<AiGateway.ImageText> read(String key, String name, String contentType) {
        Optional<InputStream> stored = files.open(key);
        if (stored.isEmpty()) {
            return Optional.empty();
        }
        try (InputStream in = stored.get()) {
            Path temp = Files.createTempFile("source-", ".bin");
            try {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                return gateway.extractImages(UUID.randomUUID(), new FileSystemResource(temp), name, contentType);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean save(StudioJobStore.Claimed job, ArrayNode media, AiGateway.SourceImage image, String ref) {
        try {
            UUID id = files.saveImage(job.centerId(), job.requestedBy(), image.bytes());
            media.addObject().put("mediaId", id.toString()).put("description", image.description()).put("sourceRef", ref);
            return true;
        } catch (ApiException e) {
            // Hết dung lượng hay ảnh không nhận được: bài vẫn soạn, chỉ thiếu ảnh này.
            log.warn("Job {}: không lưu được ảnh ({})", job.id(), e.code());
            return false;
        }
    }

    /** Đổi số ảnh trong các dấu; dấu của ảnh không lưu được thì bỏ, không để trùng số với ảnh của file khác. */
    static String rename(String text, Map<String, String> renamed) {
        Matcher matcher = MARK.matcher(text);
        return matcher.replaceAll(m -> renamed.containsKey(m.group(1)) ? "[ẢNH " + renamed.get(m.group(1)) + "]" : "");
    }

    /** Ảnh gửi kèm một bài: những ảnh có dấu trong đoạn nguồn của bài; đoạn là cả nguồn thì mọi ảnh. */
    static List<AiGateway.Media> forPart(JsonNode media, String part, String whole) {
        if (part == null) {
            return null;
        }
        List<String> marked = MARK.matcher(part).results().map(m -> m.group(1)).toList();
        List<AiGateway.Media> out = new ArrayList<>();
        for (JsonNode m : media) {
            String ref = m.path("sourceRef").asText();
            if (part.equals(whole) || marked.contains(ref)) {
                out.add(new AiGateway.Media(UUID.fromString(m.path("mediaId").asText()), m.path("description").asText(), ref));
            }
        }
        return out;
    }
}
