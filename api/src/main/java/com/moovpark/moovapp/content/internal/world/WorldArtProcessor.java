package com.moovpark.moovapp.content.internal.world;

import com.moovpark.moovapp.shared.error.ApiException;
import org.springframework.http.HttpStatus;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;

/**
 * Ảnh trung tâm tải lên cho thế giới riêng (Nhóm 9, W3): ảnh PHÒNG và ảnh ĐỒ VẬT (hình dán). Cùng luật ảnh người dùng gửi với {@code LogoProcessor} và {@code CoverProcessor} của module {@code center}
 * (copy luật, không import: {@code content} không phụ thuộc {@code center.internal}): loại ảnh đoán từ nội dung (chỉ PNG, JPEG), kích thước đọc từ phần đầu file TRƯỚC khi giải mã (ảnh nén cực lớn không ăn
 * hết RAM), không dùng file tạm của ImageIO, và ảnh ra được VẼ LẠI từ đầu nên không mang metadata của ảnh gốc.
 *
 * <ul>
 *   <li>PHÒNG: cắt giữa theo tỉ lệ 2:3 (khung cảnh 360×540), ra JPEG 720×1080 và bản nhỏ 360×540. Ảnh gốc tối thiểu 360×540; PNG trong suốt đặt trên nền trắng.</li>
 *   <li>ĐỒ VẬT: giữ nền trong suốt, thu nhỏ còn tối đa 256 px mỗi cạnh (không phóng to), ra PNG.</li>
 * </ul>
 */
public final class WorldArtProcessor {

    public static final int ROOM_MAX_BYTES = 4 * 1024 * 1024;
    public static final int STICKER_MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_SIDE = 4096;
    static final long MAX_PIXELS = 16_000_000L;
    static final int ROOM_MIN_W = 360;
    static final int ROOM_MIN_H = 540;
    static final int STICKER_MIN_SIDE = 32;
    static final int STICKER_MAX_SIDE = 256;
    private static final float JPEG_QUALITY = 0.85f;

    /**
     * @param sha256 SHA-256 (64 ký tự hex) của ảnh GỐC: tải lại cùng ảnh thì ra cùng bản ghi
     * @param main   ảnh chính (JPEG 720×1080 hay PNG đồ vật)
     * @param small  bản nhỏ 360×540 của ảnh phòng; null với đồ vật
     */
    public record Result(String sha256, byte[] main, byte[] small) {
    }

    /** Ảnh tile đã xử lý: {@code width}×{@code height} là cỡ ảnh chính; {@code seamScore} là độ lệch hai mép (0 đến 255) để trình soạn cảnh báo. */
    public record TileResult(String sha256, byte[] main, byte[] small, int width, int height, int seamScore) {
    }

    public static final int TILE_MAX_BYTES = 5 * 1024 * 1024;
    static final int TILE_MIN_W = 720;
    static final int TILE_MIN_H = 576;
    static final int TILE_MAX_W = 2048;
    static final int TILE_SM_W = 512;

    private WorldArtProcessor() {
    }

    /** SHA-256 của ảnh gốc, để tra ảnh đã tải trước khi xử lý (không tốn công giải mã lại). */
    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** @throws ApiException 400 {@code INVALID_IMAGE}, 413 {@code IMAGE_TOO_LARGE} */
    public static Result room(byte[] upload) {
        if (upload.length > ROOM_MAX_BYTES) {
            throw tooLarge(ROOM_MAX_BYTES);
        }
        BufferedImage source = decode(upload, ROOM_MIN_W, ROOM_MIN_H, ROOM_MAX_BYTES);
        BufferedImage cropped = cropToRoom(source);
        return new Result(sha256(upload), jpeg(flatten(scale(cropped, 720, 1080))), jpeg(flatten(scale(cropped, 360, 540))));
    }

    /**
     * Ảnh tile của bản đồ đường mòn: thu về tối đa 2048 px rộng (không phóng to), tự nối liền mép trên với mép dưới ({@link SeamBlender}), ra JPEG và bản nhỏ 512 px rộng. Tỉ lệ cao/rộng
     * của ảnh gốc phải trong khoảng 0,8 đến 1,6.
     *
     * @throws ApiException 400 {@code INVALID_IMAGE}, 413 {@code IMAGE_TOO_LARGE}
     */
    public static TileResult tile(byte[] upload) {
        return tile(upload, false);
    }

