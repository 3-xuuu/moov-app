package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.EmailOutbox;

import com.moovpark.moovapp.notification.OutgoingEmail;
import com.moovpark.moovapp.shared.text.UiTexts;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Nội dung email theo mẫu và ngôn ngữ (vi, en). Mọi giá trị chèn vào HTML đều được escape: tên trung tâm và tên chủ
 * trung tâm do người dùng nhập.
 */
@Component
class EmailTemplates {

    // Lời mời còn có tên người mời, tên người được mời và tên trung tâm do người dùng tự nhập.
    record Rendered(String subject, String html) {
    }

    /** Thân thư của từng mẫu được bọc trong khung chung (nền, thẻ trắng, thanh Moov App, chân thư) ở đây, một chỗ duy nhất. Chữ ở {@code i18n/ui_<tiếng>.properties}. */
    Rendered render(OutgoingEmail email) {
        UiTexts t = UiTexts.of(email.locale());
        // C4: trung tâm ẩn "Moov App" thì thư gửi học sinh và phụ huynh bỏ thanh tên và chân thư nhắc Moov, tiêu đề và thân thư bỏ chữ Moov App.
        boolean plain = Boolean.TRUE.equals(email.params().get(EmailOutbox.HIDE_MOOV_BADGE));
        Rendered body = renderBody(email, t, plain);
        return new Rendered(plain ? withoutMoov(body.subject()) : body.subject(), frame(body.html(), t, plain));
    }

    /** "trên Moov App" ở sáu ngôn ngữ, bỏ cả cụm để tiêu đề không cụt; mẫu tiêu đề mới phải dùng một trong các cụm này (test kiểm). */
    private static final List<String> MOOV_IN_SUBJECT = List.of(" trên Moov App", " on Moov App", "在 Moov App 上", " sur Moov App", " en Moov App", " de Moov App", " di Moov App");

