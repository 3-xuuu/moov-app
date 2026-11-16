package com.moovpark.moovapp.content.internal;

import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Dọn file media còn treo (V31 {@code media_file_intents}): lần tải lên không bao giờ đăng ký xong, hay lần xoá file sau
 * commit bị lỗi. Chỉ xét key đã ghi dấu, không bao giờ duyệt cả bucket để so với DB: một DB không khớp bucket không làm
 * xoá hàng loạt. Key còn dòng {@code media_assets} thì chỉ bỏ dấu, không đụng file.
 */
@Component
class MediaFileJanitor {

    private static final Logger log = LoggerFactory.getLogger(MediaFileJanitor.class);
    private static final int BATCH = 100;
    // Mỗi lượt tối đa 5.000 key: lượt sau làm tiếp, không giữ luồng lịch quá lâu.
    private static final int MAX_BATCHES = 50;

    private final MediaStore store;
    private final FileStorage storage;

    MediaFileJanitor(MediaStore store, FileStorage storage) {
        this.store = store;
        this.storage = storage;
    }

    /** @return số file đã xoá */
    int runOnce() {
        int deleted = 0;
        for (int i = 0; i < MAX_BATCHES; i++) {
            List<String> keys = store.claimDueIntents(BATCH);
            if (keys.isEmpty()) {
                break;
            }
            Set<String> owned = store.ownedKeys(keys);
            for (String key : keys) {
                try {
                    if (!owned.contains(key)) {
                        storage.deletePrivate(key);
                        deleted++;
                    }
                    store.settled(key);
                } catch (RuntimeException e) {
                    // Dấu còn, mốc đã lùi một giờ (claimDueIntents): lượt sau thử lại.
                    log.warn("Dọn file media {} lỗi: {}", key, e.getClass().getSimpleName());
                }
            }
        }
        if (deleted > 0) {
            log.info("Đã xoá {} file media không có dòng media_assets", deleted);
        }
        return deleted;
    }
}
