package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.EmailOutbox;
import com.moovpark.moovapp.notification.OutgoingEmail;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailTemplatesTest {

    private final EmailTemplates templates = new EmailTemplates();

    private static OutgoingEmail email(String template, String locale, Map<String, Object> params) {
        return new OutgoingEmail(UUID.randomUUID(), "to@example.com", template, locale, params);
    }

    private static final Map<String, Object> WELCOME = Map.of(
            "fullName", "Nguyễn Văn A", "centerName", "Bee <b>English</b>", "centerUrl", "https://bee.app.moovpark.com/admin",
            "setPasswordUrl", "https://app.moovpark.com/set-password?token=abc_-123&x=1");

    @Test
    void welcomeEmailIsRenderedInBothLanguages() {
        EmailTemplates.Rendered vi = templates.render(email("owner-welcome", "vi", WELCOME));
        EmailTemplates.Rendered en = templates.render(email("owner-welcome", "en", WELCOME));

        assertThat(vi.subject()).contains("Chào mừng");
        assertThat(en.subject()).contains("Welcome");
        assertThat(vi.html()).contains("Đặt mật khẩu").contains("Xin chào Nguyễn Văn A");
        assertThat(en.html()).contains("Set password").contains("Hello Nguyễn Văn A");
    }

    /** Hạn của link là setting (V165): thư ghi đúng số lúc gửi. Thư xếp hàng từ bản cũ chưa có tham số thì ghi hạn cũ. */
    @Test
    void linkLifetimesInStaffEmailsComeFromTheParameters() {
        Map<String, Object> custom = new java.util.HashMap<>(WELCOME);
        custom.put("hours", 48);
        assertThat(templates.render(email("owner-welcome", "vi", custom)).html()).contains("hết hạn sau 48 giờ");
        assertThat(templates.render(email("owner-welcome", "en", custom)).html()).contains("expires in 48 hours");
        assertThat(templates.render(email("owner-welcome", "vi", WELCOME)).html()).contains("hết hạn sau 24 giờ");

        Map<String, Object> invite = new java.util.HashMap<>(Map.of("fullName", "Lan", "inviterName", "An", "centerName", "Bee", "centerUrl", "https://bee.app.moovpark.com/admin",
                "acceptUrl", "https://app.moovpark.com/accept-invite?token=x"));
        assertThat(templates.render(email("teacher-invite", "en", invite)).html()).contains("expires in 7 days");
        invite.put("days", 3);
        assertThat(templates.render(email("teacher-invite", "vi", invite)).html()).contains("hết hạn sau 3 ngày");
    }

    /** C4: trung tâm ẩn "Moov App": thư gửi học sinh và phụ huynh bỏ thanh tên, chân thư và chữ Moov App ở tiêu đề; vẫn giữ dòng chống mạo danh. */
    @Test
    void whenTheCenterHidesTheMoovBadgeTheStudentAndParentEmailsDropTheMoovNameButKeepTheDisclaimers() {
        Map<String, Object> hide = Map.of("code", "123456", "minutes", 5, EmailOutbox.HIDE_MOOV_BADGE, true);
        for (String locale : new String[]{"vi", "en"}) {
            EmailTemplates.Rendered otp = templates.render(email("student-otp", locale, hide));
            assertThat(otp.subject()).doesNotContain("Moov").contains("123456");
            assertThat(otp.html()).doesNotContain(">Moov App</div>").doesNotContain("from Moov App").doesNotContain("từ Moov App").contains("123456")
                    .contains("vi".equals(locale) ? "Vui lòng không trả lời" : "Please do not reply");
            // Mặc định (không có cờ) vẫn đủ thương hiệu Moov.
            assertThat(templates.render(email("student-otp", locale, Map.of("code", "123456", "minutes", 5))).html()).contains(">Moov App</div>");
        }
        Map<String, Object> code = Map.of("centerName", "Bee <b>English</b>", "courseTitle", "Starters", "code", "ABCD-EFGH", "activateUrl", "https://bee.app.moovpark.com/activate?code=1", EmailOutbox.HIDE_MOOV_BADGE, true);
        EmailTemplates.Rendered activation = templates.render(email("activation-code", "vi", code));
        assertThat(activation.subject()).doesNotContain("Moov App");
        assertThat(activation.html()).doesNotContain("Moov không xác minh").doesNotContain(">Moov App</div>");
        assertThat(templates.render(email("activation-code", "en", code)).html()).doesNotContain("Moov does not verify it");
        // Các thư của nhân sự (không phải học sinh hay phụ huynh) không bao giờ mang cờ này: vẫn đủ thương hiệu.
        assertThat(templates.render(email("owner-welcome", "vi", WELCOME)).html()).contains(">Moov App</div>");
    }

    @Test
    void activationCodeNamesTheCourseWhenPresentAndStillRendersOldPayloadsWithoutDisclaimer() {
        Map<String, Object> params = Map.of("centerName", "Bee <b>English</b>", "courseTitle", "Starters <i>A1</i>",
                "code", "ABCD-EFGH-JKLM-NPQR", "activateUrl", "https://bee.app.moovpark.com/activate");
        EmailTemplates.Rendered vi = templates.render(email("activation-code", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("activation-code", "en", params));

        assertThat(vi.subject()).doesNotContain("Starters").doesNotContain("Bee");
        assertThat(en.subject()).doesNotContain("Starters").doesNotContain("Bee");
        assertThat(vi.html()).contains("gửi bạn mã để bắt đầu khoá học <b>Starters &lt;i&gt;A1&lt;/i&gt;</b>")
                .doesNotContain("<i>A1</i>").doesNotContain("không xác minh").contains("Bee &lt;b&gt;English&lt;/b&gt;");
        assertThat(en.html()).contains("sent you a code to start the course <b>Starters &lt;i&gt;A1&lt;/i&gt;</b>")
                .doesNotContain("<i>A1</i>").doesNotContain("does not verify");
        Map<String, Object> old = Map.of("centerName", "Bee", "code", "ABCD-EFGH", "activateUrl", "https://bee.app.moovpark.com/activate");
        assertThat(templates.render(email("activation-code", "vi", old)).html())
                .contains("gửi bạn mã để bắt đầu khoá học. Hãy mở link").doesNotContain("không xác minh").doesNotContain("khoá học <b>");
    }

    /** C4: cờ ẩn Moov phải phủ MỌI thư gửi học sinh và phụ huynh, cả tiêu đề lẫn thân thư (trước đây thân thư "PIN phụ huynh đã đổi" vẫn nhắc "tài khoản Moov App"). */
    @Test
    void hidingTheMoovBadgeLeavesNoMoovAppMentionInAnyStudentOrParentEmail() {
        Map<String, Object> expiring = Map.of("centerName", "Bee", "activateUrl", "https://bee.app.moovpark.com/activate",
                "courses", java.util.List.of(Map.of("courseTitle", "Movers", "daysLeft", 3, "accessEnd", "26/11/2026")));
        Map<String, Map<String, Object>> byTemplate = Map.of(
                "student-otp", Map.of("code", "123456", "minutes", 5),
                "parent-pin-otp", Map.of("code", "123456", "minutes", 5),
                "child-password-otp", Map.of("code", "123456", "minutes", 5, "username", "cao4827"),
                "parent-email-otp", Map.of("code", "123456", "minutes", 5, "username", "cao4827"),
                "activation-code", Map.of("centerName", "Bee", "code", "ABCD-EFGH", "activateUrl", "https://bee.app.moovpark.com/activate"),
                "course-expiring", expiring,
                "ai-pay-link", Map.of("centerName", "Bee", "credits", 10, "amountVnd", "100000", "price", "100000 đồng", "hours", 24, "payUrl", "https://pay.example/x"),
                "parent-pin-changed", Map.of(),
                "parent-weekly-report", Map.of("centerName", "Bee", "weekLabel", "24-30/11", "minutes", 90, "minutesDelta", 10, "lessonsDone", 4, "accuracy", "80%", "streak", 3,
                        "appUrl", "https://bee.app.moovpark.com"));
        for (String locale : new String[]{"vi", "en"}) {
            byTemplate.forEach((template, params) -> {
                Map<String, Object> hide = new java.util.HashMap<>(params);
                hide.put(EmailOutbox.HIDE_MOOV_BADGE, true);
                EmailTemplates.Rendered rendered = templates.render(email(template, locale, hide));
                assertThat(rendered.subject()).as(template + " " + locale + " subject").doesNotContain("Moov App");
                assertThat(rendered.html()).as(template + " " + locale + " body").doesNotContain("Moov App");
            });
        }
    }

    @Test
    void everyTemplateIsWrappedInTheSameBrandedFrameInTheRecipientsLanguage() {
        for (String locale : new String[]{"vi", "en"}) {
            for (String template : new String[]{"parent-pin-changed", "student-otp", "owner-welcome"}) {
                Map<String, Object> params = switch (template) {
                    case "parent-pin-changed" -> Map.of();
                    case "student-otp" -> Map.of("code", "123456", "minutes", 5);
                    default -> WELCOME;
                };
                String html = templates.render(email(template, locale, params)).html();
                assertThat(html).contains(">Moov App</div>").contains("background:#f2f6fb")
                        .contains("vi".equals(locale) ? "Vui lòng không trả lời" : "Please do not reply");
            }
        }
    }

    /** Thư của đăng nhập bằng tên (Nhóm 19): đủ sáu ngôn ngữ, nói đúng tài khoản nào. */
    @Test
    void theChildLoginEmailsNameTheAccountAndCarryTheCodeInEveryLanguage() {
        for (String locale : com.moovpark.moovapp.shared.text.UiLanguages.SUPPORTED) {
            for (String template : new String[]{"child-password-otp", "parent-email-otp"}) {
                EmailTemplates.Rendered rendered = templates.render(email(template, locale, Map.of("code", "123456", "minutes", 5, "username", "cao4827")));
                assertThat(rendered.subject()).as(template + " " + locale).contains("123456").doesNotContain("cao4827");
                assertThat(rendered.html()).as(template + " " + locale).contains("cao4827").contains("123456").doesNotContain("{");
            }
        }
    }

    @Test
    void valuesTypedByUsersAreEscaped() {
        String html = templates.render(email("owner-welcome", "vi", WELCOME)).html();

        assertThat(html).doesNotContain("<b>English</b>").contains("Bee &lt;b&gt;English&lt;/b&gt;");
        assertThat(html).contains("token=abc_-123&amp;x=1");
    }

    @Test
    void courseExpiringListsEveryCourseInBothLanguagesWithUserTextEscapedAndOutOfTheSubject() {
        Map<String, Object> params = Map.of("centerName", "Bee <b>English</b>", "activateUrl", "https://bee.app.moovpark.com/activate",
                "courses", java.util.List.of(Map.of("courseTitle", "Starters <i>A1</i>", "daysLeft", 7, "accessEnd", "30/11/2026"),
                        Map.of("courseTitle", "Movers", "daysLeft", 3, "accessEnd", "26/11/2026")));
        EmailTemplates.Rendered vi = templates.render(email("course-expiring", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("course-expiring", "en", params));

        assertThat(vi.subject()).contains("sắp hết hạn").doesNotContain("Starters").doesNotContain("Bee");
        assertThat(en.subject()).contains("about to expire").doesNotContain("Starters").doesNotContain("Bee");
        assertThat(vi.html()).contains("hết hạn 30/11/2026 (còn 7 ngày)").contains("<b>Movers</b>: hết hạn 26/11/2026 (còn 3 ngày)")
                .contains("Nhập mã gia hạn").contains("https://bee.app.moovpark.com/activate").doesNotContain("không xác minh");
        assertThat(en.html()).contains("ends 30/11/2026 (7 day(s) left)").contains("Enter a code").doesNotContain("does not verify");
        assertThat(vi.html()).doesNotContain("<b>English</b>").doesNotContain("<i>A1</i>").contains("Bee &lt;b&gt;English&lt;/b&gt;").contains("Starters &lt;i&gt;A1&lt;/i&gt;");
        assertThatThrownBy(() -> templates.render(email("course-expiring", "vi", Map.of("centerName", "A", "activateUrl", "u", "courses", java.util.List.of()))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parentWeeklyReportIsRenderedInBothLanguagesWithTheCenterNameEscapedAndOutOfTheSubject() {
        Map<String, Object> params = Map.of("centerName", "Bee <b>English</b>", "weekLabel", "09/11 – 15/11/2026", "minutes", 90, "minutesDelta", "+30", "lessonsDone", 4,
                "accuracy", "80%", "streak", 3, "appUrl", "https://bee.app.moovpark.com/");
        EmailTemplates.Rendered vi = templates.render(email("parent-weekly-report", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("parent-weekly-report", "en", params));

        assertThat(vi.subject()).contains("Báo cáo học tập tuần").doesNotContain("Bee");
        assertThat(en.subject()).contains("weekly learning report").doesNotContain("Bee");
        assertThat(vi.html()).contains("90 phút").contains("(+30 phút so với tuần trước)").contains("Bài học đã xong: <b>4</b>").contains("80%").contains("3 ngày")
                .contains("https://bee.app.moovpark.com/").doesNotContain("không xác minh").contains("Bee &lt;b&gt;English&lt;/b&gt;");
        assertThat(en.html()).contains("90 min").contains("Lessons completed").doesNotContain("does not verify");
        assertThat(vi.html()).doesNotContain("<b>English</b>");
    }

    @Test
    void parentPinOtpIsRenderedInBothLanguagesAndSaysWhatTheCodeIsFor() {
        Map<String, Object> params = Map.of("code", "123456", "minutes", 5);
        EmailTemplates.Rendered vi = templates.render(email("parent-pin-otp", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("parent-pin-otp", "en", params));
        assertThat(vi.subject()).contains("PIN phụ huynh").contains("123456");
        assertThat(en.subject()).contains("parent PIN").contains("123456");
        assertThat(vi.html()).contains("PIN phụ huynh").contains("kể cả con");
        assertThat(en.html()).contains("parent PIN").contains("including your child");
    }

    @Test
    void aPayLinkEmailQueuedBeforeThePriceParamStillRendersFromTheVndAmount() {
        Map<String, Object> old = Map.of("payUrl", "https://app.moovpark.com/pay/ai/abc", "credits", 300, "amountVnd", 219000, "centerName", "Bee", "hours", 24);
        assertThat(templates.render(email("ai-pay-link", "vi", old)).html()).contains("219000 đồng");
        assertThat(templates.render(email("ai-pay-link", "en", old)).html()).contains("219000 VND");
    }

    @Test
    void aiPayLinkIsRenderedInBothLanguagesWithTheCenterNameEscapedAndOutOfTheSubject() {
        Map<String, Object> params = Map.of("payUrl", "https://app.moovpark.com/pay/ai/abc_-123", "credits", 300, "amountVnd", 219000, "price", "219000 đồng", "centerName", "Bee <b>English</b>", "hours", 24);
        EmailTemplates.Rendered vi = templates.render(email("ai-pay-link", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("ai-pay-link", "en", params));

        assertThat(vi.subject()).contains("Kim cương").doesNotContain("Bee");
        assertThat(en.subject()).contains("Diamonds").doesNotContain("Bee");
        assertThat(vi.html()).contains("300 Kim cương").contains("219000 đồng").contains("24 giờ").contains("https://app.moovpark.com/pay/ai/abc_-123").contains("Trả tiền ngay").doesNotContain("không xác minh")
                .contains("Bee &lt;b&gt;English&lt;/b&gt;");
        assertThat(en.html()).contains("300 Diamonds").contains("Pay now").doesNotContain("does not verify");
        assertThat(vi.html()).doesNotContain("<b>English</b>");
    }

    private static final Map<String, Object> INVITE = Map.of(
            "fullName", "Nguyễn Thị Lan", "inviterName", "Chủ <i>Bee</i>", "centerName", "Bee <b>English</b>",
            "centerUrl", "https://bee.app.moovpark.com/admin", "acceptUrl", "https://app.moovpark.com/accept-invite?token=abc&needsPassword=1");

    @Test
    void teacherInviteIsRenderedInBothLanguagesWithUserTextEscapedAndOutOfTheSubject() {
        EmailTemplates.Rendered vi = templates.render(email("teacher-invite", "vi", INVITE));
        EmailTemplates.Rendered en = templates.render(email("teacher-invite", "en", INVITE));

        assertThat(vi.html()).contains("Nhận lời mời").contains("Xin chào Nguyễn Thị Lan").contains("7 ngày");
        assertThat(en.html()).contains("Accept invitation").contains("Hello Nguyễn Thị Lan").contains("7 days");
        assertThat(vi.html()).doesNotContain("<b>English</b>").doesNotContain("<i>Bee</i>")
                .contains("Bee &lt;b&gt;English&lt;/b&gt;").contains("Chủ &lt;i&gt;Bee&lt;/i&gt;")
                .contains("token=abc&amp;needsPassword=1");
        // Tên trung tâm và tên người mời do người dùng nhập: không đưa vào tiêu đề thư.
        assertThat(vi.subject() + en.subject()).doesNotContain("Bee");
        // Và thư nói rõ Moov không xác minh tên đó (rà soát bảo mật 16/11).
        assertThat(vi.html()).contains("Tên trung tâm và tên người trong email này do người dùng tự đặt, Moov không xác minh.");
        assertThat(en.html()).contains("The center name and the people's names in this email are entered by users; Moov does not verify them.");
    }

    @Test
    void minimumTopUpReminderIsRenderedInBothLanguagesWithCenterNameEscaped() {
        Map<String, Object> params = Map.of(
                "centerName", "Bee <b>English</b>", "periodCredits", 50, "requiredCredits", 100, "toppedUpCredits", 10,
                "period", "MONTH", "deadline", "11/12/2026", "blocked", false,
                "centerUrl", "https://bee.app.moovpark.com/admin?x=1&y=2");

        EmailTemplates.Rendered vi = templates.render(email("min-topup-reminder", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("min-topup-reminder", "en", params));
        EmailTemplates.Rendered blocked = templates.render(email("min-topup-reminder", "vi",
                Map.of("centerName", "Bee", "periodCredits", 50, "requiredCredits", 50, "toppedUpCredits", 0,
                        "period", "YEAR", "deadline", "11/12/2026", "blocked", true,
                        "centerUrl", "https://bee.app.moovpark.com/admin")));

        assertThat(vi.subject()).contains("mức nạp tối thiểu");
        assertThat(en.subject()).contains("minimum top-up");
        assertThat(vi.html()).contains("50 code mỗi tháng").contains("100 code").contains("10 code").contains("11/12/2026")
                .contains("Bee &lt;b&gt;English&lt;/b&gt;").doesNotContain("<b>English</b>").contains("x=1&amp;y=2");
        assertThat(en.html()).contains("50 codes per month").contains("100 codes").contains("topped up 10");
        assertThat(blocked.html()).contains("không tạo được mã mới").contains("mỗi năm");
    }

    @Test
    void storagePackReminderSaysWhatChangesAndEscapesTheCenterName() {
        Map<String, Object> params = Map.of("centerName", "Bee <b>English</b>", "packs", "1 GB (22/12/2027)", "limitNow", "1,5 GB", "limitAfter", "500 MB",
                "walletUrl", "https://bee.app.moovpark.com/admin/wallet");
        EmailTemplates.Rendered vi = templates.render(email("storage-pack-expiring", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("storage-pack-expiring", "en", params));
        assertThat(vi.subject()).contains("sắp hết hạn");
        assertThat(vi.html()).contains("1 GB (22/12/2027)").contains("từ 1,5 GB còn <b>500 MB</b>").contains("File đã tải vẫn còn").contains("Bee &lt;b&gt;English&lt;/b&gt;")
                .contains("https://bee.app.moovpark.com/admin/wallet");
        assertThat(en.subject()).contains("about to expire");
        assertThat(en.html()).contains("from 1,5 GB to <b>500 MB</b>").contains("do not renew automatically");
    }

    @Test
    void anInvoiceEmailOfACenterSaleNeverCarriesALinkInAnyLanguage() {
        Map<String, Object> params = new java.util.HashMap<>(Map.of("orderRef", "ABC123", "invoiceNo", "1C26/0001", "centerName", "A<b>",
                "invoiceUrl", "https://phishing.example/x"));
        for (String language : com.moovpark.moovapp.shared.text.UiLanguages.SUPPORTED) {
            EmailTemplates.Rendered center = templates.render(email("invoice-issued", language, params));
            assertThat(center.html()).contains("1C26/0001", "A&lt;b&gt;").doesNotContain("phishing.example", "<a ");
            assertThat(center.subject()).doesNotContain("Moov");
        }
        params.remove("centerName");
        assertThat(templates.render(email("invoice-issued", "vi", params)).html()).contains("href=\"https://phishing.example/x\"");
    }

    @Test
    void anUnknownLocaleFallsBackToVietnamese() {
        assertThat(templates.render(email("password-reset", "th", Map.of("fullName", "A", "resetUrl", "https://x/y"))).subject())
                .contains("Đặt lại mật khẩu");
    }

    @Test
    void unknownTemplateAndMissingParamsFailLoudly() {
        assertThatThrownBy(() -> templates.render(email("nope", "vi", Map.of()))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> templates.render(email("password-reset", "vi", Map.of("fullName", "A"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("resetUrl");
    }

    /** Trung tâm ẩn chữ Moov: tiêu đề của các mẫu gửi học sinh và phụ huynh không còn tên Moov và không cụt, ở cả sáu ngôn ngữ. */
    @Test
    void subjectsWithoutMoovStayWholeInEveryLanguage() {
        String[] templates = {"student-otp", "parent-pin-otp", "family-attach-otp", "activation-code", "course-expiring", "streak-reminder", "ai-pay-link", "parent-pin-changed",
                "parent-weekly-report", "parent-pulse", "invoice-issued", "invoice-rejected"};
        for (String language : com.moovpark.moovapp.shared.text.UiLanguages.SUPPORTED) {
            for (String template : templates) {
                String subject = EmailTemplates.withoutMoov(com.moovpark.moovapp.shared.text.UiTexts.of(language).get("email." + template + ".subject", "code", "123456"));
                assertThat(subject).as("%s %s", language, template).doesNotContain("Moov").doesNotContain("  ").isEqualTo(subject.strip())
                        .doesNotContainPattern("(?i)( on| sur| en| de| di| trên|在|上的)$").doesNotContainPattern("\\p{IsHan} \\p{IsHan}").doesNotContain("在上").doesNotContain("您在的");
            }
        }
        assertThat(EmailTemplates.withoutMoov("您在 Moov App 上的学习码")).isEqualTo("您的学习码");
        assertThat(EmailTemplates.withoutMoov("您的 Moov App 验证码：123456")).isEqualTo("您的验证码：123456");
        assertThat(EmailTemplates.withoutMoov("Su código de Moov App: 123456")).isEqualTo("Su código: 123456");
    }
}
