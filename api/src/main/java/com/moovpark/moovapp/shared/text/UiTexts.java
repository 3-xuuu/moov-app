package com.moovpark.moovapp.shared.text;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chữ api gửi cho người dùng (thư, thông báo đẩy, chữ job đặt vào thư, thẻ mã in, chứng chỉ), mỗi tiếng một file {@code i18n/ui_<tiếng>.properties} (UTF-8).
 *
 * <ul>
 *   <li>Tham số dạng {@code {ten}}, thay MỘT lượt: giá trị chứa {@code {x}} không bị thay tiếp. Người gọi tự escape HTML trước khi truyền vào.</li>
 *   <li>Câu đếm số có hậu tố {@code .one} và {@code .other} ({@link #plural}): vi, zh, id chỉ dùng {@code .other}; fr coi 0 và 1 là một; en, es chỉ 1.</li>
 *   <li>zh, fr, es, id thiếu khoá nào thì lấy bản tiếng Anh. vi và en phải đủ (test kiểm).</li>
 *   <li>Ngày và số định dạng theo tiếng ĐÃ CẤP chữ: khuôn ngày {@code date.*}, {@code format.locale}. Chưa dịch thì ra hẳn kiểu tiếng Anh, không trộn.</li>
 * </ul>
 */
public final class UiTexts {

    private static final Pattern PARAM = Pattern.compile("\\{([A-Za-z0-9_]+)}");
    private static final Map<String, Properties> FILES = new ConcurrentHashMap<>();

    private final String language;

    private UiTexts(String language) {
        this.language = language;
    }

    /** null hay ngôn ngữ lạ là tiếng Việt ({@link UiLanguages#normalize}). */
    public static UiTexts of(String locale) {
        return new UiTexts(UiLanguages.normalize(locale));
    }

    public String language() {
        return language;
    }

    public String get(String key) {
        return get(key, Map.of());
    }

    /** Một tham số. */
    public String get(String key, String name, Object value) {
        return get(key, Map.of(name, value));
    }

    public String get(String key, Map<String, ?> params) {
        String template = find(language, key);
        if (template == null && !UiLanguages.EN.equals(language)) {
            template = find(UiLanguages.EN, key);
        }
        return fill(key, template, params);
    }

    /** Câu đổi theo số {@code n}; {@code n} chỉ chọn dạng câu, giá trị in ra lấy từ {@code params}. */
    public String plural(String key, long n, Map<String, ?> params) {
        String template = pluralIn(language, key, n);
        if (template == null && !UiLanguages.EN.equals(language)) {
            template = pluralIn(UiLanguages.EN, key, n);
        }
        return fill(key, template, params);
    }

    /** Khuôn ngày {@code key} (ví dụ {@code date.medium}), tên tháng theo đúng tiếng của khuôn. */
    public DateTimeFormatter date(String key) {
        String own = find(language, key);
        String source = own != null ? language : UiLanguages.EN;
        String pattern = own != null ? own : find(UiLanguages.EN, key);
        return DateTimeFormatter.ofPattern(require(key, pattern), localeOf(source));
    }

    /** Locale để định dạng số trong chữ. */
    public Locale locale() {
        return localeOf(find(language, "format.locale") != null ? language : UiLanguages.EN);
    }

    private static Locale localeOf(String language) {
        String tag = find(language, "format.locale");
        return Locale.forLanguageTag(tag == null ? language : tag);
    }

    private static String pluralIn(String language, String key, long n) {
        boolean one = switch (language) {
            case "vi", "zh", "id" -> false;
            case "fr" -> n == 0 || n == 1;
            default -> n == 1;
        };
        String template = one ? find(language, key + ".one") : null;
        if (template == null) {
            template = find(language, key + ".other");
        }
        return template != null ? template : find(language, key);
    }

    private static String fill(String key, String template, Map<String, ?> params) {
        Matcher matcher = PARAM.matcher(require(key, template));
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            Object value = params.get(matcher.group(1));
            if (value == null) {
                throw new IllegalArgumentException("Thiếu tham số " + matcher.group(1) + " của câu " + key);
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(value.toString()));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String require(String key, String value) {
        if (value == null) {
            throw new IllegalStateException("Không có câu: " + key);
        }
        return value;
    }

    /** Câu trống trong file dịch coi như chưa dịch. */
    private static String find(String language, String key) {
        String value = entries(language).getProperty(key);
        return value == null || value.isEmpty() ? null : value;
    }

    private static Properties entries(String language) {
        return FILES.computeIfAbsent(language, UiTexts::load);
    }

    static Properties load(String language) {
        Properties properties = new Properties();
        ClassPathResource resource = new ClassPathResource("i18n/ui_" + language + ".properties");
        if (resource.exists()) {
            try (Reader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
                properties.load(reader);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return properties;
    }

    /** Mọi cặp khoá, câu của một tiếng (cho test). */
    static Map<String, String> all(String language) {
        Map<String, String> out = new LinkedHashMap<>();
        load(language).stringPropertyNames().stream().sorted().forEach(k -> out.put(k, load(language).getProperty(k)));
        return out;
    }
}
