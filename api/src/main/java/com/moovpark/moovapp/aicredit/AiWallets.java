package com.moovpark.moovapp.aicredit;

import java.util.List;
import java.util.UUID;

/**
 * API công khai của module {@code aicredit}: ví AI Credit của học sinh (B17). Credit AI là số nguyên, không phải tiền, và KHÁC credit của trung tâm.
 * Ví là MỘT ví cho mỗi học sinh, dùng ở mọi trung tâm (V114, Nhóm 12); tham số {@code centerId} của các hàm ghi chỉ là "nơi phát sinh" (trung tâm nơi
 * mua hay dùng AI), ghi vào sổ để phụ huynh biết, không phải khoá ví.
 * Mọi thay đổi số dư đi qua đây (AGENTS.md, mục "Ví AI Credit"): một câu UPDATE có điều kiện không âm kèm một dòng sổ có {@code balance_after} và khoá
 * chống lặp gắn với sự kiện gốc, cùng transaction của người gọi (bắt buộc có).
 */
public interface AiWallets {

    /**
     * Một gói AI Credit phụ huynh mua. {@code vnd} và {@code usdCents} là giá hiện hành, đơn nạp chụp lại lúc tạo.
     *
     * @param usdCents giá USD (cent) cho trung tâm ở nước ngoài trả PayPal; null nếu gói chưa bán ở nước ngoài
     */
    record Pack(int credits, long vnd, Long usdCents) {
    }

    /** Các gói đang bán (setting {@code ai.packs}). */
    List<Pack> packs();

    /**
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code INVALID_PACK} không có gói này
     */
    Pack requirePack(int credits);

    /** Số dư Kim cương của em: MỘT ví dùng ở mọi trung tâm (V114); 0 nếu chưa có ví. */
    int balance(UUID studentId);

    /**
     * Khoá dòng ví của em (tạo nếu chưa có) tới hết transaction của người gọi: tạo đơn nạp AI khoá dòng ví của em, KHÔNG khoá dòng {@code centers} (khoá
     * {@code centers} sẽ bắt mọi học sinh của trung tâm xếp hàng).
     */
    void lock(UUID studentId);

    /**
     * Cộng AI credit cho một đơn nạp đã thanh toán (dòng sổ {@code PURCHASE}, khoá {@code ai-topup:<orderId>}); {@code amountVnd} là số tiền đã thu.
     * Gọi lặp cùng đơn gặp UNIQUE và rollback cả transaction của người gọi (người gọi đã chuyển đơn sang PAID bằng câu UPDATE có điều kiện nên không
     * tới được lần thứ hai).
     *
     * @return số dư sau khi cộng
     */
    int purchase(UUID studentId, UUID centerId, int credits, long amountVnd, UUID orderId);

    /**
     * Như trên, số tiền theo tiền tệ của đơn: {@code currency} là VND hoặc USD, {@code amountMinor} là đơn vị nhỏ nhất (VND x 100, hoặc cent USD).
     */
    int purchase(UUID studentId, UUID centerId, int credits, String currency, long amountMinor, UUID orderId);

    /**
     * Trừ AI credit cho một lần dùng AI (dòng sổ {@code USE}, B18). {@code idempotencyKey} gắn với yêu cầu AI gốc.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code AI_CREDIT_INSUFFICIENT}
     */
    int charge(UUID studentId, UUID centerId, int credits, String idempotencyKey, String refType, String refId);

    /** Hoàn AI credit khi AI lỗi (dòng sổ {@code REFUND}, B18). */
    int refund(UUID studentId, UUID centerId, int credits, String idempotencyKey, String refType, String refId);
}
