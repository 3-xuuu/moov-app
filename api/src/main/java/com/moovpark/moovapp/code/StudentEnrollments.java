package com.moovpark.moovapp.code;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Quyền học của học sinh ở một trung tâm, cho module phục vụ app học (bảng {@code enrollments} thuộc module {@code code}).
 * Quyền học sinh có là do mã đã kích hoạt: một dòng cho mỗi (học sinh, trung tâm, khoá), có hạn {@code accessEnd}.
 */
@Service
public class StudentEnrollments {

    /** @param accessEnd hết hạn lúc này; từ lúc đó học sinh không học được nữa nhưng tiến độ vẫn giữ */
    public record Entitlement(UUID courseId, Instant accessStart, Instant accessEnd) {

        public boolean activeAt(Instant now) {
            return accessEnd.isAfter(now);
        }
    }

    private final JdbcClient jdbc;

    StudentEnrollments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Mọi khoá học sinh có quyền ở trung tâm này, kể cả đã hết hạn (người gọi tự xét {@link Entitlement#activeAt}). */
    @Transactional(readOnly = true)
    public List<Entitlement> list(UUID studentId, UUID centerId) {
        return jdbc.sql("""
                        SELECT course_id, access_start, access_end FROM enrollments
                         WHERE student_id = :student AND center_id = :center ORDER BY access_end DESC LIMIT 100""")
                .param("student", studentId).param("center", centerId)
                .query((rs, i) -> entitlement(rs))
                .list();
    }

    /** Rỗng nếu học sinh chưa từng kích hoạt khoá này ở trung tâm này. Khoá của trung tâm khác cũng rỗng. */
    @Transactional(readOnly = true)
    public Optional<Entitlement> find(UUID studentId, UUID centerId, UUID courseId) {
        return jdbc.sql("""
                        SELECT course_id, access_start, access_end FROM enrollments
                         WHERE student_id = :student AND center_id = :center AND course_id = :course""")
                .param("student", studentId).param("center", centerId).param("course", courseId)
                .query((rs, i) -> entitlement(rs))
                .optional();
    }

    private static Entitlement entitlement(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Entitlement(rs.getObject("course_id", UUID.class), rs.getObject("access_start", OffsetDateTime.class).toInstant(),
                rs.getObject("access_end", OffsetDateTime.class).toInstant());
    }
}
