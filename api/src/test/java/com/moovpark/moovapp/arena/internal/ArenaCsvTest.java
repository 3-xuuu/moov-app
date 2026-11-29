package com.moovpark.moovapp.arena.internal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ArenaCsvTest {

    @Test
    void parsesQuotedFieldsWithCommasQuotesAndNewlinesAndKeepsLineNumbers() {
        List<ArenaCsv.Row> rows = ArenaCsv.parse("prompt,a,b,c,d,correct\r\n\"Hello, world\",\"say \"\"hi\"\"\",b,c,d,A\r\nmulti,\"line\none\",b,c,d,2\nlast,a,b,c,d,D");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).line()).isEqualTo(2);
        assertThat(rows.get(0).cells()).containsExactly("Hello, world", "say \"hi\"", "b", "c", "d", "A");
        // Ô có xuống dòng nằm trong ngoặc kép: dòng kế tiếp được đánh số theo dòng thật trong file.
        assertThat(rows.get(1).line()).isEqualTo(3);
        assertThat(rows.get(1).cells().get(1)).isEqualTo("line\none");
        assertThat(rows.get(2).line()).isEqualTo(5);
    }

    @Test
    void acceptsSemicolonSeparatedFilesWithABomAndSkipsBlankLinesAndTheVietnameseHeader() {
        List<ArenaCsv.Row> rows = ArenaCsv.parse("﻿Câu hỏi;A;B;C;D;Đáp án\n\n1+1;1;2;3;4;B\n");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).cells()).containsExactly("1+1", "1", "2", "3", "4", "B");
        assertThat(rows.get(0).line()).isEqualTo(3);
    }

    @Test
    void aRowWithoutAHeaderIsKeptAndAnEmptyFileHasNoRows() {
        assertThat(ArenaCsv.parse("q,a,b,c,d,1")).hasSize(1);
        assertThat(ArenaCsv.parse("")).isEmpty();
        assertThat(ArenaCsv.parse("\n\r\n")).isEmpty();
    }
}
