package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.storage.FileStorage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Đổi id media thành URL ký (hạn 1 giờ, plan mục 4.8) lúc phát bài cho học sinh. Chỉ media của đúng trung tâm. */
@Component
class MediaUrls {

    private final JdbcClient jdbc;
    private final FileStorage storage;

    MediaUrls(JdbcClient jdbc, FileStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    /** Một câu SELECT cho cả bài. Id không có (hoặc của trung tâm khác) vắng trong kết quả. */
    Map<UUID, String> signed(UUID centerId, Collection<UUID> mediaIds) {
        return signed(centerId, mediaIds, MediaService.URL_TTL);
    }

    Map<UUID, String> signed(UUID centerId, Collection<UUID> mediaIds, Duration ttl) {
        Map<UUID, String> urls = new HashMap<>();
        if (mediaIds.isEmpty()) {
            return urls;
        }
        jdbc.sql("SELECT id, storage_key FROM media_assets WHERE center_id = :center AND id IN (:ids)")
                .param("center", centerId).param("ids", mediaIds)
                .query((rs, i) -> urls.put(rs.getObject("id", UUID.class), storage.signedUrl(rs.getString("storage_key"), ttl)))
                .list();
        return urls;
    }
}
