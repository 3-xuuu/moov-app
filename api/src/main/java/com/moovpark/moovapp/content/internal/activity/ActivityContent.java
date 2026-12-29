package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.moovpark.moovapp.content.JrInspector;
import com.moovpark.moovapp.content.Sb3Inspector;
import com.moovpark.moovapp.content.WritingGuide;
import com.moovpark.moovapp.content.ListeningScripts;
import com.moovpark.moovapp.content.ReadingText;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Nội dung của một bài tập, mỗi loại một record (plan mục 4.8). Loại nằm ở cột {@code activities.type}, KHÔNG nằm trong
 * JSON: {@link ActivityType} chọn record nào để đọc. Dữ liệu này có ĐÁP ÁN, chỉ giáo viên (Studio) và server chấm điểm được
 * thấy; học sinh nhận bản đã bỏ đáp án (tuần 4, phần học sinh).
 *
 * <p>Mọi record chỉ kiểm tra từng trường ở đây. Luật liên quan nhiều trường (id không trùng, ô trống khớp đáp án, media
 * có thuộc trung tâm này không) ở {@link ActivityCodec}.</p>
 */
public sealed interface ActivityContent {

    /** Id của media mà nội dung tham chiếu, cùng loại kỳ vọng ({@code IMAGE} hoặc {@code AUDIO}). */
    record MediaRef(UUID id, String kind) {
    }

    default List<MediaRef> mediaRefs() {
        return List.of();
    }

    /** Ảnh và âm thanh tuỳ chọn của một đáp án, mục hay câu hỏi. */
    private static Stream<MediaRef> refsOf(UUID image, UUID audio) {
        return Stream.of(image == null ? null : new MediaRef(image, "IMAGE"), audio == null ? null : new MediaRef(audio, "AUDIO")).filter(java.util.Objects::nonNull);
    }

    /** Dùng cho mọi loại có đề bài là danh sách khối. */
    private static Stream<MediaRef> refsOf(List<Block> blocks) {
        if (blocks == null) {
            return Stream.empty();
        }
        return blocks.stream().flatMap(block -> switch (block) {
            case Block.Image image -> Stream.of(new MediaRef(image.mediaId(), "IMAGE"));
            case Block.Audio audio -> Stream.of(new MediaRef(audio.mediaId(), "AUDIO"));
            case Block.Video video when video.mediaId() != null -> Stream.of(new MediaRef(video.mediaId(), "VIDEO"));
            case Block.Step step when step.imageMediaId() != null -> Stream.of(new MediaRef(step.imageMediaId(), "IMAGE"));
            default -> Stream.empty();
        });
    }

    /**
     * Bí kíp (Nhóm 13) của bài thực hành ({@code BLOCK_JR}, {@code BLOCK_STAGE}, {@code APP_BUILDER}, {@code CODE_GRID}): lời robot, các khối cần dùng, ví dụ động và gợi ý tăng dần. CÔNG KHAI với học sinh
     * ({@link com.moovpark.moovapp.content.internal.ActivityDelivery}): đó là gợi ý, không phải đáp án, nên giáo viên không được ghi lời giải vào đây.
     *
     * @param say lời robot; @param blocks tên khối cần dùng (opcode hay loại khối, ≤ 6; luật theo loại bài do {@link ActivityCodec} kiểm); @param demoMediaId ví dụ động (ảnh động của thư viện media);
     *            @param hints gợi ý từng bậc (≤ 3)
     */
    record Guide(@NotBlank @Size(max = Block.MAX_SAY) String say,
                 @Size(max = 6) List<@NotBlank @Pattern(regexp = "[A-Za-z][A-Za-z0-9_.]{0,59}") String> blocks,
                 @JsonInclude(JsonInclude.Include.NON_NULL) UUID demoMediaId,
                 @Size(max = 3) List<@NotBlank @Size(max = Block.MAX_SAY) String> hints) {

        List<MediaRef> mediaRefs() {
            return demoMediaId == null ? List.of() : List.of(new MediaRef(demoMediaId, "IMAGE"));
        }
    }

