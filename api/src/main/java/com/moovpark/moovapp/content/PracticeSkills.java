package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.JsonNode;

public final class PracticeSkills {
    private PracticeSkills() {}

    public static String of(String type, JsonNode content) {
        return switch (type) {
            case "SPEAKING", "TALK" -> "SPEAKING";
            case "WRITING", "LISTENING" -> type;
            case "PASSAGE" -> hasAudio(content.path("blocks")) ? "LISTENING" : "READING";
            case "MCQ" -> hasAudio(content.path("prompt")) ? "LISTENING" : null;
            default -> null;
        };
    }

    private static boolean hasAudio(JsonNode content) {
        for (JsonNode block : content) {
            if ("AUDIO".equals(block.path("type").asText())) {
                return true;
            }
        }
        return false;
    }
}
