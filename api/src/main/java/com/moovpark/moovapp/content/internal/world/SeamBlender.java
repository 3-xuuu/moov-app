package com.moovpark.moovapp.content.internal.world;

import java.awt.image.BufferedImage;

/**
 * Làm ảnh tile liền mạch theo chiều dọc (Nhóm 13): trộn {@value #BAND} hàng cuối vào {@value #BAND} hàng đầu bằng đường cong smoothstep rồi cắt phần đuôi, nên hàng cuối ảnh mới
 * nối thẳng vào hàng đầu. Hàm thuần, tất định. Chỉ đẹp khi hai đầu ảnh có con đường cùng vị trí và bề rộng; {@link #score} đo độ lệch đó để trình soạn cảnh báo.
 */
public final class SeamBlender {

    static final int BAND = 96;

    private SeamBlender() {
    }

    /** Ảnh mới cao {@code h - BAND}; hàng {@code k} của vùng nối là hàng đầu pha với hàng {@code h - BAND + k} của ảnh gốc. */
    public static BufferedImage blend(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int band = Math.min(BAND, h / 4);
        BufferedImage out = new BufferedImage(w, h - band, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h - band; y++) {
            for (int x = 0; x < w; x++) {
                int a = src.getRGB(x, y) & 0xffffff;
                if (y >= band) {
                    out.setRGB(x, y, a);
                    continue;
                }
                double t = (double) y / Math.max(1, band - 1);
                t = t * t * (3 - 2 * t);
                int b = src.getRGB(x, h - band + y) & 0xffffff;
                out.setRGB(x, y, mix(b, a, t));
            }
        }
        return out;
    }

    /**
     * Độ khớp của ảnh GỐC (chưa nối), 0 đến 255, càng thấp càng khớp: so các hàng đầu với các hàng tương ứng trong dải cuối {@code h - band + k}, chính là hai hàng mà {@link #blend} pha vào
     * nhau. Con đường ở hai chỗ lệch nhau thì điểm cao. Cảnh báo khi trên {@value #WARN_ABOVE}.
     */
    public static int score(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int band = Math.min(BAND, h / 4);
        long sum = 0;
        int rows = 0;
        for (int k : new int[] {0, band / 2, band - 1}) {
            for (int x = 0; x < w; x++) {
                int a = src.getRGB(x, k);
                int b = src.getRGB(x, h - band + k);
                sum += Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) + Math.abs((a & 255) - (b & 255));
            }
            rows++;
        }
        return (int) Math.round(sum / (3.0 * w * rows));
    }

    public static final int WARN_ABOVE = 24;

    private static int mix(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
