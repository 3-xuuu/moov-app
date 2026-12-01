package com.moovpark.moovapp.content.internal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Dev và test ({@code moovapp.stock.mode=fake}): ảnh PNG sinh tại chỗ, không gọi mạng. Có hai bộ: id 1001 đến 1005 (ảnh thật PNG, tên theo từ khoá) và id đặc biệt cho test
 * ({@link #OVERSIZE_ID} quá cỡ, {@link #NOT_AN_IMAGE_ID} không phải ảnh). {@code ProductionConfigGuard} chặn bản này ngoài dev.
 */
@Component
@ConditionalOnProperty(name = "moovapp.stock.mode", havingValue = "fake")
class FakeStockPhotos implements StockPhotos {

    static final long OVERSIZE_ID = 9001;
    static final long NOT_AN_IMAGE_ID = 9002;
    private static final String[] WORDS = {"cat", "dog", "tree", "sun", "book"};

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public Results search(String query, String lang, int page) {
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT).trim();
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < WORDS.length; i++) {
            if (q.isEmpty() || WORDS[i].contains(q) || q.contains(WORDS[i])) {
                hits.add(new Hit(1001L + i, "data:image/png;base64," + Base64.getEncoder().encodeToString(png(48, 32, i)), 1280, 853, WORDS[i] + ", stock", "fake-user-" + i,
                        "https://pixabay.com/photos/fake-" + (1001 + i) + "/"));
            }
        }
        return new Results(page > 1 ? List.of() : hits, hits.size());
    }

    @Override
    public Photo fetch(long id, long maxBytes) {
        if (id == NOT_AN_IMAGE_ID) {
            return new Photo("<html>not an image</html>".getBytes(java.nio.charset.StandardCharsets.UTF_8), "html", "fake-user", "https://pixabay.com/photos/fake-" + id + "/");
        }
        if (id == OVERSIZE_ID) {
            throw new StockException("MEDIA_TOO_LARGE", "Ảnh quá lớn.");
        }
        if (id < 1001 || id >= 1001 + WORDS.length) {
            return null;
        }
        int index = (int) (id - 1001);
        return new Photo(png(300, 200, index), WORDS[index] + ", stock", "fake-user-" + index, "https://pixabay.com/photos/fake-" + id + "/");
    }

    private static byte[] png(int width, int height, int seed) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(40 + seed * 40, 120, 220 - seed * 30));
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
