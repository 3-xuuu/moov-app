package com.moovpark.moovapp.notification.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.moovpark.moovapp.notification.OutgoingEmail;
import com.moovpark.moovapp.testsupport.Golden;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Mọi mẫu thư và thông báo đẩy ở tiếng Việt và Anh phải ra đúng từng byte như trước khi chữ chuyển ra file (B29). */
class EmailTextGoldenTest {

    private static final String NASTY = "A&B <i>\"x\"</i> 'y' {hours} {0} $1 \\2";

    private final EmailTemplates templates = new EmailTemplates();
    private final List<String> cases = new ArrayList<>();

    @Test
    void emails() {
        for (String lang : List.of("vi", "en")) {
            cases.clear();
            allTemplates(lang);
            Golden.check("i18n/email-" + lang + ".txt", String.join("", cases));
        }
    }

    @Test
    void push() throws Exception {
        ObjectMapper json = new ObjectMapper();
        String longTitle = "Khoá học có cái tên rất dài để kiểm tra việc cắt ngắn tên khoá trong thông báo đẩy của em";
        for (String lang : List.of("vi", "en")) {
            StringBuilder out = new StringBuilder();
            for (String kind : List.of("CONTENT_NEW", "RANK_UP", "COURSE_EXPIRING", "STREAK_REMINDER", "CAPSTONE_SUBMITTED", "CAPSTONE_APPROVED", "CAPSTONE_RETURNED",
                    "CERTIFICATE_ELIGIBLE", "CERTIFICATE_ISSUED", "CERTIFICATE_RETURNED", "CERTIFICATE_REVOKED", "WRITING_GRADED", "SOMETHING_ELSE")) {
                for (Map<String, Object> params : List.<Map<String, Object>>of(Map.of(), Map.of("courseTitle", NASTY, "daysLeft", 0, "streak", 1),
                        Map.of("courseTitle", "Starters", "daysLeft", 1, "streak", 5), Map.of("courseTitle", longTitle, "daysLeft", 2, "streak", 12),
                        Map.of("daysLeft", 3))) {
                    out.append(kind).append(' ').append(json.writeValueAsString(new java.util.TreeMap<>(params))).append('\n')
                            .append(PushMessages.body(kind, json.valueToTree(params), lang)).append('\n');
                }
            }
            Golden.check("i18n/push-" + lang + ".txt", out.toString());
        }
    }

