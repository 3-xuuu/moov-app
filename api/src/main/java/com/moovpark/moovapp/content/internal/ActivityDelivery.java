package com.moovpark.moovapp.content.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.moovpark.moovapp.content.internal.activity.ActivityContent;
import com.moovpark.moovapp.content.internal.activity.ActivityTokens;
import com.moovpark.moovapp.content.internal.activity.Block;
import com.moovpark.moovapp.content.WritingRubrics;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Dựng dữ liệu bài cho HỌC SINH (AGENTS.md, quy tắc 6: không lộ đáp án). Mỗi loại có một hàm riêng, viết rõ từng trường được
 * gửi đi: thêm trường mới vào nội dung bài không tự lộ ra học sinh, vì ở đây phải chủ động thêm.
 *
 * <p>Bỏ đáp án ({@code correct}, {@code answers}, {@code answer}, {@code tolerance}) và lời giải ({@code explanation}, chỉ trả
 * sau khi nộp). ORDER và vế phải của MATCH được xáo ở đây, mỗi lần phát một thứ tự khác. Ảnh và audio đổi từ id sang URL ký.</p>
 */
@Component
public class ActivityDelivery {

    /** Một bài tập lấy từ bản xuất bản (CÓ đáp án): đầu vào của {@link #deliver(UUID, List)}. */
    public record Source(UUID versionId, UUID id, String type, String title, int points, ActivityContent content) {
    }

    /** Bài tập đã dựng cho học sinh: {@code content} đã bỏ đáp án. */
    public record Delivered(UUID id, String type, String title, int points, JsonNode content) {
    }

    /**
     * Đọc to (K8): khoá này đọc to (snapshot {@code readAloud}). Mỗi khối chữ của đề được gắn {@code speak} (web hiện nút loa khi có cả {@code audioUrl}), {@code lang} (ngôn ngữ
     * chữ), {@code audioUrl} (đường phát ổn định {@link #AUDIO_PATH}, khi đã dựng audio) và {@code autoplay} (tự đọc khi mở bài).
     *
     * @param language ngôn ngữ của chữ đang phát (khoá tra audio gồm ngôn ngữ); @param autoplay setting {@code read_aloud.autoplay_enabled}
     * @param baseLanguage ngôn ngữ gốc của khoá; @param fallbackActivities bài CHƯA có bản dịch sang {@code language}: em thấy chữ gốc nên khối của bài đó mang {@code baseLanguage}
     *                     (giọng và audio của chữ gốc), không phải {@code language}
     */
    public record ReadAloud(String language, boolean autoplay, String baseLanguage, java.util.Set<UUID> fallbackActivities) {

        public ReadAloud(String language, boolean autoplay) {
            this(language, autoplay, language, java.util.Set.of());
        }

        /** Ngôn ngữ thật của chữ trong bài {@code activityId}. */
        String languageOf(UUID activityId) {
            return fallbackActivities.contains(activityId) ? baseLanguage : language;
        }
    }

    /** Đường phát audio đọc to: THEO ID, không phải URL ký (hết hạn 1 giờ nên không cache offline được); service worker giữ đường này cho em học offline. */
    public static final String AUDIO_PATH = "/api/public/read-aloud/";

    private final ObjectMapper mapper;
    private final MediaUrls mediaUrls;
    private final ActivityTokens tokens;
    private final ReadAloudService readAloudAudio;

    ActivityDelivery(ObjectMapper mapper, MediaUrls mediaUrls, ActivityTokens tokens, ReadAloudService readAloudAudio) {
        this.mapper = mapper;
        this.mediaUrls = mediaUrls;
        this.tokens = tokens;
        this.readAloudAudio = readAloudAudio;
    }

    private static final Duration LISTENING_URL_MARGIN = Duration.ofMinutes(10);

    /** Cả bài học: một câu SELECT lấy URL ký của mọi media trong bài. */
    public List<Delivered> deliver(UUID centerId, List<Source> sources) {
        return deliver(centerId, sources, null);
    }

