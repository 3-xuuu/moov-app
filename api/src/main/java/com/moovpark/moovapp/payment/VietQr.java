package com.moovpark.moovapp.payment;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Dựng nội dung mã QR VietQR/NAPAS "chuyển nhanh tới số tài khoản" (EMVCo Merchant-Presented QR) ở máy chủ, không gọi dịch vụ ngoài
 * (Nhóm 11, K2). Hàm thuần. Ứng dụng ngân hàng của phụ huynh quét mã sẽ điền sẵn ngân hàng, số tài khoản, số tiền và nội dung, nên
 * phụ huynh không gõ sai số tài khoản hay mã đơn.
 *
 * <p>Cấu trúc mỗi trường: id (2 số), độ dài (2 số), giá trị. Mã kết thúc bằng trường {@code 63} là CRC-16/CCITT-FALSE của mọi ký tự đứng trước
 * nó (kể cả {@code 6304}).
 */
public final class VietQr {

    private static final String NAPAS_AID = "A000000727";
    private static final String TO_ACCOUNT = "QRIBFTTA";
    /** Trần nội dung chuyển khoản theo chuẩn: nhiều ngân hàng cắt từ ký tự thứ 24 trở đi. */
    public static final int MAX_CONTENT = 23;

    private VietQr() {
    }

    /**
     * @param bin           mã NAPAS 6 số của ngân hàng nhận
     * @param accountNumber số tài khoản (chữ số, 6 đến 19)
     * @param amountVnd     số tiền đồng, lớn hơn 0
     * @param content       nội dung chuyển khoản: chữ không dấu, số, khoảng trắng; tối đa {@value #MAX_CONTENT} ký tự
     */
    public static String payload(String bin, String accountNumber, long amountVnd, String content) {
        if (bin == null || !bin.matches("\\d{6}")) {
            throw new IllegalArgumentException("bin");
        }
        if (accountNumber == null || !accountNumber.matches("\\d{6,19}")) {
            throw new IllegalArgumentException("accountNumber");
        }
        if (amountVnd <= 0 || amountVnd > 99_999_999_999L) {
            throw new IllegalArgumentException("amount");
        }
        if (content == null || content.isEmpty() || content.length() > MAX_CONTENT || !content.matches("[A-Za-z0-9 ]+")) {
            throw new IllegalArgumentException("content");
        }
        String beneficiary = field("00", bin) + field("01", accountNumber);
        String account = field("00", NAPAS_AID) + field("01", beneficiary) + field("02", TO_ACCOUNT);
        String body = field("00", "01")
                + field("01", "12")
                + field("38", account)
                + field("53", "704")
                + field("54", Long.toString(amountVnd))
                + field("58", "VN")
                + field("62", field("08", content))
                + "6304";
        return body + crc(body);
    }

    private static String field(String id, String value) {
        // Locale.ROOT: %d theo locale máy chủ có thể ra chữ số không phải ASCII, làm hỏng độ dài trường và CRC.
        return id + String.format(Locale.ROOT, "%02d", value.length()) + value;
    }

    /** CRC-16/CCITT-FALSE: đa thức 0x1021, khởi tạo 0xFFFF, không đảo bit, bốn chữ số hex HOA. */
    static String crc(String text) {
        int crc = 0xFFFF;
        for (byte b : text.getBytes(StandardCharsets.US_ASCII)) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) & 0xFFFF : (crc << 1) & 0xFFFF;
            }
        }
        return String.format(Locale.ROOT, "%04X", crc);
    }
}
