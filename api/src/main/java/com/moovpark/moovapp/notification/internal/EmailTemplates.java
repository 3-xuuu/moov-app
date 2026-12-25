package com.moovpark.moovapp.notification.internal;

import com.moovpark.moovapp.notification.EmailOutbox;

import com.moovpark.moovapp.notification.OutgoingEmail;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.Map;

/**
 * Nội dung email theo mẫu và ngôn ngữ (vi, en). Mọi giá trị chèn vào HTML đều được escape: tên trung tâm và tên chủ
 * trung tâm do người dùng nhập.
 */
@Component
class EmailTemplates {

    // Lời mời còn có tên người mời, tên người được mời và tên trung tâm do người dùng tự nhập.
    private static final String INVITE_NAMES_NOTE_VI = "Tên trung tâm và tên người trong email này do người dùng tự đặt, Moov không xác minh.";
    private static final String INVITE_NAMES_NOTE_EN = "The center name and the people's names in this email are entered by users; Moov does not verify them.";

    record Rendered(String subject, String html) {
    }

    /** Thân thư của từng mẫu được bọc trong khung chung (nền, thẻ trắng, thanh Moov App, chân thư) ở đây, một chỗ duy nhất. */
    Rendered render(OutgoingEmail email) {
        boolean en = "en".equals(email.locale());
        // C4: trung tâm ẩn "Moov App" thì thư gửi học sinh và phụ huynh bỏ thanh tên và chân thư nhắc Moov, tiêu đề và thân thư bỏ chữ Moov App.
        boolean plain = Boolean.TRUE.equals(email.params().get(EmailOutbox.HIDE_MOOV_BADGE));
        Rendered body = renderBody(email, en, plain);
        return new Rendered(plain ? withoutMoov(body.subject()) : body.subject(), frame(body.html(), en, plain));
    }

