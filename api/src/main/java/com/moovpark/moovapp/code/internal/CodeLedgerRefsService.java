package com.moovpark.moovapp.code.internal;

import com.moovpark.moovapp.code.CodeLedgerRefs;
import com.moovpark.moovapp.content.CourseCatalog;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class CodeLedgerRefsService implements CodeLedgerRefs {

    private record BatchRow(UUID id, String label, UUID courseId, int quantity) {
    }

    private record CodeRow(UUID id, UUID batchId, String label, UUID courseId, int seq) {
    }

    private final JdbcClient jdbc;
    private final CourseCatalog catalog;

    CodeLedgerRefsService(JdbcClient jdbc, CourseCatalog catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    @Override
    @Transactional(readOnly = true)
    public Refs refs(UUID centerId, Collection<UUID> batchIds, Collection<UUID> codeIds) {
        Map<UUID, BatchRow> batches = new HashMap<>();
        if (!batchIds.isEmpty()) {
            jdbc.sql("SELECT id, label, course_id, quantity FROM code_batches WHERE center_id = :center AND id IN (:ids)")
                    .param("center", centerId).param("ids", batchIds)
                    .query((rs, i) -> new BatchRow(rs.getObject("id", UUID.class), rs.getString("label"),
                            rs.getObject("course_id", UUID.class), rs.getInt("quantity")))
                    .list()
                    .forEach(row -> batches.put(row.id(), row));
        }
        Map<UUID, CodeRow> codes = new HashMap<>();
        if (!codeIds.isEmpty()) {
            jdbc.sql("""
                            SELECT c.id, c.batch_id, c.seq, b.label, b.course_id
                              FROM activation_codes c JOIN code_batches b ON b.id = c.batch_id
                             WHERE c.center_id = :center AND c.id IN (:ids)""")
                    .param("center", centerId).param("ids", codeIds)
                    .query((rs, i) -> new CodeRow(rs.getObject("id", UUID.class), rs.getObject("batch_id", UUID.class),
                            rs.getString("label"), rs.getObject("course_id", UUID.class), rs.getInt("seq")))
                    .list()
                    .forEach(row -> codes.put(row.id(), row));
        }
        // Một lần đọc tên khoá cho cả lô lẫn mã.
        Set<UUID> courseIds = new HashSet<>();
        batches.values().forEach(row -> courseIds.add(row.courseId()));
        codes.values().forEach(row -> courseIds.add(row.courseId()));
        Map<UUID, String> titles = catalog.titles(courseIds);

        Map<UUID, BatchRef> batchRefs = new HashMap<>();
        batches.values().forEach(row -> batchRefs.put(row.id(),
                new BatchRef(row.id(), row.label(), titles.get(row.courseId()), row.quantity())));
        Map<UUID, CodeRef> codeRefs = new HashMap<>();
        codes.values().forEach(row -> codeRefs.put(row.id(),
                new CodeRef(row.id(), row.batchId(), row.label(), titles.get(row.courseId()), row.seq())));
        return new Refs(batchRefs, codeRefs);
    }
}
