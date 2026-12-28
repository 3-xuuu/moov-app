package com.moovpark.moovapp.shared.text;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UiTextsTest {

    private static final Pattern PARAM = Pattern.compile("\\{([A-Za-z0-9_]+)}");

    @Test
    void thePatternAndTheListNameTheSameLanguages() {
        assertThat(UiLanguages.PATTERN.split("\\|")).containsExactlyElementsOf(UiLanguages.SUPPORTED);
    }

    @Test
    void anUnknownLanguageIsVietnameseAndANewOneReadsEnglishWhereOnlyTwoExist() {
        assertThat(UiLanguages.normalize(null)).isEqualTo("vi");
        assertThat(UiLanguages.normalize("th")).isEqualTo("vi");
        assertThat(UiLanguages.normalize("zh")).isEqualTo("zh");
        assertThat(UiLanguages.viOrEn(null)).isEqualTo("vi");
        assertThat(UiLanguages.viOrEn("th")).isEqualTo("vi");
        assertThat(UiLanguages.viOrEn("vi")).isEqualTo("vi");
        for (String other : new String[]{"en", "zh", "fr", "es", "id"}) {
            assertThat(UiLanguages.viOrEn(other)).isEqualTo("en");
        }
    }

    @Test
    void everyLanguageHasEveryKey() {
        assertThat(UiTexts.all("vi")).isNotEmpty();
        for (String language : UiLanguages.SUPPORTED) {
            assertThat(baseKeys(language)).as(language).isEqualTo(baseKeys("en"));
            assertThat(UiTexts.all(language).values()).noneMatch(String::isBlank);
        }
    }

    /** Bản dịch không được bịa khoá hay tham số: tham số lạ làm việc gửi thư ném lỗi. */
    @Test
    void noLanguageUsesAKeyOrAParameterEnglishDoesNotHave() {
        Map<String, Set<String>> english = UiTexts.all("en").entrySet().stream()
                .collect(Collectors.toMap(e -> base(e.getKey()), e -> params(e.getValue()), (a, b) -> java.util.stream.Stream.concat(a.stream(), b.stream()).collect(Collectors.toSet())));
        for (String language : UiLanguages.SUPPORTED) {
            UiTexts.all(language).forEach((key, value) -> {
                assertThat(english).as("%s %s", language, key).containsKey(base(key));
                assertThat(english.get(base(key))).as("%s %s", language, key).containsAll(params(value));
            });
        }
    }

    @Test
    void parametersAreReplacedOnceAndMustAllBeThere() {
        UiTexts en = UiTexts.of("en");
        assertThat(en.get("cert.issuer", "center", "{date} $1 \\x")).isEqualTo("Issued by: {date} $1 \\x");
        assertThatThrownBy(() -> en.get("cert.issuer")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> en.get("no.such.key")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void countsPickTheFormOfTheLanguage() {
        assertThat(UiTexts.of("en").plural("card.validFor", 1, Map.of("months", 1))).isEqualTo(UiTexts.all("en").get("card.validFor.one").replace("{months}", "1"));
        assertThat(UiTexts.of("en").plural("card.validFor", 2, Map.of("months", 2))).isEqualTo(UiTexts.all("en").get("card.validFor.other").replace("{months}", "2"));
        assertThat(UiTexts.of("vi").plural("card.validFor", 1, Map.of("months", 1))).isEqualTo(UiTexts.all("vi").get("card.validFor.other").replace("{months}", "1"));
    }

    @Test
    void aKeyWithoutATranslationIsWholeEnglishIncludingItsDate() {
        for (String language : new String[]{"zh", "fr", "es", "id"}) {
            if (UiTexts.all(language).containsKey("cert.title")) {
                continue;
            }
            UiTexts texts = UiTexts.of(language);
            assertThat(texts.get("cert.title")).isEqualTo(UiTexts.of("en").get("cert.title"));
            assertThat(texts.date("date.medium").format(LocalDate.of(2026, 12, 5))).isEqualTo("Dec 5, 2026");
        }
    }

    private static Set<String> baseKeys(String language) {
        return UiTexts.all(language).keySet().stream().map(UiTextsTest::base).collect(Collectors.toSet());
    }

    private static String base(String key) {
        return key.replaceAll("\\.(one|other)$", "");
    }

    private static Set<String> params(String value) {
        Matcher matcher = PARAM.matcher(value);
        Set<String> found = new java.util.HashSet<>();
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }
}
