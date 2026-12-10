package com.moovpark.moovapp.payment;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VietQrTest {

    /** Mẫu chuẩn của CRC-16/CCITT-FALSE: "123456789" cho 29B1. */
    @Test
    void crcMatchesTheStandardCheckValue() {
        assertThat(VietQr.crc("123456789")).isEqualTo("29B1");
    }

    @Test
    void payloadHasTheNapasStructureAndAValidCrc() {
        String qr = VietQr.payload("970436", "0123456789", 599_000, "MOOVK7F2QH");

        Map<String, String> top = tlv(qr);
        assertThat(top.keySet()).containsExactly("00", "01", "38", "53", "54", "58", "62", "63");
        assertThat(top).containsEntry("00", "01").containsEntry("01", "12").containsEntry("53", "704")
                .containsEntry("54", "599000").containsEntry("58", "VN");
        Map<String, String> napas = tlv(top.get("38"));
        assertThat(napas).containsEntry("00", "A000000727").containsEntry("02", "QRIBFTTA");
        Map<String, String> beneficiary = tlv(napas.get("01"));
        assertThat(beneficiary).containsEntry("00", "970436").containsEntry("01", "0123456789");
        assertThat(tlv(top.get("62"))).containsEntry("08", "MOOVK7F2QH");
        // CRC tính trên mọi ký tự trước 4 chữ số cuối, kể cả "6304".
        assertThat(top.get("63")).isEqualTo(VietQr.crc(qr.substring(0, qr.length() - 4)));
    }

    /**
     * Trường 38 (thông tin tài khoản NAPAS) của mẫu VietQR công bố trong tài liệu của các ngân hàng/VietQR: BIN 970422, tài khoản 0345119023, chuyển tới tài khoản.
     * Độc lập với mã dựng (chuỗi gõ tay từ mẫu, không sinh từ {@link VietQr}): bắt lỗi sai mã định danh hay thứ tự trường mà CRC vẫn đúng.
     */
    @Test
    void theAccountFieldMatchesTheKnownNapasSample() {
        String qr = VietQr.payload("970422", "0345119023", 50_000, "test");
        assertThat(tlv(qr).get("38")).isEqualTo("0010A00000072701240006970422011003451190230208QRIBFTTA");
        assertThat(qr).startsWith("00020101021238540010A00000072701240006970422011003451190230208QRIBFTTA5303704540550000");
        assertThat(qr).contains("5802VN62080804test6304");
    }

    @Test
    void invalidInputIsRejectedBeforeAnyQrIsBuilt() {
        assertThatThrownBy(() -> VietQr.payload("97043", "0123456789", 1000, "MOOV1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VietQr.payload("970436", "12ab", 1000, "MOOV1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VietQr.payload("970436", "0123456789", 0, "MOOV1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VietQr.payload("970436", "0123456789", 1000, "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VietQr.payload("970436", "0123456789", 1000, "Nội dung")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VietQr.payload("970436", "0123456789", 1000, "X".repeat(VietQr.MAX_CONTENT + 1))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theBankListHasUniqueCodesAndSixDigitBins() {
        assertThat(VietQrBanks.all()).extracting(VietQrBanks.Bank::code).doesNotHaveDuplicates();
        assertThat(VietQrBanks.all()).extracting(VietQrBanks.Bank::bin).doesNotHaveDuplicates().allMatch(b -> b.matches("\\d{6}"));
        assertThat(VietQrBanks.byCode("VCB")).hasValueSatisfying(b -> assertThat(b.bin()).isEqualTo("970436"));
        assertThat(VietQrBanks.byCode("nope")).isEmpty();
    }

    private static Map<String, String> tlv(String text) {
        Map<String, String> fields = new LinkedHashMap<>();
        int i = 0;
        while (i < text.length()) {
            String id = text.substring(i, i + 2);
            int length = Integer.parseInt(text.substring(i + 2, i + 4));
            fields.put(id, text.substring(i + 4, i + 4 + length));
            i += 4 + length;
        }
        return fields;
    }
}
