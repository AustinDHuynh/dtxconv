package dev.dtxconv.chart;

import dev.dtxconv.rhythm.TempoMap;
import dev.dtxconv.transcribe.Hit;
import dev.dtxconv.transcribe.Lane;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Quantizer {
    /** Subdivisions per beat in order of preference, with the timing error (s) each may absorb. */
    static final int[] GRIDS = {4, 3, 8, 6};
    static final double[] TOLERANCE = {0.015, 0.015, 0.010, 0.010};
    public static final double MIN_STEM_GAP = 0.012;

    private Quantizer() {}

    public static List<Note> quantize(List<Hit> hits, TempoMap map) {
        List<Hit> sorted = new ArrayList<>(hits);
        sorted.sort(Comparator.comparingDouble(Hit::time));
        Map<String, Double> lastOnset = new HashMap<>();
        Set<String> taken = new HashSet<>();
        List<Note> notes = new ArrayList<>();
        for (Hit h : sorted) {
            // The hat pedal shares the hh stem with the hands, but it is another limb and can sound with them.
            String source = h.lane() == Lane.LP ? "pedal" : h.lane().stem;
            Double prev = lastOnset.get(source);
            if (prev != null && h.time() - prev < MIN_STEM_GAP) continue;
            Note n = snap(h, map);
            if (!taken.add(n.lane().pad() + "@" + n.position())) continue;
            lastOnset.put(source, h.time());
            notes.add(n);
        }
        return notes;
    }

    /** Median signed seconds by which hits precede (negative) or follow their grid points: the grid's phase error. */
    public static double phaseError(List<Hit> hits, TempoMap map) {
        double[] e = hits.stream().mapToDouble(h -> h.time() + map.pad() - map.timeAt(snap(h, map).position())).sorted().toArray();
        return e.length == 0 ? 0 : e[e.length / 2];
    }

    static Note snap(Hit h, TempoMap map) {
        double b = map.beatAt(h.time() + map.pad());
        int beat = (int) Math.floor(b);
        double frac = b - beat, len = map.beatLength(beat), bestErr = Double.MAX_VALUE;
        int num = 0, den = 1;
        for (int i = 0; i < GRIDS.length; i++) {
            int g = GRIDS[i], k = (int) Math.round(frac * g);
            double err = Math.abs(frac - (double) k / g) * len;
            if (err <= TOLERANCE[i]) { num = k; den = g; break; }
            if (err < bestErr) { bestErr = err; num = k; den = g; }
        }
        if (num == den) { beat++; num = 0; }
        int gcd = gcd(num, den);
        return new Note(h.lane(), beat, num / gcd, den / gcd, h.time());
    }

    static int gcd(int a, int b) {
        return b == 0 ? Math.max(1, a) : gcd(b, a % b);
    }
}
