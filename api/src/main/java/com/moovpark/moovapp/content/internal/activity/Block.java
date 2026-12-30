package com.moovpark.moovapp.content.internal.activity;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Khối nội dung dùng chung trong đề bài (plan mục 4.8): chữ (markdown và {@code $latex$}), ảnh, audio, link video, đồ thị.
 * Ảnh và audio chỉ tham chiếu {@code media_assets} bằng id: không bao giờ có URL trong dữ liệu bài, vì URL ký hết hạn sau
 * 1 giờ và chỉ dựng lúc phát.
 *
 * <p>Giới hạn độ dài là để dữ liệu một bài không phình vô hạn, không phải luật nghiệp vụ.</p>
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Block.Text.class, name = "TEXT"),
        @JsonSubTypes.Type(value = Block.Image.class, name = "IMAGE"),
        @JsonSubTypes.Type(value = Block.Audio.class, name = "AUDIO"),
        @JsonSubTypes.Type(value = Block.Video.class, name = "VIDEO"),
        @JsonSubTypes.Type(value = Block.Graph.class, name = "GRAPH"),
        @JsonSubTypes.Type(value = Block.Say.class, name = "SAY"),
        @JsonSubTypes.Type(value = Block.Step.class, name = "STEP")
})
public sealed interface Block {

    /** Số ký tự tối đa một lời của người dẫn chuyện (SAY, lời mở đầu khoá, lời và gợi ý của Bí kíp): một cảnh một ý, bé đọc hay nghe hết trong một hơi. */
    int MAX_SAY = 160;

    /** Cảm xúc của người dẫn chuyện (robot): app chọn nét mặt và dáng đứng theo giá trị này. Vắng là {@code HAPPY}. */
    enum Mood {HAPPY, EXCITED, CURIOUS, THINKING, PROUD, SURPRISED, WAVE}

    /** Markdown kèm công thức. Hiển thị phải qua thư viện có sanitize, KaTeX {@code trust: false} (AGENTS.md, mục Bảo mật). */
    record Text(@NotBlank @Size(max = 4000) String markdown) implements Block {
    }

    record Image(@NotNull UUID mediaId, @Size(max = 200) String alt) implements Block {
    }

    record Audio(@NotNull UUID mediaId) implements Block {
    }

    /**
     * Video: ĐÚNG MỘT trong hai. {@code url} là link YouTube hoặc Vimeo, chuẩn hoá lúc lưu ({@link VideoLinks}); host khác bị từ chối, vì web nhúng iframe theo mã video, không theo
     * URL người dùng gõ. {@code mediaId} là file MP4, WebM của thư viện media (từ 29/12).
     */
    record Video(@JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 300) String url, @JsonInclude(JsonInclude.Include.NON_NULL) UUID mediaId) implements Block {
        public Video(String url) {
            this(url, null);
        }
    }

    /**
     * Đồ thị hàm số cho {@code function-plot}. Biểu thức chỉ nhận ký tự toán học: chuỗi này đi vào bộ tính biểu thức
     * của trình duyệt, nên không cho ký tự nào ngoài số, chữ, toán tử và ngoặc.
     */
    record Graph(
            @NotEmpty @Size(max = 5) List<@NotBlank @Size(max = 200) @Pattern(regexp = "[0-9A-Za-z+\\-*/^().,\\s]+") String> expressions,
            @NotNull Double xMin, @NotNull Double xMax, @NotNull Double yMin, @NotNull Double yMax) implements Block {
    }

    /**
     * Lời của robot dẫn chuyện (Nhóm 13): mở một cảnh mới, các khối sau nó thuộc cảnh đó. Chữ thuần (không markdown), tối đa {@link #MAX_SAY} ký tự. CONTENT cũ không có khối này
     * và hiện như trước.
     */
    record Say(@NotBlank @Size(max = MAX_SAY) String text, Mood mood) implements Block {
        public Say {
            mood = mood == null ? Mood.HAPPY : mood;
        }
    }

    /** Một bước "thử tay" (Nhóm 13): app hiện từng bước một màn, kèm ảnh minh hoạ tuỳ chọn. Chữ thuần. */
    record Step(@NotBlank @Size(max = 300) String text, @JsonInclude(JsonInclude.Include.NON_NULL) UUID imageMediaId) implements Block {
    }
}
