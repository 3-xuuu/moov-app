package com.moovpark.moovapp.code.internal;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CodeFormatTest {

    @Test
    void generatedCodesUseOnlyTheUnambiguousAlphabet() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2_000; i++) {
            String code = CodeFormat.generate();
            assertThat(code).hasSize(16).matches("[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{16}");
            seen.add(code);
        }
        assertThat(seen).hasSize(2_000);
    }

    @Test
    void everyCharacterOfTheAlphabetShowsUp() {
        Set<Character> chars = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            for (char c : CodeFormat.generate().toCharArray()) {
                chars.add(c);
            }
        }
        assertThat(chars).hasSize(32).doesNotContain('0', '1', 'I', 'O');
    }

    @Test
    void displayGroupsByFour() {
        assertThat(CodeFormat.display("ABCD2345EFGH6789")).isEqualTo("ABCD-2345-EFGH-6789");
    }
}
