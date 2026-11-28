package com.moovpark.moovapp.notification.internal;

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
                .contains("Nhập mã gia hạn").contains("https://bee.app.moovpark.com/activate").contains("không xác minh");
        assertThat(en.html()).contains("ends 30/11/2026 (7 day(s) left)").contains("Enter a code").contains("does not verify");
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
                .contains("https://bee.app.moovpark.com/").contains("không xác minh").contains("Bee &lt;b&gt;English&lt;/b&gt;");
        assertThat(en.html()).contains("90 min").contains("Lessons completed").contains("does not verify");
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
    void aiPayLinkIsRenderedInBothLanguagesWithTheCenterNameEscapedAndOutOfTheSubject() {
        Map<String, Object> params = Map.of("payUrl", "https://app.moovpark.com/pay/ai/abc_-123", "credits", 300, "amountVnd", 219000, "centerName", "Bee <b>English</b>", "hours", 24);
        EmailTemplates.Rendered vi = templates.render(email("ai-pay-link", "vi", params));
        EmailTemplates.Rendered en = templates.render(email("ai-pay-link", "en", params));

        assertThat(vi.subject()).contains("AI Credit").doesNotContain("Bee");
        assertThat(en.subject()).contains("AI Credit").doesNotContain("Bee");
        assertThat(vi.html()).contains("300 AI Credit").contains("219000 đồng").contains("24 giờ").contains("https://app.moovpark.com/pay/ai/abc_-123").contains("Trả tiền ngay").contains("không xác minh")
                .contains("Bee &lt;b&gt;English&lt;/b&gt;");
        assertThat(en.html()).contains("300 AI Credit").contains("Pay now").contains("does not verify");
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
        assertThat(vi.html()).contains("50 credit mỗi tháng").contains("100 credit").contains("10 credit").contains("11/12/2026")
                .contains("Bee &lt;b&gt;English&lt;/b&gt;").doesNotContain("<b>English</b>").contains("x=1&amp;y=2");
        assertThat(en.html()).contains("50 credits per month").contains("100 credits").contains("topped up 10");
        assertThat(blocked.html()).contains("không tạo được mã mới").contains("mỗi năm");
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
}
