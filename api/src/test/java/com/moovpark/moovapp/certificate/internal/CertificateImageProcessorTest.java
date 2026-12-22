package com.moovpark.moovapp.certificate.internal;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

import static org.assertj.core.api.Assertions.assertThat;

class CertificateImageProcessorTest {

    /** Ảnh điện thoại chụp dọc nhưng lưu nằm ngang (Orientation 6) phải ra dọc. */
    @Test
    void aPhonePhotoIsTurnedUprightFromItsExifOrientation() throws Exception {
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(100, 60, BufferedImage.TYPE_INT_RGB), "jpg", plain);
        for (int[] c : new int[][]{{1, 100, 60}, {3, 100, 60}, {6, 60, 100}, {8, 60, 100}}) {
            byte[] jpeg = withOrientation(plain.toByteArray(), c[0]);
            BufferedImage out = ImageIO.read(new ByteArrayInputStream(CertificateImageProcessor.process(jpeg).png()));
            assertThat(new int[]{out.getWidth(), out.getHeight()}).as("orientation %d", c[0]).containsExactly(c[1], c[2]);
        }
    }

    /** Chèn đoạn APP1 EXIF tối thiểu (một thẻ Orientation) ngay sau SOI. */
    private static byte[] withOrientation(byte[] jpeg, int orientation) {
        ByteBuffer app1 = ByteBuffer.allocate(36);
        app1.putShort((short) 0xffe1).putShort((short) 34).put(new byte[]{'E', 'x', 'i', 'f', 0, 0});
        app1.put(new byte[]{'M', 'M'}).putShort((short) 42).putInt(8).putShort((short) 1);
        app1.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0).putInt(0);
        return ByteBuffer.allocate(jpeg.length + 36).put(jpeg, 0, 2).put(app1.array()).put(jpeg, 2, jpeg.length - 2).array();
    }
}
