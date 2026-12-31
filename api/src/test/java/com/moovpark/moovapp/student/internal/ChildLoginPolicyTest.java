package com.moovpark.moovapp.student.internal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Luật tên đăng nhập, mật khẩu và dạng che tên của bé (Nhóm 19). */
class ChildLoginPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"111111", "123456", "654321", "567890", "098765", "121212", "123123", "12345", "1234567", "12a456", "١٢٣٤٥٦"})
    void easyOrMalformedPasswordsAreRefused(String password) {
        assertThat(ChildLoginPolicy.isStrongPassword(password)).isFalse();
    }

    @Test
    void anOrdinaryPasswordIsAccepted() {
        assertThat(ChildLoginPolicy.isStrongPassword("482913")).isTrue();
        assertThat(ChildLoginPolicy.isStrongPassword(null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"cao", "4cao", "cáo4827", "cao 4827", "cao_4827", "a0912345678", "abcdefghijklmnopqrstu"})
    void malformedUsernamesAreRefused(String username) {
        assertThat(ChildLoginPolicy.isValidUsername(ChildLoginPolicy.normalize(username))).isFalse();
    }

    @Test
    void usernamesAreNormalizedBeforeTheCheck() {
        assertThat(ChildLoginPolicy.normalize("  CAO4827 ")).isEqualTo("cao4827");
        assertThat(ChildLoginPolicy.isValidUsername("cao4827")).isTrue();
    }

    @Test
    void theMaskNeverShowsAWholeShortUsername() {
        assertThat(StudentContactDirectory.maskedUsername("cao4827")).isEqualTo("ca***27");
        assertThat(StudentContactDirectory.maskedUsername("abcd12")).isEqualTo("ab***");
        assertThat(StudentContactDirectory.maskedUsername("abcd")).isEqualTo("ab***");
    }
}