    private void allTemplates(String lang) {
        Map<String, Object> link = map("fullName", NASTY, "centerName", NASTY, "setPasswordUrl", "https://x.test/s?a=1&b=<2>", "centerUrl", "https://c.test/?q=\"1\"",
                "inviterName", NASTY, "acceptUrl", "https://x.test/a?t=1&u=2", "loginUrl", "https://x.test/l", "forgotUrl", "https://x.test/f?a&b", "resetUrl", "https://x.test/r");
        for (String template : List.of("owner-welcome", "admin-welcome", "teacher-invite", "register-existing", "password-reset")) {
            add(lang, template, "no-count", link);
            add(lang, template, "count-1", with(link, "hours", 1, "days", 1));
            add(lang, template, "count-48", with(link, "hours", 48, "days", 30));
        }
        for (String template : List.of("student-otp", "parent-pin-otp", "family-attach-otp")) {
            add(lang, template, "otp", map("code", "123456", "minutes", 10));
            add(lang, template, "otp-escape", map("code", "<1&2>", "minutes", 1));
        }
        Map<String, Object> code = map("centerName", NASTY, "code", "ABCD-EFGH-JKLM-NPQR", "activateUrl", "https://abc.test/activate");
        add(lang, "activation-code", "no-course", code);
        add(lang, "activation-code", "blank-course", with(code, "courseTitle", "   "));
        add(lang, "activation-code", "course", with(code, "courseTitle", NASTY));

        Map<String, Object> expiring = map("centerName", NASTY, "activateUrl", "https://abc.test/activate");
        add(lang, "course-expiring", "one", with(expiring, "courses", List.of(map("courseTitle", NASTY, "accessEnd", "01/02/2027", "daysLeft", 1))));
        add(lang, "course-expiring", "many", with(expiring, "courses", List.of(map("courseTitle", "Starters", "accessEnd", "2027-02-01", "daysLeft", 0),
                map("courseTitle", "Movers", "accessEnd", "2027-02-07", "daysLeft", 7))));

        Map<String, Object> streak = map("streak", 5, "centerName", NASTY, "learnUrl", "https://abc.test/");
        for (Object days : new Object[]{0, 1, 2, 7, "xyz"}) {
            add(lang, "streak-reminder", "days-" + days, with(streak, "daysLeft", days));
        }
        Map<String, Object> pay = map("credits", 300, "centerName", NASTY, "hours", 24, "payUrl", "https://x.test/pay?a=1&b=2");
        add(lang, "ai-pay-link", "price", with(pay, "price", "$8.99", "amountVnd", 219000));
        add(lang, "ai-pay-link", "amount-only", with(pay, "amountVnd", 219000));
        add(lang, "parent-pin-changed", "plain-text", map());

        add(lang, "parent-weekly-report", "report", map("centerName", NASTY, "weekLabel", "09/11 – 15/11/2026", "minutes", 90, "minutesDelta", "+30", "lessonsDone", 1,
                "accuracy", "—", "streak", 1, "appUrl", "https://abc.test/"));

        Map<String, Object> pulse = map("centerName", NASTY, "tip", NASTY, "appUrl", "https://abc.test/", "ev1", NASTY, "ev2", "Line 2", "ev4", "never shown");
        add(lang, "parent-pulse", "minimal", pulse);
        add(lang, "parent-pulse", "plays", with(pulse, "play1Url", "https://abc.test/play/1?a&b", "play2Url", "https://abc.test/play/2", "play2Title", NASTY));
        add(lang, "parent-pulse", "plays-days", with(pulse, "play1Url", "https://abc.test/play/1", "playDays", 7));
        add(lang, "parent-pulse", "ai", with(pulse, "aiSummary", NASTY + "\nsecond line", "aiStrength1", NASTY, "aiStrength2", "s2", "aiStrength3", "s3", "aiNext1", "n1", "aiNext2", NASTY));
        add(lang, "parent-pulse", "ai-summary-only", with(pulse, "aiSummary", "only"));
        add(lang, "parent-pulse", "ai-blank", with(pulse, "aiSummary", "  "));

        Map<String, Object> topup = map("centerName", NASTY, "periodCredits", 50, "requiredCredits", 100, "toppedUpCredits", 1, "deadline", "31/12/2026", "centerUrl", "https://x.test/admin");
        for (String period : List.of("MONTH", "YEAR")) {
            add(lang, "min-topup-reminder", period + "-warn", with(topup, "period", period, "blocked", false));
            add(lang, "min-topup-reminder", period + "-blocked", with(topup, "period", period, "blocked", true));
        }
        add(lang, "storage-pack-expiring", "packs", map("centerName", NASTY, "packs", "1 GB (31/12/2026), 2,5 GB (01/01/2027)", "limitNow", "3 GB", "limitAfter", "500 MB",
                "walletUrl", "https://x.test/admin/wallet"));
        add(lang, "invoice-requested", "seller", map("orderRef", "ABC123", "adminUrl", "https://x.test/admin/shop/invoices"));
        Map<String, Object> invoice = map("orderRef", "ABC123", "invoiceNo", "1C26/0001");
        add(lang, "invoice-issued", "moov", with(invoice, "invoiceUrl", "https://x.test/i?a=1&b=2"));
        add(lang, "invoice-issued", "moov-no-link", invoice);
        add(lang, "invoice-issued", "center", with(invoice, "centerName", NASTY));
        add(lang, "invoice-rejected", "moov", map("orderRef", "ABC123", "reason", NASTY));
        add(lang, "invoice-rejected", "center", map("orderRef", "ABC123", "reason", NASTY, "centerName", NASTY));
        add(lang, "course-inquiry", "register", map("centerName", NASTY, "adminUrl", "https://x.test/admin/inquiries", "register", true));
        add(lang, "course-inquiry", "advice", map("centerName", NASTY, "adminUrl", "https://x.test/admin/inquiries"));
        for (String kind : List.of("CAPSTONE_APPROVED", "CAPSTONE_RETURNED", "CERTIFICATE_ELIGIBLE", "CERTIFICATE_ISSUED", "CERTIFICATE_RETURNED", "CERTIFICATE_REVOKED")) {
            add(lang, "family-progress", kind, map("kind", kind, "courseTitle", NASTY, "centerName", NASTY, "openUrl", "https://abc.test/?a=1&b=2"));
        }
        Map<String, Object> review = map("centerName", NASTY, "capstonesUrl", "https://x.test/c", "certificatesUrl", "https://x.test/r");
        add(lang, "center-review-waiting", "both", with(review, "capstones", 1, "requests", 2));
        add(lang, "center-review-waiting", "projects", with(review, "capstones", 3));
        add(lang, "center-review-waiting", "requests", with(review, "requests", 1));
        add(lang, "center-review-waiting", "none", review);
    }

    private void add(String lang, String template, String variant, Map<String, Object> params) {
        for (boolean plain : new boolean[]{false, true}) {
            Map<String, Object> p = plain ? with(params, "hideMoovBadge", true) : params;
            EmailTemplates.Rendered r = templates.render(new OutgoingEmail(UUID.randomUUID(), "a@b.test", template, lang, p));
            cases.add("=== " + template + " / " + variant + (plain ? " / plain" : "") + "\n" + r.subject() + "\n" + r.html() + "\n");
        }
    }

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }

    private static Map<String, Object> with(Map<String, Object> base, Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>(base);
        m.putAll(map(pairs));
        return m;
    }
}
