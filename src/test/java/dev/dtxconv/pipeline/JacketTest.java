package dev.dtxconv.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JacketTest {
    @Test
    void trimsPillarboxBars(@TempDir Path dir) throws Exception {
        BufferedImage img = new BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.setColor(new Color(230, 220, 200));
        g.fillRect(140, 0, 360, 360);
        g.dispose();
        Path f = dir.resolve("jacket.jpg");
        ImageIO.write(img, "jpg", f.toFile());

        Jacket.trimBorders(f);

        BufferedImage out = ImageIO.read(f.toFile());
        assertEquals(360, out.getHeight());
        assertEquals(360, out.getWidth(), 4);
    }
}
