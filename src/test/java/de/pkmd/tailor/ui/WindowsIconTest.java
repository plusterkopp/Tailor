package de.pkmd.tailor.ui;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WindowsIconTest {

    private static int[] argb(BufferedImage img) {
        return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
    }

    /** Decodes a bitmap as icons store it, checking that its mask marks the transparent pixels. */
    private static BufferedImage bitmap(byte[] ico, int offset, int s) {
        ByteBuffer b = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN).position(offset);
        assertEquals(40, b.getInt());
        assertEquals(s, b.getInt());
        assertEquals(2 * s, b.getInt());
        assertEquals(1, b.getShort());
        assertEquals(32, b.getShort());
        b.position(offset + 40);
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        for (int y = s - 1; y >= 0; y--) {
            for (int x = 0; x < s; x++) {
                img.setRGB(x, y, b.getInt());
            }
        }
        int maskRow = (s + 31) / 32 * 4;
        for (int y = s - 1; y >= 0; y--) {
            int row = b.position();
            for (int x = 0; x < s; x++) {
                boolean masked = (ico[row + x / 8] & 0x80 >> x % 8) != 0;
                assertEquals(img.getRGB(x, y) >>> 24 == 0, masked, s + " px mask at " + x + "," + y);
            }
            b.position(row + maskRow);
        }
        return img;
    }

    @Test
    void iconFileHoldsTheAppIconInEverySize() throws IOException {
        byte[] ico = WindowsIcon.ico();
        ByteBuffer b = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(0, b.getShort(0));
        assertEquals(1, b.getShort(2));
        int n = b.getShort(4);
        assertEquals(WindowsIcon.SIZES.length, n);
        int end = 6 + 16 * n;
        for (int i = 0; i < n; i++) {
            int s = WindowsIcon.SIZES[i];
            int e = 6 + 16 * i;
            assertEquals(s % 256, Byte.toUnsignedInt(ico[e]), "width, 0 for 256");
            assertEquals(s % 256, Byte.toUnsignedInt(ico[e + 1]), "height, 0 for 256");
            assertEquals(1, b.getShort(e + 4));
            assertEquals(32, b.getShort(e + 6));
            int length = b.getInt(e + 8);
            int offset = b.getInt(e + 12);
            assertEquals(end, offset, "the images follow each other");
            end = offset + length;
            BufferedImage img = s == 256 ? ImageIO.read(new ByteArrayInputStream(ico, offset, length))
                    : bitmap(ico, offset, s);
            assertArrayEquals(argb(Icons.appIcon(s)), argb(img), s + " px");
        }
        assertEquals(ico.length, end);
    }
}