    private Rendered renderBody(OutgoingEmail email, UiTexts t, boolean plain) {
        Map<String, Object> p = email.params();
        String template = email.template();
        String key = "email." + template + ".";
        return switch (template) {
            case "owner-welcome" -> layout(t, key, helloName(t, p), t.get(key + "intro", "centerName", e(p, "centerName")), p, "setPasswordUrl",
                    counted(t, key + "footer", count(p, "hours", 24), Map.of("hours", count(p, "hours", 24), "centerUrl", e(p, "centerUrl"))));
            case "admin-welcome" -> layout(t, key, helloName(t, p), t.get(key + "intro"), p, "setPasswordUrl",
                    counted(t, key + "footer", count(p, "hours", 24), Map.of("hours", count(p, "hours", 24))));
            // Tiêu đề không chèn tên trung tâm hay tên người mời: hai giá trị đó do người dùng nhập, và tiêu đề là header thư.
            case "teacher-invite" -> layout(t, key, helloName(t, p), t.get(key + "intro", Map.of("inviterName", e(p, "inviterName"), "centerName", e(p, "centerName"))), p, "acceptUrl",
                    counted(t, key + "footer", count(p, "days", 7), Map.of("days", count(p, "days", 7), "centerUrl", e(p, "centerUrl"))));
            // Gửi khi có người đăng ký trung tâm bằng email này mà email đã có tài khoản. Không chứa dữ liệu người dùng nhập.
            case "register-existing" -> layout(t, key, t.get("email.hello"), t.get(key + "intro"), p, "loginUrl",
                    t.get(key + "footer", "forgotUrl", e(p, "forgotUrl")));
            case "password-reset" -> layout(t, key, helloName(t, p), t.get(key + "intro"), p, "resetUrl",
                    counted(t, key + "footer", count(p, "hours", 24), Map.of("hours", count(p, "hours", 24))));
            // Email OTP của học sinh (đăng nhập, đặt PIN phụ huynh B16, gắn gia đình Nhóm 12 F5): câu chữ nói rõ mã dùng để làm gì, để người nhận (thường là phụ huynh)
            // không nhầm. Mã là số 6 chữ số do api sinh, nhưng vẫn qua e() như mọi giá trị khác.
            case "student-otp", "parent-pin-otp", "family-attach-otp" -> otp(t.get(key + "subject", "code", e(p, "code")), t.get(key + "intro"), p,
                    counted(t, key + "footer", number(p, "minutes"), Map.of("minutes", e(p, "minutes"))));
            // OTP của đăng nhập bằng tên (Nhóm 19): đặt lại mật khẩu, thêm email bố mẹ. Thư nói rõ tài khoản nào: phụ huynh có nhiều con.
            case "child-password-otp", "parent-email-otp" -> otp(t.get(key + "subject", "code", e(p, "code")), t.get(key + "intro", "username", e(p, "username")), p,
                    counted(t, key + "footer", number(p, "minutes"), Map.of("minutes", e(p, "minutes"))));
            // Mã kích hoạt trung tâm gửi cho phụ huynh (B7). Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header
            // thư): trung tâm có thể đặt tên để lừa phụ huynh. Mã dạng XXXX-XXXX-XXXX-XXXX, link ghép từ activateUrl + mã.
            case "activation-code" -> activationCode(t.get(key + "subject"), t.get("email.hello"), activationIntro(t, p), p, t.get(key + "button"), t.get(key + "footer"));
            // Nhắc khoá sắp hết hạn (B15) gửi tới email tài khoản học sinh, liệt kê các khoá của một trung tâm. Tiêu đề không chèn tên khoá hay trung tâm (người dùng nhập, và là
            // header thư). Gia hạn = nhập mã mới ở app trung tâm (activateUrl).
            case "course-expiring" -> layout(t, key, t.get("email.hello"),
                    t.get(key + "intro", Map.of("centerName", e(p, "centerName"), "list", expiryList(t, p))), p, "activateUrl", t.get(key + "footer"));
            // Nhắc giữ chuỗi ngày học: một thư mỗi ngày em chưa học trong thời gian chuỗi còn giữ được. Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header thư).
            case "streak-reminder" -> layout(t, key, t.get("email.hello"),
                    counted(t, key + "intro", number(p, "streak"), Map.of("streak", e(p, "streak"), "centerName", e(p, "centerName"), "left", streakLeft(t, p))),
                    p, "learnUrl", t.get(key + "footer"));
            // Link trả tiền AI Credit (B17) gửi tới email tài khoản học sinh. Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header thư).
            case "ai-pay-link" -> layout(t, key, t.get("email.hello"), counted(t, key + "intro", number(p, "hours"),
                    Map.of("credits", e(p, "credits"), "price", price(t, p), "centerName", e(p, "centerName"), "hours", e(p, "hours"))), p, "payUrl", t.get(key + "footer"));
            // Báo PIN phụ huynh vừa đổi (B16): không có link hay mã, chỉ thông báo.
            case "parent-pin-changed" -> simple(t.get(key + "subject"), t.get("email.hello"), t.get(plain ? key + "body.plain" : key + "body"));
            // Báo cáo tuần cho phụ huynh (B16). Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header thư). Số liệu do hệ thống tính.
            case "parent-weekly-report" -> layout(t, key, t.get("email.hello"),
                    t.get(key + "intro", Map.of("centerName", e(p, "centerName"), "weekLabel", e(p, "weekLabel"))) + "<ul>"
                            + "<li>" + counted(t, key + "minutes", number(p, "minutes"), Map.of("minutes", e(p, "minutes"), "minutesDelta", e(p, "minutesDelta"))) + "</li>"
                            + "<li>" + t.get(key + "lessons", "lessonsDone", e(p, "lessonsDone")) + "</li>"
                            + "<li>" + t.get(key + "accuracy", "accuracy", e(p, "accuracy")) + "</li>"
                            + "<li>" + counted(t, key + "streak", number(p, "streak"), Map.of("streak", e(p, "streak"))) + "</li></ul>",
                    p, "appUrl", t.get(key + "footer"));
            // Parent Pulse (K7a): danh sách sự kiện ev1..evN do hệ thống dựng (chữ đã chọn theo ngôn ngữ phụ huynh), tip là gợi ý "10 phút làm cùng con". Tiêu đề không chèn tên trung tâm.
            case "parent-pulse" -> layout(t, key, t.get("email.hello"),
                    t.get(key + "intro", "centerName", e(p, "centerName")) + pulseList(p) + playList(t, p) + aiPulseBox(t, p)
                            + "<p style=\"margin:12px 0 0\">" + t.get(key + "tip", "tip", e(p, "tip")) + "</p>",
                    p, "appUrl", t.get(key + "footer"));
            // Nhắc trung tâm chưa nạp đủ mức tối thiểu (B9). Tiêu đề không chèn tên trung tâm (người dùng nhập).
            case "min-topup-reminder" -> minTopupReminder(t, p);
            case "storage-pack-expiring" -> layout(t, key, t.get("email.hello"),
                    t.get(key + "intro", Map.of("centerName", e(p, "centerName"), "packs", e(p, "packs"), "limitNow", e(p, "limitNow"), "limitAfter", e(p, "limitAfter"))),
                    p, "walletUrl", t.get(key + "footer"));
            // Yêu cầu xuất hoá đơn (Nhóm 16): báo người bán chỉ có mã đơn và link tới màn quản trị.
            case "invoice-requested" -> layout(t, key, t.get("email.hello"), t.get(key + "intro", "orderRef", e(p, "orderRef")), p, "adminUrl", t.get(key + "footer"));
            case "invoice-issued", "invoice-rejected" -> invoiceResult(t, key, p);
            // Có phụ huynh để lại thông tin ở trang giới thiệu khoá. Thư KHÔNG chứa dữ liệu của phụ huynh hay của con, chỉ link tới trang quản trị.
            case "course-inquiry" -> new Rendered(t.get(key + "subject"),
                    paragraph(t.get(key + (Boolean.TRUE.equals(p.get("register")) ? "intro.register" : "intro.advice"), "centerName", e(p, "centerName")))
                            + paragraph(t.get(key + "callback"))
                            + button(e(p, "adminUrl"), t.get(key + "button")));
            case "family-progress" -> familyProgress(t, p);
            // Thư gộp cho trung tâm: chỉ có số lượng và link, không có tên hay dữ liệu của học sinh.
            case "center-review-waiting" -> {
                int projects = number(p, "capstones");
                int requests = number(p, "requests");
                String body = paragraph(t.get(key + "intro", "centerName", e(p, "centerName")))
                        + (projects > 0 ? paragraph(counted(t, key + "projects", projects, Map.of("count", projects)))
                        + button(e(p, "capstonesUrl"), t.get(key + "projectsButton")) : "")
                        + (requests > 0 ? paragraph(counted(t, key + "requests", requests, Map.of("count", requests)))
                        + button(e(p, "certificatesUrl"), t.get(key + "requestsButton")) : "");
                yield new Rendered(t.get(key + "subject"), body);
            }
            default -> throw new IllegalArgumentException("Không có mẫu email: " + email.template());
        };
    }

