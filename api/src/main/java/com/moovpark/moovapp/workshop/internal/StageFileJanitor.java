package com.moovpark.moovapp.workshop.internal;

import com.moovpark.moovapp.storage.FileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Dọn file {@code .sb3} của học sinh còn treo (V88 {@code stage_file_trash}): file đã bị lần lưu sau thay, lần lưu thua, hay lần lưu chết giữa chừng. Chỉ xét key đã ghi dấu (không duyệt bucket
 * để so với DB), và key còn dòng {@code stage_projects}, {@code jr_projects} (V90: Sân khấu Bé dùng chung bảng dấu này), {@code showcase_items} (V91: Phòng trưng bày) hay {@code free_projects} hay {@code free_project_media} (V92: dự án tự do) hay {@code project_history} (V94: bản lưu cũ) giữ thì chỉ bỏ dấu. KHÔNG giữ {@code pg_try_advisory_lock} (khác các job định kỳ khác): {@code claimDue} vừa chọn vừa XOÁ dòng
 * dấu trong cùng câu lệnh với {@code FOR UPDATE SKIP LOCKED}, nên hai instance chạy cùng lúc nhận hai lô rời nhau và không bao giờ xoá trùng một key. Xoá file lỗi thì key mất khỏi danh sách: một file mồ côi nhỏ tốt hơn xoá nhầm, và bucket có vòng đời riêng.
 */
@Component
class StageFileJanitor {

    private static final Logger log = LoggerFactory.getLogger(StageFileJanitor.class);
    private static final int BATCH = 100;
    private static final int MAX_BATCHES = 20;

    private final StageProjectStore store;
    private final ProjectHistoryStore history;
    private final FileStorage storage;
    private final boolean enabled;

    StageFileJanitor(StageProjectStore store, ProjectHistoryStore history, FileStorage storage, @Value("${moovapp.workshop.stage-janitor-enabled:true}") boolean enabled) {
        this.store = store;
        this.history = history;
        this.storage = storage;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT5M")
    void scheduled() {
        if (enabled) {
            runOnce();
        }
    }

    /** Trước hết bỏ các bản lịch sử ngoài {@code workshop.history_keep} bản mới nhất (H2; trigger đặt file của chúng vào danh sách dọn), rồi xoá file tới hạn. @return số file đã xoá */
    int runOnce() {
        history.trim();
        int deleted = 0;
        for (int i = 0; i < MAX_BATCHES; i++) {
            List<String> keys = store.claimDue(BATCH);
            for (String key : keys) {
                try {
                    storage.deletePrivate(key);
                    deleted++;
                } catch (RuntimeException e) {
                    log.warn("Không xoá được file dự án Sân khấu Khối thừa", e);
                }
            }
            if (keys.size() < BATCH) {
                break;
            }
        }
        return deleted;
    }
}
