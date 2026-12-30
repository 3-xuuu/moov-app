package com.moovpark.moovapp.content;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PracticeSkillsTest {
    @Test
    void distinguishesAudioPromptsFromReadingAndPlainQuestions() throws Exception {
        var mapper = new ObjectMapper();
        var text = mapper.readTree("""
                {"blocks":[{"type":"TEXT"}],"prompt":[{"type":"TEXT"}]}
                """);
        var audio = mapper.readTree("""
                {"blocks":[{"type":"TEXT"},{"type":"AUDIO"}],"prompt":[{"type":"AUDIO"}]}
                """);
        assertThat(PracticeSkills.of("PASSAGE", text)).isEqualTo("READING");
        assertThat(PracticeSkills.of("PASSAGE", audio)).isEqualTo("LISTENING");
        assertThat(PracticeSkills.of("MCQ", text)).isNull();
        assertThat(PracticeSkills.of("MCQ", audio)).isEqualTo("LISTENING");
        assertThat(PracticeSkills.of("TALK", audio)).isEqualTo("SPEAKING");
        assertThat(PracticeSkills.of("CONTENT", audio)).isNull();
    }
}