    /**
     * Kết quả yêu cầu hoá đơn gửi người mua. Có {@code centerName} là đơn do trung tâm bán: số hoá đơn hay lý do do trung tâm gõ, và thư KHÔNG BAO GIỜ
     * có link (ai cũng đăng ký được trung tâm, link trong thư từ địa chỉ của Moov là đường lừa đảo). Tiêu đề không chèn gì do người dùng gõ.
     */
    private static Rendered invoiceResult(UiTexts t, String key, Map<String, Object> p) {
        boolean center = p.get("centerName") != null;
        boolean issued = p.get("invoiceNo") != null;
        Map<String, Object> values = new java.util.HashMap<>();
        values.put("orderRef", e(p, "orderRef"));
        values.put(issued ? "invoiceNo" : "reason", e(p, issued ? "invoiceNo" : "reason"));
        if (center) {
            values.put("centerName", e(p, "centerName"));
        }
        String body = paragraph(t.get("email.hello")) + paragraph(t.get(key + (center ? "intro.center" : "intro"), values))
                + (issued && !center && p.get("invoiceUrl") != null ? button(e(p, "invoiceUrl"), t.get(key + "button")) : "")
                + "<p style=\"" + NOTE + "\">" + t.get(key + (center ? "footer.center" : "footer")) + "</p>";
        return new Rendered(t.get(key + "subject"), body);
    }

    private static int number(Map<String, Object> params, String key) {
        return params.get(key) instanceof Number n ? n.intValue() : 0;
    }

    private static String counted(UiTexts t, String key, int n, Map<String, ?> params) {
        return t.plural(key, n, params);
    }

    private static String helloName(UiTexts t, Map<String, Object> p) {
        return t.get("email.helloName", "name", e(p, "fullName"));
    }

    private static final Set<String> FAMILY_KINDS = Set.of("CAPSTONE_APPROVED", "CAPSTONE_RETURNED", "CERTIFICATE_ELIGIBLE", "CERTIFICATE_ISSUED", "CERTIFICATE_RETURNED",
            "CERTIFICATE_REVOKED");

