package com.moovpark.moovapp.credit;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * API công khai của module {@code credit}: đọc số dư, ví và sổ. Ghi sổ credit chỉ đi qua module này (AGENTS.md, quy
 * tắc 4). Chỉ đọc, không phân quyền: module gọi phải đã xét quyền (OWNER của trung tâm lấy từ host).
 */
public interface CreditQuery {

    /** Loại dòng sổ, khớp {@code ck_credit_ledger_type}. */
    enum EntryType { TOPUP, MANUAL_ADJUST, CODE_ISSUE, CODE_CANCEL_REFUND, AI_REVENUE, AI_VOICE, AI_VOICE_REFUND, AI_PACK, STORAGE_PACK }

    /** @param blockedReason {@code MIN_TOPUP} (job mức nạp tối thiểu) hoặc lý do do người vận hành đặt, null nếu không khoá */
    record Issuing(int balance, boolean blocked, String blockedReason) {
    }

    /**
     * Ví của trung tâm (màn Ví &amp; Thanh toán, plan mục 4.10). "Tháng này" theo múi giờ trung tâm.
     *
     * @param spentThisMonth credit đã trừ để tạo lô trong tháng (chưa trừ phần hoàn khi huỷ mã)
     */
    record Wallet(int balance, boolean codeIssuingBlocked, String blockedReason, long toppedUpThisMonth,
                  long spentThisMonth, MinTopup minTopup) {
    }

    /**
     * Tình trạng mức nạp tối thiểu, cùng cách tính với job (B9). Chỉ để hiển thị: cờ khoá thật là
     * {@link Wallet#codeIssuingBlocked()}.
     *
     * @param periodCredits mức mỗi kỳ; 0 là quy định đang tắt (các trường sau không có ý nghĩa)
     * @param period        {@code MONTH} hoặc {@code YEAR}
     * @param toppedUp      tổng credit đã nạp qua cổng từ ngày tạo trung tâm (credit Moov cộng tay không tính)
     * @param shortfall     số credit còn thiếu: tới hạn {@code deadline} nếu chưa quá hạn, hoặc để hết khoá nếu đã quá hạn
     * @param deadline      chưa quá hạn: hạn sắp tới phải đủ; đã quá hạn: hạn của kỳ đầu tiên còn thiếu (trễ từ ngày này).
     *                      Null khi được miễn hoặc quy định tắt
     * @param overdue       đã quá hạn mà chưa nạp đủ (job khoá tạo mã, hoặc sẽ khoá ở lần chạy tới)
     */
    record MinTopup(int periodCredits, String period, boolean exempt, long toppedUp, long shortfall, LocalDate deadline,
                    boolean overdue) {
    }

    /**
     * @param refType {@code code_batch}, {@code activation_code}, {@code topup_order}, {@code read_aloud_order}, {@code listening_audio_order} hoặc null (Moov cộng trừ tay)
     * @param note    lý do Moov admin ghi khi cộng trừ tay; trung tâm thấy lý do này (chủ dự án chốt 15/11). Dòng Giọng đọc AI: tên khoá lúc trả tiền
     */
    record Entry(long id, EntryType type, int delta, int balanceAfter, String refType, String refId, String note,
                 UUID actorStaffId, Instant createdAt) {
    }

    record LedgerPage(List<Entry> items, long total) {
    }

    /** Số dư hiện tại của từng trung tâm, một câu SELECT cho cả danh sách. Id không tồn tại thì vắng trong kết quả. */
    Map<UUID, Integer> balances(Collection<UUID> centerIds);

    /** Số dư và cờ khoá tạo mã (form tạo lô). Rỗng nếu không có trung tâm loại CENTER này. */
    Optional<Issuing> issuing(UUID centerId);

    /** Rỗng nếu không có trung tâm loại CENTER này (trung tâm MOOV không dùng credit). */
    Optional<Wallet> wallet(UUID centerId);

    /** Một trang sổ của trung tâm, mới nhất trước. {@code type} null là mọi loại. Hai câu SELECT dù trang dài bao nhiêu. */
    LedgerPage ledger(UUID centerId, EntryType type, int limit, long offset);

    /**
     * Một trung tâm còn thiếu mức nạp tối thiểu (tổng quan Moov admin, Figma V6-08).
     *
     * @param deadline hạn của kỳ đầu tiên còn thiếu ({@code overdue}) hoặc hạn sắp tới
     * @param daysLeft số ngày từ hôm nay (lịch của trung tâm) tới hạn: âm là đã quá chừng ấy ngày
     * @param blocked  đang bị khoá tạo mã (vì bất kỳ lý do gì)
     */
    record MinTopupWatchItem(UUID centerId, String slug, String name, long shortfall, LocalDate deadline, long daysLeft,
                             boolean overdue, boolean blocked) {
    }

    /**
     * @param items     tối đa {@code limit} trung tâm, hạn gần trước
     * @param total     số trung tâm khớp điều kiện (có thể nhiều hơn {@code items})
     * @param exempt    số trung tâm ACTIVE đang được miễn (pilot)
     * @param graceDays số ngày cho nạp bù sau khi hết kỳ, trước khi bị khoá
     */
    record MinTopupWatch(List<MinTopupWatchItem> items, long total, long exempt, int graceDays) {
    }

    /** Trung tâm ACTIVE đã quá hạn hoặc tới hạn mức nạp tối thiểu trong {@code withinDays} ngày tới. */
    MinTopupWatch minTopupWatch(int withinDays, int limit);
}
