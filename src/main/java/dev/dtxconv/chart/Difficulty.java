package dev.dtxconv.chart;

import java.util.List;

public final class Difficulty {
    private Difficulty() {}

    /** Rough DLEVEL (1-99) from average and peak (busiest 4 s) note density. */
    public static int level(List<Note> notes) {
        if (notes.isEmpty()) return 1;
        double[] t = notes.stream().mapToDouble(Note::onset).sorted().toArray();
        double span = Math.max(1, t[t.length - 1] - t[0]);
        double avg = t.length / span, peak = 0;
        for (int i = 0, j = 0; i < t.length; i++) {
            while (t[i] - t[j] > 4) j++;
            peak = Math.max(peak, (i - j + 1) / 4.0);
        }
        double nps = 0.6 * avg + 0.4 * peak;
        return (int) Math.clamp(Math.round(8 + nps * 7.5), 1, 99);
    }
}
