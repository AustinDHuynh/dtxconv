package dev.dtxconv.keysound;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Wav;
import dev.dtxconv.chart.Note;
import dev.dtxconv.transcribe.Lane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SlicerTest {
    @Test
    void bgmPlusSlicesReproducesMix(@TempDir Path dir) throws Exception {
        int rate = 8000, n = rate * 6;
        Random r = new Random(1);
        Audio stem = Audio.silent(2, n, rate), mix = Audio.silent(2, n, rate);
        for (int c = 0; c < 2; c++)
            for (int i = 0; i < n; i++) {
                stem.ch()[c][i] = (float) (0.4 * Math.sin(i * 0.05 + c) * Math.exp(-(i % rate) / 2000.0));
                mix.ch()[c][i] = stem.ch()[c][i] + (float) (0.1 * r.nextGaussian());
            }
        Audio original = new Audio(new float[][]{mix.ch()[0].clone(), mix.ch()[1].clone()}, rate);
        List<Note> notes = List.of(new Note(Lane.SD, 0, 0, 1, 0.5), new Note(Lane.SD, 1, 0, 1, 1.25),
                new Note(Lane.SD, 2, 0, 1, 2.0), new Note(Lane.SD, 3, 0, 1, 4.6));

        List<Slicer.Slice> slices = new Slicer(mix, dir).cut(stem, notes);

        assertEquals(4, slices.size());
        for (Slicer.Slice s : slices) {
            Audio a = Wav.read(dir.resolve(s.file()));
            int start = stem.frameAt(s.note().onset() - Slicer.PRE);
            for (int c = 0; c < 2; c++)
                for (int j = 0; j < a.frames(); j++) mix.ch()[c][start + j] += a.ch()[c][j];
        }
        for (int c = 0; c < 2; c++)
            for (int i = 0; i < n; i++) assertEquals(original.ch()[c][i], mix.ch()[c][i], 1e-4, "frame " + i);
    }

    @Test
    void padsSilentSlices(@TempDir Path dir) throws Exception {
        int rate = 8000;
        Audio stem = Audio.silent(2, rate * 2, rate);
        List<Slicer.Slice> slices = new Slicer(Audio.silent(2, rate * 2, rate), dir)
                .cut(stem, List.of(new Note(Lane.CY, 0, 0, 1, 0.5), new Note(Lane.CY, 0, 1, 4, 0.502)));
        for (Slicer.Slice s : slices) assertTrue(Wav.read(dir.resolve(s.file())).seconds() >= Slicer.MIN_LENGTH - 1e-3);
    }
}