    /** Như {@link #deliver(UUID, List)}, kèm đọc to khi {@code readAloud} khác null (thêm MỘT câu SELECT tra audio cho cả bài học, hai câu nếu có bài chưa dịch). Giọng mẫu của câu luyện nói gắn dù {@code readAloud} null hay không ({@link #attachSentenceVoices}). */
    public List<Delivered> deliver(UUID centerId, List<Source> sources, ReadAloud readAloud) {
        return deliver(centerId, sources, readAloud, null);
    }

    /**
     * Đề thi: như {@link #deliver(UUID, List, ReadAloud)}, riêng file bài nghe sống đủ tới hết lần thi ({@code examTimeLeft} cộng {@link #LISTENING_URL_MARGIN}, không ngắn hơn hạn
     * thường). Đề dài tới 300 phút mà URL ký thường chỉ sống 1 giờ, trong khi màn thi giữ URL nhận lúc mở đề. Media khác giữ hạn thường. {@code examTimeLeft} null là bài học.
     */
    public List<Delivered> deliver(UUID centerId, List<Source> sources, ReadAloud readAloud, Duration examTimeLeft) {
        java.util.Set<UUID> mediaIds = new java.util.LinkedHashSet<>();
        sources.forEach(source -> source.content().mediaRefs().forEach(ref -> mediaIds.add(ref.id())));
        java.util.Map<UUID, String> urls = mediaUrls.signed(centerId, mediaIds);
        if (examTimeLeft != null && examTimeLeft.plus(LISTENING_URL_MARGIN).compareTo(MediaService.URL_TTL) > 0) {
            List<UUID> listening = sources.stream().map(Source::content)
                    .flatMap(content -> content instanceof ActivityContent.Listening l && l.audioMediaId() != null ? java.util.stream.Stream.of(l.audioMediaId()) : java.util.stream.Stream.empty())
                    .toList();
            urls.putAll(mediaUrls.signed(centerId, listening, examTimeLeft.plus(LISTENING_URL_MARGIN)));
        }
        List<Delivered> delivered = sources.stream().map(source -> new Delivered(source.id(), source.type(), source.title(), source.points(),
                deliver(source.content(), urls::get, (purpose, itemId) -> tokens.token(purpose, source.versionId(), source.id(), itemId)))).toList();
        attachSentenceVoices(centerId, delivered);
        if (readAloud != null) {
            attachReadAloud(centerId, delivered, readAloud);
        }
        return delivered;
    }

    /**
     * Câu luyện nói không có file giáo viên: gắn {@code voiceUrl} khi trung tâm chủ khoá đã có audio tiếng Anh của đúng chữ em thấy. Audio đã có thì dùng, không theo công tắc đọc to của khoá,
     * kể cả trong đề thi và bản xem trước. Tối đa MỘT câu SELECT cho cả bài học; không có câu cần tra thì không SELECT.
     */
    private void attachSentenceVoices(UUID centerId, List<Delivered> delivered) {
        java.util.Map<ObjectNode, String> hashes = new java.util.IdentityHashMap<>();
        for (Delivered activity : delivered) {
            if (!"SPEAKING".equals(activity.type())) {
                continue;
            }
            for (JsonNode sentence : activity.content().path("sentences")) {
                String plain = ReadAloudText.plain(sentence.path("text").asText());
                if (!sentence.has("audioUrl") && !plain.isEmpty() && sentence instanceof ObjectNode node) {
                    hashes.put(node, ReadAloudText.hash(plain));
                }
            }
        }
        if (hashes.isEmpty()) {
            return;
        }
        java.util.Map<String, UUID> audio = readAloudAudio.audioIds(centerId, ReadAloudText.SENTENCE_LANGUAGE, hashes.values());
        hashes.forEach((node, hash) -> {
            UUID id = audio.get(hash);
            if (id != null) {
                node.put("voiceUrl", AUDIO_PATH + id);
            }
        });
    }

    /** Một đoạn chữ đã dựng cho em cần gắn cờ đọc to: nơi gắn, chữ thuần, ngôn ngữ của chữ. */
    private record Spoken(ObjectNode node, String plain, String language) {
    }

