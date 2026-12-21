package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Chữ của thông báo đẩy: một câu ngắn theo {@code kind}, theo ngôn ngữ của em (plan GĐ3 B26). KHÔNG có tên giáo viên (quy tắc ở InAppNotifications). Tên khoá học
 * do trung tâm đặt nên được cắt ngắn. Ngôn ngữ chưa có thì dùng tiếng Anh.
 */
final class PushMessages {

    private static final int MAX_TITLE = 60;

    private PushMessages() {
    }

    static String body(String kind, JsonNode params, String locale) {
        boolean vi = "vi".equals(locale);
        String course = shorten(params.path("courseTitle").asText(""));
        return switch (kind) {
            case "CONTENT_NEW" -> vi ? (course.isEmpty() ? "Có bài học mới đang chờ em." : "Khoá " + course + " có bài học mới.")
                    : (course.isEmpty() ? "New lessons are waiting for you." : course + " has new lessons.");
            case "RANK_UP" -> vi ? "Em vừa lên hạng mới. Vào xem nhé!" : "You just moved up a rank. Come take a look!";
            case "COURSE_EXPIRING" -> {
                int days = params.path("daysLeft").asInt(-1);
                if (days >= 0 && !course.isEmpty()) {
                    yield vi ? "Khoá " + course + " còn " + days + " ngày." : course + " has " + days + (days == 1 ? " day" : " days") + " left.";
                }
                yield vi ? "Khoá học của em sắp hết hạn." : "Your course is about to expire.";
            }
            case "STREAK_REMINDER" -> {
                int streak = params.path("streak").asInt(0);
                int days = params.path("daysLeft").asInt(0);
                yield vi ? "Chuỗi " + streak + " ngày của em" + (days <= 1 ? " sắp đứt! Học một bài hôm nay nhé." : " đang chờ. Học một bài để giữ chuỗi nhé.")
                        : "Your " + streak + "-day streak " + (days <= 1 ? "is about to end! Do one lesson today." : "is waiting. Do a lesson to keep it.");
            }
            default -> vi ? "Em có thông báo mới." : "You have a new notification.";
        };
    }

    private static String shorten(String text) {
        String clean = text.strip();
        return clean.length() <= MAX_TITLE ? clean : clean.substring(0, MAX_TITLE - 1) + "…";
    }
}
