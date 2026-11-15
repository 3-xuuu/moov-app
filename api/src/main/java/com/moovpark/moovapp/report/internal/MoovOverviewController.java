package com.moovpark.moovapp.report.internal;

import com.moovpark.moovapp.center.CenterLookup;
import com.moovpark.moovapp.code.CodeStats;
import com.moovpark.moovapp.credit.CreditQuery;
import com.moovpark.moovapp.payment.TopupStats;
import com.moovpark.moovapp.student.StudentStats;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * Tổng quan nền tảng cho Moov admin (B10, A5, Figma V6-08). Chỉ GHÉP số liệu từ API công khai của {@code center},
 * {@code code}, {@code student}, {@code credit}, {@code payment}; không đọc bảng của module khác. Số câu SELECT cố định
 * (khoảng 7), không tăng theo số trung tâm.
 */
@RestController
@RequestMapping("/api/moov-admin/overview")
class MoovOverviewController {

    /**
     * "Tháng này" và "7 ngày" của cả nền tảng tính theo giờ Việt Nam (như job mức nạp tối thiểu 02:15), không theo múi giờ
     * từng trung tâm: đây là số của Moov.
     */
    static final ZoneId PLATFORM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    /** Số tháng của biểu đồ tiền nạp. Lựa chọn hiển thị, không phải luật nghiệp vụ. */
    static final int TOPUP_MONTHS = 6;
    /** Danh sách "sắp quá hạn nạp tối thiểu": trung tâm tới hạn trong chừng này ngày, hiện tối đa WATCH_LIMIT dòng. */
    static final int WATCH_DAYS = 30;
    static final int WATCH_LIMIT = 8;

    /** @param exempt số trung tâm ACTIVE được miễn mức nạp tối thiểu (pilot) */
    record OverviewCenters(long total, long active, long suspended, long closed, long exempt) {
    }

    /** @param createdThisMonth số mã của các lô tạo trong tháng này */
    record OverviewCodes(long batches, long created, long createdThisMonth, long activated) {
    }

    /**
     * @param learning     học sinh còn ít nhất một khoá trong hạn
     * @param newLast7Days tài khoản học sinh tạo trong 7 ngày qua
     */
    record OverviewStudents(long total, long learning, long newLast7Days) {
    }

    /** @param month tháng hiện tại theo giờ Việt Nam, dạng {@code 2026-11} */
    record Overview(String month, OverviewCenters centers, OverviewCodes codes, OverviewStudents students,
                    TopupStats.TopupSummary topups, CreditQuery.MinTopupWatch minTopup) {
    }

    private final CenterLookup centers;
    private final CodeStats codes;
    private final StudentStats students;
    private final CreditQuery credits;
    private final TopupStats topups;

    MoovOverviewController(CenterLookup centers, CodeStats codes, StudentStats students, CreditQuery credits, TopupStats topups) {
        this.centers = centers;
        this.codes = codes;
        this.students = students;
        this.credits = credits;
        this.topups = topups;
    }

    @GetMapping
    Overview overview() {
        Instant now = Instant.now();
        YearMonth month = YearMonth.now(PLATFORM_ZONE);
        Instant monthStart = month.atDay(1).atStartOfDay(PLATFORM_ZONE).toInstant();

        CenterLookup.CenterCounts counts = centers.countCenters();
        CreditQuery.MinTopupWatch watch = credits.minTopupWatch(WATCH_DAYS, WATCH_LIMIT);
        CodeStats.Stats codeStats = codes.stats(monthStart);
        StudentStats.Counts studentCounts = students.countStudents(now.minus(Duration.ofDays(7)));
        return new Overview(month.toString(),
                new OverviewCenters(counts.total(), counts.active(), counts.suspended(), counts.closed(), watch.exempt()),
                new OverviewCodes(codeStats.codeBatches(), codeStats.codesCreated(), codeStats.codesCreatedSince(),
                        codeStats.codesActivated()),
                new OverviewStudents(studentCounts.total(), codeStats.learningStudents(), studentCounts.since()),
                topups.summary(PLATFORM_ZONE, TOPUP_MONTHS), watch);
    }
}
