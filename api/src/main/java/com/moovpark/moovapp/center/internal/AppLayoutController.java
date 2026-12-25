package com.moovpark.moovapp.center.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.center.internal.AppLayouts.AppLayout;
import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.staff.CenterRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bố cục app học sinh (Nhóm 14, U6), chỉ chủ trung tâm. Tách khỏi {@code PUT /api/admin/branding} vì PUT đó ghi đè toàn bộ thương hiệu. {@code PUT} với <code>{}</code> là về mặc định.
 * Ẩn một mục chỉ ẩn lối vào: đường dẫn và api của mục đó không đổi.
 */
@RestController
@RequestMapping("/api/admin/branding/layout")
class AppLayoutController {

    private final CenterAccess access;
    private final AppLayoutStore layouts;

    AppLayoutController(CenterAccess access, AppLayoutStore layouts) {
        this.access = access;
        this.layouts = layouts;
    }

    @GetMapping
    AppLayout get() {
        return layouts.get(access.require(CenterRole.OWNER).centerId());
    }

    @PutMapping
    AppLayout update(@RequestBody JsonNode request) {
        return layouts.update(access.require(CenterRole.OWNER), request);
    }
}
