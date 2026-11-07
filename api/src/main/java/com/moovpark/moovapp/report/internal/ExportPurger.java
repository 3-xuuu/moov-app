package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Xoá file báo cáo đã hết hạn rồi đặt job EXPIRED (báo cáo có dữ liệu học sinh, không giữ lâu). Xoá file TRƯỚC khi đổi trạng thái: xoá lỗi
 * thì job còn DONE-quá-hạn và lượt sau thử lại; ngược lại sẽ để file mồ côi không ai trỏ tới. Xoá file không có thì không làm gì, nên hai
 * instance chạy cùng lúc không hại gì.
 */
@Component
class ExportPurger {

    private static final Logger log = LoggerFactory.getLogger(ExportPurger.class);
    private static final int BATCH = 100;

    private final JdbcClient jdbc;
    private final FileStorage storage;

    ExportPurger(JdbcClient jdbc, FileStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    /** @return số job đã hết hạn trong lượt này */
    int runOnce() {
        record Expired(UUID id, String key) {
        }
        List<Expired> expired = jdbc.sql("SELECT id, file_key FROM export_jobs WHERE status = 'DONE' AND expires_at < now() ORDER BY expires_at LIMIT :limit")
                .param("limit", BATCH).query((rs, i) -> new Expired(rs.getObject("id", UUID.class), rs.getString("file_key"))).list();
        int done = 0;
        for (Expired job : expired) {
            try {
                storage.deletePrivate(job.key());
                done += jdbc.sql("UPDATE export_jobs SET status = 'EXPIRED', file_key = NULL WHERE id = :id AND status = 'DONE'")
                        .param("id", job.id()).update();
            } catch (RuntimeException e) {
                log.warn("Xoá file báo cáo {} lỗi: {}", job.id(), e.getClass().getSimpleName());
            }
        }
        return done;
    }
}
