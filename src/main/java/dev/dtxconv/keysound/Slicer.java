package dev.dtxconv.keysound;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Wav;
import dev.dtxconv.chart.Note;
import dev.dtxconv.chart.Quantizer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Cuts a stem into per-note keysounds that tile it (slice i runs to slice i+1's start, crossfaded),
 * subtracting each slice from the BGM so that BGM + all slices reproduces the mix.
 */
public final class Slicer {
    public record Slice(Note note, String file) {}

    /** Each slice starts this long before its onset, so audio that pairs with a slice must be delayed by it too. */
    public static final double PRE = 0.005;
    static final double FADE = 0.002;
    static final float SILENCE = 1e-3f;
    /** Slices are padded with silence to this length: DTXMania panics when it seeks past the end of a shorter clip. */
    static final double MIN_LENGTH = 0.1;

    private final Audio bgm;
    private final Path dir;
    private int count;

    public Slicer(Audio bgm, Path dir) {
        this.bgm = bgm;
        this.dir = dir;
    }

    public List<Slice> cut(Audio stem, List<Note> notes) throws IOException {
        return cut(stem, notes, new double[0]);
    }

    /** {@code cuts} are onsets of unplayed hits: a slice ends there, leaving that sound in the BGM. */
    public List<Slice> cut(Audio stem, List<Note> notes, double[] cuts) throws IOException {
        List<Note> sorted = new ArrayList<>(notes);
        sorted.sort(Comparator.comparingDouble(Note::onset));
        int x = Math.max(1, (int) Math.round(FADE * stem.rate()));
        List<Slice> out = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            Note n = sorted.get(i);
            int s = stem.frameAt(n.onset() - PRE);
            int e = Math.min(stem.frameAt(n.onset() - PRE + n.lane().maxSlice), stem.frames());
            if (i + 1 < sorted.size()) e = Math.min(e, stem.frameAt(sorted.get(i + 1).onset() - PRE));
            for (double c : cuts) if (c > n.onset() + Quantizer.MIN_STEM_GAP) e = Math.min(e, stem.frameAt(c - PRE));
            Audio slice = window(stem, s, e, x);
            subtract(slice, s);
            String name = "%04d.wav".formatted(++count);
            Wav.write16(dir.resolve(name), slice);
            out.add(new Slice(n, name));
        }
        return out;
    }

    private static Audio window(Audio stem, int s, int e, int x) {
        int end = Math.min(e + x, stem.frames()), len = Math.max(1, end - s);
        float[][] ch = new float[stem.ch().length][len];
        int last = 0;
        for (int c = 0; c < ch.length; c++) {
            for (int j = 0; j < len; j++) {
                int f = s + j;
                double w = Math.min(1, Math.min((double) (f - s) / x, 1 - (double) (f - e) / x));
                ch[c][j] = (float) (stem.ch()[c][f] * Math.clamp(w, 0, 1));
                if (Math.abs(ch[c][j]) > SILENCE) last = Math.max(last, j);
            }
        }
        int keep = Math.max((int) Math.round(MIN_LENGTH * stem.rate()), last + 1);
        float[][] trimmed = new float[ch.length][];
        for (int c = 0; c < ch.length; c++) trimmed[c] = java.util.Arrays.copyOf(ch[c], keep);
        return new Audio(trimmed, stem.rate());
    }

    private void subtract(Audio slice, int start) {
        for (int c = 0; c < bgm.ch().length; c++) {
            float[] src = slice.ch()[Math.min(c, slice.ch().length - 1)], dst = bgm.ch()[c];
            for (int j = 0; j < src.length && start + j < dst.length; j++) dst[start + j] -= src[j];
        }
    }
}
