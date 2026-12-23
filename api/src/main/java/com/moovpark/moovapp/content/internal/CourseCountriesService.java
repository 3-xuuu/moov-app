package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterAccess;
import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.platform.AuditLog;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Đọc và đổi nước bán của khoá (V160). Khoá không phải của trung tâm (kể cả khoá kho được cấp) là 404. */
@Service
class CourseCountriesService {

    /** @param countries rỗng khi {@code all}; @param centerCountry nước thanh toán của trung tâm, để màn chọn gợi ý sẵn */
    record CourseCountriesView(boolean all, List<String> countries, String centerCountry) {
    }

    private final CenterLookup centers;
    private final CourseTreeService tree;
    private final AuditLog audit;
    private final JdbcClient jdbc;

    CourseCountriesService(CenterLookup centers, CourseTreeService tree, AuditLog audit, JdbcClient jdbc) {
        this.centers = centers;
        this.tree = tree;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    CourseCountriesView get(UUID centerId, UUID courseId) {
        String centerCountry = centers.billingCountry(centerId).orElse(null);
        return jdbc.sql("SELECT sale_countries FROM courses WHERE id = :id AND center_id = :center AND removed_at IS NULL")
                .param("id", courseId).param("center", centerId)
                .query((rs, i) -> {
                    List<String> codes = codes(rs.getArray("sale_countries"));
                    return new CourseCountriesView(codes.isEmpty(), codes, centerCountry);
                })
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy khoá học."));
    }

    @Transactional
    CourseCountriesView put(CenterAccess.Context context, UUID courseId, CourseSaleCountries request) {
        String[] codes = request.column();
        tree.lockCourse(context.centerId(), courseId);
        jdbc.sql("UPDATE courses SET sale_countries = CAST(:countries AS text[]) WHERE id = :id").param("countries", codes).param("id", courseId).update();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("all", codes == null);
        payload.put("countries", codes == null ? List.of() : List.of(codes));
        audit.record(AuditLog.ACTOR_STAFF, context.staffId(), context.centerId(), "content.course_countries", "course", courseId.toString(), payload);
        return get(context.centerId(), courseId);
    }

    private static List<String> codes(Array column) throws SQLException {
        return column == null ? List.of() : List.of((String[]) column.getArray());
    }
}