    /** Gắn cờ đọc to và audio vào các khối chữ đã dựng (JSON của học sinh, không đụng nội dung gốc). Cùng quy tắc chọn khối và băm với job dựng ({@link ReadAloudText}). */
    private void attachReadAloud(UUID centerId, List<Delivered> delivered, ReadAloud readAloud) {
        List<Spoken> spoken = new ArrayList<>();
        for (Delivered activity : delivered) {
            String language = readAloud.languageOf(activity.id());
            for (ReadAloudText.Speakable speakable : ReadAloudText.speakables(activity.type(), activity.content())) {
                String plain = ReadAloudText.plain(speakable.text());
                if (!plain.isEmpty() && speakable.node() instanceof ObjectNode node) {
                    spoken.add(new Spoken(node, plain, language));
                }
            }
        }
        attach(centerId, spoken, readAloud.autoplay());
    }

    /**
     * Lời mở đầu của khoá (Nhóm 13): gắn cờ đọc to vào các khung {@code {say, ...}} đã dựng, cùng quy tắc với bài ({@code readAloud.language()} là ngôn ngữ của chữ trong các khung).
     */
    public void attachIntroReadAloud(UUID centerId, List<ObjectNode> frames, ReadAloud readAloud) {
        List<Spoken> spoken = new ArrayList<>();
        for (ObjectNode frame : frames) {
            String plain = ReadAloudText.plain(frame.path("say").asText());
            if (!plain.isEmpty()) {
                spoken.add(new Spoken(frame, plain, readAloud.language()));
            }
        }
        attach(centerId, spoken, readAloud.autoplay());
    }

