package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.StudentEnrollments;
import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import com.moovpark.moovapp.student.ParentSettings;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Nhiệm vụ hằng ngày (V41, plan GĐ2 B12). Danh mục ở {@code daily_quests} (seed bằng migration), tiến độ của em ở
 * {@code quest_progress} theo NGÀY của múi giờ trung tâm: "làm mới lúc 0 giờ" chỉ là sang dòng của ngày mới, không có job.
 *
 * <p>Tiến độ cập nhật trong transaction nộp bài ({@code Gamification.onAttempt}), mỗi lần một câu upsert gộp cả tra danh mục. Nhận
 * thưởng là thao tác riêng ({@link #claim}): một câu {@code UPDATE ... SET claimed_at WHERE claimed_at IS NULL AND progress >= target}
 * chiếm nhiệm vụ rồi mới cộng năng lượng (khoá sổ {@code quest:<ngày>:<nhiệm vụ>}), nên bấm hai lần chỉ cộng một lần. Chỉ nhận được
 * nhiệm vụ của HÔM NAY: sang ngày mới là dòng khác.</p>
 */
@Service
class Quests {

    /** Loại nhiệm vụ; trùng với {@code ck_daily_quests_kind}. */
    enum Kind {
        LESSONS_DONE, CORRECT_STREAK, REVIEW_WRONG_WORDS, SPEAKING, DAILY_CHALLENGE
    }

    /**
     * @param thresholdPct chỉ có ở SPEAKING: điểm tối thiểu (%) của một câu để được tính
     * @param progress không vượt {@code target}; @param completed đã đủ; @param claimed đã nhận thưởng
     */
    record QuestView(String key, String kind, int target, Integer thresholdPct, int progress, int rewardEnergy, boolean completed, boolean claimed) {
    }

    /**
     * Màn nhiệm vụ.
     *
     * @param day ngày của múi giờ trung tâm; @param resetsAt lúc nhiệm vụ làm mới (0 giờ ngày kế, giờ trung tâm)
     * @param moduleChests rương chặng chưa nhận (em làm xong chặng mà chưa mở)
     */
    record QuestBoard(LocalDate day, Instant resetsAt, int energyBalance, List<QuestView> quests, Chests.WeekChest weekChest, List<Chests.ModuleChest> moduleChests) {
    }

    private final JdbcClient jdbc;
    private final org.springframework.beans.factory.ObjectProvider<PracticeService> practice;
    private final CenterLookup centers;
    private final EnergyLedger energy;
    private final Chests chests;
    private final StudentEnrollments enrollments;
    private final PlatformSettings settings;
    private final ParentSettings parentSettings;

    Quests(org.springframework.beans.factory.ObjectProvider<PracticeService> practice, JdbcClient jdbc, CenterLookup centers, EnergyLedger energy, Chests chests, StudentEnrollments enrollments, PlatformSettings settings, ParentSettings parentSettings) {
        this.settings = settings;
        this.parentSettings = parentSettings;
        this.practice = practice;
        this.jdbc = jdbc;
        this.centers = centers;
        this.energy = energy;
        this.chests = chests;
        this.enrollments = enrollments;
    }

    // ── Ghi tiến độ: gọi trong transaction nộp bài ────────────────────────────

    /**
     * Một bài tập CÓ ĐIỂM em làm lần ĐẦU: đúng thì nối thêm vào chuỗi, sai thì chuỗi về 0 ("đúng N câu liên tiếp"). Chỉ lần làm đầu để
     * làm lại cùng một câu cho tới khi đúng không cày được nhiệm vụ (như XP). {@code progress} là chuỗi dài nhất trong ngày, {@code run}
     * là chuỗi đang chạy. Dòng tự khoá nên hai lần nộp song song đi lần lượt (và {@code onAttempt} đã khoá dòng thống kê trước đó).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void onScoredFirstAttempt(UUID studentId, UUID centerId, LocalDate day, boolean correct) {
        jdbc.sql("""
                        INSERT INTO quest_progress (student_id, center_id, day, quest_key, progress, run, target, reward_energy)
                        SELECT :student, :center, :day, q.key, LEAST(:start, q.target), :start, q.target, q.reward_energy
                          FROM daily_quests q WHERE q.kind = 'CORRECT_STREAK' AND q.enabled
                        ON CONFLICT (student_id, center_id, day, quest_key) DO UPDATE SET
                            run = CASE WHEN :correct THEN quest_progress.run + 1 ELSE 0 END,
                            progress = LEAST(GREATEST(quest_progress.progress, CASE WHEN :correct THEN quest_progress.run + 1 ELSE 0 END), quest_progress.target)""")
                .param("student", studentId).param("center", centerId).param("day", day).param("start", correct ? 1 : 0).param("correct", correct).update();
    }

    /** Nộp một bài nằm trong Thử thách hôm nay thì tính một bước, đúng hay sai; nộp lại không đếm thêm. */
    @Transactional(propagation = Propagation.MANDATORY)
    void onChallengeAttempt(UUID studentId, UUID centerId, UUID activityId) {
        LocalDate day = today(centerId);
        var updated = jdbc.sql("""
                UPDATE daily_challenges SET done_ids = array_append(done_ids, :activity)
                WHERE student_id = :student AND center_id = :center AND day = :day
                  AND :activity = ANY(activity_ids) AND NOT (:activity = ANY(done_ids))
                RETURNING student_id
                """).param("activity", activityId).param("student", studentId).param("center", centerId)
                .param("day", day).query(UUID.class).optional();
        if (updated.isPresent()) {
            add(studentId, centerId, day, Kind.DAILY_CHALLENGE, 1);
        }
    }

    /** Em vừa học xong một bài học (mọi bài tập đã làm, và bài tập vừa nộp là bài cuối). */
    @Transactional(propagation = Propagation.MANDATORY)
    void onLessonDone(UUID studentId, UUID centerId, LocalDate day) {
        add(studentId, centerId, day, Kind.LESSONS_DONE, 1);
    }

    /**
     * Cộng {@code delta} vào mọi nhiệm vụ đang bật của một loại (tiến độ không vượt mục tiêu). Nguồn tiến độ khác (ôn từ hay sai ở B14,
     * luyện nói ở B18) gọi hàm này, đừng viết câu upsert riêng.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void add(UUID studentId, UUID centerId, LocalDate day, Kind kind, int delta) {
        jdbc.sql("""
                        INSERT INTO quest_progress (student_id, center_id, day, quest_key, progress, target, reward_energy)
                        SELECT :student, :center, :day, q.key, LEAST(:delta, q.target), q.target, q.reward_energy
                          FROM daily_quests q WHERE q.kind = :kind AND q.enabled
                        ON CONFLICT (student_id, center_id, day, quest_key) DO UPDATE SET
                            progress = LEAST(quest_progress.progress + :delta, quest_progress.target)""")
                .param("student", studentId).param("center", centerId).param("day", day).param("kind", kind.name()).param("delta", delta).update();
    }

    // ── Đọc và nhận thưởng ────────────────────────────────────────────────────

    /**
     * Nhiệm vụ hôm nay, rương tuần, rương chặng chưa nhận và số dư. Số câu SELECT cố định, không theo số nhiệm vụ hay số rương.
     *
     * @throws ApiException 404 {@code PROFILE_NOT_FOUND} em chưa có khoá nào ở trung tâm này (như bảng xếp hạng); khoá đã hết hạn vẫn xem được
     */
    @Transactional
    QuestBoard board(UUID studentId, UUID centerId) {
        if (enrollments.list(studentId, centerId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "Em chưa có khoá học nào ở trung tâm này.");
        }
        ZoneId zone = zone(centerId);
        LocalDate today = LocalDate.now(zone);
        List<QuestView> quests = jdbc.sql("""
                        SELECT q.key, q.kind, q.threshold_pct,
                               COALESCE(p.target, q.target) AS target, COALESCE(p.reward_energy, q.reward_energy) AS reward,
                               COALESCE(p.progress, 0) AS progress, p.claimed_at IS NOT NULL AS claimed
                          FROM daily_quests q
                          LEFT JOIN quest_progress p ON p.student_id = :student AND p.center_id = :center AND p.day = :day AND p.quest_key = q.key
                         WHERE q.enabled AND (q.kind <> 'DAILY_CHALLENGE' OR :daily) AND (q.kind <> 'SPEAKING' OR :speaking) AND (q.kind <> 'REVIEW_WRONG_WORDS' OR :vocab)
                         ORDER BY q.position""")
                .param("student", studentId).param("center", centerId).param("day", today).param("daily", dailyAvailable(studentId, centerId)).param("speaking", speakingAvailable(studentId)).param("vocab", vocabAvailable(studentId, centerId))
                .query((rs, i) -> new QuestView(rs.getString("key"), rs.getString("kind"), rs.getInt("target"), (Integer) rs.getObject("threshold_pct"),
                        rs.getInt("progress"), rs.getInt("reward"), rs.getInt("progress") >= rs.getInt("target"), rs.getBoolean("claimed")))
                .list();
        return new QuestBoard(today, today.plusDays(1).atStartOfDay(zone).toInstant(), energy.balance(studentId, centerId), quests,
                chests.week(studentId, centerId, today), chests.unclaimedModules(studentId, centerId));
    }

    /**
     * Nhận thưởng nhiệm vụ HÔM NAY.
     *
     * @throws ApiException 404 {@code QUEST_NOT_FOUND} (không có nhiệm vụ này), 409 {@code QUEST_NOT_COMPLETE} (chưa đủ tiến độ)
     */
    @Transactional
    Chests.RewardClaim claim(UUID studentId, UUID centerId, String key) {
        LocalDate today = LocalDate.now(zone(centerId));
        boolean daily = dailyAvailable(studentId, centerId);
        Integer reward = jdbc.sql("""
                        UPDATE quest_progress SET claimed_at = now()
                         WHERE student_id = :student AND center_id = :center AND day = :day AND quest_key = :key
                           AND claimed_at IS NULL AND progress >= target
                           AND EXISTS (SELECT 1 FROM daily_quests q WHERE q.key = quest_progress.quest_key AND q.enabled AND (q.kind <> 'DAILY_CHALLENGE' OR :daily) AND (q.kind <> 'SPEAKING' OR :speaking) AND (q.kind <> 'REVIEW_WRONG_WORDS' OR :vocab))
                        RETURNING reward_energy""")
                .param("student", studentId).param("center", centerId).param("day", today).param("key", key).param("daily", daily).param("speaking", speakingAvailable(studentId)).param("vocab", vocabAvailable(studentId, centerId))
                .query(Integer.class).optional().orElse(null);
        if (reward == null) {
            // Không chiếm được: đã nhận (bấm lại, trả "đã nhận" không cộng gì), chưa đủ tiến độ, hoặc không có nhiệm vụ này (kể cả đang tắt:
            // Moov tắt một nhiệm vụ thì nó không còn được liệt kê và không trả thưởng nữa, kể cả phần em đã làm trong ngày).
            Boolean claimed = jdbc.sql("SELECT claimed_at IS NOT NULL FROM quest_progress WHERE student_id = :student AND center_id = :center AND day = :day AND quest_key = :key")
                    .param("student", studentId).param("center", centerId).param("day", today).param("key", key).query(Boolean.class).optional().orElse(null);
            if (Boolean.TRUE.equals(claimed)) {
                return new Chests.RewardClaim(0, energy.balance(studentId, centerId), true);
            }
            boolean known = jdbc.sql("SELECT EXISTS (SELECT 1 FROM daily_quests WHERE key = :key AND enabled AND (kind <> 'DAILY_CHALLENGE' OR :daily) AND (kind <> 'SPEAKING' OR :speaking) AND (kind <> 'REVIEW_WRONG_WORDS' OR :vocab))")
                    .param("key", key).param("daily", daily).param("speaking", speakingAvailable(studentId)).param("vocab", vocabAvailable(studentId, centerId)).query(Boolean.class).single();
            if (!known) {
                throw new ApiException(HttpStatus.NOT_FOUND, "QUEST_NOT_FOUND", "Không tìm thấy nhiệm vụ.");
            }
            throw new ApiException(HttpStatus.CONFLICT, "QUEST_NOT_COMPLETE", "Em chưa hoàn thành nhiệm vụ này.");
        }
        int balance = energy.apply(studentId, centerId, EnergyLedger.Kind.QUEST, reward, "quest:" + today + ":" + key);
        return new Chests.RewardClaim(reward, balance, false);
    }

    /** Nhận rương tuần ({@link Chests#claimWeek}) theo ngày của múi giờ trung tâm. */
    Chests.RewardClaim claimWeekChest(UUID studentId, UUID centerId, LocalDate week) {
        return chests.claimWeek(studentId, centerId, LocalDate.now(zone(centerId)), week);
    }

    /**
     * Em luyện nói bằng AI được không: công tắc tổng VÀ công tắc chấm phát âm đang bật, và phụ huynh cho phép. Nhiệm vụ "luyện nói" chỉ hiện (và nhận thưởng)
     * khi có. {@code learning} không phụ thuộc {@code ai} (ngược lại mới đúng), nên đây chưa tính "cổng AI có sẵn sàng không": hai công tắc do Moov bật khi
     * engine đã chạy ({@code ai.pronunciation_enabled} mặc định tắt vì ai-service chưa có endpoint chấm phát âm).
     */
    private boolean dailyAvailable(UUID studentId, UUID centerId) {
        return practice.getObject().prepareDaily(studentId, centerId);
    }

    private boolean speakingAvailable(UUID studentId) {
        return settings.getBoolean("ai.enabled") && settings.getBoolean("ai.pronunciation_enabled") && parentSettings.rules(studentId).aiEnabled();
    }

    /**
     * Nhiệm vụ "ôn từ hay sai" chỉ hiện (và nhận thưởng) khi Sổ tay của em có từ CỦA KHOÁ (từ em tự thêm không tính: nó không tính vào nhiệm vụ): từ chỉ vào Sổ tay qua bài Thẻ từ (FLASHCARD). Em học khoá không có thẻ từ (lập trình...) thì Sổ tay trống mãi
     * và nhiệm vụ này không làm được, nên ẩn đi thay vì để một nhiệm vụ không thể xong.
     */
    private boolean vocabAvailable(UUID studentId, UUID centerId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM vocab_entries WHERE student_id = :student AND center_id = :center AND course_id <> :own)")
                .param("student", studentId).param("center", centerId).param("own", Vocab.OWN_COURSE).query(Boolean.class).single();
    }

    /** Hôm nay theo múi giờ của trung tâm (cùng ngày với các dòng {@code quest_progress}). */
    LocalDate today(UUID centerId) {
        return LocalDate.now(zone(centerId));
    }

    private ZoneId zone(UUID centerId) {
        return centers.learningSettings(centerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CENTER_NOT_FOUND", "Không xác định được trung tâm.")).zone();
    }
}