    /**
     * Như {@link #tile(byte[])}; {@code horizontal} là bản đồ đi ngang: ảnh được xoay 90 độ để dùng đúng bộ nối dọc rồi xoay lại, nên luật tỉ lệ đổi chỗ rộng và cao (rộng bằng
     * 0,9 đến 1,6 lần cao) và dải bị cắt là dải bên phải. Khoá chống trùng của ảnh ngang có thêm hậu tố, để cùng một file tải lên theo hai hướng ra hai ảnh khác nhau.
     */
    public static TileResult tile(byte[] upload, boolean horizontal) {
        if (upload.length > TILE_MAX_BYTES) {
            throw tooLarge(TILE_MAX_BYTES);
        }
        BufferedImage decoded = decode(upload, horizontal ? TILE_MIN_H : TILE_MIN_W, horizontal ? TILE_MIN_W : TILE_MIN_H, TILE_MAX_BYTES);
        BufferedImage source = horizontal ? transpose(decoded) : decoded;
        double sourceAspect = source.getHeight() * 100.0 / source.getWidth();
        // Nguồn phải cao ít nhất 0,9 lần rộng: dải đáy bị cắt để nối mép nên ảnh lưu mới còn qua mức 0,8 của cảnh.
        if (sourceAspect > WorldScenes.MAX_TILE_ASPECT || sourceAspect < 90) {
            throw tileShape();
        }
        double factor = Math.min(1.0, (double) TILE_MAX_W / source.getWidth());
        BufferedImage fitted = factor >= 1.0 ? flatten(source) : flatten(scale(source, TILE_MAX_W, Math.max(1, (int) Math.round(source.getHeight() * factor))));
        int seamScore = SeamBlender.score(fitted);
        BufferedImage seamless = SeamBlender.blend(fitted);
        // Kiểm lại SAU khi trộn (bị cắt một dải hàng): ảnh lưu phải qua được luật tỉ lệ của cảnh.
        int blendedAspect = (int) Math.floor(seamless.getHeight() * 100.0 / seamless.getWidth());
        if (blendedAspect < WorldScenes.MIN_TILE_ASPECT) {
            throw tileShape();
        }
        int smH = Math.max(1, (int) Math.round(seamless.getHeight() * (double) TILE_SM_W / seamless.getWidth()));
        BufferedImage small = flatten(scale(seamless, Math.min(TILE_SM_W, seamless.getWidth()), smH));
        if (horizontal) {
            seamless = transpose(seamless);
            small = transpose(small);
        }
        return new TileResult(tileSha(upload, horizontal), jpeg(seamless), jpeg(small), seamless.getWidth(), seamless.getHeight(), seamScore);
    }

    /** Khoá chống trùng của ảnh tile: ảnh ngang thêm hậu tố. */
    public static String tileSha(byte[] upload, boolean horizontal) {
        if (!horizontal) {
            return sha256(upload);
        }
        byte[] salted = java.util.Arrays.copyOf(upload, upload.length + 2);
        salted[upload.length] = '|';
        salted[upload.length + 1] = 'h';
        return sha256(salted);
    }

    /** Hoán đổi hàng và cột (xoay 90 độ kèm lật): tính chất tile chỉ phụ thuộc trục nên không cần xoay đúng chiều, miễn hai lần là về lại ảnh gốc. */
    private static BufferedImage transpose(BufferedImage in) {
        BufferedImage out = new BufferedImage(in.getHeight(), in.getWidth(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < in.getHeight(); y++) {
            for (int x = 0; x < in.getWidth(); x++) {
                out.setRGB(y, x, in.getRGB(x, y));
            }
        }
        return out;
    }

    private static ApiException tileShape() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Ảnh bản đồ cần dài từ 0,9 đến 1,6 lần bề ngang của đường (đi dọc: cao 0,9 đến 1,6 lần rộng, ví dụ 1024×1280; đi ngang: rộng 0,9 đến 1,6 lần cao, ví dụ 1280×1024): ảnh bị cắt bớt một dải ở cuối để nối liền mép.");
    }

