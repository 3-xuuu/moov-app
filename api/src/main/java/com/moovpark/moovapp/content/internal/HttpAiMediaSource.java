package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.content.CourseImports;
import com.moovpark.moovapp.shared.web.OutboundHttp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Bản thật của {@link AiMediaSource}: dùng chung {@code moovapp.ai.base-url} và {@code moovapp.ai.api-key} với cổng AI (module {@code ai} phụ thuộc {@code content}, nên đọc thẳng cấu hình
 * chứ không gọi ngược sang {@code ai}). Địa chỉ cố định từ cấu hình; {@code jobId} (chữ, số, {@code _}, {@code -}: {@link CourseImports#DRAFT_ID_PATTERN}) và {@code sha256} (hex) được kiểm LẠI ở đây
 * trước khi vào đường dẫn, vì dấu chấm không được mã hoá trong URI nên {@code ..} sẽ đổi địa chỉ (khoá dịch vụ đi kèm mọi request). Đọc tối đa {@code maxBytes + 1} byte và tối đa
 * {@link #TOTAL_TIMEOUT} cho cả file (timeout đọc của socket chỉ tính từng lần đọc, một luồng nhỏ giọt sẽ giữ luồng mãi).
 */
@Component
class HttpAiMediaSource implements AiMediaSource {

    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);
    /** Trần cho cả một lần tải (kỹ thuật, không phải số nghiệp vụ). */
    private static final Duration TOTAL_TIMEOUT = Duration.ofSeconds(120);
    private static final java.util.regex.Pattern SAFE_JOB = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,56}");
    private static final java.util.regex.Pattern SHA = java.util.regex.Pattern.compile("[0-9a-f]{64}");

    private final String baseUrl;
    private final String apiKey;
    private final RestClient client;

    HttpAiMediaSource(@Value("${moovapp.ai.base-url:}") String baseUrl, @Value("${moovapp.ai.api-key:}") String apiKey, RestClient.Builder builder) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.client = builder.clone().requestFactory(OutboundHttp.requestFactory(READ_TIMEOUT)).baseUrl(this.baseUrl).build();
    }

    @Override
    public boolean available() {
        return baseUrl.startsWith("https://") && !apiKey.isEmpty();
    }

    @Override
    public byte[] fetch(String jobId, String sha256, long maxBytes) {
        return get(maxBytes, "/api/moov-app/courses/build/{jobId}/media/{sha}", jobId, sha256);
    }

    @Override
    public byte[] fetchDraft(String jobId, Integer version, long maxBytes) {
        return version == null ? get(maxBytes, "/api/moov-app/courses/build/{jobId}/draft", jobId)
                : get(maxBytes, "/api/moov-app/courses/build/{jobId}/draft?version={version}", jobId, version);
    }

    private byte[] get(long maxBytes, String template, Object... variables) {
        if (!SAFE_JOB.matcher(String.valueOf(variables[0])).matches() || (variables.length > 1 && template.contains("{sha}") && !SHA.matcher(String.valueOf(variables[1])).matches())) {
            throw new Gone("jobId hay sha256 sai dạng.");
        }
        try {
            return client.get().uri(template, variables)
                    .header("x-ai-service-key", apiKey)
                    .exchange((request, response) -> {
                        HttpStatusCode status = response.getStatusCode();
                        if (status.value() == 404 || status.value() == 410) {
                            throw new Gone("ai-service không còn file (" + status.value() + ").");
                        }
                        if (!status.is2xxSuccessful()) {
                            throw new Transient("ai-service trả " + status.value() + ".", null);
                        }
                        // Đọc tối đa maxBytes + 1: dài hơn thì storeAi báo MEDIA_BYTES_MISMATCH, không đọc hết một luồng vô hạn vào bộ nhớ.
                        return readBounded(response.getBody(), (int) Math.min(maxBytes + 1, Integer.MAX_VALUE - 8));
                    });
        } catch (Gone | Transient e) {
            throw e;
        } catch (RuntimeException e) {
            throw new Transient("Không kéo được file từ ai-service.", e);
        }
    }

    /** Đọc tối đa {@code limit} byte trong tối đa {@link #TOTAL_TIMEOUT}: quá giờ thì coi là lỗi tạm. */
    private static byte[] readBounded(java.io.InputStream in, int limit) throws java.io.IOException {
        long deadline = System.nanoTime() + TOTAL_TIMEOUT.toNanos();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(Math.min(limit, 1 << 20));
        byte[] chunk = new byte[64 * 1024];
        while (out.size() < limit) {
            int n = in.read(chunk, 0, Math.min(chunk.length, limit - out.size()));
            if (n < 0) {
                break;
            }
            out.write(chunk, 0, n);
            if (System.nanoTime() > deadline) {
                throw new Transient("Tải file quá lâu.", null);
            }
        }
        return out.toByteArray();
    }
}
