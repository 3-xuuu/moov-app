package com.moovpark.moovapp.content.internal.activity;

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
        @JsonSubTypes.Type(value = Block.Graph.class, name = "GRAPH")
})
public sealed interface Block {

    /** Markdown kèm công thức. Hiển thị phải qua thư viện có sanitize, KaTeX {@code trust: false} (AGENTS.md, mục Bảo mật). */
    record Text(@NotBlank @Size(max = 4000) String markdown) implements Block {
    }

    record Image(@NotNull UUID mediaId, @Size(max = 200) String alt) implements Block {
    }

    record Audio(@NotNull UUID mediaId) implements Block {
    }

    /**
     * Link YouTube hoặc Vimeo (Câu 23: video không upload). {@code url} được chuẩn hoá về dạng chính tắc lúc lưu
     * ({@link VideoLinks}); host khác bị từ chối, vì web nhúng iframe theo mã video, không theo URL người dùng gõ.
     */
    record Video(@NotBlank @Size(max = 300) String url) implements Block {
    }

    /**
     * Đồ thị hàm số cho {@code function-plot}. Biểu thức chỉ nhận ký tự toán học: chuỗi này đi vào bộ tính biểu thức
     * của trình duyệt, nên không cho ký tự nào ngoài số, chữ, toán tử và ngoặc.
     */
    record Graph(
            @NotEmpty @Size(max = 5) List<@NotBlank @Size(max = 200) @Pattern(regexp = "[0-9A-Za-z+\\-*/^().,\\s]+") String> expressions,
            @NotNull Double xMin, @NotNull Double xMax, @NotNull Double yMin, @NotNull Double yMax) implements Block {
    }
}