    private Rendered renderBody(OutgoingEmail email, boolean en, boolean plain) {
        Map<String, Object> p = email.params();
        return switch (email.template()) {
            case "owner-welcome" -> en
                    ? layout("Welcome to Moov App: set your password",
                    "Hello " + e(p, "fullName") + ",",
                    "Your center <b>" + e(p, "centerName") + "</b> is ready. Set your password to start:",
                    p, "setPasswordUrl", "Set password",
                    "This link works once and expires in " + count(p, "hours", 24) + " hours. After that, manage your center at " + e(p, "centerUrl") + ".")
                    : layout("Chào mừng đến Moov App: đặt mật khẩu của bạn",
                    "Xin chào " + e(p, "fullName") + ",",
                    "Trung tâm <b>" + e(p, "centerName") + "</b> đã được tạo. Hãy đặt mật khẩu để bắt đầu:",
                    p, "setPasswordUrl", "Đặt mật khẩu",
                    "Link chỉ dùng được một lần và hết hạn sau " + count(p, "hours", 24) + " giờ. Sau đó bạn quản trị trung tâm tại " + e(p, "centerUrl") + ".");
            case "admin-welcome" -> en
                    ? layout("Moov App admin account: set your password",
                    "Hello " + e(p, "fullName") + ",",
                    "An administrator account was created for you on Moov App. Set your password to sign in:",
                    p, "setPasswordUrl", "Set password",
                    "This link works once and expires in " + count(p, "hours", 24) + " hours. If it expires, use \"Forgot password\" on the sign-in page.")
                    : layout("Tài khoản quản trị Moov App: đặt mật khẩu",
                    "Xin chào " + e(p, "fullName") + ",",
                    "Một tài khoản quản trị Moov App đã được tạo cho bạn. Hãy đặt mật khẩu để đăng nhập:",
                    p, "setPasswordUrl", "Đặt mật khẩu",
                    "Link chỉ dùng được một lần và hết hạn sau " + count(p, "hours", 24) + " giờ. Hết hạn thì dùng \"Quên mật khẩu\" ở trang đăng nhập.");
            // Tiêu đề không chèn tên trung tâm hay tên người mời: hai giá trị đó do người dùng nhập, và tiêu đề là header thư.
            case "teacher-invite" -> en
                    ? layout("You are invited to join a center on Moov App",
                    "Hello " + e(p, "fullName") + ",",
                    e(p, "inviterName") + " invited you to teach at <b>" + e(p, "centerName") + "</b> on Moov App. Accept the invitation to join:",
                    p, "acceptUrl", "Accept invitation",
                    "This link works once and expires in " + count(p, "days", 7) + " days. After that, sign in at " + e(p, "centerUrl") + ". If you do not know the sender, ignore this email. " + INVITE_NAMES_NOTE_EN)
                    : layout("Lời mời tham gia một trung tâm trên Moov App",
                    "Xin chào " + e(p, "fullName") + ",",
                    e(p, "inviterName") + " mời bạn làm giáo viên tại <b>" + e(p, "centerName") + "</b> trên Moov App. Hãy nhận lời mời để tham gia:",
                    p, "acceptUrl", "Nhận lời mời",
                    "Link chỉ dùng được một lần và hết hạn sau " + count(p, "days", 7) + " ngày. Sau đó bạn đăng nhập tại " + e(p, "centerUrl") + ". Nếu bạn không biết người gửi, hãy bỏ qua email này. " + INVITE_NAMES_NOTE_VI);
            // Gửi khi có người đăng ký trung tâm bằng email này mà email đã có tài khoản. Không chứa dữ liệu người dùng nhập.
            case "register-existing" -> en
                    ? layout("Someone tried to register a center with your email",
                    "Hello,",
                    "Someone tried to create a Moov App center using this email address, which already has an account. Nothing was created. If it was you, sign in:",
                    p, "loginUrl", "Sign in",
                    "Forgot your password? Reset it at " + e(p, "forgotUrl") + ". If it was not you, ignore this email.")
                    : layout("Có người đăng ký trung tâm bằng email của bạn",
                    "Xin chào,",
                    "Có người vừa thử tạo trung tâm trên Moov App bằng địa chỉ email này, nhưng email đã có tài khoản nên chưa có gì được tạo. Nếu là bạn, hãy đăng nhập:",
                    p, "loginUrl", "Đăng nhập",
                    "Quên mật khẩu? Đặt lại tại " + e(p, "forgotUrl") + ". Nếu không phải bạn, hãy bỏ qua email này.");
            case "password-reset" -> en
                    ? layout("Reset your Moov App password",
                    "Hello " + e(p, "fullName") + ",",
                    "We received a request to reset your password:",
                    p, "resetUrl", "Reset password",
                    "This link works once and expires in " + count(p, "hours", 24) + " hours. If you did not ask for this, ignore this email.")
                    : layout("Đặt lại mật khẩu Moov App",
                    "Xin chào " + e(p, "fullName") + ",",
                    "Chúng tôi nhận được yêu cầu đặt lại mật khẩu của bạn:",
                    p, "resetUrl", "Đặt lại mật khẩu",
                    "Link chỉ dùng được một lần và hết hạn sau " + count(p, "hours", 24) + " giờ. Nếu bạn không yêu cầu, hãy bỏ qua email này.");
            // Email OTP của học sinh. Mã là số 6 chữ số do api sinh, nhưng vẫn qua e() như mọi giá trị khác.
            case "student-otp" -> en
                    ? otp("Your Moov App code: " + e(p, "code"),
                    "Your sign-in code is:", p,
                    "The code expires in " + e(p, "minutes") + " minutes. Never share it with anyone. If you did not ask for it, ignore this email.")
                    : otp("Mã đăng nhập Moov App: " + e(p, "code"),
                    "Mã đăng nhập của bạn là:", p,
                    "Mã hết hạn sau " + e(p, "minutes") + " phút. Không chia sẻ mã này cho ai. Nếu bạn không yêu cầu, hãy bỏ qua email này.");
            // OTP đặt hoặc đặt lại PIN phụ huynh (B16): nói rõ mã dùng để làm gì, để người nhận (thường là phụ huynh) không nhầm với mã đăng nhập.
            case "parent-pin-otp" -> en
                    ? otp("Your Moov App parent PIN code: " + e(p, "code"),
                    "Your code to set or reset the parent PIN is:", p,
                    "The code expires in " + e(p, "minutes") + " minutes. Never share it with anyone, including your child. If you did not ask for it, ignore this email.")
                    : otp("Mã đặt PIN phụ huynh Moov App: " + e(p, "code"),
                    "Mã để đặt hoặc đặt lại PIN phụ huynh của bạn là:", p,
                    "Mã hết hạn sau " + e(p, "minutes") + " phút. Không chia sẻ mã này cho ai, kể cả con. Nếu bạn không yêu cầu, hãy bỏ qua email này.");
            // OTP gắn hai tài khoản học vào một gia đình (Nhóm 12, F5): gửi tới email của cả hai bên, nói rõ mã dùng để làm gì.
            case "family-attach-otp" -> en
                    ? otp("Your Moov App family code: " + e(p, "code"),
                    "Your code to link two Moov App accounts into one family is:", p,
                    "The code expires in " + e(p, "minutes") + " minutes. Never share it with anyone, including your child. If you did not ask for it, ignore this email.")
                    : otp("Mã gắn gia đình Moov App: " + e(p, "code"),
                    "Mã để gắn hai tài khoản Moov App vào cùng một gia đình là:", p,
                    "Mã hết hạn sau " + e(p, "minutes") + " phút. Không chia sẻ mã này cho ai, kể cả con. Nếu bạn không yêu cầu, hãy bỏ qua email này.");
            // Mã kích hoạt trung tâm gửi cho phụ huynh (B7). Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header
            // thư): trung tâm có thể đặt tên để lừa phụ huynh. Mã dạng XXXX-XXXX-XXXX-XXXX, link ghép từ activateUrl + mã.
            case "activation-code" -> en
                    ? activationCode("Your learning code on Moov App",
                    "Hello,",
                    activationIntro(p, true),
                    p, "Start learning",
                    "The code works once. Do not share it. If you were not expecting this email, ignore it.")
                    : activationCode("Mã học của bạn trên Moov App",
                    "Xin chào,",
                    activationIntro(p, false),
                    p, "Bắt đầu học",
                    "Mã chỉ dùng được một lần. Không chia sẻ mã này. Nếu bạn không mong đợi email này, hãy bỏ qua.");
            // Nhắc khoá sắp hết hạn (B15) gửi tới email tài khoản học sinh, liệt kê các khoá của một trung tâm. Tiêu đề không chèn tên khoá hay trung tâm (người dùng nhập, và là
            // header thư). Gia hạn = nhập mã mới ở app trung tâm (activateUrl).
            case "course-expiring" -> en
                    ? layout("Your course on Moov App is about to expire",
                    "Hello,",
                    "Your access to the following at <b>" + e(p, "centerName") + "</b> is about to end:" + expiryList(true, p)
                            + "Your progress is kept. To keep learning, enter a renewal code from your center:",
                    p, "activateUrl", "Enter a code",
                    "If you do not want to renew, ignore this email.")
                    : layout("Khoá học của bạn trên Moov App sắp hết hạn",
                    "Xin chào,",
                    "Quyền học sau tại <b>" + e(p, "centerName") + "</b> sắp hết hạn:" + expiryList(false, p)
                            + "Tiến độ học vẫn được giữ. Để học tiếp, hãy nhập mã gia hạn của trung tâm:",
                    p, "activateUrl", "Nhập mã gia hạn",
                    "Nếu không muốn gia hạn, hãy bỏ qua email này.");
            // Nhắc giữ chuỗi ngày học: một thư mỗi ngày em chưa học trong thời gian chuỗi còn giữ được. Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header thư).
            case "streak-reminder" -> en
                    ? layout("Keep your learning streak going on Moov App",
                    "Hello,",
                    "Your child has a <b>" + e(p, "streak") + "-day</b> learning streak at <b>" + e(p, "centerName") + "</b>. " + streakLeft(true, p)
                            + " One short lesson today keeps it going:",
                    p, "learnUrl", "Open the app",
                    "You get this reminder on days your child has not studied while the streak is still alive.")
                    : layout("Giữ chuỗi ngày học của con trên Moov App",
                    "Xin chào,",
                    "Con đang có chuỗi học <b>" + e(p, "streak") + " ngày</b> tại <b>" + e(p, "centerName") + "</b>. " + streakLeft(false, p)
                            + " Chỉ cần một bài ngắn hôm nay là giữ được chuỗi:",
                    p, "learnUrl", "Mở app học",
                    "Bạn nhận thư này vào những ngày con chưa học trong lúc chuỗi còn giữ được.");
            // Link trả tiền AI Credit (B17) gửi tới email tài khoản học sinh. Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header thư).
            case "ai-pay-link" -> en
                    ? layout("Your child asked for Diamonds on Moov App",
                    "Hello,",
                    "Your child chose <b>" + e(p, "credits") + " Diamonds</b> (" + price(p, true) + ") at <b>" + e(p, "centerName") + "</b>. Open the link to pay; it works for "
                            + e(p, "hours") + " hours:",
                    p, "payUrl", "Pay now",
                    "Do not share this link. If you were not expecting this email, ignore it.")
                    : layout("Con bạn muốn nạp Kim cương trên Moov App",
                    "Xin chào,",
                    "Con bạn chọn gói <b>" + e(p, "credits") + " Kim cương</b> (" + price(p, false) + ") tại <b>" + e(p, "centerName") + "</b>. Mở link để trả tiền, link dùng được trong "
                            + e(p, "hours") + " giờ:",
                    p, "payUrl", "Trả tiền ngay",
                    "Không chia sẻ link này. Nếu bạn không mong đợi email này, hãy bỏ qua.");
            // Báo PIN phụ huynh vừa đổi (B16): không có link hay mã, chỉ thông báo.
            case "parent-pin-changed" -> en
                    ? simple("The parent PIN on Moov App was changed", "Hello,",
                    "The parent PIN of your " + (plain ? "" : "Moov App ") + "account was just set or changed. If this was you, no action is needed. If it was not, ask your center for help and check who can read this mailbox.")
                    : simple("PIN phụ huynh trên Moov App vừa được đổi", "Xin chào,",
                    "PIN phụ huynh của tài khoản " + (plain ? "" : "Moov App ") + "vừa được đặt hoặc đổi. Nếu là bạn thì không cần làm gì. Nếu không phải, hãy báo trung tâm và kiểm tra ai đọc được hộp thư này.");
            // Báo cáo tuần cho phụ huynh (B16). Tiêu đề không chèn tên trung tâm (người dùng nhập, và là header thư). Số liệu do hệ thống tính.
            case "parent-weekly-report" -> en
                    ? layout("Your child's weekly learning report on Moov App",
                    "Hello,",
                    "Here is how your child learned at <b>" + e(p, "centerName") + "</b> during " + e(p, "weekLabel") + ":<ul>"
                            + "<li>Learning time: <b>" + e(p, "minutes") + " min</b> (" + e(p, "minutesDelta") + " min vs last week)</li>"
                            + "<li>Lessons completed: <b>" + e(p, "lessonsDone") + "</b></li>"
                            + "<li>First-try accuracy: <b>" + e(p, "accuracy") + "</b></li>"
                            + "<li>Current streak: <b>" + e(p, "streak") + " day(s)</b></li></ul>",
                    p, "appUrl", "Open the app",
                    "Turn this email off in the parent settings.")
                    : layout("Báo cáo học tập tuần của con trên Moov App",
                    "Xin chào,",
                    "Tuần " + e(p, "weekLabel") + ", con học tại <b>" + e(p, "centerName") + "</b> như sau:<ul>"
                            + "<li>Thời gian học: <b>" + e(p, "minutes") + " phút</b> (" + e(p, "minutesDelta") + " phút so với tuần trước)</li>"
                            + "<li>Bài học đã xong: <b>" + e(p, "lessonsDone") + "</b></li>"
                            + "<li>Tỉ lệ đúng lần đầu: <b>" + e(p, "accuracy") + "</b></li>"
                            + "<li>Chuỗi ngày học: <b>" + e(p, "streak") + " ngày</b></li></ul>",
                    p, "appUrl", "Mở app",
                    "Tắt email này ở cài đặt chế độ phụ huynh.");
            // Parent Pulse (K7a): danh sách sự kiện ev1..evN do hệ thống dựng (chữ đã chọn theo ngôn ngữ phụ huynh), tip là gợi ý "10 phút làm cùng con". Tiêu đề không chèn tên trung tâm.
            case "parent-pulse" -> en
                    ? layout("Your child's progress on Moov App",
                    "Hello,",
                    "Here is what your child achieved at <b>" + e(p, "centerName") + "</b>:" + pulseList(p) + playList(p, true) + aiPulseBox(p, true)
                            + "<p style=\"margin:12px 0 0\"><b>10 minutes together:</b> " + e(p, "tip") + "</p>",
                    p, "appUrl", "Open the app",
                    "You get this email because you turned on parent reports. You can turn it off in the parent settings.")
                    : layout("Tiến bộ mới của con trên Moov App",
                    "Xin chào,",
                    "Con vừa có những kết quả sau tại <b>" + e(p, "centerName") + "</b>:" + pulseList(p) + playList(p, false) + aiPulseBox(p, false)
                            + "<p style=\"margin:12px 0 0\"><b>10 phút làm cùng con:</b> " + e(p, "tip") + "</p>",
                    p, "appUrl", "Mở app",
                    "Bạn nhận email này vì đã bật báo cáo cho phụ huynh. Tắt ở cài đặt chế độ phụ huynh.");
            // Nhắc trung tâm chưa nạp đủ mức tối thiểu (B9). Tiêu đề không chèn tên trung tâm (người dùng nhập).
            case "min-topup-reminder" -> minTopupReminder(en, p);
            case "storage-pack-expiring" -> layout(
                    en ? "Moov App: your storage pack is about to expire" : "Moov App: gói dung lượng sắp hết hạn",
                    en ? "Hello," : "Xin chào,",
                    en ? "The storage bought for <b>" + e(p, "centerName") + "</b> is about to expire: <b>" + e(p, "packs") + "</b>. After that, the storage limit goes from "
                            + e(p, "limitNow") + " to <b>" + e(p, "limitAfter") + "</b>."
                            : "Dung lượng mua thêm của <b>" + e(p, "centerName") + "</b> sắp hết hạn: <b>" + e(p, "packs") + "</b>. Sau đó, mức lưu ảnh và audio giảm từ "
                            + e(p, "limitNow") + " còn <b>" + e(p, "limitAfter") + "</b>.",
                    p, "walletUrl", en ? "Open Wallet & billing" : "Mở Ví & Thanh toán",
                    en ? "Your files stay and students keep learning as usual, but you cannot upload more while over the limit. Packs do not renew automatically: buy a new one in Wallet & billing if you still need the space."
                            : "File đã tải vẫn còn và học sinh vẫn học bình thường, nhưng trung tâm không tải thêm được khi đang vượt mức. Gói không tự gia hạn: cần dùng tiếp thì mua gói mới ở Ví & Thanh toán.");
            // Có phụ huynh để lại thông tin ở trang giới thiệu khoá. Thư KHÔNG chứa dữ liệu của phụ huynh hay của con, chỉ link tới trang quản trị.
            case "course-inquiry" -> new Rendered(
                    en ? "New course inquiry" : "Có phụ huynh vừa để lại thông tin tư vấn",
                    paragraph(en
                            ? "A parent has just left their details to " + (Boolean.TRUE.equals(p.get("register")) ? "enrol" : "get advice") + " at <b>" + e(p, "centerName") + "</b>."
                            : "Có phụ huynh vừa " + (Boolean.TRUE.equals(p.get("register")) ? "đăng ký học" : "xin tư vấn") + " tại <b>" + e(p, "centerName") + "</b>.")
                            + paragraph(en ? "Please call them back soon: parents usually decide in the first day." : "Ba mẹ thường quyết định trong ngày đầu, nên hãy gọi lại sớm.")
                            + button(e(p, "adminUrl"), en ? "Open the list" : "Xem danh sách"));
            case "family-progress" -> familyProgress(en, p);
            // Thư gộp cho trung tâm: chỉ có số lượng và link, không có tên hay dữ liệu của học sinh.
            case "center-review-waiting" -> {
                int projects = number(p, "capstones");
                int requests = number(p, "requests");
                String body = paragraph(en ? "Waiting for you at <b>" + e(p, "centerName") + "</b>:" : "Đang chờ bạn tại <b>" + e(p, "centerName") + "</b>:")
                        + (projects > 0 ? paragraph(en ? "Graduation projects to review: <b>" + projects + "</b>" : "Dự án tốt nghiệp chờ chấm: <b>" + projects + "</b>")
                        + button(e(p, "capstonesUrl"), en ? "Review projects" : "Chấm dự án") : "")
                        + (requests > 0 ? paragraph(en ? "Certificate requests to approve: <b>" + requests + "</b>" : "Yêu cầu cấp chứng chỉ chờ duyệt: <b>" + requests + "</b>")
                        + button(e(p, "certificatesUrl"), en ? "Review requests" : "Duyệt chứng chỉ") : "");
                yield new Rendered(en ? "Work waiting for your review" : "Có việc đang chờ bạn duyệt", body);
            }
            default -> throw new IllegalArgumentException("Không có mẫu email: " + email.template());
        };
    }

