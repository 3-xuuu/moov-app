package com.moovpark.moovapp.credit;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** API công khai của module {@code credit}: đọc số dư. Ghi sổ credit chỉ đi qua module này (AGENTS.md, quy tắc 4). */
public interface CreditQuery {

    /** Số dư hiện tại của từng trung tâm, một câu SELECT cho cả danh sách. Id không tồn tại thì vắng trong kết quả. */
    Map<UUID, Integer> balances(Collection<UUID> centerIds);
}