    /** @throws ApiException 400 {@code INVALID_IMAGE}, 413 {@code IMAGE_TOO_LARGE} */
    public static Result sticker(byte[] upload) {
        if (upload.length > STICKER_MAX_BYTES) {
            throw tooLarge(STICKER_MAX_BYTES);
        }
        BufferedImage source = decode(upload, STICKER_MIN_SIDE, STICKER_MIN_SIDE, STICKER_MAX_BYTES);
        double factor = Math.min(1.0, (double) STICKER_MAX_SIDE / Math.max(source.getWidth(), source.getHeight()));
        BufferedImage fitted = factor >= 1.0 ? toArgb(source) : scale(source, Math.max(1, (int) Math.round(source.getWidth() * factor)), Math.max(1, (int) Math.round(source.getHeight() * factor)));
        return new Result(sha256(upload), png(fitted), null);
    }

    private static BufferedImage decode(byte[] bytes, int minW, int minH, int maxBytes) {
        try {
            // MemoryCache thay vì ImageIO.createImageInputStream: bản mặc định ghi file tạm vào ổ đĩa.
            try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
                if (!readers.hasNext()) {
                    throw invalid(minW, minH);
                }
                ImageReader reader = readers.next();
                try {
                    String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                    if (!format.equals("png") && !format.equals("jpeg")) {
                        throw invalid(minW, minH);
                    }
                    reader.setInput(in, true, true);
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width < minW || height < minH) {
                        throw invalid(minW, minH);
                    }
                    if (width > MAX_SIDE || height > MAX_SIDE || (long) width * height > MAX_PIXELS) {
                        throw tooLarge(maxBytes);
                    }
                    return reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // Ảnh hỏng, hoặc loại JPEG mà JDK không đọc được (ví dụ CMYK): với người dùng đều là "ảnh không dùng được".
            throw invalid(minW, minH);
        }
    }

    /** Cắt giữa về tỉ lệ 2:3, giữ phần lớn nhất có thể. */
    private static BufferedImage cropToRoom(BufferedImage source) {
        int w = source.getWidth();
        int h = source.getHeight();
        int cropW = Math.min(w, (int) Math.floor(h * 2.0 / 3.0));
        int cropH = Math.min(h, (int) Math.floor(w * 3.0 / 2.0));
        // Hai ràng buộc cùng đúng tỉ lệ: lấy cặp nhỏ hơn.
        if ((long) cropW * 3 > (long) cropH * 2) {
            cropW = (int) Math.floor(cropH * 2.0 / 3.0);
        } else {
            cropH = (int) Math.floor(cropW * 3.0 / 2.0);
        }
        return source.getSubimage((w - cropW) / 2, (h - cropH) / 2, cropW, cropH);
    }

    /** Thu hay phóng tới đúng cỡ; thu nhỏ từng nửa một cho tới gần đích rồi mới nội suy lần cuối (một bước từ 4096 xuống 360 bị răng cưa). */
    private static BufferedImage scale(BufferedImage source, int width, int height) {
        BufferedImage current = toArgb(source);
        while (current.getWidth() / 2 >= width && current.getHeight() / 2 >= height) {
            current = resize(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        return current.getWidth() == width && current.getHeight() == height ? current : resize(current, width, height);
    }

    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static BufferedImage toArgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_ARGB) {
            return source;
        }
        BufferedImage out = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** JPEG không có kênh trong suốt: đặt ảnh lên nền trắng. */
    private static BufferedImage flatten(BufferedImage image) {
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] jpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(); MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
            stream.flush();
            return out.toByteArray();
        } catch (IOException e) {
            // Ghi vào bộ nhớ nên không thể lỗi I/O thật.
            throw new IllegalStateException(e);
        } finally {
            writer.dispose();
        }
    }

    private static byte[] png(BufferedImage image) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", out)) {
                throw new IllegalStateException("JDK không có bộ ghi PNG");
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException invalid(int minW, int minH) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Chỉ nhận ảnh PNG hoặc JPG, tối thiểu " + minW + "×" + minH + " px.");
    }

    private static ApiException tooLarge(int maxBytes) {
        return new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "IMAGE_TOO_LARGE", "Ảnh tối đa " + maxBytes / (1024 * 1024) + " MB và " + MAX_SIDE + " px mỗi cạnh.");
    }
}