    /** Một mẫu cho mọi mốc của dự án và chứng chỉ. Tiêu đề không chèn tên khoá hay trung tâm (người dùng nhập, và là header thư). */
    private static Rendered familyProgress(UiTexts t, Map<String, Object> p) {
        String courseTitle = e(p, "courseTitle");
        String kind = String.valueOf(p.get("kind"));
        if (!FAMILY_KINDS.contains(kind)) {
            throw new IllegalArgumentException("Không có nội dung thư cho: " + kind);
        }
        String key = "email.family-progress." + kind + ".";
        String body = t.get("email.family-progress.body", Map.of("text", t.get(key + "text", "courseTitle", courseTitle), "centerName", e(p, "centerName")));
        return new Rendered(t.get(key + "subject"), paragraph(t.get("email.hello")) + paragraph(body) + button(e(p, "openUrl"), t.get(key + "button")));
    }

    // Màu theo bộ Moov v3 (globals.css: site-navy, site-ink, site-orange, site-paper). Email chỉ dùng style nội tuyến và bảng
    // màu cố định vì ứng dụng thư không đọc CSS ngoài; không dùng ảnh (nhiều ứng dụng thư chặn ảnh mặc định).
    private static final String FONT = "font-family:'Segoe UI',Roboto,Helvetica,Arial,sans-serif";
    private static final String BUTTON = "display:inline-block;background:#f58440;color:#0b1f44;font-weight:700;font-size:16px;"
            + "padding:13px 26px;border-radius:12px;border-bottom:3px solid #c8571a;text-decoration:none";
    private static final String NOTE = "font-size:13px;line-height:1.5;color:#5b6478;margin:0";

    /** Khung chung của mọi thư: thanh tên Moov App, thẻ trắng, chân thư nói đây là thư tự động. */
    private static String frame(String inner, UiTexts t, boolean plain) {
        String footer = t.get(plain ? "email.footer.plain" : "email.footer");
        return "<div style=\"margin:0;padding:24px 12px;background:#f2f6fb;" + FONT + "\">"
                + "<div style=\"max-width:520px;margin:0 auto;background:#ffffff;border:2px solid #e1ebf5;border-radius:16px;overflow:hidden\">"
                + (plain ? "" : "<div style=\"background:#074694;padding:18px 28px;color:#ffffff;font-size:20px;font-weight:700;letter-spacing:.2px\">Moov App</div>")
                + "<div style=\"padding:28px;color:#0f172a;font-size:16px;line-height:1.6\">" + inner + "</div>"
                + "</div>"
                + "<p style=\"max-width:520px;margin:14px auto 0;text-align:center;font-size:12px;color:#5b6478\">" + footer + "</p>"
                + "</div>";
    }

    /** Tiêu đề không nhắc Moov App: " trên Moov App", " on Moov App", " Moov App" và "Moov App " đứng riêng đều bỏ ("Mã đăng nhập Moov App: 1" thành "Mã đăng nhập: 1"). */
    static String withoutMoov(String subject) {
        for (String phrase : MOOV_IN_SUBJECT) {
            subject = subject.replace(phrase, "");
        }
        // Chữ Trung không cách nhau bằng dấu cách: bỏ luôn hai dấu cách quanh tên.
        return subject.replaceAll("(?<=\\p{IsHan}) Moov App (?=\\p{IsHan})", "").replace(" Moov App", "").replace("Moov App ", "");
    }

    private static String paragraph(String text) {
        return "<p style=\"margin:0 0 16px\">" + text + "</p>";
    }

    private static String button(String url, String text) {
        return "<p style=\"margin:8px 0 20px\"><a href=\"" + url + "\" style=\"" + BUTTON + "\">" + text + "</a></p>";
    }

    private static Rendered simple(String subject, String greeting, String body) {
        return new Rendered(subject, paragraph(greeting) + paragraph(body));
    }

    /** Thư có một nút: {@code key} là tiền tố của mẫu (lấy tiêu đề và chữ trên nút). */
    private static Rendered layout(UiTexts t, String key, String greeting, String intro, Map<String, Object> params, String linkKey, String footer) {
        String html = paragraph(greeting) + paragraph(intro) + button(e(params, linkKey), t.get(key + "button"))
                + "<p style=\"" + NOTE + "\">" + footer + "</p>";
        return new Rendered(t.get(key + "subject"), html);
    }