    private static int number(Map<String, Object> params, String key) {
        return params.get(key) instanceof Number n ? n.intValue() : 0;
    }

    /** Một mẫu cho mọi mốc của dự án và chứng chỉ. Tiêu đề không chèn tên khoá hay trung tâm (người dùng nhập, và là header thư). */
    private static Rendered familyProgress(boolean en, Map<String, Object> p) {
        String course = "<b>" + e(p, "courseTitle") + "</b>";
        String kind = String.valueOf(p.get("kind"));
        String[] text = switch (kind) {
            case "CAPSTONE_APPROVED" -> en
                    ? new String[]{"Your child's graduation project was approved", "The teacher approved the graduation project for " + course + ".", "Open the course"}
                    : new String[]{"Dự án tốt nghiệp của bé đã được duyệt", "Giáo viên đã duyệt dự án tốt nghiệp của khoá " + course + ".", "Mở khoá học"};
            case "CAPSTONE_RETURNED" -> en
                    ? new String[]{"The graduation project needs some changes", "The teacher asked for changes to the graduation project for " + course + ". Read the comment, fix it and submit again.", "Open the course"}
                    : new String[]{"Giáo viên nhờ bé sửa dự án tốt nghiệp", "Dự án tốt nghiệp của khoá " + course + " cần sửa thêm. Xem nhận xét, sửa rồi nộp lại.", "Mở khoá học"};
            case "CERTIFICATE_ELIGIBLE" -> en
                    ? new String[]{"Your child can get a certificate", "Your child has met the conditions for " + course + ". Open parent mode, enter their full name and request the certificate.", "Request the certificate"}
                    : new String[]{"Bé đã đủ điều kiện nhận chứng chỉ", "Bé đã đạt điều kiện của khoá " + course + ". Vào chế độ phụ huynh, nhập họ tên thật của bé rồi gửi yêu cầu.", "Gửi yêu cầu"};
            case "CERTIFICATE_ISSUED" -> en
                    ? new String[]{"Your child's certificate has been issued", "The certificate for " + course + " is ready. Download it in English or Vietnamese in parent mode.", "Download the certificate"}
                    : new String[]{"Chứng chỉ của bé đã được cấp", "Chứng chỉ khoá " + course + " đã sẵn sàng. Tải bản tiếng Việt hay tiếng Anh ở chế độ phụ huynh.", "Tải chứng chỉ"};
            case "CERTIFICATE_RETURNED" -> en
                    ? new String[]{"The certificate request needs a fix", "The center sent back the request for " + course + ". See the reason in parent mode and send it again.", "See the reason"}
                    : new String[]{"Yêu cầu cấp chứng chỉ cần sửa", "Trung tâm trả lại yêu cầu của khoá " + course + ". Xem lý do ở chế độ phụ huynh rồi gửi lại.", "Xem lý do"};
            case "CERTIFICATE_REVOKED" -> en
                    ? new String[]{"A certificate was revoked", "The certificate for " + course + " was revoked. Please contact the center for details.", "Open parent mode"}
                    : new String[]{"Một chứng chỉ của bé đã bị thu hồi", "Chứng chỉ khoá " + course + " đã bị thu hồi. Ba mẹ liên hệ trung tâm để biết thêm.", "Mở chế độ phụ huynh"};
            default -> throw new IllegalArgumentException("Không có nội dung thư cho: " + kind);
        };
        return new Rendered(text[0], paragraph(en ? "Hello," : "Xin chào,") + paragraph(text[1] + " (" + e(p, "centerName") + ")") + button(e(p, "openUrl"), text[2]));
    }

