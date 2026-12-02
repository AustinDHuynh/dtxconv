package dev.dtxconv.rhythm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class TempoMapBuilder {
    public enum Mode { AUTO, FIXED, VARIABLE }

    static final double MAX_FIXED_RMS = 0.015;
    static final double MIN_LEAD_SECONDS = 2.0;

    private TempoMapBuilder() {}

    /** Builds a chart grid from tracked beats/downbeats (song seconds) covering {@code duration} seconds of audio. */
    public static TempoMap build(double[] beats, double[] downbeats, double duration, Mode mode) {
        if (beats.length < 4) throw new IllegalArgumentException("Too few beats tracked: " + beats.length);
        int bpb = beatsPerBar(beats, downbeats);
        int first = nearestBeat(beats, downbeats.length > 0 ? downbeats[0] : beats[0]);
        double[] song = Arrays.copyOfRange(beats, first, beats.length);

        double[] fit = linearFit(song);
        boolean fixed = mode == Mode.FIXED || (mode == Mode.AUTO && fit[2] < MAX_FIXED_RMS);
        if (fixed) for (int i = 0; i < song.length; i++) song[i] = fit[0] + fit[1] * i;
        else song = smooth(song, 3);

        double p0 = fixed ? fit[1] : median(diffs(song, 0, Math.min(song.length, 9)));
        int lead = (int) Math.ceil((song[0] + MIN_LEAD_SECONDS) / p0);
        double pad = lead * p0 - song[0];

        List<Double> t = new ArrayList<>();
        for (int i = 0; i < lead; i++) t.add(i * p0);
        for (double s : song) t.add(s + pad);
        double tail = fixed ? fit[1] : median(diffs(song, Math.max(0, song.length - 9), song.length));
        double end = duration + pad + tail;
        while (t.getLast() < end || (t.size() - 1 - lead) % bpb != 0) t.add(t.getLast() + tail);
        return new TempoMap(t.stream().mapToDouble(Double::doubleValue).toArray(), lead, bpb, pad, fixed);
    }

    static int beatsPerBar(double[] beats, double[] downbeats) {
        int[] counts = new int[16];
        for (int i = 1; i < downbeats.length; i++) {
            int n = nearestBeat(beats, downbeats[i]) - nearestBeat(beats, downbeats[i - 1]);
            if (n > 1 && n < counts.length) counts[n]++;
        }
        int best = 4;
        for (int n = 2; n < counts.length; n++) if (counts[n] > counts[best]) best = n;
        return best;
    }

    static int nearestBeat(double[] beats, double t) {
        int i = Arrays.binarySearch(beats, t);
        if (i >= 0) return i;
        i = -i - 1;
        if (i == 0) return 0;
        if (i == beats.length) return beats.length - 1;
        return t - beats[i - 1] < beats[i] - t ? i - 1 : i;
    }

    /** Least squares t = a + b*i; returns {a, b, rmsResidual}. */
    static double[] linearFit(double[] t) {
        int n = t.length;
        double mi = (n - 1) / 2.0, mt = Arrays.stream(t).average().orElse(0), sxy = 0, sxx = 0;
        for (int i = 0; i < n; i++) {
            sxy += (i - mi) * (t[i] - mt);
            sxx += (i - mi) * (i - mi);
        }
        double b = sxy / sxx, a = mt - b * mi, err = 0;
        for (int i = 0; i < n; i++) err += Math.pow(t[i] - (a + b * i), 2);
        return new double[]{a, b, Math.sqrt(err / n)};
    }

    /** Local linear regression over ±w beats, removing tracker jitter while keeping tempo drift. */
    static double[] smooth(double[] t, int w) {
        double[] out = new double[t.length];
        for (int i = 0; i < t.length; i++) {
            int a = Math.max(0, i - w), b = Math.min(t.length, i + w + 1);
            double[] f = linearFit(Arrays.copyOfRange(t, a, b));
            out[i] = f[0] + f[1] * (i - a);
        }
        return out;
    }

    private static double[] diffs(double[] t, int from, int to) {
        double[] d = new double[Math.max(1, to - from - 1)];
        for (int i = from; i + 1 < to; i++) d[i - from] = t[i + 1] - t[i];
        return d;
    }

    private static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        return s[s.length / 2];
    }
}
