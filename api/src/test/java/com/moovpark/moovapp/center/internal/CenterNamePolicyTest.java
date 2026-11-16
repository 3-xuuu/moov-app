package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.error.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Độ dài và mã lỗi của tên trung tâm và tên người; luật nội dung ở FreeTextPolicyTest. */
class CenterNamePolicyTest {

    @Test
    void aCenterNameIsTwoToEightyCharactersAndTrimmed() {
        assertThat(CenterNamePolicy.require("  Trung tâm Hoa Sen  ")).isEqualTo("Trung tâm Hoa Sen");
        assertThat(CenterNamePolicy.require("a".repeat(80))).hasSize(80);
        assertThatThrownBy(() -> CenterNamePolicy.require("a".repeat(81))).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("CENTER_NAME_INVALID"));
        assertThatThrownBy(() -> CenterNamePolicy.require("Moov: gọi 0901234567")).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("CENTER_NAME_INVALID"));
        assertThatThrownBy(() -> CenterNamePolicy.require(null)).isInstanceOf(ApiException.class);
    }

    @Test
    void aPersonNameAllowsOneHundredTwentyCharactersAndHasItsOwnCode() {
        assertThat(CenterNamePolicy.requirePerson("a".repeat(120))).hasSize(120);
        assertThatThrownBy(() -> CenterNamePolicy.requirePerson("a".repeat(121))).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("PERSON_NAME_INVALID"));
        assertThatThrownBy(() -> CenterNamePolicy.requirePerson("owner@example.com")).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("PERSON_NAME_INVALID"));
    }
}
