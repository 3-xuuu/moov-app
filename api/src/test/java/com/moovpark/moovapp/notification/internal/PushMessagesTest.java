package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PushMessagesTest {

    private static String announcement(String title) {
        return PushMessages.body("ANNOUNCEMENT", new ObjectMapper().valueToTree(Map.of("title", title, "body", "Không hiện trên thông báo đẩy")), "vi");
    }

    @Test
    void anAnnouncementPushShowsOnlyTheTitleCutShort() {
        assertThat(announcement("Lịch nghỉ Tết")).isEqualTo("Lịch nghỉ Tết");
        assertThat(announcement("x".repeat(60))).isEqualTo("x".repeat(60));
        assertThat(announcement("x".repeat(80))).isEqualTo("x".repeat(59) + "…");
        // Emoji nằm vắt qua chỗ cắt thì bỏ cả emoji, không để lại nửa ký tự.
        assertThat(announcement("x".repeat(58) + "🎉" + "y".repeat(10))).isEqualTo("x".repeat(58) + "…");
    }
}
