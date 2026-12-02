package dev.dtxconv.pipeline;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.chart.Note;
import dev.dtxconv.rhythm.TempoMap;

import java.util.Arrays;
import java.util.List;

final class Preview {
    static final double LENGTH = 20;

    private Preview() {}

    /** Song time of the bar-aligned window with the best mix of loudness and note density (usually a chorus). */
    static double start(Audio mix, List<Note> notes, TempoMap map) {
        double dur = mix.seconds();
        double[] onsets = notes.stream().mapToDouble(Note::onset).sorted().toArray();
        int measures = map.measures();
        double[] starts = new double[measures], loud = new double[measures], dense = new double[measures];
        double maxLoud = 1e-9, maxDense = 1e-9;
        for (int m = 1; m < measures; m++) {
            double s = map.timeAt(map.firstBeat(m)) - map.pad();
            if (s < dur * 0.1 || s + LENGTH > dur * 0.95) continue;
            starts[m] = s;
            loud[m] = mix.rms(s, s + LENGTH);
            dense[m] = count(onsets, s, s + LENGTH);
            maxLoud = Math.max(maxLoud, loud[m]);
            maxDense = Math.max(maxDense, dense[m]);
        }
        int best = 0;
        double bestScore = -1;
        for (int m = 1; m < measures; m++) {
            double score = loud[m] / maxLoud + dense[m] / maxDense;
            if (loud[m] > 0 && score > bestScore) { bestScore = score; best = m; }
        }
        return best == 0 ? dur * 0.35 : starts[best];
    }

    private static int count(double[] sorted, double from, double to) {
        int a = Arrays.binarySearch(sorted, from), b = Arrays.binarySearch(sorted, to);
        return (b < 0 ? -b - 1 : b) - (a < 0 ? -a - 1 : a);
    }
}
