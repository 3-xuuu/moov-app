package com.moovpark.moovapp.content.internal.activity;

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

    /** Dùng cho mọi loại có đề bài là danh sách khối. */
    private static Stream<MediaRef> refsOf(List<Block> blocks) {
        return blocks.stream().flatMap(block -> switch (block) {
            case Block.Image image -> Stream.of(new MediaRef(image.mediaId(), "IMAGE"));
            case Block.Audio audio -> Stream.of(new MediaRef(audio.mediaId(), "AUDIO"));
            default -> Stream.empty();
        });
    }

    /** Trang lý thuyết, không chấm điểm. */
    record Page(@NotEmpty @Size(max = 30) List<@NotNull @Valid Block> blocks) implements ActivityContent {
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
                           @Size(max = 100) String phonetic, @Size(max = 500) String example, UUID imageMediaId, UUID audioMediaId) {
            public Card {
                if ((id == null || id.isBlank()) && front != null && !front.isBlank()) {
                    id = ActivityCodec.cardId(front);
                }
            }
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return cards.stream().flatMap(card -> Stream.of(
                    card.imageMediaId() == null ? null : new MediaRef(card.imageMediaId(), "IMAGE"),
                    card.audioMediaId() == null ? null : new MediaRef(card.audioMediaId(), "AUDIO"))).filter(java.util.Objects::nonNull).toList();
        }
    }

    /** Trắc nghiệm nghe, đọc hoặc STEM. {@code multiple}: được chọn nhiều đáp án, phải chọn đúng và đủ. */
    record Mcq(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
               @NotNull @Size(min = 2, max = 8) List<@NotNull @Valid Option> options,
               boolean multiple,
               @Size(max = 1000) String explanation) implements ActivityContent {
        public record Option(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text, boolean correct) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(prompt).toList();
        }
    }

    /**
     * Điền từ. {@code text} có các chỗ trống {@code {{1}}}, {@code {{2}}}... và {@code blanks} là đáp án chấp nhận được của
     * từng chỗ, theo thứ tự số.
     */
    record FillBlank(@NotBlank @Size(max = 1000) String text,
                     @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid Blank> blanks,
                     @Size(max = 1000) String explanation) implements ActivityContent {
        public record Blank(@NotEmpty @Size(max = 10) List<@NotBlank @Size(max = 100) String> answers, boolean caseSensitive) {
        }
    }

    /** Nối cặp: mỗi {@code left} đi với đúng một {@code right}. Học sinh thấy hai cột, cột phải đã xáo. */
    record Match(@NotNull @Size(min = 2, max = 10) List<@NotNull @Valid Pair> pairs,
                 @Size(max = 1000) String explanation) implements ActivityContent {
        public record Pair(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String left,
                           UUID leftImageMediaId, @NotBlank @Size(max = 300) String right) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return pairs.stream().filter(pair -> pair.leftImageMediaId() != null).map(pair -> new MediaRef(pair.leftImageMediaId(), "IMAGE")).toList();
        }
    }

    /** Xếp thứ tự (xếp câu, sắp xếp STEM). {@code items} lưu theo thứ tự ĐÚNG; học sinh nhận bản đã xáo. */
    record Order(@NotNull @Size(min = 2, max = 10) List<@NotNull @Valid Item> items,
                 @Size(max = 1000) String explanation) implements ActivityContent {
        public record Item(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text) {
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
                    @Size(max = 1000) String explanation) implements ActivityContent {
        public enum Speaker {PARTNER, STUDENT}

        /**
         * Lượt của nhân vật ({@code PARTNER}): có {@code text}, tuỳ chọn audio, không có {@code options}. Lượt của học sinh
         * ({@code STUDENT}): không có {@code text} và audio, có {@code options}: câu được chọn là lời của học sinh.
         */
        public record Turn(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotNull Speaker speaker,
                           @Size(max = 300) String text, UUID audioMediaId,
                           @Size(max = 4) List<@NotNull @Valid Option> options) {
        }

        public record Option(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text, boolean correct) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return turns.stream().filter(turn -> turn.audioMediaId() != null).map(turn -> new MediaRef(turn.audioMediaId(), "AUDIO")).toList();
        }
    }

    /**
     * Bài viết trong đề thi: học sinh gõ một đoạn văn trả lời đề, server lưu lại cho giáo viên xem, KHÔNG chấm (plan mục 2,
     * điểm 4). {@code maxWords} chỉ là gợi ý hiển thị cho học sinh, server chỉ giới hạn số ký tự của bài nộp.
     */
    record Writing(@NotEmpty @Size(max = 10) List<@NotNull @Valid Block> prompt,
                   @Min(1) @Max(2000) Integer maxWords) implements ActivityContent {
        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(prompt).toList();
        }
    }

    /**
     * Luyện nói (B18): danh sách câu em đọc thành tiếng, mỗi câu chấm qua AI (điểm lưu ở {@code speaking_scores}, nộp bài đọc điểm đã lưu, không tin client).
     * Câu là CÔNG KHAI cho học sinh (em phải đọc nó), nên không có đáp án nào để giấu. {@code audioMediaId} là giọng mẫu tuỳ chọn của giáo viên.
     */
    record Speaking(@Size(max = 10) List<@NotNull @Valid Block> prompt,
                    @NotEmpty @Size(max = 20) List<@NotNull @Valid Sentence> sentences) implements ActivityContent {
        public record Sentence(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 200) String text, UUID audioMediaId) {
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
                    @Size(max = 1000) String explanation) implements ActivityContent {
        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(prompt).toList();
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
                               @Size(max = 10) List<@NotBlank @Size(max = 100) String> answers, boolean caseSensitive) {
        }

        public record Option(@NotBlank @Pattern(regexp = "[a-z0-9]{1,12}") String id, @NotBlank @Size(max = 300) String text, boolean correct) {
        }

        @Override
        public List<MediaRef> mediaRefs() {
            return refsOf(blocks).toList();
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
