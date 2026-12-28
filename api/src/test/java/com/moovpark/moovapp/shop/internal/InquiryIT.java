package com.moovpark.moovapp.shop.internal;

import com.moovpark.moovapp.testsupport.StaffNoticeRows;
import com.moovpark.moovapp.testsupport.StaffFixtures;
import com.moovpark.moovapp.testsupport.TestDb;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đăng ký tư vấn từ trang giới thiệu khoá (V123): không đăng nhập, dữ liệu mã hoá, chỉ OWNER của đúng trung tâm đọc, thư báo không chứa dữ liệu của phụ huynh. */
@SpringBootTest
@AutoConfigureMockMvc
class InquiryIT {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PasswordEncoder encoder;

    StaffFixtures staff;
    UUID centerA;
    Cookie ownerA;
    Cookie ownerB;

    @BeforeEach
    void setUp() throws Exception {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
        jdbc.update("DELETE FROM rate_limits");
        staff = new StaffFixtures(mvc, jdbc, encoder);
        centerA = staff.createCenter("center-a");
        UUID centerB = staff.createCenter("center-b");
        UUID a = staff.createStaff("owner-a@example.com", "NONE");
        UUID b = staff.createStaff("owner-b@example.com", "NONE");
        staff.addMember(centerA, a, "OWNER", "ACTIVE");
        staff.addMember(centerB, b, "OWNER", "ACTIVE");
        ownerA = staff.login("owner-a@example.com");
        ownerB = staff.login("owner-b@example.com");
    }

    @AfterEach
    void cleanUp() {
        TestDb.resetStaffAndCenters(jdbc);
        jdbc.update("DELETE FROM email_outbox");
    }

