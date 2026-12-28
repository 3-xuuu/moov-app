package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.shared.text.UiLanguages;
import com.moovpark.moovapp.shared.text.UiTexts;

import java.util.Map;

/**
 * Chữ của thông báo đẩy: một câu ngắn theo {@code kind}, theo ngôn ngữ của em (plan GĐ3 B26). KHÔNG có tên giáo viên (quy tắc ở InAppNotifications). Tên khoá học
 * do trung tâm đặt nên được cắt ngắn. Chữ ở {@code i18n/ui_<tiếng>.properties}; ngôn ngữ chưa có thì dùng tiếng Anh.
 */
final class PushMessages {

    private static final int MAX_TITLE = 60;

    private PushMessages() {
    }

    static String body(String kind, JsonNode params, String locale) {
        // Ngôn ngữ lạ hay null ở đây ra tiếng Anh (không phải tiếng Việt như thư): giữ cách làm từ B26.
        UiTexts t = UiTexts.of(UiLanguages.isSupported(locale) ? locale : UiLanguages.EN);
        String course = shorten(params.path("courseTitle").asText(""));
        String key = "push." + kind;
        return switch (kind) {
            case "CONTENT_NEW" -> course.isEmpty() ? t.get(key + ".generic") : t.get(key, "course", course);
            case "COURSE_EXPIRING" -> {
                int days = params.path("daysLeft").asInt(-1);
                yield days >= 0 && !course.isEmpty() ? t.plural(key, days, Map.of("course", course, "days", days)) : t.get(key + ".generic");
            }
            case "STREAK_REMINDER" -> {
                int streak = params.path("streak").asInt(0);
                int days = params.path("daysLeft").asInt(0);
                yield t.plural(key + (days <= 1 ? ".last" : ".waiting"), streak, Map.of("streak", streak));
            }
            case "RANK_UP", "CAPSTONE_SUBMITTED", "CAPSTONE_APPROVED", "CAPSTONE_RETURNED", "CERTIFICATE_ELIGIBLE", "CERTIFICATE_ISSUED", "CERTIFICATE_RETURNED",
                    "CERTIFICATE_REVOKED", "WRITING_GRADED" -> t.get(key);
            // Chữ do trung tâm viết: hiện tiêu đề (cắt ngắn), không dịch.
            case "ANNOUNCEMENT" -> {
                String title = shorten(params.path("title").asText(""));
                yield title.isEmpty() ? t.get("push.default") : title;
            }
            default -> t.get("push.default");
        };
    }

    private static String shorten(String text) {
        String clean = text.strip();
        if (clean.length() <= MAX_TITLE) {
            return clean;
        }
        // Không cắt đôi một emoji (cặp surrogate).
        int end = Character.isHighSurrogate(clean.charAt(MAX_TITLE - 2)) ? MAX_TITLE - 2 : MAX_TITLE - 1;
        return clean.substring(0, end) + "…";
    }
}
