package com.moovpark.moovapp.student;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Cài đặt học tập của phụ huynh (B16), theo học sinh và áp cho mọi trung tâm. Chưa có dòng nghĩa là mặc định: không giới hạn, cho dùng AI, không
 * gửi báo cáo tuần. "Ẩn khỏi bảng xếp hạng" không ở đây: là cờ theo trung tâm của module {@code learning}.
 */
public interface ParentSettings {

    /**
     * @param dailyLimitMinutes giới hạn phút học mỗi ngày (10 đến 720), null là không giới hạn
     * @param curfewFrom giờ ngừng học dạng {@code HH:mm} (giờ trung tâm), null là không có; ngừng tới {@code parent.curfew_until_hour} sáng hôm sau
     * @param aiEnabled cho con dùng trợ lý AI
     * @param weeklyReport gửi báo cáo tuần qua email tài khoản vào tối Chủ nhật
     * @param sensorsEnabled cho Xưởng App của con dùng cảm biến (nghiêng, la bàn, đếm bước, vị trí, quét mã, giọng nói); mặc định tắt (K9a)
     */
    record ParentSettingsView(Integer dailyLimitMinutes, String curfewFrom, boolean aiEnabled, boolean weeklyReport, boolean sensorsEnabled) {
    }

    /** Phần cài đặt mà cổng học bài cần (đọc ở đường nóng, một câu SELECT theo khoá chính). */
    record StudyRules(Integer dailyLimitMinutes, LocalTime curfewFrom, boolean aiEnabled) {
    }

    ParentSettingsView get(UUID studentId);

    /**
     * Thay toàn bộ cài đặt (PUT). Không có dòng thì tạo.
     *
     * @throws com.moovpark.moovapp.shared.error.ApiException 400 {@code SETTINGS_INVALID}
     */
    ParentSettingsView update(UUID studentId, ParentSettingsView settings);

    StudyRules rules(UUID studentId);

    /** Phụ huynh có cho Xưởng App của em dùng cảm biến không (chưa có dòng: không). */
    boolean sensorsEnabled(UUID studentId);

    /** Học sinh bật báo cáo tuần, theo id tăng dần, quét keyset ({@code afterId} null là trang đầu): cho job báo cáo tuần của {@code family}. */
    List<UUID> weeklyReportStudents(UUID afterId, int limit);
}
