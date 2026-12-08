package com.moovpark.moovapp.content.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.content.CourseOutlines;
import java.io.InputStream;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Khung khoá "Lập trình 5–14" (Nhóm 10, L2) phải qua đúng luật dàn bài của mẫu khoá học, để Moov admin dựng mẫu từ nó mà không bị từ chối, và đi đúng thứ tự chặng.
 * Chặng "Sân khấu Bé" (BLOCK_JR) thêm vào đầu khung khi J1 có loại bài đó.
 */
class CodingPathTemplateTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void theCodingPathOutlineIsValidAndFollowsTheStageOrder() throws Exception {
        JsonNode raw;
        try (InputStream in = new ClassPathResource("course-templates/lap-trinh-5-14.json").getInputStream()) {
            raw = JSON.readTree(in);
        }
        JsonNode outline = CourseOutlines.normalize(JSON, raw, CourseOutlines.ALL_TYPES, CourseOutlines.MAX_LESSONS * 30, false);

        assertThat(outline.path("modules")).hasSize(4);
        String[] expected = {"CODE_GRID", "BLOCK_STAGE", "APP_BUILDER", "CODE_TEXT"};
        for (int m = 0; m < expected.length; m++) {
            final String type = expected[m];
            outline.path("modules").get(m).path("lessons").forEach(l -> l.path("plan").forEach(p -> assertThat(p.path("type").asText()).isEqualTo(type)));
        }
    }
}
