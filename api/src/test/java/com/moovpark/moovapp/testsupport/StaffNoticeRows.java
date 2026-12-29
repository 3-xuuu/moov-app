package com.moovpark.moovapp.testsupport;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

/** Đọc hộp thư nhân sự trong DB cho test của các module nguồn. */
public final class StaffNoticeRows {

    private StaffNoticeRows() {
    }

    /** Mọi dòng của một loại, theo thứ tự ghi: {@code email} người nhận, {@code area}, {@code center_id}, {@code params}, {@code count}, {@code owner_only}. */
    public static List<Map<String, Object>> of(JdbcTemplate jdbc, String kind) {
        return jdbc.queryForList("""
                SELECT u.email, n.area, n.center_id, n.params::text AS params, n.dedupe_key, n.count, n.owner_only
                  FROM staff_notifications n JOIN staff_users u ON u.id = n.staff_user_id
                 WHERE n.kind = ? ORDER BY n.id, u.email""", kind);
    }

    /** Email người nhận một loại, xếp theo bảng chữ cái. */
    public static List<String> recipients(JdbcTemplate jdbc, String kind) {
        return jdbc.queryForList("""
                SELECT u.email FROM staff_notifications n JOIN staff_users u ON u.id = n.staff_user_id
                 WHERE n.kind = ? ORDER BY u.email""", String.class, kind);
    }
}
