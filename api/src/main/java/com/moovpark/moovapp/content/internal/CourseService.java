package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.center.CenterStatusGuard;
import com.moovpark.moovapp.content.CourseCatalog;
import com.moovpark.moovapp.shared.web.PageResponse;
import com.moovpark.moovapp.shared.web.Paging;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
class CourseService {

    record CourseView(UUID id, String title, String source, Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final CenterStatusGuard centerStatus;

    CourseService(JdbcClient jdbc, CenterStatusGuard centerStatus) {
        this.jdbc = jdbc;
        this.centerStatus = centerStatus;
    }

    @Transactional(readOnly = true)
    PageResponse<CourseView> list(UUID centerId, Paging paging) {
        long total = jdbc.sql("SELECT count(*) FROM courses WHERE center_id = :center")
                .param("center", centerId).query(Long.class).single();
        List<CourseView> items = jdbc.sql("""
                        SELECT id, title, created_at FROM courses WHERE center_id = :center
                         ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset""")
                .param("center", centerId).param("limit", paging.size()).param("offset", paging.offset())
                .query(CourseService::map)
                .list();
        return new PageResponse<>(items, paging.page(), paging.size(), total);
    }

    @Transactional
    CourseView create(UUID centerId, String title, UUID actorStaffId) {
        centerStatus.lockEditable(centerId);
        return jdbc.sql("""
                        INSERT INTO courses (center_id, title, created_by) VALUES (:center, :title, :actor)
                        RETURNING id, title, created_at""")
                .param("center", centerId).param("title", title).param("actor", actorStaffId)
                .query(CourseService::map)
                .single();
    }

    private static CourseView map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new CourseView(rs.getObject("id", UUID.class), rs.getString("title"), CourseCatalog.SOURCE_OWN,
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
