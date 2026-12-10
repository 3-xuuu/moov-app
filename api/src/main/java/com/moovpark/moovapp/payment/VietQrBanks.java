package com.moovpark.moovapp.payment;

import java.util.List;
import java.util.Optional;

/**
 * Ngân hàng nhận chuyển khoản VietQR (Nhóm 11, K2). {@code bin} là mã định danh NAPAS 6 số, nằm trong mã QR: SAI BIN là tiền chuyển
 * tới ngân hàng khác, nên danh sách chỉ nhận từ nguồn công khai của VietQR (api.vietqr.io/v2/banks, ngân hàng có {@code transferSupported = 1},
 * bỏ ví điện tử và chi nhánh nước ngoài) và chủ trung tâm chỉ CHỌN từ đây, không tự gõ BIN. Thêm ngân hàng thì đối chiếu bản gốc của NAPAS.
 */
public final class VietQrBanks {

    /** @param code mã ngắn của VietQR (khoá ổn định, lưu ở DB); @param name tên hiển thị */
    public record Bank(String code, String bin, String name) {
    }

    private static final List<Bank> ALL = List.of(
            new Bank("ICB", "970415", "VietinBank"),
            new Bank("VCB", "970436", "Vietcombank"),
            new Bank("BIDV", "970418", "BIDV"),
            new Bank("VBA", "970405", "Agribank"),
            new Bank("OCB", "970448", "OCB"),
            new Bank("MB", "970422", "MBBank"),
            new Bank("TCB", "970407", "Techcombank"),
            new Bank("ACB", "970416", "ACB"),
            new Bank("VPB", "970432", "VPBank"),
            new Bank("TPB", "970423", "TPBank"),
            new Bank("STB", "970403", "Sacombank"),
            new Bank("HDB", "970437", "HDBank"),
            new Bank("VCCB", "970454", "VietCapitalBank"),
            new Bank("SCB", "970429", "SCB"),
            new Bank("VIB", "970441", "VIB"),
            new Bank("SHB", "970443", "SHB"),
            new Bank("EIB", "970431", "Eximbank"),
            new Bank("MSB", "970426", "MSB"),
            new Bank("TIMO", "963388", "Timo"),
            new Bank("SGICB", "970400", "SaigonBank"),
            new Bank("BAB", "970409", "BacABank"),
            new Bank("PVCB", "970412", "PVcomBank"),
            new Bank("MBV", "970414", "MBV"),
            new Bank("NCB", "970419", "NCB"),
            new Bank("SHBVN", "970424", "ShinhanBank"),
            new Bank("ABB", "970425", "ABBANK"),
            new Bank("VAB", "970427", "VietABank"),
            new Bank("NAB", "970428", "NamABank"),
            new Bank("PGB", "970430", "PGBank"),
            new Bank("VIETBANK", "970433", "VietBank"),
            new Bank("BVB", "970438", "BaoVietBank"),
            new Bank("SEAB", "970440", "SeABank"),
            new Bank("LPB", "970449", "LPBank"),
            new Bank("KLB", "970452", "KienLongBank"),
            new Bank("IVB", "970434", "IndovinaBank"),
            new Bank("CBB", "970444", "CBBank"),
            new Bank("WVN", "970457", "Woori"));

    private VietQrBanks() {
    }

    public static List<Bank> all() {
        return ALL;
    }

    public static Optional<Bank> byCode(String code) {
        return ALL.stream().filter(b -> b.code().equals(code)).findFirst();
    }
}