    private static Rendered otp(String subject, String intro, Map<String, Object> params, String footer) {
        String html = paragraph(intro) + codeBox(e(params, "code"), 32, 8) + "<p style=\"" + NOTE + "\">" + footer + "</p>";
        return new Rendered(subject, html);
    }

    /** Ô mã nổi bật: mã là thứ người nhận cần nhìn và chép. */
    private static String codeBox(String code, int fontPx, int spacingPx) {
        return "<p style=\"margin:4px 0 20px;padding:16px;background:#e6f8fb;border-radius:12px;text-align:center;font-size:" + fontPx
                + "px;font-weight:700;letter-spacing:" + spacingPx + "px;color:#0b2551\">" + code + "</p>";
    }

    /** Câu mở đầu thư mã kích hoạt, nêu tên khoá học khi payload có {@code courseTitle} (thư xếp hàng từ trước có thể thiếu). */
    private static String activationIntro(UiTexts t, Map<String, Object> p) {
        Object raw = p.get("courseTitle");
        if (raw == null || raw.toString().strip().isEmpty()) {
            return t.get("email.activation-code.intro", "centerName", e(p, "centerName"));
        }
        return t.get("email.activation-code.introCourse", Map.of("centerName", e(p, "centerName"), "courseTitle", e(p, "courseTitle")));
    }

    /** Mã hiển thị ({@code code}) và link {@code activateUrl?code=<mã không gạch>}; cả hai đã qua {@link #e}. */
    private static Rendered activationCode(String subject, String greeting, String intro, Map<String, Object> params,
                                           String buttonText, String footer) {
        String display = e(params, "code");
        String link = e(params, "activateUrl") + "?code=" + display.replace("-", "");
        String html = paragraph(greeting) + paragraph(intro) + codeBox(display, 24, 3) + button(link, buttonText)
                + "<p style=\"" + NOTE + "\">" + footer + "</p>";
        return new Rendered(subject, html);
    }

    /**
     * Nhắc mức nạp tối thiểu. {@code periodCredits} là mức mỗi kỳ, {@code requiredCredits} là tổng cần có tính đến hạn,
     * {@code toppedUpCredits} là tổng đã nạp từ ngày tạo trung tâm; {@code blocked} quyết định câu cuối (đã khoá tạo mã
     * hay chỉ cảnh báo).
     */
    private static Rendered minTopupReminder(UiTexts t, Map<String, Object> params) {
        String key = "email.min-topup-reminder.";
        boolean year = "YEAR".equals(String.valueOf(params.get("period")));
        boolean blocked = Boolean.TRUE.equals(params.get("blocked"));
        String intro = t.get(key + (year ? "intro.year" : "intro.month"), Map.of("centerName", e(params, "centerName"), "periodCredits", e(params, "periodCredits"),
                "deadline", e(params, "deadline"), "requiredCredits", e(params, "requiredCredits"), "toppedUpCredits", e(params, "toppedUpCredits")));
        return layout(t, key, t.get("email.hello"), intro, params, "centerUrl", t.get(key + (blocked ? "footer.blocked" : "footer.warning")));
    }

    /** Câu "còn mấy ngày" của thư {@code streak-reminder}: {@code daysLeft} là số nguyên do job đặt (số lạ thì coi như còn 1 ngày: câu gấp nhất). */
    private static String streakLeft(UiTexts t, Map<String, Object> params) {
        int days;
        try {
            days = Integer.parseInt(e(params, "daysLeft"));
        } catch (NumberFormatException ex) {
            days = 1;
        }
        if (days <= 1) {
            return t.get("email.streak-reminder.lastDay");
        }
        return counted(t, "email.streak-reminder.daysLeft", days, Map.of("days", days));
    }

