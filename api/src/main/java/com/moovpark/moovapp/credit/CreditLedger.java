package com.moovpark.moovapp.credit;

import java.util.UUID;

/**
 * API công khai của module {@code credit}: ghi sổ cho các sự kiện của module khác (tạo lô mã, huỷ mã). Mọi thay đổi số
 * dư đi qua đây, không module nào tự viết câu UPDATE {@code credit_balance} (AGENTS.md, quy tắc 4).
 *
 * <p>Các method chạy trong transaction của người gọi (bắt buộc có): sổ và dữ liệu gốc (lô mã, mã bị huỷ) cùng commit
 * hoặc cùng rollback.</p>
 */
public interface CreditLedger {

    /**
     * Trừ credit cho một lô mã (dòng sổ {@code CODE_ISSUE}, khoá {@code code-issue:<batchId>}). Khoá dòng {@code centers}
     * tới hết transaction của người gọi.
     *
     * @param credits số credit của cả lô, &gt;= 0. Bằng 0 (Moov đặt giá 0 trong setting) thì không ghi dòng sổ, nhưng vẫn
     *                xét cờ khoá tạo mã
     * @return số dư sau khi trừ
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code CODE_ISSUING_BLOCKED} (quá hạn mức nạp tối thiểu),
     *                                                        409 {@code INSUFFICIENT_CREDIT}
     */
    int chargeCodeIssue(UUID centerId, UUID batchId, int credits, UUID actorStaffId);

    /**
     * Hoàn credit cho một mã vừa huỷ (dòng sổ {@code CODE_CANCEL_REFUND}, khoá {@code code-cancel:<codeId>}). Khoá theo
     * id mã nên dù gọi lặp cũng chỉ hoàn một lần: lần thứ hai gặp UNIQUE và cả transaction của người gọi rollback.
     *
     * @param credits &gt; 0
     * @return số dư sau khi hoàn
     */
    int refundCodeCancel(UUID centerId, UUID codeId, int credits, UUID actorStaffId);

    /**
     * Cộng credit cho một đơn nạp đã thanh toán (dòng sổ {@code TOPUP}, khoá {@code topup:<orderId>}, không có nhân sự).
     * Khoá theo id đơn nên IPN gọi lặp hay đối soát chạy chồng cũng chỉ cộng một lần: lần thứ hai gặp UNIQUE và cả
     * transaction của người gọi rollback (người gọi phải đã khoá dòng đơn và chuyển sang PAID bằng câu UPDATE có điều kiện
     * trong cùng transaction, nên không bao giờ tới được lần thứ hai). Nạp đủ mức tối thiểu thì gỡ khoá tạo mã
     * {@code MIN_TOPUP} ngay trong transaction này, không chờ job.
     *
     * @param credits &gt; 0
     * @return số dư sau khi cộng
     */
    int creditTopup(UUID centerId, UUID orderId, int credits);

    /**
     * Trừ credit cho một đơn Giọng đọc AI (dòng sổ {@code AI_VOICE}, khoá {@code ai-voice:<orderId>}).
     *
     * @param credits     &gt; 0 (đơn trả hết bằng ký tự dư thì không gọi)
     * @param courseTitle tên khoá lúc trả tiền, ghi vào dòng sổ để màn Ví hiện được mà không phải hỏi module {@code ai}
     * @return số dư sau khi trừ
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code INSUFFICIENT_CREDIT}
     */
    int chargeReadAloud(UUID centerId, UUID orderId, int credits, String courseTitle, UUID actorStaffId);

    /**
     * Hoàn credit cho một đơn Giọng đọc AI hỏng cả lượt (dòng sổ {@code AI_VOICE_REFUND}, khoá {@code ai-voice-refund:<orderId>}, không có nhân sự). Khoá theo đơn nên chỉ hoàn một lần.
     *
     * @param credits &gt; 0
     * @return số dư sau khi hoàn
     */
    int refundReadAloud(UUID centerId, UUID orderId, int credits, String courseTitle);

    /**
     * Trừ credit cho một đơn âm thanh bài nghe (cùng loại dòng {@code AI_VOICE} như Giọng đọc AI, {@code ref_type = listening_audio_order}).
     *
     * @param credits &gt; 0
     * @return số dư sau khi trừ
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code INSUFFICIENT_CREDIT}
     */
    int chargeListeningAudio(UUID centerId, UUID orderId, int credits, UUID actorStaffId);

    /** Hoàn credit của một đơn âm thanh bài nghe hỏng. Khoá theo đơn nên chỉ hoàn một lần. */
    int refundListeningAudio(UUID centerId, UUID orderId, int credits);

    /** Loại dòng sổ của gói nâng hạn mức. */
    enum QuotaPack { AI_PACK, STORAGE_PACK }

    /**
     * Trừ credit cho một lần mua gói nâng hạn mức (khoá {@code quota-pack:<purchaseId>}). Số gói ghi vào {@code note} của dòng sổ để màn Ví hiện được mà không phải hỏi module {@code quota}.
     *
     * @param credits &gt; 0
     * @return số dư sau khi trừ
     * @throws com.moovpark.moovapp.shared.error.ApiException 409 {@code INSUFFICIENT_CREDIT}
     */
    int chargeQuotaPack(UUID centerId, UUID purchaseId, QuotaPack pack, int credits, int quantity, UUID actorStaffId);
}
