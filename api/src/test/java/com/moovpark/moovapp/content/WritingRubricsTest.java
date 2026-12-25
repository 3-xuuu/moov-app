package com.moovpark.moovapp.content;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WritingRubricsTest {

    private static List<String> codes(String rubric, String taskType) {
        return WritingRubrics.criteria(rubric, taskType).stream().map(c -> c.code() + ":" + c.max()).toList();
    }

    @Test
    void everyTaskTheAiGraderKnowsHasCriteriaASystemAndAScale() {
        assertThat(WritingRubrics.TASKS.keySet()).isEqualTo(WritingGuide.TASKS.keySet());
        for (String key : WritingGuide.TASKS.keySet()) {
            String rubric = key.substring(0, key.indexOf('/'));
            assertThat(WritingRubrics.system(rubric)).as(key).isIn(WritingRubrics.SYSTEMS);
            assertThat(WritingRubrics.examScale(rubric)).as(key).isNotNull();
        }
    }

    @Test
    void theCriteriaOfEachSystem() {
        assertThat(codes("IELTS_GENERAL", "IELTS_TASK_1")).containsExactly("TASK_ACHIEVEMENT:9", "COHERENCE_COHESION:9", "LEXICAL_RESOURCE:9", "GRAMMAR:9");
        assertThat(codes("IELTS_ACADEMIC", "IELTS_TASK_2")).containsExactly("TASK_RESPONSE:9", "COHERENCE_COHESION:9", "LEXICAL_RESOURCE:9", "GRAMMAR:9");
        assertThat(codes("CAMBRIDGE_A2_KEY", "EMAIL")).containsExactly("CONTENT:5", "ORGANISATION:5", "LANGUAGE:5");
        assertThat(codes("CAMBRIDGE_B1_PRELIMINARY", "STORY")).containsExactly("CONTENT:5", "COMMUNICATIVE_ACHIEVEMENT:5", "ORGANISATION:5", "LANGUAGE:5");
        assertThat(codes("CAMBRIDGE_A2_FLYERS", "PICTURE_STORY")).containsExactly("HOLISTIC:5");
        assertThat(codes("CAMBRIDGE_A1_MOVERS", "MOVERS_COMPLETE_SENTENCE")).containsExactly("ACCURACY:1");
        assertThat(codes("CAMBRIDGE_A1_MOVERS", "MOVERS_WRITE_SENTENCE")).containsExactly("COMPREHENSIBLE:1", "ACCURACY:1");
        assertThat(codes("TOEIC_SW", "TOEIC_W_PICTURE_SENTENCE")).containsExactly("HOLISTIC:3");
        assertThat(codes("TOEIC_SW", "TOEIC_W_WRITTEN_REQUEST")).containsExactly("HOLISTIC:4");
        assertThat(codes("TOEIC_SW", "TOEIC_W_OPINION_ESSAY")).containsExactly("HOLISTIC:5");
        assertThat(WritingRubrics.criteria("CAMBRIDGE_A2_KEY", "ESSAY")).isNull();
    }

    @Test
    void minimumWordsAndScales() {
        assertThat(WritingRubrics.minWords("CAMBRIDGE_A2_KEY", "EMAIL")).isEqualTo(25);
        assertThat(WritingRubrics.minWords("CAMBRIDGE_A2_KEY", "PICTURE_STORY")).isEqualTo(35);
        assertThat(WritingRubrics.minWords("CAMBRIDGE_B1_PRELIMINARY", "ARTICLE")).isEqualTo(100);
        assertThat(WritingRubrics.minWords("CAMBRIDGE_A2_FLYERS", "PICTURE_STORY")).isEqualTo(20);
        assertThat(WritingRubrics.minWords("IELTS_ACADEMIC", "IELTS_TASK_1")).isEqualTo(150);
        assertThat(WritingRubrics.minWords("IELTS_GENERAL", "IELTS_TASK_2")).isEqualTo(250);
        assertThat(WritingRubrics.minWords("TOEIC_SW", "TOEIC_W_OPINION_ESSAY")).isEqualTo(300);
        assertThat(WritingRubrics.minWords("TOEIC_SW", "TOEIC_W_WRITTEN_REQUEST")).isNull();
        assertThat(WritingRubrics.minWords("CAMBRIDGE_A1_MOVERS", "MOVERS_WRITE_SENTENCE")).isNull();
        assertThat(WritingRubrics.examScale("IELTS_GENERAL")).isEqualTo("IELTS_BAND");
        assertThat(WritingRubrics.examScale("TOEIC_SW")).isEqualTo("TOEIC_RAW");
        assertThat(WritingRubrics.examScale("CAMBRIDGE_A2_KEY")).isEqualTo("NONE");
    }
}
