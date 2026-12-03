package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ActivitySkeletonsTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private JsonNode j(String text) throws Exception {
        return mapper.readTree(text);
    }

    @Test
    void onlyTextMayDifferBetweenTheBaseAndATranslation() throws Exception {
        String base = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Which?\"}],\"options\":[{\"id\":\"a\",\"text\":\"Cat\",\"correct\":true},{\"id\":\"b\",\"text\":\"Dog\",\"correct\":false}],\"multiple\":false,\"explanation\":\"x\"}";
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("Which?", "Cái nào?").replace("Cat", "Mèo").replace("Dog", "Chó").replace(",\"explanation\":\"x\"", "")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("\"correct\":true", "\"correct\":false").replace("\"text\":\"Dog\",\"correct\":false", "\"text\":\"Dog\",\"correct\":true")))).isFalse();
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("\"id\":\"b\"", "\"id\":\"z\"")))).isFalse();
        assertThat(ActivitySkeletons.sameAs(j(base), j(base.replace("\"multiple\":false", "\"multiple\":true")))).isFalse();
    }

    @Test
    void numbersCodeAndAnswersThatAreNotTextStayIdentical() throws Exception {
        String numeric = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"1+1\"}],\"answer\":2,\"tolerance\":0,\"unit\":\"cm\"}";
        assertThat(ActivitySkeletons.sameAs(j(numeric), j(numeric.replace("1+1", "Một cộng một").replace("\"unit\":\"cm\"", "\"unit\":\"xăng-ti-mét\"")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(numeric), j(numeric.replace("\"answer\":2", "\"answer\":3")))).isFalse();
        String code = "{\"prompt\":[{\"type\":\"TEXT\",\"markdown\":\"Print\"}],\"language\":\"PYTHON\",\"starterCode\":\"\",\"timeLimitSeconds\":2,\"tests\":[{\"id\":\"t1\",\"input\":\"1\",\"expected\":\"1\",\"hidden\":false}],\"sampleSolution\":\"print(input())\"}";
        assertThat(ActivitySkeletons.sameAs(j(code), j(code.replace("Print", "In ra")))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(code), j(code.replace("\"expected\":\"1\"", "\"expected\":\"một\"")))).as("test là mã, không dịch").isFalse();
        String fill = "{\"text\":\"The {{1}}\",\"blanks\":[{\"answers\":[\"cat\"],\"caseSensitive\":false}]}";
        assertThat(ActivitySkeletons.sameAs(j(fill), j("{\"text\":\"Con {{1}}\",\"blanks\":[{\"answers\":[\"mèo\",\"con mèo\"],\"caseSensitive\":false}]}"))).isTrue();
        assertThat(ActivitySkeletons.sameAs(j(fill), j("{\"text\":\"Con {{1}}\",\"blanks\":[{\"answers\":[\"mèo\"],\"caseSensitive\":true}]}"))).isFalse();
    }
}
