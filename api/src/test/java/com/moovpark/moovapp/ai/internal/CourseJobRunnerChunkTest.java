package com.moovpark.moovapp.ai.internal;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Chia lượt dịch chữ rời theo trần của ai-service: số ô và số ký tự. */
class CourseJobRunnerChunkTest {

    @Test
    void aCallHoldsAtMostFortyTextsAndSixThousandCharactersAndALongerTextGoesAlone() {
        List<AiGateway.TextItem> items = new ArrayList<>();
        for (int i = 0; i < 41; i++) {
            items.add(item("short" + i, 1));
        }
        // Đúng 6.000 ký tự thì còn chung một lượt, thêm 1 là sang lượt mới.
        items.add(item("a", 5_999));
        items.add(item("b", 1));
        items.add(item("long", 7_000));
        items.add(item("after", 1));

        List<List<AiGateway.TextItem>> chunks = CourseJobRunner.textChunks(items);

        assertThat(chunks).extracting(List::size).containsExactly(40, 2, 1, 1, 1);
        assertThat(chunks.get(2)).extracting(AiGateway.TextItem::key).containsExactly("b");
        assertThat(chunks.get(3)).extracting(AiGateway.TextItem::key).containsExactly("long");
        assertThat(chunks.stream().flatMap(List::stream).toList()).isEqualTo(items);
        assertThat(CourseJobRunner.textChunks(List.of())).isEmpty();
    }

    private static AiGateway.TextItem item(String key, int length) {
        return new AiGateway.TextItem(key, "x".repeat(length), 100);
    }
}
