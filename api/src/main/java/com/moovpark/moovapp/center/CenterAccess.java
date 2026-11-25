package com.moovpark.moovapp.center;

import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.shared.security.CurrentStaff;
import com.moovpark.moovapp.shared.tenant.CurrentTenant;
import com.moovpark.moovapp.staff.CenterRole;
import com.moovpark.moovapp.staff.StaffMembers;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.util.UUID;

/**
 * Cổng phân quyền cho mọi endpoint {@code /api/admin/**} của trung tâm (AGENTS.md, quy tắc 3).
 *
 * <p>Trung tâm suy ra từ HOST của request ({@link CurrentTenant}), người thao tác từ JWT, vai trò đọc từ
 * {@code center_members} mỗi request. Không nhận center id từ body hay query: người dùng không chọn được trung tâm
 * mình đang thao tác. Endpoint nào dưới {@code /admin} cũng bắt đầu bằng {@link #require}.</p>
 *
 * <p>Moov admin không tự động vào được trung tâm nào: họ chỉ là OWNER của trung tâm MOOV.</p>
 */
@Service
public class CenterAccess {

    /**
     * Trung tâm đang thao tác và người thao tác. {@code role} là vai trò thật của họ, có thể cao hơn mức đòi hỏi.
     *
     * @param kind {@code CENTER} hoặc {@code MOOV} (trung tâm kho giáo trình: không có app học sinh, không thêm khoá kho)
     */
    public record Context(UUID centerId, String slug, String name, ZoneId timezone, UUID staffId, CenterRole role, String locale,
                          String billingCountry, String kind) {
    }

    private final CurrentTenant tenant;
    private final CurrentStaff currentStaff;
    private final StaffMembers members;
    private final JdbcClient jdbc;

    CenterAccess(CurrentTenant tenant, CurrentStaff currentStaff, StaffMembers members, JdbcClient jdbc) {
        this.tenant = tenant;
        this.currentStaff = currentStaff;
        this.members = members;
        this.jdbc = jdbc;
    }

    /**
     * @param minimum vai trò thấp nhất được làm việc này
     * @throws ApiException 404 {@code CENTER_NOT_FOUND} (host không phải trung tâm đang có), 403 {@code NOT_A_MEMBER}
     *                      (không thuộc trung tâm này, hoặc chưa nhận lời mời, hoặc đã bị gỡ), 403 {@code FORBIDDEN}
     *                      (thuộc nhưng vai trò thấp hơn {@code minimum})
     */
    public Context require(CenterRole minimum) {
        String slug = tenant.requireCenterSlug();
        record Found(UUID id, String name, String timezone, String locale, String billingCountry, String kind) {
        }
        Found center = jdbc.sql("SELECT id, name, timezone, locale, billing_country, kind FROM centers WHERE slug = :slug")
                .param("slug", slug)
                .query((rs, i) -> new Found(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("timezone"),
                        rs.getString("locale"), rs.getString("billing_country"), rs.getString("kind")))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm."));
        UUID staffId = currentStaff.requireId();
        CenterRole role = members.activeRole(center.id(), staffId)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "NOT_A_MEMBER", "Bạn không thuộc trung tâm này."));
        if (!role.atLeast(minimum)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không đủ quyền.");
        }
        return new Context(center.id(), slug, center.name(), ZoneId.of(center.timezone()), staffId, role, center.locale(),
                center.billingCountry(), center.kind());
    }
}
