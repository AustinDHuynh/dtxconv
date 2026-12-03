package dev.dtxconv.dtx;

import dev.dtxconv.chart.Fills;
import dev.dtxconv.chart.Note;
import dev.dtxconv.keysound.Slicer.Slice;
import dev.dtxconv.rhythm.TempoMap;
import dev.dtxconv.transcribe.Lane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DtxWriterTest {
    static final DtxWriter.Meta META = new DtxWriter.Meta("Song", "Artist", 50, "pre.ogg", "jacket.jpg", "bgm.ogg", "chips");

    static TempoMap map(int beats) {
        double[] t = new double[beats + 1];
        for (int i = 0; i < t.length; i++) t[i] = i * 0.5;
        return new TempoMap(t, 6, 4, 1.0, true);
    }

    static List<String> write(Path dir, TempoMap map, List<Slice> slices) throws Exception {
        Path f = dir.resolve("master.dtx");
        DtxWriter.write(f, META, map, slices, List.of(new Fills.Fill(10, 14)));
        byte[] b = Files.readAllBytes(f);
        assertArrayEquals(new byte[]{(byte) 0xFF, (byte) 0xFE}, Arrays.copyOf(b, 2));
        return List.of(new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE).split("\r\n"));
    }

    @Test
    void writesHeaderLeadInAndChips(@TempDir Path dir) throws Exception {
        List<Slice> slices = List.of(new Slice(new Note(Lane.BD, 6, 0, 1, 0), "0001.wav"),
                new Slice(new Note(Lane.SD, 7, 1, 2, 0), "0002.wav"),
                new Slice(new Note(Lane.HH, 6, 1, 3, 0), "0003.wav"));
        List<String> lines = write(dir, map(30), slices);
        assertTrue(lines.containsAll(List.of("#TITLE: Song", "#BPM: 120", "#WAV01: bgm.ogg", "#BGMWAV: 01",
                "#00002: 1.5", "#00102: 1", "#00001: 01", "#PREIMAGE: jacket.jpg", "#BACKGROUND: jacket.jpg", "#00253: 01", "#00353: 02", "#WAV02: chips/0001.wav", "#WAV03: chips/0003.wav",
                "#00113: 02", "#00112: 0000000400000000", "#00111: 000300000000000000000000")));
    }

    @Test
    void redefinesWavSlotsBeforeTheirMeasure(@TempDir Path dir) throws Exception {
        List<Slice> slices = new ArrayList<>();
        for (int i = 0; i < 1400; i++) slices.add(new Slice(new Note(Lane.HH, 6 + i / 4, i % 4, 4, 0), "%04d.wav".formatted(i)));
        List<String> lines = write(dir, map(400), slices);
        int firstDef = lines.indexOf("#WAV02: chips/0000.wav"), redef = lines.indexOf("#WAV02: chips/1294.wav");
        assertTrue(firstDef >= 0);
        assertTrue(firstDef < lineOf(lines, "#00111: 0203"));
        assertTrue(lineOf(lines, "#00111: 0203") < redef);
        assertTrue(redef < lineOf(lines, "#08111:"));
    }

    static int lineOf(List<String> lines, String prefix) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).startsWith(prefix)) return i;
        return -1;
    }
}
