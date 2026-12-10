package com.moovpark.moovapp.family.internal;

import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.learning.LeaderboardPrivacy;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import com.moovpark.moovapp.student.ParentSettings;
import com.moovpark.moovapp.student.StudentContacts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Cài đặt của phụ huynh như một màn hình (plan GĐ2 B16, Figma V4-05): ghép phần theo học sinh ({@link ParentSettings}, áp cho mọi trung tâm) với cờ
 * "ẩn khỏi bảng xếp hạng" theo trung tâm ({@link LeaderboardPrivacy}). Ghi hai nơi trong MỘT transaction.
 */
@Service
class ParentSettingsFacade {

    /** @param emailHint email che nơi báo cáo tuần sẽ được gửi, null nếu tài khoản không có email */
    record FamilySettings(Integer dailyLimitMinutes, String curfewFrom, boolean leaderboardHidden, boolean aiEnabled, boolean weeklyReport, boolean sensorsEnabled, String emailHint) {
    }

    private final ParentSettings settings;
    private final LeaderboardPrivacy privacy;
    private final StudentContacts contacts;
    private final StudentEnrollments enrollments;

    ParentSettingsFacade(ParentSettings settings, LeaderboardPrivacy privacy, StudentContacts contacts, StudentEnrollments enrollments) {
        this.settings = settings;
        this.privacy = privacy;
        this.contacts = contacts;
        this.enrollments = enrollments;
    }

    @Transactional(readOnly = true)
    FamilySettings get(UUID studentId, UUID centerId) {
        return view(studentId, centerId, settings.get(studentId));
    }

    @Transactional
    FamilySettings update(UUID studentId, UUID centerId, ParentSettings.ParentSettingsView next, boolean leaderboardHidden) {
        // Ẩn khỏi bảng xếp hạng của MỘT trung tâm chỉ có nghĩa khi em có khoá ở đó (như biệt danh): không tạo dòng thống kê ở trung tâm em chưa vào.
        // Bỏ cờ (false) ở nơi chưa vào thì không có gì để bỏ.
        if (leaderboardHidden && enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
        ParentSettings.ParentSettingsView saved = settings.update(studentId, next);
        if (leaderboardHidden || privacy.isHidden(studentId, centerId)) {
            privacy.setHidden(studentId, centerId, leaderboardHidden);
        }
        return view(studentId, centerId, saved);
    }

    private FamilySettings view(UUID studentId, UUID centerId, ParentSettings.ParentSettingsView saved) {
        String hint = contacts.maskedEmails(List.of(studentId)).get(studentId);
        return new FamilySettings(saved.dailyLimitMinutes(), saved.curfewFrom(), privacy.isHidden(studentId, centerId), saved.aiEnabled(), saved.weeklyReport(), saved.sensorsEnabled(), hint);
    }
}
