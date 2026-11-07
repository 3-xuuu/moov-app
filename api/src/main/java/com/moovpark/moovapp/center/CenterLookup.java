package com.moovpark.moovapp.center;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Đổi slug của host ra trung tâm, cho module phục vụ học sinh (kích hoạt mã, app học). API công khai của module
 * {@code center}: module khác không đọc bảng {@code centers} trực tiếp. Không trả số dư, thành viên hay thông tin quản trị.
 */
@Service
public class CenterLookup {

    /** @param status ACTIVE, SUSPENDED hoặc CLOSED */
    public record CenterRef(UUID id, String slug, String name, String status) {

        public boolean active() {
            return "ACTIVE".equals(status);
        }
    }

    private final JdbcClient jdbc;

    CenterLookup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Trung tâm loại CENTER. Trung tâm MOOV là kho giáo trình, không có app học sinh nên không trả về. */
    @Transactional(readOnly = true)
    public Optional<CenterRef> findBySlug(String slug) {
        return jdbc.sql("SELECT id, slug, name, status FROM centers WHERE slug = :slug AND kind = 'CENTER'")
                .param("slug", slug)
                .query((rs, i) -> new CenterRef(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"), rs.getString("status")))
                .optional();
    }

    /** Trung tâm MOOV (kho giáo trình, plan mục 4.8): chỉ nó được đưa khoá vào kho, và nó không thêm khoá kho vào app. */
    @Transactional(readOnly = true)
    public boolean isMoov(UUID centerId) {
        return jdbc.sql("SELECT kind = 'MOOV' FROM centers WHERE id = :id").param("id", centerId).query(Boolean.class).optional().orElse(false);
    }
}