    // Màu theo bộ Moov v3 (globals.css: site-navy, site-ink, site-orange, site-paper). Email chỉ dùng style nội tuyến và bảng
    // màu cố định vì ứng dụng thư không đọc CSS ngoài; không dùng ảnh (nhiều ứng dụng thư chặn ảnh mặc định).
    private static final String FONT = "font-family:'Segoe UI',Roboto,Helvetica,Arial,sans-serif";
    private static final String BUTTON = "display:inline-block;background:#f58440;color:#0b1f44;font-weight:700;font-size:16px;"
            + "padding:13px 26px;border-radius:12px;border-bottom:3px solid #c8571a;text-decoration:none";
    private static final String NOTE = "font-size:13px;line-height:1.5;color:#5b6478;margin:0";

    /** Khung chung của mọi thư: thanh tên Moov App, thẻ trắng, chân thư nói đây là thư tự động. */
    private static String frame(String inner, boolean en, boolean plain) {
        String footer = plain ? (en ? "This is an automated email. Please do not reply." : "Đây là email tự động. Vui lòng không trả lời.")
                : en ? "This is an automated email from Moov App. Please do not reply." : "Đây là email tự động từ Moov App. Vui lòng không trả lời.";
        return "<div style=\"margin:0;padding:24px 12px;background:#f2f6fb;" + FONT + "\">"
                + "<div style=\"max-width:520px;margin:0 auto;background:#ffffff;border:2px solid #e1ebf5;border-radius:16px;overflow:hidden\">"
                + (plain ? "" : "<div style=\"background:#074694;padding:18px 28px;color:#ffffff;font-size:20px;font-weight:700;letter-spacing:.2px\">Moov App</div>")
                + "<div style=\"padding:28px;color:#0f172a;font-size:16px;line-height:1.6\">" + inner + "</div>"
                + "</div>"
                + "<p style=\"max-width:520px;margin:14px auto 0;text-align:center;font-size:12px;color:#5b6478\">" + footer + "</p>"
                + "</div>";
    }

