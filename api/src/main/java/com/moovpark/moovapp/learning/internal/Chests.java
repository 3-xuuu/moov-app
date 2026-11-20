package com.moovpark.moovapp.learning.internal;

import com.moovpark.moovapp.platform.PlatformSettings;
import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Rương tuần và rương chặng (V41, plan GĐ2 B12). Phần thưởng là năng lượng, cộng qua {@link EnergyLedger}.
 *
 * <p>Nhận rương là thao tác RIÊNG, không nằm trong transaction nộp bài: rương chặng chỉ GHI NHẬN lúc em làm xong chặng
 * ({@link #earnModule}, gọi trong transaction nộp), còn năng lượng chỉ được cộng ở lệnh nhận. Mỗi lần nhận chiếm sự kiện bằng một câu
 * có điều kiện và đếm số dòng, nên bấm hai lần (hay hai máy cùng lúc) chỉ cộng một lần.</p>
 */
@Service
class Chests {

    /** Rương chặng vừa có ở lần nộp bài này; app mở màn nhận rương. */
    record ChestEarned(UUID moduleId, int energy) {
    }

    /**
     * Rương tuần cho màn nhiệm vụ.
     *
     * @param weekStart thứ Hai của tuần đang nói tới: tuần có thể nhận nếu có ({@code claimable}), ngược lại tuần này
     * @param days số ngày đã học trong tuần đó; @param daysRequired số ngày cần để có rương
     * @param claimable đã đủ ngày và chưa nhận; @param claimed đã nhận (tuần đủ ngày)
     */
    record WeekChest(LocalDate weekStart, int days, int daysRequired, int energy, boolean claimable, boolean claimed) {
    }

    record ModuleChest(UUID moduleId, UUID courseId, int energy) {
    }

    /** Kết quả lệnh nhận. {@code alreadyClaimed}: đã nhận từ trước (bấm lại), không cộng gì. */
    record RewardClaim(int energyGained, int energyBalance, boolean alreadyClaimed) {
    }

    /** Tối đa số rương chưa nhận trả về: chặn câu hỏi rộng, em thật chỉ có vài rương. */
    private static final int UNCLAIMED_LIMIT = 50;

    private final JdbcClient jdbc;
    private final PlatformSettings settings;
    private final StudyDays studyDays;
    private final EnergyLedger energy;

    Chests(JdbcClient jdbc, PlatformSettings settings, StudyDays studyDays, EnergyLedger energy) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.studyDays = studyDays;
        this.energy = energy;
    }

    // ── Rương chặng ───────────────────────────────────────────────────────────

    /**
     * Ghi nhận rương của một chặng em vừa làm xong. Gọi trong transaction nộp bài, đúng lúc lần làm đầu của bài tập cuối cùng của chặng.
     * Mỗi chặng chỉ một rương (khoá chính): giáo viên thêm bài rồi em làm xong lần nữa không cho rương thứ hai.
     *
     * @return rương mới; rỗng nếu chặng này đã có rương
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<ChestEarned> earnModule(UUID studentId, UUID centerId, UUID courseId, UUID moduleId) {
        int reward = settings.getInt("chest.module_energy");
        int inserted = jdbc.sql("""
                        INSERT INTO module_chests (student_id, center_id, module_id, course_id, energy) VALUES (:student, :center, :module, :course, :energy)
                        ON CONFLICT (student_id, center_id, module_id) DO NOTHING""")
                .param("student", studentId).param("center", centerId).param("module", moduleId).param("course", courseId).param("energy", reward).update();
        return inserted > 0 ? Optional.of(new ChestEarned(moduleId, reward)) : Optional.empty();
    }

    /**
     * Nhận rương chặng: một câu UPDATE có điều kiện chiếm rương rồi mới cộng năng lượng, nên nhận hai lần chỉ cộng một lần.
     *
     * @throws ApiException 404 {@code CHEST_NOT_FOUND} (em chưa làm xong chặng này, hoặc chặng của em ở trung tâm khác)
     */
    @Transactional
    RewardClaim claimModule(UUID studentId, UUID centerId, UUID moduleId) {
        Integer reward = jdbc.sql("""
                        UPDATE module_chests SET claimed_at = now()
                         WHERE student_id = :student AND center_id = :center AND module_id = :module AND claimed_at IS NULL
                        RETURNING energy""")
                .param("student", studentId).param("center", centerId).param("module", moduleId)
                .query(Integer.class).optional().orElse(null);
        if (reward == null) {
            // Không chiếm được: hoặc đã nhận rồi (bấm lại, trả lại kết quả không cộng gì), hoặc em không có rương này.
            boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM module_chests WHERE student_id = :student AND center_id = :center AND module_id = :module)")
                    .param("student", studentId).param("center", centerId).param("module", moduleId).query(Boolean.class).single();
            if (!exists) {
                throw new ApiException(HttpStatus.NOT_FOUND, "CHEST_NOT_FOUND", "Em chưa có rương này.");
            }
            return new RewardClaim(0, energy.balance(studentId, centerId), true);
        }
        int balance = energy.apply(studentId, centerId, EnergyLedger.Kind.MODULE_CHEST, reward, "module-chest:" + moduleId);
        return new RewardClaim(reward, balance, false);
    }

    /** Rương chặng chưa nhận của em, cũ nhất trước. Một câu SELECT (có chặn số dòng). */
    @Transactional(readOnly = true)
    List<ModuleChest> unclaimedModules(UUID studentId, UUID centerId) {
        return jdbc.sql("""
                        SELECT module_id, course_id, energy FROM module_chests
                         WHERE student_id = :student AND center_id = :center AND claimed_at IS NULL
                         ORDER BY earned_at, module_id LIMIT :limit""")
                .param("student", studentId).param("center", centerId).param("limit", UNCLAIMED_LIMIT)
                .query((rs, i) -> new ModuleChest(rs.getObject("module_id", UUID.class), rs.getObject("course_id", UUID.class), rs.getInt("energy")))
                .list();
    }

    // ── Rương tuần ────────────────────────────────────────────────────────────

    /**
     * Rương tuần cho màn nhiệm vụ. Rương của TUẦN TRƯỚC còn nhận được trong cả tuần này: em học đủ 7 ngày thì ngày thứ 7 là Chủ nhật,
     * nhận rương sau nửa đêm vẫn kịp, nếu không thì phần thưởng của tuần chăm nhất lại là cái dễ mất nhất.
     */
    @Transactional(readOnly = true)
    WeekChest week(UUID studentId, UUID centerId, LocalDate today) {
        Weeks weeks = weeks(studentId, centerId, today);
        Week pick = weeks.claimable();
        return pick != null ? new WeekChest(pick.start(), pick.days(), weeks.required(), weeks.reward(), true, false)
                : new WeekChest(weeks.current().start(), weeks.current().days(), weeks.required(), weeks.reward(), false, weeks.current().done() && weeks.current().claimed());
    }

    /**
     * Nhận rương tuần. {@code week} là thứ Hai của tuần cần nhận (app lấy từ {@link WeekChest#weekStart()}): nhận lại một tuần đã nhận
     * (bấm đúp, gửi lại sau khi mất phản hồi) trả 200 {@code alreadyClaimed}, không phải lỗi. Không gửi {@code week} thì nhận tuần có thể
     * nhận (tuần trước trước), không có thì 409. {@code INSERT ... ON CONFLICT DO NOTHING} vào {@code week_chests} là câu chiếm (khoá
     * chính theo tuần), nên nhận hai lần chỉ có một dòng và một lần cộng.
     *
     * @throws ApiException 409 {@code CHEST_NOT_READY} tuần đó chưa học đủ ngày, hoặc không phải tuần này hay tuần trước
     */
    @Transactional
    RewardClaim claimWeek(UUID studentId, UUID centerId, LocalDate today, LocalDate week) {
        Weeks weeks = weeks(studentId, centerId, today);
        Week target = week == null ? weeks.claimable()
                : week.equals(weeks.last().start()) ? weeks.last() : week.equals(weeks.current().start()) ? weeks.current() : null;
        if (target == null || !target.done()) {
            throw new ApiException(HttpStatus.CONFLICT, "CHEST_NOT_READY", "Em chưa học đủ số ngày của tuần để mở rương.");
        }
        if (target.claimed()) {
            return new RewardClaim(0, energy.balance(studentId, centerId), true);
        }
        int inserted = jdbc.sql("""
                        INSERT INTO week_chests (student_id, center_id, week_start, energy) VALUES (:student, :center, :week, :energy)
                        ON CONFLICT (student_id, center_id, week_start) DO NOTHING""")
                .param("student", studentId).param("center", centerId).param("week", target.start()).param("energy", weeks.reward()).update();
        if (inserted == 0) {
            // Một lần nhận khác (máy khác, bấm đúp) vừa thắng giữa lúc đọc và ghi.
            return new RewardClaim(0, energy.balance(studentId, centerId), true);
        }
        int balance = energy.apply(studentId, centerId, EnergyLedger.Kind.WEEK_CHEST, weeks.reward(), "week-chest:" + target.start());
        return new RewardClaim(weeks.reward(), balance, false);
    }

    private record Week(LocalDate start, int days, boolean done, boolean claimed) {
    }

    /** Hai tuần có thể nhận: tuần trước và tuần này. */
    private record Weeks(Week last, Week current, int required, int reward) {

        /** Tuần đủ ngày mà chưa nhận, tuần trước trước (cũ hơn, sắp hết hạn nhận); null nếu không có. */
        Week claimable() {
            return last.done() && !last.claimed() ? last : current.done() && !current.claimed() ? current : null;
        }
    }

    private Weeks weeks(UUID studentId, UUID centerId, LocalDate today) {
        LocalDate thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastWeek = thisWeek.minusWeeks(1);
        int required = settings.getInt("chest.week_days");
        int reward = settings.getInt("chest.week_energy");
        List<LocalDate> days = studyDays.daysBetween(studentId, centerId, lastWeek, thisWeek.plusDays(6));
        int lastDays = (int) days.stream().filter(d -> d.isBefore(thisWeek)).count();
        List<LocalDate> claimed = jdbc.sql("SELECT week_start FROM week_chests WHERE student_id = :student AND center_id = :center AND week_start IN (:last, :this)")
                .param("student", studentId).param("center", centerId).param("last", lastWeek).param("this", thisWeek).query(LocalDate.class).list();
        return new Weeks(new Week(lastWeek, lastDays, lastDays >= required, claimed.contains(lastWeek)),
                new Week(thisWeek, days.size() - lastDays, days.size() - lastDays >= required, claimed.contains(thisWeek)), required, reward);
    }
}
