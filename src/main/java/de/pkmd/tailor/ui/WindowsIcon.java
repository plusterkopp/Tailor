package de.pkmd.tailor.ui;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Tailor's icon as a Windows icon file, for shortcuts to the jar, which has no icon of its own.
 * The build writes it to {@code target/tailor.ico} with {@link #main}, and releases include it.
 */
public final class WindowsIcon {

    /** Sizes Windows chooses from: lists, the desktop at 100 to 250 % scaling, large views. */
    static final int[] SIZES = {16, 20, 24, 32, 40, 48, 64, 128, 256};

    private WindowsIcon() {
    }

    /** Writes the icon file to the path given as the only argument. */
    public static void main(String[] args) throws IOException {
        Files.write(Path.of(args[0]), ico());
    }

    /**
     * The icon file: a directory of the images, then the images; 256 pixels as PNG, the smaller
     * sizes as bitmaps, which every program reading icons understands.
     */
    static byte[] ico() throws IOException {
        List<byte[]> images = new ArrayList<>();
        for (int s : SIZES) {
            BufferedImage img = Icons.appIcon(s);
            images.add(s == 256 ? png(img) : bitmap(img));
        }
        ByteBuffer dir = ByteBuffer.allocate(6 + 16 * SIZES.length).order(ByteOrder.LITTLE_ENDIAN);
        dir.putShort((short) 0).putShort((short) 1).putShort((short) SIZES.length); // reserved, icon, count
        int offset = dir.capacity();
        for (int i = 0; i < SIZES.length; i++) {
            byte size = (byte) SIZES[i]; // 256 is written as 0
            dir.put(size).put(size).put((byte) 0).put((byte) 0) // width, height, no palette, reserved
                    .putShort((short) 1).putShort((short) 32) // planes, bits per pixel
                    .putInt(images.get(i).length).putInt(offset);
            offset += images.get(i).length;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(offset);
        out.write(dir.array());
        for (byte[] image : images) {
            out.write(image);
        }
        return out.toByteArray();
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /**
     * The image as icons store bitmaps: a header giving twice the height, the pixels bottom-up as
     * blue, green, red and alpha, then a mask of one bit per pixel, set where it is transparent.
     */
    private static byte[] bitmap(BufferedImage img) {
        int s = img.getWidth();
        int maskRow = (s + 31) / 32 * 4; // mask rows are padded to 32 bits
        int data = s * s * 4 + maskRow * s;
        ByteBuffer b = ByteBuffer.allocate(40 + data).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(s).putInt(2 * s).putShort((short) 1).putShort((short) 32)
                .putInt(0).putInt(data).putInt(0).putInt(0).putInt(0).putInt(0); // uncompressed
        for (int y = s - 1; y >= 0; y--) {
            for (int x = 0; x < s; x++) {
                b.putInt(img.getRGB(x, y)); // ARGB as little-endian int: blue, green, red, alpha
            }
        }
        for (int y = s - 1; y >= 0; y--) {
            byte[] row = new byte[maskRow];
            for (int x = 0; x < s; x++) {
                if (img.getRGB(x, y) >>> 24 == 0) {
                    row[x / 8] = (byte) (row[x / 8] | 0x80 >> x % 8);
                }
            }
            b.put(row);
        }
        return b.array();
    }
}