    /** Danh sách khoá sắp hết hạn của thư {@code course-expiring} (tên khoá do giáo viên nhập, nên mọi giá trị đều escape). */
    private static String expiryList(UiTexts t, Map<String, Object> params) {
        if (!(params.get("courses") instanceof java.util.List<?> courses) || courses.isEmpty()) {
            throw new IllegalArgumentException("Thiếu tham số email: courses");
        }
        StringBuilder html = new StringBuilder("<ul>");
        for (Object course : courses) {
            if (!(course instanceof Map<?, ?> item)) {
                throw new IllegalArgumentException("courses phải là danh sách object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> line = (Map<String, Object>) item;
            html.append("<li>").append(counted(t, "email.course-expiring.item", number(line, "daysLeft"),
                    Map.of("courseTitle", e(line, "courseTitle"), "accessEnd", e(line, "accessEnd"), "daysLeft", e(line, "daysLeft")))).append("</li>");
        }
        return html.append("</ul>").toString();
    }

    /** Các dòng sự kiện {@code ev1..ev30} của thư Parent Pulse (dừng ở khoá đầu tiên vắng); mỗi dòng đã qua {@link #e}. */
    private static String pulseList(Map<String, Object> params) {
        StringBuilder html = new StringBuilder("<ul>");
        for (int i = 1; i <= 30 && params.get("ev" + i) != null; i++) {
            html.append("<li>").append(e(params, "ev" + i)).append("</li>");
        }
        return html.append("</ul>").toString();
    }

    /** Link chạy thử sản phẩm của con (K7b): {@code play1Url, play1Title, play2Url, play2Title}; vắng thì không có phần này. Link và tên đã qua {@link #e}. */
    private static String playList(UiTexts t, Map<String, Object> params) {
        StringBuilder html = new StringBuilder();
        for (int i = 1; i <= 2 && params.get("play" + i + "Url") != null; i++) {
            String title = params.get("play" + i + "Title") == null ? t.get("email.parent-pulse.play.open") : e(params, "play" + i + "Title");
            html.append("<li><a href=\"").append(e(params, "play" + i + "Url")).append("\" style=\"color:#0b4aa0\">").append(title).append("</a></li>");
        }
        if (html.isEmpty()) {
            return "";
        }
        String days = params.get("playDays") == null ? "30" : e(params, "playDays");
        int count = params.get("playDays") == null ? 30 : number(params, "playDays");
        return "<p style=\"margin:12px 0 4px\"><b>" + counted(t, "email.parent-pulse.play.title", count, Map.of("days", days)) + "</b></p><ul>" + html + "</ul>";
    }

    /** Phần tóm tắt AI của Parent Pulse (pilot): chỉ có khi job đã gọi AI thành công và đặt {@code aiSummary}; thiếu thì thư giữ mẫu cũ. */
    private static String aiPulseBox(UiTexts t, Map<String, Object> params) {
        Object summary = params.get("aiSummary");
        if (summary == null || summary.toString().isBlank()) {
            return "";
        }
        StringBuilder html = new StringBuilder("<div style=\"margin:16px 0 0;padding:14px 16px;background:#f2f6fb;border-radius:12px\">")
                .append("<p style=\"margin:0 0 8px\"><b>").append(t.get("email.parent-pulse.ai.summary")).append("</b></p>")
                .append("<p style=\"margin:0\">").append(e(params, "aiSummary").replace("\n", "<br>")).append("</p>");
        appendPulseItems(html, params, "aiStrength", 3, t.get("email.parent-pulse.ai.strengths"));
        appendPulseItems(html, params, "aiNext", 2, t.get("email.parent-pulse.ai.next"));
        return html.append("</div>").toString();
    }

    private static void appendPulseItems(StringBuilder html, Map<String, Object> params, String prefix, int max, String title) {
        StringBuilder items = new StringBuilder();
        for (int i = 1; i <= max && params.get(prefix + i) != null; i++) {
            items.append("<li>").append(e(params, prefix + i)).append("</li>");
        }
        if (!items.isEmpty()) {
            html.append("<p style=\"margin:10px 0 4px\"><b>").append(title).append("</b></p><ul style=\"margin:0;padding-left:20px\">").append(items).append("</ul>");
        }
    }

    /** Giá trong thư link trả tiền Kim cương. Thư xếp hàng từ trước V81 chỉ có {@code amountVnd}: vẫn dựng được, không làm hỏng lượt gửi. */
    private static String price(UiTexts t, Map<String, Object> params) {
        if (params.get("price") != null) {
            return e(params, "price");
        }
        return t.get("money.vnd", "amount", e(params, "amountVnd"));
    }

    /** Số giờ hay ngày còn hiệu lực của link. Thư xếp hàng trước khi có tham số này thì dùng {@code fallback} (đúng bằng hạn của link lúc đó). */
    private static int count(Map<String, Object> params, String key, int fallback) {
        return params.get(key) instanceof Number number ? number.intValue() : fallback;
    }

    private static String e(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value == null) {
            throw new IllegalArgumentException("Thiếu tham số email: " + key);
        }
        return HtmlUtils.htmlEscape(value.toString());
    }
}
