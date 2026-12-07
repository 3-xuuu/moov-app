package com.moovpark.moovapp.workshop.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Quét chữ trước khi xuất bản app của em (E1): chặn liên hệ ra ngoài, không báo nhầm nhãn emoji hay "Thắng/Thua". */
class AppTextsTest {

    private final ObjectMapper json = new ObjectMapper();

    private AppTexts.Violation check(String label, String blockText) throws Exception {
        JsonNode design = json.readTree("{\"components\":[{\"id\":\"Label1\",\"type\":\"Label\",\"parent\":null,\"props\":{\"Text\":" + json.writeValueAsString(label) + "}}]}");
        JsonNode blocks = json.readTree("[{\"type\":\"event\",\"component\":\"Screen1\",\"event\":\"Initialize\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":{\"type\":\"text\",\"value\":"
                + json.writeValueAsString(blockText) + "}}]}]");
        return AppTexts.firstViolation(design, blocks);
    }

    @Test
    void ordinaryKidTextPasses() throws Exception {
        assertThat(check("Điểm: 10", "Giỏi lắm!")).isNull();
        assertThat(check("🎉", "")).isNull();
        assertThat(check("", "   ")).isNull();
        assertThat(check("Thắng/Thua", "1/2 bánh")).isNull();
        assertThat(check("Em 8 tuổi, lớp 3", "Tôi thích 12 con mèo")).isNull();
    }

    @Test
    void phoneEmailAndLinksAreRejectedInComponentsAndInTextBlocks() throws Exception {
        assertThat(check("Gọi 0901234567", "ok")).isNotNull().extracting(AppTexts.Violation::where).isEqualTo("Label1.Text");
        assertThat(check("0901 234 567", "ok")).isNotNull();
        assertThat(check("ok", "kết bạn: be@example.com")).isNotNull().extracting(AppTexts.Violation::where).isEqualTo("khối chữ");
        assertThat(check("ok", "https://zalo.me/abc")).isNotNull();
        assertThat(check("ok", "bit.ly/xyz")).isNotNull();
        // đuôi tên miền lạ ngay trước dấu "/" vẫn là đường dẫn
        assertThat(check("ok", "discord.gg/abc")).isNotNull();
        assertThat(check("ok", "vào foo.ru/x nhé")).isNotNull();
        assertThat(check("ok", "a.b.example.xx\\path")).isNotNull();
        assertThat(check("ok", "０９０１２３４５６７８")).isNotNull();
    }

    @Test
    void aTextBlockHoldingOnlyAMediaUuidIsNotAPhoneNumber() throws Exception {
        assertThat(check("ok", "12345678-1234-1234-1234-123456789012")).isNull();
        assertThat(check("ok", "gọi 12345678-1234-1234-1234-123456789012 nhé")).isNotNull();
    }

    @Test
    void ordinaryIdsAndMediaUuidsAreNotScanned() throws Exception {
        JsonNode design = json.readTree("{\"components\":[{\"id\":\"Image1\",\"type\":\"Image\",\"parent\":null,\"props\":{\"Picture\":\"12345678-1234-1234-1234-123456789012\"}}]}");
        assertThat(AppTexts.firstViolation(design, json.readTree("[]"))).isNull();
    }

    private AppTexts.Violation blocksOnly(String blocks) throws Exception {
        JsonNode design = json.readTree("{\"components\":[]}");
        return AppTexts.firstViolation(design, json.readTree(blocks));
    }

    @Test
    void invisibleFormatCharactersCannotHideAContact() throws Exception {
        assertThat(check("0901\u200b234\u200b567", "ok")).isNotNull();
        assertThat(check("ok", "bit.\u200bly/xyz")).isNotNull();
        assertThat(check("ok", "example\u2060.com")).isNotNull();
        // Emoji ghép bằng ZWJ vẫn qua.
        assertThat(check("\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67", "ok")).isNull();
    }

    @Test
    void aPhoneNumberBuiltFromNumberBlocksOrJoinedConstantsIsRejected() throws Exception {
        String wrap = "[{\"type\":\"event\",\"component\":\"Screen1\",\"event\":\"Initialize\",\"body\":[{\"type\":\"set_prop\",\"component\":\"Label1\",\"prop\":\"Text\",\"value\":%s}]}]";
        assertThat(blocksOnly(wrap.formatted("{\"type\":\"num\",\"value\":901234567}"))).isNotNull().extracting(AppTexts.Violation::where).isEqualTo("khối số");
        assertThat(blocksOnly(wrap.formatted("{\"type\":\"num\",\"value\":42}"))).isNull();
        assertThat(blocksOnly(wrap.formatted("{\"type\":\"join\",\"parts\":[{\"type\":\"text\",\"value\":\"090\"},{\"type\":\"text\",\"value\":\"1234567\"}]}")))
                .isNotNull().extracting(AppTexts.Violation::where).isEqualTo("khối nối chữ");
        assertThat(blocksOnly(wrap.formatted("{\"type\":\"join\",\"parts\":[{\"type\":\"text\",\"value\":\"Điểm: \"},{\"type\":\"num\",\"value\":10}]}"))).isNull();
        // Phần không hằng (biến) cắt đoạn: "090" + biến + "1234567" không ghép thành số điện thoại được quét.
        assertThat(blocksOnly(wrap.formatted("{\"type\":\"join\",\"parts\":[{\"type\":\"text\",\"value\":\"090\"},{\"type\":\"get_var\",\"name\":\"x\"},{\"type\":\"text\",\"value\":\"1234567\"}]}"))).isNull();
    }
}
