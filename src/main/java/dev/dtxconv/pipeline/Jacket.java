package dev.dtxconv.pipeline;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** Trims letterbox/pillarbox bars (common on video-thumbnail cover art) from an extracted jacket image. */
final class Jacket {
    static final int DARK = 24;

    private Jacket() {}

    static void trimBorders(Path jpg) throws IOException {
        BufferedImage img = ImageIO.read(jpg.toFile());
        if (img == null) return;
        int w = img.getWidth(), h = img.getHeight();
        int left = 0, right = w - 1, top = 0, bottom = h - 1;
        while (left < right && darkColumn(img, left, top, bottom)) left++;
        while (right > left && darkColumn(img, right, top, bottom)) right--;
        while (top < bottom && darkRow(img, top, left, right)) top++;
        while (bottom > top && darkRow(img, bottom, left, right)) bottom--;
        int cw = right - left + 1, ch = bottom - top + 1;
        if ((cw == w && ch == h) || cw < w / 4 || ch < h / 4) return;
        ImageIO.write(img.getSubimage(left, top, cw, ch), "jpg", jpg.toFile());
    }

    private static boolean darkColumn(BufferedImage img, int x, int y0, int y1) {
        for (int y = y0; y <= y1; y += 4) if (!dark(img.getRGB(x, y))) return false;
        return true;
    }

    private static boolean darkRow(BufferedImage img, int y, int x0, int x1) {
        for (int x = x0; x <= x1; x += 4) if (!dark(img.getRGB(x, y))) return false;
        return true;
    }

    private static boolean dark(int rgb) {
        return ((rgb >> 16) & 0xff) < DARK && ((rgb >> 8) & 0xff) < DARK && (rgb & 0xff) < DARK;
    }
}
