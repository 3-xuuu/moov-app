package com.moovpark.moovapp.shared.text;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Văn bản tự do hiện trong email gửi từ địa chỉ của Moov (rà soát bảo mật 16/11): không thể chặn mọi cách viết, nên các ca ở đây là
 * những cách lách đã biết (chữ số toàn chiều rộng, dấu phân cách lạ, đuôi miền ngắn, ký tự ẩn Unicode) cùng các tên hợp lệ.
 */
class FreeTextPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"Trung tâm Hoa Sen", "English Star", "Lớp 10A1 năm 2024", "Mr.Smith Academy", "Anh ngữ 3 Miền", "  Có khoảng trắng  ",
            "STEAM Kids 2025", "Trung tâm Ánh Dương (cơ sở 2)", "Bé Vui Học - Quận 7", "Lớp học 1-1", "Nguyễn Thị Lan", "O'Brien", "Jean-Luc Picard",
            "Trần Văn A.", "Khoá 2024 2025", "Anh văn 1 2 3 4"})
    void ordinaryTextPasses(String text) {
        assertThat(FreeTextPolicy.accept(text, 2, 80)).isEqualTo(text.strip());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // Số điện thoại, kể cả cách lách.
            "Moov: gọi 0901234567", "Gọi 0901 234 567", "Gọi 0901.234.567", "Hotline 84-901-234-567", "０９０１２３４５６７", "Gọi ０９０１ ２３４ ５６７",
            "0901/234/567", "0901,234,567", "0901_234_567", "(090)1234567", "090 - 123 - 4567", "٠٩٠١٢٣٤٥٦٧",
            // Đường dẫn, email, tên miền.
            "http://evil.example", "Vào www.moov-vn.example", "moov-support.com Academy", "admin@moov.example", "Trung tâm ABC.vn", "bit.ly/x",
            "x.link", "x.shop", "moov。com", "moov．com", "a\\b",
            // Ký tự ẩn và rỗng trên giao diện.
            "Dòng một\nDòng hai", "Tên\u0000lạ", "Tên‮gpj.exe", "Tên​ẩn", "Tên\u0085lạ", "Tên lạ", "Tên lạ",
            "  ", "　　", "😀", "..", "--"})
    void deceptiveOrMalformedTextIsRefused(String text) {
        assertThat(FreeTextPolicy.accept(text, 2, 80)).isNull();
    }

    @Test
    void lengthIsCountedInCodePointsAndTrimmedWithUnicodeWhitespace() {
        assertThat(FreeTextPolicy.accept("Ab", 2, 80)).isEqualTo("Ab");
        assertThat(FreeTextPolicy.accept("a".repeat(80), 2, 80)).hasSize(80);
        assertThat(FreeTextPolicy.accept("a".repeat(81), 2, 80)).isNull();
        assertThat(FreeTextPolicy.accept("x", 2, 80)).isNull();
        assertThat(FreeTextPolicy.accept(null, 2, 80)).isNull();
        assertThat(FreeTextPolicy.accept(" Hoa Sen　", 2, 80)).isEqualTo("Hoa Sen");
        // Một ký tự ngoài BMP là một ký tự, không phải hai.
        assertThat(FreeTextPolicy.accept("𠮷", 1, 80)).isEqualTo("𠮷");
    }
}