    ResultActions send(String slug, String phone, String parent) throws Exception {
        String body = """
                {"courseKey":"scratch-3","kind":"CONSULT","parentName":"%s","phone":"%s","childName":"Bé An","childAge":9}""".formatted(parent, phone);
        return mvc.perform(post("/api/public/shop/centers/" + slug + "/inquiries").header("Origin", StaffFixtures.ORIGIN).header("X-Forwarded-Host", "app.moovpark.com")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void theOwnerGetsOneGroupedNoticeForNewInquiries() throws Exception {
        send("center-a", "0901234567", "Phụ huynh Một");
        send("center-a", "0907654321", "Phụ huynh Hai");
        assertThat(StaffNoticeRows.of(jdbc, "INQUIRY_NEW")).singleElement().satisfies(row -> {
            assertThat(row).containsEntry("email", "owner-a@example.com").containsEntry("count", 2).containsEntry("owner_only", true);
            assertThat(row.get("params")).hasToString("{}");
        });
    }

    @Test
    void aParentLeavesDetailsAndOnlyTheOwnerOfThatCenterReadsThem() throws Exception {
        send("center-a", "+84 912 345 678", "Nguyễn Thị Hoa").andExpect(status().isNoContent());

        // Mã hoá ở DB, không có bản rõ.
        String stored = jdbc.queryForObject("SELECT encode(phone_enc, 'escape') FROM course_inquiries", String.class);
        assertThat(stored).doesNotContain("912345678");
        // Thư báo chủ trung tâm không mang dữ liệu của phụ huynh.
        String payload = jdbc.queryForObject("SELECT payload::text FROM email_outbox WHERE template = 'course-inquiry'", String.class);
        assertThat(payload).doesNotContain("Hoa").doesNotContain("912").doesNotContain("Bé An");

        mvc.perform(get("/api/admin/shop/inquiries").header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(ownerA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].phone").value("0912345678")).andExpect(jsonPath("$.items[0].parentName").value("Nguyễn Thị Hoa"));
        // Trung tâm B không thấy, và không đổi được trạng thái dòng của A.
        mvc.perform(get("/api/admin/shop/inquiries").header("X-Forwarded-Host", "center-b.app.moovpark.com").cookie(ownerB)).andExpect(jsonPath("$.total").value(0));
        UUID id = jdbc.queryForObject("SELECT id FROM course_inquiries", UUID.class);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/shop/inquiries/" + id + "/status").header("Origin", StaffFixtures.ORIGIN)
                .header("X-Forwarded-Host", "center-b.app.moovpark.com").cookie(ownerB).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void badInputIsRejectedBeforeAnythingIsStored() throws Exception {
        send("center-a", "12345", "Hoa").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PHONE_INVALID"));
        send("center-a", "0912345678", "Gọi 0987654321").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PARENT_NAME_INVALID"));
        send("khong-co", "0912345678", "Hoa").andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_inquiries", Integer.class)).isZero();
    }

    @Test
    void thePhoneIsLimitedPerDay() throws Exception {
        for (int i = 0; i < 3; i++) {
            send("center-a", "0912345678", "Hoa").andExpect(status().isNoContent());
        }
        send("center-a", "0912345678", "Hoa").andExpect(status().isTooManyRequests());
    }

    ResultActions sendFields(String fields) throws Exception {
        String body = """
                {"courseKey":"scratch-3","kind":"CONSULT","parentName":"Hoa","childAge":9%s}""".formatted(fields.isEmpty() ? "" : "," + fields);
        return mvc.perform(post("/api/public/shop/centers/center-a/inquiries").header("Origin", StaffFixtures.ORIGIN).header("X-Forwarded-Host", "app.moovpark.com")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions inbox() throws Exception {
        return mvc.perform(get("/api/admin/shop/inquiries").header("X-Forwarded-Host", "center-a.app.moovpark.com").cookie(ownerA)).andExpect(status().isOk());
    }

    @Test
    void emailAloneIsEnoughAndIsStoredEncrypted() throws Exception {
        sendFields("\"email\":\" Marie@Example.FR \",\"phone\":\"  \",\"childName\":\"\",\"country\":\"FR\",\"locale\":\"fr\"").andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT encode(email_enc, 'escape') FROM course_inquiries", String.class)).doesNotContainIgnoringCase("marie");
        assertThat(jdbc.queryForObject("SELECT payload::text FROM email_outbox WHERE template = 'course-inquiry'", String.class)).doesNotContainIgnoringCase("marie").doesNotContain("Hoa");
        inbox().andExpect(jsonPath("$.items[0].email").value("marie@example.fr")).andExpect(jsonPath("$.items[0].phone").isEmpty())
                .andExpect(jsonPath("$.items[0].childName").isEmpty()).andExpect(jsonPath("$.items[0].country").value("FR")).andExpect(jsonPath("$.items[0].locale").value("fr"));
    }

    @Test
    void aForeignPhoneAloneIsEnough() throws Exception {
        sendFields("\"phone\":\"00 33 6.12-34 (56) 78\"").andExpect(status().isNoContent());

        inbox().andExpect(jsonPath("$.items[0].phone").value("+33612345678")).andExpect(jsonPath("$.items[0].email").isEmpty())
                .andExpect(jsonPath("$.items[0].country").isEmpty()).andExpect(jsonPath("$.items[0].locale").isEmpty());
    }

    @Test
    void phoneAndEmailAreBothKept() throws Exception {
        sendFields("\"phone\":\"+6591234567\",\"email\":\"a@example.com\",\"childName\":\"An\"").andExpect(status().isNoContent());

        inbox().andExpect(jsonPath("$.items[0].phone").value("+6591234567")).andExpect(jsonPath("$.items[0].email").value("a@example.com"))
                .andExpect(jsonPath("$.items[0].childName").value("An"));
    }

    @Test
    void missingOrBadContactCountryAndLocaleAreRejected() throws Exception {
        String[][] cases = {
                {"", "INQUIRY_CONTACT_REQUIRED"},
                {"\"phone\":\" \",\"email\":\"\"", "INQUIRY_CONTACT_REQUIRED"},
                {"\"email\":\"khong-phai-email\"", "INQUIRY_EMAIL_INVALID"},
                {"\"phone\":\"+0612345678\"", "PHONE_INVALID"},
                {"\"phone\":\"+1234567\"", "PHONE_INVALID"},
                {"\"phone\":\"+1234567890123456\"", "PHONE_INVALID"},
                {"\"phone\":\"+84 0912 345 678\"", "PHONE_INVALID"},
                {"\"phone\":\"0612345678\",\"email\":\"a@example.com\"", "PHONE_INVALID"},
                {"\"email\":\"a@example.com\",\"country\":\"ZZ\"", "VALIDATION_FAILED"},
                {"\"email\":\"a@example.com\",\"country\":\"fr\"", "VALIDATION_FAILED"},
                {"\"email\":\"a@example.com\",\"locale\":\"de\"", "VALIDATION_FAILED"}};
        for (String[] c : cases) {
            sendFields(c[0]).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(c[1]));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM course_inquiries", Integer.class)).isZero();
    }

    @Test
    void thePlus84FormSharesTheDailyLimitOfTheZeroForm() throws Exception {
        send("center-a", "0912345678", "Hoa").andExpect(status().isNoContent());
        send("center-a", "+84912345678", "Hoa").andExpect(status().isNoContent());
        send("center-a", "84912345678", "Hoa").andExpect(status().isNoContent());
        send("center-a", "0084 912 345 678", "Hoa").andExpect(status().isTooManyRequests());
    }

    @Test
    void theEmailIsLimitedPerDay() throws Exception {
        for (int i = 0; i < 3; i++) {
            sendFields("\"email\":\"a@example.com\"").andExpect(status().isNoContent());
        }
        sendFields("\"email\":\"A@Example.com\"").andExpect(status().isTooManyRequests());
    }
}
