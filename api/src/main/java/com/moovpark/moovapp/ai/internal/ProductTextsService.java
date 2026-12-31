package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.quota.AiRunKind;
import com.moovpark.moovapp.quota.CenterQuotas;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.text.UiLanguages;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

/**
 * Dịch tên và mô tả một GÓI sang các ngôn ngữ giao diện ({@link UiLanguages#SUPPORTED}), đồng bộ, không lưu chữ nào và không ghi chữ vào log.
 *
 * <p>Một lần bấm tính MỘT lượt soạn lẻ ({@link AiRunKind#LESSON}), trừ TRƯỚC khi gọi AI (hai lần bấm song song không dùng chung một lượt mua thêm) và trả lại khi không dịch được ô nào.
 * Mỗi ngôn ngữ một lượt gọi, chạy song song; không giữ transaction DB trong lúc chờ AI. Xét RIÊNG từng ô vì gói có thể đặt tên tiếng Anh mà mô tả tiếng Việt. Ô đã viết bằng tiếng nào thì
 * không trả bản dịch sang tiếng đó: {@code ProductService} ưu tiên bản theo tiếng người xem, nên câu AI viết lại sẽ che chữ của chính chủ trung tâm. Chữ Việt nhận ra bằng dấu và không gửi đi;
 * tiếng khác thì bỏ bản trả về chỉ khác hoa thường, dấu câu hay khoảng trắng.</p>
 */
@Service
class ProductTextsService {

    private static final Logger log = LoggerFactory.getLogger(ProductTextsService.class);
    /** Cùng trần với {@code course_product_texts} của module {@code shop}. */
    static final int NAME_MAX = 120;
    static final int DESCRIPTION_MAX = 500;
    /** Chữ chỉ tiếng Việt mới có trong sáu tiếng (không tính é, à, ô: tiếng Pháp, Tây Ban Nha cũng có). */
    private static final Pattern VIETNAMESE = Pattern.compile("[ăđơưĂĐƠƯ\\u1EA0-\\u1EF9]");

    record TranslatedProductText(String name, String description) {
    }

    private final AiGateway gateway;
    private final PlatformSettings settings;
    private final CenterQuotas quotas;
    private final CenterStatusGuard centerStatus;
    private final AuditLog audit;
    private final TransactionTemplate tx;

    ProductTextsService(AiGateway gateway, PlatformSettings settings, CenterQuotas quotas, CenterStatusGuard centerStatus, AuditLog audit, TransactionTemplate tx) {
        this.gateway = gateway;
        this.settings = settings;
        this.quotas = quotas;
        this.centerStatus = centerStatus;
        this.audit = audit;
        this.tx = tx;
    }

