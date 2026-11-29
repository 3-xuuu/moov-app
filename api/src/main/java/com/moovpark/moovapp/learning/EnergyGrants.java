package com.moovpark.moovapp.learning;

import java.util.UUID;

/**
 * API công khai của module {@code learning}: thưởng năng lượng từ nguồn ngoài module (B22 Đấu trường; B23 mời bạn thêm nguồn mới). Mọi thưởng đi qua
 * {@code EnergyLedger.apply}, nên số dư và sổ luôn khớp (AGENTS.md, mục Năng lượng).
 */
public interface EnergyGrants {

    /** Nguồn thưởng; trùng giá trị {@code kind} của {@code energy_ledger}. */
    enum Source {
        ARENA
    }

    /**
     * Cộng năng lượng cho một em, không vượt trần mỗi ngày của nguồn đó. Chạy trong transaction của người gọi (bắt buộc), để thưởng và việc đã sinh ra nó cùng thành công
     * hay cùng rollback.
     *
     * <p>Trần tính trên sổ: tổng năng lượng nguồn {@code source} đã cộng cho em ở trung tâm này trong NGÀY HIỆN TẠI theo múi giờ trung tâm. Khoá dòng thống kê của em trước khi
     * đếm, nên hai thưởng cùng lúc không cùng lọt qua phép kiểm trần. {@code idempotencyKey} đã có trong sổ (cộng lặp) thì không cộng lần hai.</p>
     *
     * @param idempotencyKey gắn với sự kiện gốc (ví dụ {@code arena:<trận>:<em>}), duy nhất trong (học sinh, trung tâm)
     * @param dailyCap trần mỗi ngày của nguồn này; 0 là không cộng gì
     * @return năng lượng THẬT SỰ cộng (0 nếu chạm trần, đã cộng, hoặc {@code energy} không dương)
     */
    int grantCapped(UUID studentId, UUID centerId, Source source, String idempotencyKey, int energy, int dailyCap);
}
