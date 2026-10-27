package com.moovpark.moovapp.center.internal;

import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.staff.StaffMembers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Các trung tâm của người đang đăng nhập, để web chuyển tới đúng {@code <slug>.<app-domain>/admin} sau khi đăng nhập ở
 * trang Moov. Không phụ thuộc host. Tư cách đọc qua {@link StaffMembers} (bảng của module {@code staff}), tên và slug đọc ở
 * bảng {@code centers} của module này.
 */
@RestController
class MyCentersController {

    private final CurrentStaff currentStaff;
    private final StaffMembers members;
    private final JdbcClient jdbc;

    MyCentersController(CurrentStaff currentStaff, StaffMembers members, JdbcClient jdbc) {
        this.currentStaff = currentStaff;
        this.members = members;
        this.jdbc = jdbc;
    }

    /** @param kind CENTER, hoặc MOOV cho kho giáo trình của Moov */
    record MyCenter(String slug, String name, String kind, CenterRole role, String logoUrl) {
    }

    private record Row(UUID id, String slug, String name, String kind, String logoUrl) {
    }

    /** Theo tên trung tâm. Hai câu truy vấn, dù người đó thuộc bao nhiêu trung tâm. */
    @GetMapping("/api/me/centers")
    List<MyCenter> myCenters() {
        Map<UUID, CenterRole> roles = members.activeMemberships(currentStaff.requireId()).stream()
                .collect(Collectors.toMap(StaffMembers.Membership::centerId, StaffMembers.Membership::role));
        if (roles.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT id, slug, name, kind, logo_url FROM centers WHERE id IN (:ids) ORDER BY lower(name), slug")
                .param("ids", roles.keySet())
                .query((rs, i) -> new Row(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        rs.getString("kind"), rs.getString("logo_url")))
                .list().stream()
                .map(r -> new MyCenter(r.slug(), r.name(), r.kind(), roles.get(r.id()), r.logoUrl()))
                .toList();
    }
}