    /** Tiêu đề không nhắc Moov App: " trên Moov App", " on Moov App", " Moov App" và "Moov App " đứng riêng đều bỏ ("Mã đăng nhập Moov App: 1" thành "Mã đăng nhập: 1"). */
    private static String withoutMoov(String subject) {
        return subject.replace(" trên Moov App", "").replace(" on Moov App", "").replace(" Moov App", "").replace("Moov App ", "");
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

    private static Rendered layout(String subject, String greeting, String intro, Map<String, Object> params,
                                   String linkKey, String buttonText, String footer) {
        String html = paragraph(greeting) + paragraph(intro) + button(e(params, linkKey), buttonText)
                + "<p style=\"" + NOTE + "\">" + footer + "</p>";
        return new Rendered(subject, html);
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
    private static String activationIntro(Map<String, Object> p, boolean en) {
        Object raw = p.get("courseTitle");
        String course = raw == null ? "" : raw.toString().strip();
        String intro = en
                ? "<b>" + e(p, "centerName") + "</b> sent you a code to start the course"
                : "<b>" + e(p, "centerName") + "</b> gửi bạn mã để bắt đầu khoá học";
        if (!course.isEmpty()) {
            intro += " <b>" + e(p, "courseTitle") + "</b>";
        }
        return intro + (en ? ". Open the link below, or enter the code in the app:" : ". Hãy mở link bên dưới, hoặc nhập mã trong app:");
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
    private static Rendered minTopupReminder(boolean en, Map<String, Object> params) {
        boolean year = "YEAR".equals(String.valueOf(params.get("period")));
        boolean blocked = Boolean.TRUE.equals(params.get("blocked"));
        String period = en ? (year ? "year" : "month") : (year ? "năm" : "tháng");
        String subject = en ? "Moov App: minimum top-up not reached" : "Moov App: chưa nạp đủ mức nạp tối thiểu";
        String intro = en
                ? "<b>" + e(params, "centerName") + "</b> must top up at least " + e(params, "periodCredits")
                + " codes per " + period + ". By the due date <b>" + e(params, "deadline") + "</b> it needs "
                + e(params, "requiredCredits") + " codes in total and has topped up " + e(params, "toppedUpCredits") + "."
                : "<b>" + e(params, "centerName") + "</b> cần nạp tối thiểu " + e(params, "periodCredits")
                + " code mỗi " + period + ". Tính đến hạn <b>" + e(params, "deadline") + "</b>, trung tâm cần có "
                + e(params, "requiredCredits") + " code và đã nạp " + e(params, "toppedUpCredits") + " code.";
        String footer = blocked
                ? (en ? "The center cannot issue new codes until the minimum is reached. Students can keep learning."
                : "Trung tâm tạm thời không tạo được mã mới cho tới khi nạp đủ. Học sinh vẫn học bình thường.")
                : (en ? "If the minimum is not reached by the due date, the center cannot issue new codes. Students can keep learning."
                : "Quá hạn trên mà chưa nạp đủ, trung tâm sẽ tạm thời không tạo được mã mới. Học sinh vẫn học bình thường.");
        return layout(subject, en ? "Hello," : "Xin chào,", intro, params,
                "centerUrl", en ? "Open admin" : "Mở trang quản trị", footer);
    }

    /** Câu "còn mấy ngày" của thư {@code streak-reminder}: {@code daysLeft} là số nguyên do job đặt (số lạ thì coi như còn 1 ngày: câu gấp nhất). */
    private static String streakLeft(boolean en, Map<String, Object> params) {
        int days;
        try {
            days = Integer.parseInt(e(params, "daysLeft"));
        } catch (NumberFormatException ex) {
            days = 1;
        }
        if (days <= 1) {
            return en ? "Today is the <b>last day</b> to keep it." : "Hôm nay là <b>ngày cuối</b> để giữ chuỗi.";
        }
        return en ? "There are <b>" + days + " days</b> left to keep it." : "Còn <b>" + days + " ngày</b> để giữ chuỗi.";
    }

    /** Danh sách khoá sắp hết hạn của thư {@code course-expiring} (tên khoá do giáo viên nhập, nên mọi giá trị đều escape). */
    private static String expiryList(boolean en, Map<String, Object> params) {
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
            html.append("<li><b>").append(e(line, "courseTitle")).append("</b>: ")
                    .append(en ? "ends " + e(line, "accessEnd") + " (" + e(line, "daysLeft") + " day(s) left)"
                            : "hết hạn " + e(line, "accessEnd") + " (còn " + e(line, "daysLeft") + " ngày)")
                    .append("</li>");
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
    private static String playList(Map<String, Object> params, boolean en) {
        StringBuilder html = new StringBuilder();
        for (int i = 1; i <= 2 && params.get("play" + i + "Url") != null; i++) {
            String title = params.get("play" + i + "Title") == null ? (en ? "Open the project" : "Mở sản phẩm") : e(params, "play" + i + "Title");
            html.append("<li><a href=\"").append(e(params, "play" + i + "Url")).append("\" style=\"color:#0b4aa0\">").append(title).append("</a></li>");
        }
        String days = params.get("playDays") == null ? "30" : e(params, "playDays");
        return html.isEmpty() ? "" : "<p style=\"margin:12px 0 4px\"><b>" + (en ? "Try your child's project (play only, link valid for " + days + " days):" : "Chơi thử sản phẩm của con (chỉ chơi, link dùng được " + days + " ngày):") + "</b></p><ul>" + html + "</ul>";
    }

    /** Phần tóm tắt AI của Parent Pulse (pilot): chỉ có khi job đã gọi AI thành công và đặt {@code aiSummary}; thiếu thì thư giữ mẫu cũ. */
    private static String aiPulseBox(Map<String, Object> params, boolean en) {
        Object summary = params.get("aiSummary");
        if (summary == null || summary.toString().isBlank()) {
            return "";
        }
        StringBuilder html = new StringBuilder("<div style=\"margin:16px 0 0;padding:14px 16px;background:#f2f6fb;border-radius:12px\">")
                .append("<p style=\"margin:0 0 8px\"><b>").append(en ? "This period at a glance:" : "Tóm tắt kỳ này:").append("</b></p>")
                .append("<p style=\"margin:0\">").append(e(params, "aiSummary").replace("\n", "<br>")).append("</p>");
        appendPulseItems(html, params, "aiStrength", 3, en ? "What went well" : "Điểm tốt");
        appendPulseItems(html, params, "aiNext", 2, en ? "Suggested next steps" : "Bước tiếp theo");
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
    private static String price(Map<String, Object> params, boolean en) {
        if (params.get("price") != null) {
            return e(params, "price");
        }
        return e(params, "amountVnd") + (en ? " VND" : " đồng");
    }

    /** Số giờ hay ngày còn hiệu lực của link. Thư xếp hàng trước khi có tham số này thì dùng {@code fallback} (đúng bằng hạn của link lúc đó). */
    private static String count(Map<String, Object> params, String key, int fallback) {
        return params.get(key) instanceof Number number ? String.valueOf(number.intValue()) : String.valueOf(fallback);
    }

    private static String e(Map<String, Object> params, String key) {
        Object value = params.get(key);
        if (value == null) {
            throw new IllegalArgumentException("Thiếu tham số email: " + key);
        }
        return HtmlUtils.htmlEscape(value.toString());
    }
}
