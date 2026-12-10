package com.moovpark.moovapp.payment.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Phần thuần của K11: đọc thân webhook SePay, Casso và tìm mã đơn trong nội dung chuyển khoản. */
class BankFeedParserTest {

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode body(String text) throws Exception {
        return json.readTree(text);
    }

    @Test
    void orderRefSurvivesCaseSpacesAndPunctuationButNotLookalikeAlphabets() {
        assertThat(BankFeedParser.orderRef("MOOVAB23CD")).contains("AB23CD");
        assertThat(BankFeedParser.orderRef("nguyen van a chuyen tien moov ab23cd cam on")).contains("AB23CD");
        assertThat(BankFeedParser.orderRef("MOOV-ab 23-cd")).contains("AB23CD");
        assertThat(BankFeedParser.orderRef("FT24 MOOV3KQ7ZP.")).contains("3KQ7ZP");
        // 0, 1, I, O không có trong bảng chữ của mã đơn.
        assertThat(BankFeedParser.orderRef("MOOVA0B1CD")).isEmpty();
        assertThat(BankFeedParser.orderRef("MOOVABC")).isEmpty();
        assertThat(BankFeedParser.orderRef("khong co ma")).isEmpty();
        assertThat(BankFeedParser.orderRef(null)).isEqualTo(Optional.empty());
    }

    @Test
    void sepayReadsOneTransactionAndOnlyMoneyIn() throws Exception {
        List<BankFeedParser.Tx> in = BankFeedParser.sepay(body("{\"id\":92704,\"transferType\":\"in\",\"transferAmount\":599000,\"content\":\"MOOVAB23CD\",\"accountNumber\":\"0123456789\"}"));
        assertThat(in).containsExactly(new BankFeedParser.Tx("92704", 599_000, true, "MOOVAB23CD", "0123456789"));
        assertThat(BankFeedParser.sepay(body("{\"id\":1,\"transferType\":\"out\",\"transferAmount\":5}")).getFirst().incoming()).isFalse();
        // Thiếu content thì dùng description; số có phần lẻ, âm hay không phải số là không phải tiền.
        assertThat(BankFeedParser.sepay(body("{\"id\":2,\"transferType\":\"in\",\"transferAmount\":5,\"description\":\"d\"}")).getFirst().content()).isEqualTo("d");
        assertThat(BankFeedParser.sepay(body("{\"id\":3,\"transferType\":\"in\",\"transferAmount\":1.5}")).getFirst().incoming()).isFalse();
        assertThat(BankFeedParser.sepay(body("{\"id\":4,\"transferType\":\"in\",\"transferAmount\":-5}")).getFirst().incoming()).isFalse();
        assertThat(BankFeedParser.sepay(body("{\"id\":5,\"transferType\":\"in\",\"transferAmount\":\"5\"}")).getFirst().incoming()).isFalse();
    }

    @Test
    void junkIsDroppedNotThrown() throws Exception {
        assertThat(BankFeedParser.sepay(null)).isEmpty();
        assertThat(BankFeedParser.sepay(body("[]"))).isEmpty();
        assertThat(BankFeedParser.sepay(body("{\"transferType\":\"in\",\"transferAmount\":5}"))).isEmpty(); // thiếu id
        assertThat(BankFeedParser.sepay(body("{\"id\":{\"a\":1},\"transferType\":\"in\"}"))).isEmpty();
        assertThat(BankFeedParser.sepay(body("{\"id\":\"" + "x".repeat(65) + "\",\"transferType\":\"in\",\"transferAmount\":5}"))).isEmpty();
        assertThat(BankFeedParser.casso(body("{}"))).isEmpty();
        assertThat(BankFeedParser.casso(body("{\"data\":\"x\"}"))).isEmpty();
        assertThat(BankFeedParser.casso(body("{\"data\":[1,null,{\"id\":1,\"amount\":5}]}"))).hasSize(1);
        // Nội dung dài bị cắt.
        assertThat(BankFeedParser.sepay(body("{\"id\":6,\"transferType\":\"in\",\"transferAmount\":5,\"content\":\"" + "a".repeat(900) + "\"}")).getFirst().content()).hasSize(400);
    }

    @Test
    void cassoReadsObjectAndArrayShapesAndTreatsNegativeAmountAsMoneyOut() throws Exception {
        BankFeedParser.Tx one = BankFeedParser.casso(body("{\"error\":0,\"data\":{\"id\":7,\"amount\":599000,\"description\":\"MOOVAB23CD\",\"accountNumber\":\"0123456789\"}}")).getFirst();
        assertThat(one).isEqualTo(new BankFeedParser.Tx("7", 599_000, true, "MOOVAB23CD", "0123456789"));
        List<BankFeedParser.Tx> many = BankFeedParser.casso(body("{\"error\":0,\"data\":[{\"id\":8,\"amount\":-100,\"description\":\"x\"},{\"id\":9,\"amount\":200,\"description\":\"y\"}]}"));
        assertThat(many).extracting(BankFeedParser.Tx::incoming).containsExactly(false, true);
        assertThat(many).extracting(BankFeedParser.Tx::amountVnd).containsExactly(100L, 200L);
        assertThat(many.get(1).accountNumber()).isNull();
    }
}