    private void attach(UUID centerId, List<Spoken> spoken, boolean autoplay) {
        if (spoken.isEmpty()) {
            return;
        }
        // Khoá tra audio gồm ngôn ngữ: tối đa hai ngôn ngữ trong một bài học (ngôn ngữ em chọn và ngôn ngữ gốc cho bài chưa dịch), mỗi ngôn ngữ một câu SELECT.
        java.util.Map<String, java.util.Map<String, UUID>> audio = new java.util.HashMap<>();
        for (String language : spoken.stream().map(Spoken::language).collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new))) {
            if (ReadAloudText.validLanguage(language)) {
                List<String> forLanguage = spoken.stream().filter(item -> language.equals(item.language())).map(item -> ReadAloudText.hash(item.plain())).toList();
                audio.put(language, readAloudAudio.audioIds(centerId, language, forLanguage));
            }
        }
        for (Spoken item : spoken) {
            ObjectNode node = item.node();
            node.put("speak", true);
            if (item.language() != null) {
                node.put("lang", item.language());
            }
            UUID id = audio.getOrDefault(item.language(), java.util.Map.of()).get(ReadAloudText.hash(item.plain()));
            if (id != null) {
                node.put("audioUrl", AUDIO_PATH + id);
            }
            if (autoplay) {
                node.put("autoplay", true);
            }
        }
    }

    /** URL ký của các media thuộc {@code centerId}; id không có thì vắng (sổ tay từ vựng, B14). */
    public java.util.Map<UUID, String> signedUrls(UUID centerId, java.util.Collection<UUID> mediaIds) {
        return mediaUrls.signed(centerId, mediaIds);
    }

    /** @param urlOf URL ký theo id media; id không có thì {@code null} (media đã bị gỡ khỏi trung tâm) */
    JsonNode deliver(ActivityContent content, Function<UUID, String> urlOf, BiFunction<String, String, String> tokenOf) {
        ObjectNode out = mapper.createObjectNode();
        switch (content) {
            case ActivityContent.Page page -> {
                out.set("blocks", blocks(page.blocks(), urlOf));
                if (page.phase() != null) {
                    out.put("phase", page.phase().name());
                }
            }
            // Bài đọc kèm câu con (B25): phần đề và câu hỏi công khai; đáp án đúng (correct, answer, answers), caseSensitive và lời giải thích KHÔNG đi.
            case ActivityContent.Passage passage -> {
                out.set("blocks", blocks(passage.blocks(), urlOf));
                putQuestions(out, passage.questions(), urlOf);
            }
            // Bài nghe: chỉ file, số lượt và câu hỏi. Lời băng, băm của nó, lời giải thích và đáp án KHÔNG đi.
            case ActivityContent.Listening listening -> {
                if (listening.prompt() != null) {
                    out.set("prompt", blocks(listening.prompt(), urlOf));
                }
                out.put("audioUrl", listening.audioMediaId() == null ? null : urlOf.apply(listening.audioMediaId()));
                out.put("maxPlays", listening.maxPlays());
                putQuestions(out, listening.questions(), urlOf);
            }
            // Xưởng App (B28): đề, dự án mẫu (điểm xuất phát của em), rubric (tiêu chí, công khai) và ảnh, âm thanh của bài. Lời giải thích KHÔNG đi.
            case ActivityContent.AppBuilder app -> {
                out.set("prompt", blocks(app.prompt(), urlOf));
                out.set("design", app.design());
                out.set("blocks", app.blocks());
                ObjectNode rubric = out.putObject("rubric");
                ArrayNode components = rubric.putArray("requiredComponents");
                app.rubric().requiredComponents().forEach(components::add);
                ArrayNode events = rubric.putArray("requiredEvents");
                app.rubric().requiredEvents().forEach(events::add);
                rubric.put("minBlocks", app.rubric().minBlocks());
                ArrayNode assets = out.putArray("assets");
                for (UUID id : app.imageMediaIds()) {
                    ObjectNode node = assets.addObject();
                    node.put("id", id.toString());
                    node.put("kind", "IMAGE");
                    putUrl(node, "url", id, urlOf);
                }
                for (UUID id : app.audioMediaIds()) {
                    ObjectNode node = assets.addObject();
                    node.put("id", id.toString());
                    node.put("kind", "AUDIO");
                    putUrl(node, "url", id, urlOf);
                }
                putGuide(out, app.guide(), urlOf);
            }
            // Sân khấu Khối (S1): đề, có dự án mẫu hay không (file mẫu do workshop phát qua endpoint riêng, không có URL ký ở đây) và rubric (công khai). Lời giải thích KHÔNG đi.
            case ActivityContent.Stage stage -> {
                out.set("prompt", blocks(stage.prompt(), urlOf));
                out.put("hasStarter", stage.starterMediaId() != null);
                ObjectNode rubric = out.putObject("rubric");
                ArrayNode sprites = rubric.putArray("requiredSprites");
                stage.rubric().requiredSprites().forEach(sprites::add);
                ArrayNode opcodes = rubric.putArray("requiredOpcodes");
                stage.rubric().requiredOpcodes().forEach(opcodes::add);
                ArrayNode events = rubric.putArray("requiredEvents");
                stage.rubric().requiredEvents().forEach(events::add);
                rubric.put("minBlocks", stage.rubric().minBlocks());
                rubric.put("minSprites", stage.rubric().minSprites());
                putGuide(out, stage.guide(), urlOf);
            }
            // Sân khấu Bé (J1): như Sân khấu Khối: đề, có dự án mẫu hay không và rubric (công khai). Lời giải thích và starterMediaId KHÔNG đi.
            case ActivityContent.Jr jr -> {
                out.set("prompt", blocks(jr.prompt(), urlOf));
                out.put("hasStarter", jr.starterMediaId() != null);
                ObjectNode rubric = out.putObject("rubric");
                rubric.put("minSprites", jr.rubric().minSprites());
                rubric.put("minPages", jr.rubric().minPages());
                ArrayNode opcodes = rubric.putArray("requiredOpcodes");
                jr.rubric().requiredOpcodes().forEach(opcodes::add);
                rubric.put("minBlocks", jr.rubric().minBlocks());
                putGuide(out, jr.guide(), urlOf);
            }
            // Lập trình bằng chữ (B27): đề, ngôn ngữ, mã khởi đầu, giờ mỗi test và MỌI đầu vào; đầu ra mong đợi chỉ của test không ẩn. Lời giải mẫu và lời giải thích KHÔNG đi.
            case ActivityContent.CodeText code -> {
                out.set("prompt", blocks(code.prompt(), urlOf));
                out.put("language", code.language().name());
                out.put("starterCode", code.starterCode());
                out.put("timeLimitSeconds", code.timeLimitSeconds());
                ArrayNode tests = out.putArray("tests");
                for (ActivityContent.CodeText.TestCase test : code.tests()) {
                    ObjectNode node = tests.addObject();
                    node.put("id", test.id());
                    node.put("input", test.input());
                    node.put("hidden", test.hidden());
                    if (!test.hidden()) {
                        node.put("expected", test.expected());
                    }
                }
            }
            // Lập trình Robot (B24): lưới, khối cho phép và hai mốc là công khai; lời giải mẫu (sampleSolution) và lời giải thích KHÔNG đi.
            case ActivityContent.CodeGrid grid -> {
                out.set("prompt", blocks(grid.prompt(), urlOf));
                ArrayNode rows = out.putArray("rows");
                grid.rows().forEach(rows::add);
                ArrayNode allowed = out.putArray("allowedBlocks");
                grid.allowedBlocks().forEach(allowed::add);
                out.put("maxBlocks", grid.maxBlocks());
                out.put("starBlocks", grid.starBlocks());
                putGuide(out, grid.guide(), urlOf);
            }
            case ActivityContent.Flashcards flashcards -> {
                ArrayNode cards = out.putArray("cards");
                for (ActivityContent.Flashcards.Card card : flashcards.cards()) {
                    ObjectNode node = cards.addObject();
                    node.put("id", card.id());
                    node.put("front", card.front());
                    node.put("back", card.back());
                    if (card.phonetic() != null) {
                        node.put("phonetic", card.phonetic());
                    }
                    if (card.example() != null) {
                        node.put("example", card.example());
                    }
                    putUrl(node, "imageUrl", card.imageMediaId(), urlOf);
                    putUrl(node, "audioUrl", card.audioMediaId(), urlOf);
                    putUrl(node, "videoUrl", card.videoMediaId(), urlOf);
                }
            }
            case ActivityContent.Mcq mcq -> {
                out.set("prompt", blocks(mcq.prompt(), urlOf));
                out.put("multiple", mcq.multiple());
                ArrayNode options = out.putArray("options");
                for (ActivityContent.Mcq.Option option : mcq.options()) {
                    putChoice(options.addObject().put("id", option.id()).put("text", option.text()), option.imageMediaId(), option.audioMediaId(), urlOf);
                }
            }
            case ActivityContent.FillBlank fill -> {
                if (fill.prompt() != null) {
                    out.set("prompt", blocks(fill.prompt(), urlOf));
                }
                out.put("text", fill.text());
                out.put("blankCount", fill.blanks().size());
            }
            case ActivityContent.Match match -> {
                // Id gửi đi là token mờ, KHÔNG phải id của cặp: nếu hai vế của một cặp mang cùng id thì học sinh nối theo id là
                // đúng hết. Vế trái và vế phải dùng hai "mục đích" khác nhau nên hai token của một cặp không liên quan nhau.
                if (match.prompt() != null) {
                    out.set("prompt", blocks(match.prompt(), urlOf));
                }
                ArrayNode lefts = out.putArray("lefts");
                for (ActivityContent.Match.Pair pair : match.pairs()) {
                    ObjectNode node = lefts.addObject();
                    node.put("id", tokenOf.apply(ActivityTokens.MATCH_LEFT, pair.id()));
                    node.put("text", pair.left());
                    putChoice(node, pair.leftImageMediaId(), pair.leftAudioMediaId(), urlOf);
                }
                ArrayNode rights = out.putArray("rights");
                for (ActivityContent.Match.Pair pair : shuffled(match.pairs())) {
                    putChoice(rights.addObject().put("id", tokenOf.apply(ActivityTokens.MATCH_RIGHT, pair.id())).put("text", pair.right()), pair.rightImageMediaId(), pair.rightAudioMediaId(), urlOf);
                }
            }
            case ActivityContent.Order order -> {
                // Xáo ĐỀU, kể cả có thể ra đúng thứ tự (xác suất 1/n!). Loại trừ thứ tự đúng sẽ lộ đáp án: với n = 2 thứ tự
                // phát ra luôn là đảo của đáp án, và với n lớn hơn, thứ tự không bao giờ xuất hiện qua nhiều lần tải lại là đáp án.
                if (order.prompt() != null) {
                    out.set("prompt", blocks(order.prompt(), urlOf));
                }
                ArrayNode items = out.putArray("items");
                for (ActivityContent.Order.Item item : shuffled(order.items())) {
                    putChoice(items.addObject().put("id", tokenOf.apply(ActivityTokens.ORDER_ITEM, item.id())).put("text", item.text()), item.imageMediaId(), item.audioMediaId(), urlOf);
                }
            }
            case ActivityContent.Dialogue dialogue -> {
                // Lời của nhân vật công khai (kịch bản không rẽ nhánh); lượt của học sinh chỉ có id và chữ của từng câu, KHÔNG có
                // cờ correct. Câu chọn được xáo mỗi lần phát (giáo viên hay đặt câu đúng lên đầu); thứ tự lượt thì giữ nguyên.
                if (dialogue.prompt() != null) {
                    out.set("prompt", blocks(dialogue.prompt(), urlOf));
                }
                out.put("partnerName", dialogue.partnerName());
                ArrayNode turns = out.putArray("turns");
                for (ActivityContent.Dialogue.Turn turn : dialogue.turns()) {
                    ObjectNode node = turns.addObject();
                    node.put("id", turn.id());
                    node.put("speaker", turn.speaker().name());
                    if (turn.speaker() == ActivityContent.Dialogue.Speaker.PARTNER) {
                        node.put("text", turn.text());
                        putUrl(node, "audioUrl", turn.audioMediaId(), urlOf);
                    } else {
                        ArrayNode options = node.putArray("options");
                        for (ActivityContent.Dialogue.Option option : shuffled(turn.options())) {
                            putChoice(options.addObject().put("id", option.id()).put("text", option.text()), option.imageMediaId(), option.audioMediaId(), urlOf);
                        }
                    }
                }
            }
            case ActivityContent.Speaking speaking -> {
                if (speaking.prompt() != null && !speaking.prompt().isEmpty()) {
                    out.set("prompt", blocks(speaking.prompt(), urlOf));
                }
                ArrayNode sentences = out.putArray("sentences");
                for (ActivityContent.Speaking.Sentence sentence : speaking.sentences()) {
                    ObjectNode node = sentences.addObject();
                    node.put("id", sentence.id());
                    node.put("text", sentence.text());
                    putUrl(node, "audioUrl", sentence.audioMediaId(), urlOf);
                }
            }
            case ActivityContent.Writing writing -> {
                out.set("prompt", blocks(writing.prompt(), urlOf));
                if (writing.maxWords() != null) {
                    out.put("maxWords", writing.maxWords());
                }
                // Số chữ đề đòi là phần của đề bài; mọi trường khác của aiGuide không ra ngoài.
                Integer required = writing.aiGuide() == null ? null : WritingRubrics.minWords(writing.aiGuide().rubric(), writing.aiGuide().taskType());
                Integer minWords = required != null ? required : writing.minWords();
                if (minWords != null) {
                    out.put("minWords", minWords);
                }
            }
            // Nói tự do: KHÔNG gửi visualFacts (mô tả tranh chỉ cho giáo viên và server).
            case ActivityContent.Talk talk -> {
                out.put("rubric", talk.rubric());
                out.put("taskType", talk.taskType());
                out.set("prompt", blocks(talk.prompt(), urlOf));
                if (talk.cues() != null) {
                    ArrayNode cues = out.putArray("cues");
                    talk.cues().forEach(cues::add);
                }
                if (talk.info() != null) {
                    out.set("info", blocks(talk.info(), urlOf));
                }
                out.put("prepSeconds", talk.prepSeconds());
                out.put("talkSeconds", talk.talkSeconds());
            }
            case ActivityContent.Numeric numeric -> {
                out.set("prompt", blocks(numeric.prompt(), urlOf));
                if (numeric.unit() != null) {
                    out.put("unit", numeric.unit());
                }
            }
        }
        return out;
    }

    /** Câu con của bài đọc và bài nghe, đã bỏ đáp án. */
    private static void putQuestions(ObjectNode out, List<ActivityContent.Passage.Question> list, Function<UUID, String> urlOf) {
        ArrayNode questions = out.putArray("questions");
        for (ActivityContent.Passage.Question q : list) {
            ObjectNode node = questions.addObject();
            node.put("id", q.id());
            node.put("kind", q.kind().name());
            node.put("prompt", q.prompt());
            putChoice(node, q.imageMediaId(), q.audioMediaId(), urlOf);
            if (q.kind() == ActivityContent.Passage.Kind.MCQ) {
                node.put("multiple", q.multiple());
                ArrayNode options = node.putArray("options");
                for (ActivityContent.Passage.Option option : q.options()) {
                    putChoice(options.addObject().put("id", option.id()).put("text", option.text()), option.imageMediaId(), option.audioMediaId(), urlOf);
                }
            }
        }
    }

    /** Ảnh và âm thanh tuỳ chọn đi kèm một đáp án, mục, vế hay câu hỏi: {@code imageUrl}, {@code audioUrl} (URL ký), không có thì vắng. */
    private static void putChoice(ObjectNode node, UUID imageMediaId, UUID audioMediaId, Function<UUID, String> urlOf) {
        putUrl(node, "imageUrl", imageMediaId, urlOf);
        putUrl(node, "audioUrl", audioMediaId, urlOf);
    }

    private ArrayNode blocks(List<Block> blocks, Function<UUID, String> urlOf) {
        ArrayNode array = mapper.createArrayNode();
        for (Block block : blocks) {
            ObjectNode node = array.addObject();
            switch (block) {
                case Block.Text text -> node.put("type", "TEXT").put("markdown", text.markdown());
                case Block.Image image -> {
                    node.put("type", "IMAGE");
                    putUrl(node, "url", image.mediaId(), urlOf);
                    if (image.alt() != null) {
                        node.put("alt", image.alt());
                    }
                }
                case Block.Audio audio -> {
                    node.put("type", "AUDIO");
                    putUrl(node, "url", audio.mediaId(), urlOf);
                }
                // Link (YouTube, Vimeo) ở `url`; file tải lên ở `src` (URL ký).
                case Block.Video video -> {
                    node.put("type", "VIDEO");
                    if (video.url() != null) {
                        node.put("url", video.url());
                    } else {
                        putUrl(node, "src", video.mediaId(), urlOf);
                    }
                }
                case Block.Say say -> node.put("type", "SAY").put("text", say.text()).put("mood", say.mood().name());
                case Block.Step step -> {
                    node.put("type", "STEP").put("text", step.text());
                    putUrl(node, "imageUrl", step.imageMediaId(), urlOf);
                }
                case Block.Graph graph -> {
                    node.put("type", "GRAPH");
                    ArrayNode expressions = node.putArray("expressions");
                    graph.expressions().forEach(expressions::add);
                    node.put("xMin", graph.xMin()).put("xMax", graph.xMax()).put("yMin", graph.yMin()).put("yMax", graph.yMax());
                }
            }
        }
        return array;
    }

    /**
     * Bí kíp (Nhóm 13) CÔNG KHAI: lời, tên khối, ví dụ động (URL ký) và gợi ý, mỗi gợi ý là {@code {text}} để gắn cờ đọc to. Không có gì ngoài các trường này; không bao giờ kèm lời giải.
     * {@code say} ở đây có cờ đọc to gắn ngay trên chính đối tượng {@code guide}.
     */
    private void putGuide(ObjectNode out, ActivityContent.Guide guide, Function<UUID, String> urlOf) {
        if (guide == null) {
            return;
        }
        ObjectNode node = out.putObject("guide");
        node.put("say", guide.say());
        ArrayNode blocks = node.putArray("blocks");
        guide.blocks().forEach(blocks::add);
        putUrl(node, "demoUrl", guide.demoMediaId(), urlOf);
        ArrayNode hints = node.putArray("hints");
        guide.hints().forEach(hint -> hints.addObject().put("text", hint));
    }

    private static void putUrl(ObjectNode node, String field, UUID mediaId, Function<UUID, String> urlOf) {
        String url = mediaId == null ? null : urlOf.apply(mediaId);
        if (url != null) {
            node.put(field, url);
        }
    }

    private static <T> List<T> shuffled(List<T> list) {
        List<T> copy = new ArrayList<>(list);
        Collections.shuffle(copy, ThreadLocalRandom.current());
        return copy;
    }
}