    /** Chặng của một bài dẫn chuyện (Nhóm 13): app dựng thanh 5 chặng của bài học từ đây. Vắng là CONTENT thường. */
    enum Phase {OPEN, EXPLORE, TRY, CLOSE}

    /** Trang lý thuyết, không chấm điểm. {@code phase} tuỳ chọn (Nhóm 13): trang dẫn chuyện (khối SAY, STEP) thuộc chặng nào của bài học. */
    record Page(@NotEmpty @Size(max = 30) List<@NotNull @Valid Block> blocks, @JsonInclude(JsonInclude.Include.NON_NULL) Phase phase) implements ActivityContent {
        public Page(List<Block> blocks) {
            this(blocks, null);
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(blocks).toList();
        }
    }

    /** Lật thẻ từ vựng, không chấm điểm: xong khi học sinh đã lật hết thẻ. */
    record Flashcards(@NotEmpty @Size(max = 60) List<@NotNull @Valid Card> cards) implements ActivityContent {
        /**
         * @param id id ổn định của thẻ (B14): học sinh gửi nó trong {@code again} khi bấm "Ôn lại". Soạn bài có thể bỏ trống: thiếu thì
         *           suy từ băm của mặt trước ({@link ActivityCodec#cardId}), nên bài đã lưu trước B14 (không có id) vẫn có id, và hai
         *           lần đọc cho cùng id. Web giữ nguyên id khi sửa thẻ.
         * @param phonetic phiên âm, tuỳ chọn; @param example câu ví dụ, tuỳ chọn
         */
        public record Card(@Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String front, @NotBlank @Size(max = 300) String back,
                           @Size(max = 100) String phonetic, @Size(max = 500) String example, UUID imageMediaId, UUID audioMediaId,
                           @JsonInclude(JsonInclude.Include.NON_NULL) UUID videoMediaId) {
            public Card(String id, String front, String back, String phonetic, String example, UUID imageMediaId, UUID audioMediaId) {
                this(id, front, back, phonetic, example, imageMediaId, audioMediaId, null);
            }

            public Card {
                if ((id == null || id.isBlank()) && front != null && !front.isBlank()) {
                    id = ActivityCodec.cardId(front);
                }
            }
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return cards.stream().flatMap(card -> Stream.concat(refsOf(card.imageMediaId(), card.audioMediaId()),
                    card.videoMediaId() == null ? Stream.empty() : Stream.of(new MediaRef(card.videoMediaId(), "VIDEO")))).toList();
        }
    }

    /** Trắc nghiệm nghe, đọc hoặc STEM. {@code multiple}: được chọn nhiều đáp án, phải chọn đúng và đủ. */
    record Mcq(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
               @NotNull @Size(min = 2, max = 8) List<@NotNull @Valid Option> options,
               boolean multiple,
               @Size(max = 1000) String explanation) implements ActivityContent {
        public record Option(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text, boolean correct,
                             @JsonInclude(JsonInclude.Include.NON_NULL) UUID imageMediaId, @JsonInclude(JsonInclude.Include.NON_NULL) UUID audioMediaId) {
            public Option(String id, String text, boolean correct) {
                this(id, text, correct, null, null);
            }
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.concat(refsOf(prompt), options.stream().flatMap(o -> refsOf(o.imageMediaId(), o.audioMediaId()))).toList();
        }
    }