    /**
     * @throws ApiException 503 {@code AI_OFF}; 400 {@code INVALID_REQUEST}; 409 {@code CENTER_NOT_ACTIVE}; 429 {@code AI_QUOTA_EXCEEDED}; 502 {@code AI_FAILED} mọi lượt gọi đều lỗi (đã trả lượt)
     */
    ProductTextsController.ProductTextsTranslation translate(UUID centerId, UUID staffId, String rawName, String rawDescription, List<String> rawLanguages) {
        if (!settings.getBoolean("ai.enabled") || !gateway.canGenerate()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_OFF", "Tính năng AI đang tắt.");
        }
        String name = rawName.strip();
        String description = rawDescription == null ? "" : rawDescription.strip();
        if (name.isEmpty() || name.length() > NAME_MAX || description.length() > DESCRIPTION_MAX) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Tên gói cần 1 đến " + NAME_MAX + " ký tự, mô tả tối đa " + DESCRIPTION_MAX + " ký tự.");
        }
        tx.executeWithoutResult(status -> centerStatus.lockActive(centerId));
        Map<String, List<AiGateway.TextItem>> requests = new LinkedHashMap<>();
        for (String language : UiLanguages.SUPPORTED) {
            if (rawLanguages == null || rawLanguages.contains(language)) {
                List<AiGateway.TextItem> items = items(language, name, description);
                if (!items.isEmpty()) {
                    requests.put(language, items);
                }
            }
        }
        if (requests.isEmpty()) {
            return new ProductTextsController.ProductTextsTranslation(Map.of(), List.of());
        }
        CenterQuotas.AiRun run = quotas.reserveAiRun(centerId, AiRunKind.LESSON);
        try {
            quotas.spend(run);
        } catch (RuntimeException e) {
            quotas.release(run);
            throw e;
        }
        boolean used = false;
        try {
            Map<String, TranslatedProductText> out = new LinkedHashMap<>();
            List<String> failed = new ArrayList<>();
            int errors = 0;
            // close() của executor chờ mọi lượt xong: không lượt nào còn chạy sau khi request trả về.
            try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
                Map<String, Future<Answer>> calls = new LinkedHashMap<>();
                requests.forEach((language, items) -> calls.put(language, pool.submit(() -> one(language, items))));
                for (Map.Entry<String, Future<Answer>> call : calls.entrySet()) {
                    Answer answer = await(call.getValue());
                    if (answer == null) {
                        errors++;
                    } else if (answer.text().name() != null || answer.text().description() != null) {
                        out.put(call.getKey(), answer.text());
                    }
                    if (answer == null || !answer.complete()) {
                        failed.add(call.getKey());
                    }
                }
            }
            if (errors == requests.size()) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "AI_FAILED", "AI chưa dịch được, lượt này không tính. Hãy thử lại.");
            }
            if (!out.isEmpty()) {
                // Nhật ký chỉ ghi số liệu, không ghi chữ.
                tx.executeWithoutResult(status -> audit.record(AuditLog.ACTOR_STAFF, staffId, centerId, "ai.product_texts_translate", "center", centerId.toString(), Map.of("languages", out.size())));
                used = true;
            }
            return new ProductTextsController.ProductTextsTranslation(out, failed);
        } finally {
            if (!used) {
                giveBack(run);
            }
        }
    }

    /** Các ô cần dịch sang {@code language}. Xin AI dài hơn trần thật một ký tự: cổng AI cắt chữ ở đúng trần xin, nên bản chạm trần xin là bản đã bị cắt giữa chừng và {@link #usable} bỏ nó. */
    private static List<AiGateway.TextItem> items(String language, String name, String description) {
        List<AiGateway.TextItem> items = new ArrayList<>();
        if (!writtenIn(language, name)) {
            items.add(new AiGateway.TextItem("n", name, NAME_MAX + 1));
        }
        if (!description.isEmpty() && !writtenIn(language, description)) {
            items.add(new AiGateway.TextItem("d", description, DESCRIPTION_MAX + 1));
        }
        return items;
    }

    private static boolean writtenIn(String language, String text) {
        return UiLanguages.VI.equals(language) && VIETNAMESE.matcher(Normalizer.normalize(text, Normalizer.Form.NFC)).find();
    }

    /** @param complete mọi ô đã gửi đều có câu trả lời dùng được, kể cả câu y như gốc (ô đó đã viết bằng chính tiếng này) */
    private record Answer(TranslatedProductText text, boolean complete) {
    }

    private static Answer read(List<AiGateway.TextItem> items, List<AiGateway.TranslatedText> translated) {
        String name = null;
        String description = null;
        boolean complete = true;
        for (AiGateway.TextItem item : items) {
            String raw = translated.stream().filter(t -> item.key().equals(t.key())).map(AiGateway.TranslatedText::text).findFirst().orElse(null);
            String value = usable(raw, item);
            if (value == null) {
                complete = false;
            } else if (letters(value).equals(letters(item.text()))) {
                // Tiếng này là tiếng của chữ gốc: lưu lại chỉ che chữ gốc.
                continue;
            } else if ("n".equals(item.key())) {
                name = value;
            } else {
                description = value;
            }
        }
        return new Answer(new TranslatedProductText(name, description), complete);
    }

    /** Một ngôn ngữ. Null là lượt gọi lỗi: ngôn ngữ khác vẫn dùng được. */
    private Answer one(String language, List<AiGateway.TextItem> items) {
        try {
            return read(items, gateway.translateTexts(UUID.randomUUID(), language, items));
        } catch (RuntimeException e) {
            // Chỉ ghi mã lỗi: thông điệp của lỗi khác có thể chứa chữ của gói.
            log.warn("Dịch tên gói sang {} lỗi ({})", language, e instanceof AiGatewayException g ? g.code() : e.getClass().getSimpleName());
            return null;
        }
    }

    /** Null khi thiếu, rỗng, hay chạm trần đã xin (quá dài, đã bị cắt). */
    private static String usable(String translated, AiGateway.TextItem item) {
        String value = translated == null ? "" : translated.strip();
        return value.isEmpty() || translated.length() >= item.max() ? null : value;
    }

    /** Chữ và số, không phân biệt hoa thường: để bản chỉ khác dấu câu hay cách viết hoa vẫn coi là chữ gốc. Tên chỉ có ký hiệu thì so nguyên văn. */
    private static String letters(String text) {
        String only = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
        return only.isEmpty() ? text : only;
    }

    private static Answer await(Future<Answer> call) {
        try {
            return call.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    private void giveBack(CenterQuotas.AiRun run) {
        try {
            if (run.extra()) {
                tx.executeWithoutResult(status -> quotas.refund(run.centerId(), run.kind()));
            } else {
                quotas.release(run);
            }
        } catch (RuntimeException e) {
            // Không che lỗi gốc; log đủ để cộng lại tay.
            log.error("Không trả được lượt AI soạn lẻ cho trung tâm {}", run.centerId(), e);
        }
    }
}