    /**
     * Điền từ. {@code text} có các chỗ trống {@code {{1}}}, {@code {{2}}}... và {@code blanks} là đáp án chấp nhận được của
     * từng chỗ, theo thứ tự số.
     */
    record FillBlank(@NotBlank @Size(max = 1000) String text,
                     @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid Blank> blanks,
                     @Size(max = 1000) String explanation,
                     @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 10) List<@NotNull @Valid Block> prompt) implements ActivityContent {
        public FillBlank(String text, List<Blank> blanks, String explanation) {
            this(text, blanks, explanation, null);
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(prompt).toList();
        }

        public record Blank(@NotEmpty @Size(max = 10) List<@NotBlank @Size(max = 100) String> answers, boolean caseSensitive) {
        }
    }

    /** Nối cặp: mỗi {@code left} đi với đúng một {@code right}. Học sinh thấy hai cột, cột phải đã xáo. */
    record Match(@NotNull @Size(min = 2, max = 10) List<@NotNull @Valid Pair> pairs,
                 @Size(max = 1000) String explanation,
                 @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 10) List<@NotNull @Valid Block> prompt) implements ActivityContent {
        public Match(List<Pair> pairs, String explanation) {
            this(pairs, explanation, null);
        }

        public record Pair(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String left,
                           UUID leftImageMediaId, @NotBlank @Size(max = 300) String right, @JsonInclude(JsonInclude.Include.NON_NULL) UUID leftAudioMediaId,
                           @JsonInclude(JsonInclude.Include.NON_NULL) UUID rightImageMediaId, @JsonInclude(JsonInclude.Include.NON_NULL) UUID rightAudioMediaId) {
            public Pair(String id, String left, UUID leftImageMediaId, String right) {
                this(id, left, leftImageMediaId, right, null, null, null);
            }
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.concat(refsOf(prompt), pairs.stream().flatMap(pair -> Stream.concat(refsOf(pair.leftImageMediaId(), pair.leftAudioMediaId()), refsOf(pair.rightImageMediaId(), pair.rightAudioMediaId())))).toList();
        }
    }

    /** Xếp thứ tự (xếp câu, sắp xếp STEM). {@code items} lưu theo thứ tự ĐÚNG; học sinh nhận bản đã xáo. */
    record Order(@NotNull @Size(min = 2, max = 10) List<@NotNull @Valid Item> items,
                 @Size(max = 1000) String explanation,
                 @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 10) List<@NotNull @Valid Block> prompt) implements ActivityContent {
        public Order(List<Item> items, String explanation) {
            this(items, explanation, null);
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.concat(refsOf(prompt), items.stream().flatMap(i -> refsOf(i.imageMediaId(), i.audioMediaId()))).toList();
        }

        public record Item(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text,
                           @JsonInclude(JsonInclude.Include.NON_NULL) UUID imageMediaId, @JsonInclude(JsonInclude.Include.NON_NULL) UUID audioMediaId) {
            public Item(String id, String text) {
                this(id, text, null, null);
            }
        }
    }

    /**
     * Hội thoại theo kịch bản (plan mục 4.8): nhân vật {@code partnerName} nói, đến lượt học sinh thì chọn câu trả lời hợp lý
     * trong 2 đến 4 câu. Kịch bản là một đường thẳng, KHÔNG rẽ nhánh theo lựa chọn: lời của nhân vật không phụ thuộc học sinh
     * chọn gì, nên mọi lời của nhân vật là công khai (học sinh được thấy dần theo lượt), chỉ cột {@code correct} là đáp án.
     * Học sinh nộp cả hội thoại một lần, điểm theo tỉ lệ lượt chọn đúng.
     */
    record Dialogue(@NotBlank @Size(max = 100) String partnerName,
                    @NotNull @Size(min = 2, max = 20) List<@NotNull @Valid Turn> turns,
                    @Size(max = 1000) String explanation,
                    @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 10) List<@NotNull @Valid Block> prompt) implements ActivityContent {
        public enum Speaker {PARTNER, STUDENT}

        public Dialogue(String partnerName, List<Turn> turns, String explanation) {
            this(partnerName, turns, explanation, null);
        }

        /**
         * Lượt của nhân vật ({@code PARTNER}): có {@code text}, tuỳ chọn audio, không có {@code options}. Lượt của học sinh
         * ({@code STUDENT}): không có {@code text} và audio, có {@code options}: câu được chọn là lời của học sinh.
         */
        public record Turn(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotNull Speaker speaker,
                           @Size(max = 300) String text, UUID audioMediaId,
                           @Size(max = 4) List<@NotNull @Valid Option> options) {
        }

        public record Option(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text, boolean correct,
                             @JsonInclude(JsonInclude.Include.NON_NULL) UUID imageMediaId, @JsonInclude(JsonInclude.Include.NON_NULL) UUID audioMediaId) {
            public Option(String id, String text, boolean correct) {
                this(id, text, correct, null, null);
            }
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.concat(refsOf(prompt), turns.stream().flatMap(turn -> Stream.concat(refsOf(null, turn.audioMediaId()),
                    turn.options() == null ? Stream.<MediaRef>empty() : turn.options().stream().flatMap(o -> refsOf(o.imageMediaId(), o.audioMediaId()))))).toList();
        }
    }

    /**
     * Bài viết trong đề thi: học sinh gõ một đoạn văn trả lời đề, server lưu lại cho giáo viên xem, KHÔNG chấm (plan mục 2,
     * điểm 4). {@code minWords} và {@code maxWords} chỉ là gợi ý hiển thị cho học sinh, server chỉ giới hạn số ký tự của bài nộp; dạng đề của {@code aiGuide} có số chữ tối thiểu
     * riêng thì số đó thắng ({@code ActivityDelivery}). {@code aiGuide} cài sẵn cho AI chấm nháp, không phát cho học sinh.
     */
    record Writing(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                   @JsonInclude(JsonInclude.Include.NON_NULL) @Min(1) @Max(2000) Integer minWords,
                   @Min(1) @Max(2000) Integer maxWords,
                   @JsonInclude(JsonInclude.Include.NON_NULL) @Valid WritingGuide aiGuide) implements ActivityContent {
        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(prompt).toList();
        }
    }

    /**
     * Nói tự do (Nhóm 15): em đọc đề hay xem tranh, chuẩn bị rồi nói. Bản ghi chỉ nằm trên máy em: server không nhận âm thanh, không chấm, không điểm. Dữ liệu đủ cho hợp đồng chấm nói mục 4.3
     * của ai-service để sau này gắn máy chấm vào đúng loại bài này.
     *
     * @param rubric, taskType cặp hợp lệ ở {@link com.moovpark.moovapp.content.TalkTasks}
     * @param cues ý gợi trên thẻ đề (chỉ IELTS_PART_2); @param info thông tin cho sẵn (TOEIC câu 8 đến 10)
     * @param visualFacts mô tả tranh: CHỈ giáo viên và server thấy ({@code ActivityDelivery} không gửi)
     */
    record Talk(@NotBlank @Size(max = 40) String rubric, @NotBlank @Size(max = 40) String taskType,
                @NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 6) List<@NotNull @Size(max = 200) String> cues,
                @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 10) List<@NotNull @Valid Block> info,
                @NotNull @Min(0) @Max(180) Integer prepSeconds,
                @NotNull @Min(5) @Max(180) Integer talkSeconds,
                @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 2000) String visualFacts) implements ActivityContent {
        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.concat(refsOf(prompt), refsOf(info)).toList();
        }
    }

    /**
     * Luyện nói (B18): danh sách câu em đọc thành tiếng, mỗi câu chấm qua AI (điểm lưu ở {@code speaking_scores}, nộp bài đọc điểm đã lưu, không tin client).
     * Câu là CÔNG KHAI cho học sinh (em phải đọc nó), nên không có đáp án nào để giấu. {@code audioMediaId} là giọng mẫu tuỳ chọn của giáo viên.
     */
    record Speaking(@Size(max = 10) List<@NotNull @Valid Block> prompt,
                    @NotEmpty @Size(max = 20) List<@NotNull @Valid Sentence> sentences) implements ActivityContent {
        public record Sentence(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = ReadingText.MAX_CHARS) String text, UUID audioMediaId) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            List<MediaRef> refs = new java.util.ArrayList<>(prompt == null ? List.of() : refsOf(prompt).toList());
            sentences.stream().filter(s -> s.audioMediaId() != null).forEach(s -> refs.add(new MediaRef(s.audioMediaId(), "AUDIO")));
            return refs;
        }
    }

    /**
     * Lập trình Robot trên lưới (B24). {@code rows} là lưới (ký tự ô: xem {@link GridRunner}), {@code allowedBlocks} là các khối em được dùng, {@code maxBlocks}
     * số khối tối đa của chương trình em nộp, {@code starBlocks} mốc 3 sao. {@code sampleSolution} là ĐÁP ÁN: chương trình mẫu của giáo viên, chạy lúc lưu để
     * chắc chắn bài giải được, KHÔNG BAO GIỜ gửi cho học sinh ({@link com.moovpark.moovapp.content.internal.ActivityDelivery}).
     */
    record CodeGrid(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                    @NotNull @Size(min = 1, max = GridPrograms.MAX_HEIGHT) List<@NotNull @Size(min = 1, max = GridPrograms.MAX_WIDTH) String> rows,
                    @NotEmpty @Size(max = 8) List<@NotBlank String> allowedBlocks,
                    @Min(1) @Max(GridPrograms.MAX_BLOCKS) int maxBlocks,
                    @Min(1) @Max(GridPrograms.MAX_BLOCKS) int starBlocks,
                    @NotEmpty @Size(max = 200) List<GridRunner.@NotNull Node> sampleSolution,
                    @Size(max = 1000) String explanation,
                    @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Guide guide) implements ActivityContent {
        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.concat(refsOf(prompt), guide == null ? Stream.empty() : guide.mediaRefs().stream()).toList();
        }
    }

    /**
     * Bài lập trình bằng chữ (B27, spec §4). Em viết mã Python hay JavaScript; mã chạy ở trình duyệt của em (iframe sandbox, Worker, quá giờ thì dừng), SERVER KHÔNG CHẠY MÃ:
     * em gửi {@code {code, outputs[]}} (đầu ra của từng test) và server so với {@code expected} mà nó giữ. Muốn gian lận thì phải tự tính đúng đầu ra, tức là đã giải được bài.
     * Học sinh nhận mọi {@code input}, nhưng chỉ nhận {@code expected} của test KHÔNG ẩn (ví dụ mẫu). {@code sampleSolution} là ĐÁP ÁN, không bao giờ gửi cho học sinh: Studio chạy
     * nó trên trình duyệt để kiểm bộ test, và AI Code Debugger dùng nó để chặn câu trả lời lộ lời giải. {@code timeLimitSeconds} là giờ tối đa cho MỖI test.
     */
    record CodeText(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                    @NotNull Language language,
                    @Size(max = MAX_CODE) String starterCode,
                    @Min(1) @Max(10) int timeLimitSeconds,
                    @NotEmpty @Size(max = 20) List<@NotNull @Valid TestCase> tests,
                    @NotBlank @Size(max = MAX_CODE) String sampleSolution,
                    @Size(max = 1000) String explanation) implements ActivityContent {
        /** Mã tối đa 20 KB (ký tự) cho cả mã khởi đầu, lời giải mẫu và mã em nộp. */
        public static final int MAX_CODE = 20_000;
        /** Đầu vào và đầu ra mong đợi của một test; đầu ra em gửi cũng bị chặn ở cỡ này (nhân 2.5 để chừa chỗ cho đầu ra sai dài). */
        public static final int MAX_IO = 2_000;
        /** Cỡ JSON tối đa của cả bài: mã khởi đầu và lời giải mẫu (20 000 mỗi cái), 20 test (2 x 2 000 mỗi test), đề bài và lời giải thích. */
        public static final int MAX_TOTAL = 110_000;

        public enum Language {PYTHON, JAVASCRIPT}

        /** @param hidden test ẩn: học sinh không thấy {@code expected} (vẫn thấy {@code input} và biết test qua hay trượt) */
        public record TestCase(@NotBlank @Size(max = 40) String id, @Size(max = MAX_IO) String input, @NotBlank @Size(max = MAX_IO) String expected, boolean hidden) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(prompt).toList();
        }
    }

    /**
     * Xưởng App (B28, kiểu App Inventor): em thiết kế màn hình (thành phần) và ghép khối để app chạy. {@code design} và {@code blocks} là DỰ ÁN MẪU, em bắt đầu từ đó
     * (màn hình, thành phần, khối khởi đầu); cả hai được kiểm chặt và chuẩn hoá bằng {@link AppProjects} lúc lưu. {@code rubric} là tiêu chí chấm, công khai với em (em
     * phải biết đề đòi gì). Ảnh và âm thanh chỉ lấy từ {@code imageMediaIds} và {@code audioMediaIds} của bài: em không tải file lên. Server KHÔNG chạy dự án; bộ chạy
     * nằm ở trình duyệt.
     */
    record AppBuilder(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                      @NotNull JsonNode design,
                      @NotNull JsonNode blocks,
                      @NotNull @Valid Rubric rubric,
                      @Size(max = 10) List<@NotNull UUID> imageMediaIds,
                      @Size(max = 10) List<@NotNull UUID> audioMediaIds,
                      @Size(max = 1000) String explanation,
                      @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Guide guide) implements ActivityContent {

        /** @param requiredComponents loại thành phần bắt buộc ({@code Button}); @param requiredEvents sự kiện bắt buộc ({@code Button.Click}); @param minBlocks số khối tối thiểu (0 là không đòi) */
        public record Rubric(@Size(max = 20) List<@NotBlank @Pattern(regexp = "[A-Za-z]{1,30}") String> requiredComponents,
                             @Size(max = 10) List<@NotBlank @Pattern(regexp = "[A-Za-z]{1,30}\\.[A-Za-z]{1,30}") String> requiredEvents,
                             @Min(0) @Max(AppProjects.MAX_BLOCKS) int minBlocks) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            List<MediaRef> refs = new java.util.ArrayList<>(refsOf(prompt).toList());
            imageMediaIds.forEach(id -> refs.add(new MediaRef(id, "IMAGE")));
            audioMediaIds.forEach(id -> refs.add(new MediaRef(id, "AUDIO")));
            if (guide != null) {
                refs.addAll(guide.mediaRefs());
            }
            return refs;
        }
    }

    /**
     * Sân khấu Khối (S1, loại bài {@code BLOCK_STAGE}): em ghép khối kiểu Scratch trong trình soạn TurboWarp chạy ở iframe cách ly; dự án là file {@code .sb3} lưu ở
     * {@code workshop.stage_projects}. {@code starterMediaId} là dự án mẫu (media kind PROJECT, không bắt buộc: không có thì em bắt đầu từ dự án trống). {@code rubric} là tiêu chí
     * chấm, công khai với em. Server KHÔNG chạy dự án: chấm bằng {@code Sb3Inspector.Facts} đọc lúc lưu file (tên sprite, số lần dùng từng opcode, số khối).
     */
    record Stage(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                 UUID starterMediaId,
                 @NotNull @Valid Rubric rubric,
                 @Size(max = 1000) String explanation,
                 @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Guide guide) implements ActivityContent {

        /**
         * @param requiredSprites tên sprite bắt buộc (không phân biệt hoa thường); @param requiredOpcodes opcode bắt buộc ({@code motion_movesteps}); @param requiredEvents
         *                        khối sự kiện bắt buộc ({@code event_whenflagclicked}); @param minBlocks số khối tối thiểu (0 là không đòi);
         *                        @param minSprites số nhân vật tối thiểu (0 là không đòi; KHÔNG phụ thuộc ngôn ngữ, khác {@code requiredSprites}: khoá bán nhiều ngôn ngữ nên dùng điều kiện này,
         *                        vì em đặt tên nhân vật theo ngôn ngữ của mình; thiếu trường là 0)
         */
        public record Rubric(@Size(max = 10) List<@NotBlank @Size(max = Sb3Inspector.MAX_NAME) String> requiredSprites,
                             @Size(max = 20) List<@NotBlank @Pattern(regexp = "[a-z]{1,20}_[A-Za-z0-9_]{1,60}") String> requiredOpcodes,
                             @Size(max = 10) List<@NotBlank @Pattern(regexp = "event_when[a-z]{1,40}") String> requiredEvents,
                             @Min(0) @Max(5000) int minBlocks,
                             @Min(0) @Max(10) int minSprites) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            List<MediaRef> refs = new java.util.ArrayList<>(refsOf(prompt).toList());
            if (starterMediaId != null) {
                refs.add(new MediaRef(starterMediaId, "PROJECT"));
            }
            if (guide != null) {
                refs.addAll(guide.mediaRefs());
            }
            return refs;
        }
    }

    /**
     * Sân khấu Bé (J1, loại bài {@code BLOCK_JR}, bản chuyển của ScratchJr cho em nhỏ): em ghép khối trong trình soạn ScratchJr; dự án là file "moov-jr v1" (JSON, {@code .json}) lưu ở
     * {@code workshop.jr_projects}. {@code starterMediaId} là dự án mẫu (media kind JR_PROJECT, không bắt buộc: không có thì em bắt đầu từ dự án trống). {@code rubric} là tiêu chí chấm,
     * công khai với em. Server KHÔNG chạy dự án: chấm bằng {@code JrInspector.Facts} đọc lúc lưu file (số trang, tên nhân vật, số lần dùng từng opcode, số khối).
     */
    record Jr(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
              UUID starterMediaId,
              @NotNull @Valid Rubric rubric,
              @Size(max = 1000) String explanation,
              @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Guide guide) implements ActivityContent {

        /**
         * @param minSprites       số nhân vật tối thiểu trên MỘT trang (trang đông nhất; chép một nhân vật sang nhiều trang không tăng số này; 0 là không đòi); @param minPages số trang tối thiểu; @param requiredOpcodes opcode ScratchJr bắt buộc
         *                         ({@code onflag}, {@code forward}: trong {@code JrInspector.OPCODES}, {@code ActivityCodec} kiểm); @param minBlocks số khối tối thiểu (0 là không đòi)
         */
        public record Rubric(@Min(0) @Max(JrInspector.MAX_SPRITES) int minSprites,
                             @Min(0) @Max(JrInspector.MAX_PAGES) int minPages,
                             @Size(max = 20) List<@NotBlank @Pattern(regexp = "[a-z]{1,20}") String> requiredOpcodes,
                             @Min(0) @Max(5000) int minBlocks) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            List<MediaRef> refs = new java.util.ArrayList<>(refsOf(prompt).toList());
            if (starterMediaId != null) {
                refs.add(new MediaRef(starterMediaId, "JR_PROJECT"));
            }
            if (guide != null) {
                refs.addAll(guide.mediaRefs());
            }
            return refs;
        }
    }

    /**
     * Bài đọc hay bài nghe kèm các câu con (B25): {@code blocks} là phần đề (chữ, ảnh, audio) và {@code questions} tối đa 15 câu con. Cần loại này vì một
     * bài trắc nghiệm chỉ có một câu, mà đề TOEIC có 200 câu trong khi mỗi bài học tối đa 50 bài tập. Ba dạng câu con: {@code MCQ} (một hay nhiều đáp án
     * đúng), {@code TFNG} (True, False, Not Given: {@code answer} là đáp án) và {@code FILL} (điền từ: {@code answers} là các đáp án chấp nhận được).
     * Đáp án nằm trong {@code correct}, {@code answer}, {@code answers}: chỉ giáo viên và server chấm thấy, học sinh nhận bản đã bỏ.
     */
    record Passage(@NotEmpty @Size(max = 30) List<@NotNull @Valid Block> blocks,
                   @NotEmpty @Size(max = 15) List<@NotNull @Valid Question> questions,
                   @Size(max = 1000) String explanation) implements ActivityContent {
        public enum Kind {MCQ, TFNG, FILL}

        public enum Tfng {TRUE, FALSE, NOT_GIVEN}

        /** Trường dùng theo {@code kind}: MCQ có {@code options} và {@code multiple}; TFNG có {@code answer}; FILL có {@code answers} và {@code caseSensitive}. */
        public record Question(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotNull Kind kind, @NotBlank @Size(max = 500) String prompt,
                               @Size(max = 6) List<@NotNull @Valid Option> options, boolean multiple, Tfng answer,
                               @Size(max = 10) List<@NotBlank @Size(max = 100) String> answers, boolean caseSensitive,
                               @JsonInclude(JsonInclude.Include.NON_NULL) UUID imageMediaId, @JsonInclude(JsonInclude.Include.NON_NULL) UUID audioMediaId) {
            public Question(String id, Kind kind, String prompt, List<Option> options, boolean multiple, Tfng answer, List<String> answers, boolean caseSensitive) {
                this(id, kind, prompt, options, multiple, answer, answers, caseSensitive, null, null);
            }
        }

        public record Option(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text, boolean correct,
                             @JsonInclude(JsonInclude.Include.NON_NULL) UUID imageMediaId, @JsonInclude(JsonInclude.Include.NON_NULL) UUID audioMediaId) {
            public Option(String id, String text, boolean correct) {
                this(id, text, correct, null, null);
            }
        }

        static Stream<MediaRef> questionRefs(List<Question> questions) {
            return questions.stream().flatMap(q -> Stream.concat(refsOf(q.imageMediaId(), q.audioMediaId()),
                    q.options() == null ? Stream.<MediaRef>empty() : q.options().stream().flatMap(o -> refsOf(o.imageMediaId(), o.audioMediaId()))));
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.concat(refsOf(blocks), questionRefs(questions)).toList();
        }
    }

    /**
     * Bài nghe: {@code script} là lời băng (rỗng được khi giáo viên tải file riêng), {@code audioMediaId} là file phát cho em, {@code maxPlays} số lượt nghe (0 không giới hạn),
     * {@code questions} dùng lại câu con của {@link Passage}. {@code audioScriptHash} là băm lời băng lúc tạo file bằng AI ({@code ListeningScripts.hash}), null khi file của giáo viên.
     * Học sinh chỉ nhận {@code audioUrl}, {@code maxPlays} và câu hỏi đã bỏ đáp án.
     */
    record Listening(@Size(max = ListeningScripts.MAX_LINES) List<@NotNull @Valid Line> script,
                     UUID audioMediaId,
                     @Min(0) @Max(3) Integer maxPlays,
                     @NotEmpty @Size(max = 10) List<Passage.@NotNull @Valid Question> questions,
                     @Size(max = 1000) String explanation,
                     @Pattern(regexp = "[0-9a-f]{64}") String audioScriptHash,
                     @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 10) List<@NotNull @Valid Block> prompt) implements ActivityContent {

        public Listening(List<Line> script, UUID audioMediaId, Integer maxPlays, List<Passage.Question> questions, String explanation, String audioScriptHash) {
            this(script, audioMediaId, maxPlays, questions, explanation, audioScriptHash, null);
        }

        /** {@code speaker} null là độc thoại. */
        public record Line(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @Size(max = 40) String speaker, @NotNull @Pattern(regexp = "female|male") String voice,
                           @NotBlank @Size(max = ListeningScripts.MAX_CHARS) String text) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return Stream.of(refsOf(prompt), refsOf(null, audioMediaId), Passage.questionRefs(questions)).flatMap(java.util.function.Function.identity()).toList();
        }
    }

    /** Điền đáp số, đúng khi {@code |trả lời - answer| <= tolerance}. */
    record Numeric(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                   @NotNull Double answer,
                   @NotNull @PositiveOrZero Double tolerance,
                   @Size(max = 20) String unit,
                   @Size(max = 1000) String explanation) implements ActivityContent {
        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(prompt).toList();
        }
    }
}
