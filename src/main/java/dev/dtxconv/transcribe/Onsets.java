package dev.dtxconv.transcribe;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Dsp;

final class Onsets {
    private static final double SEARCH = 0.03;

    private Onsets() {}

    /** Snaps a coarse onset (detector frame resolution) to the attack in {@code stem}, at ~1 ms precision. */
    static double refine(Audio stem, double t) {
        int hop = stem.rate() / 1000;
        double start = Math.max(0, t - SEARCH);
        double[] env = Dsp.envelope(stem, start, t + SEARCH, hop);
        if (env.length == 0) return t;
        int peak = 0;
        for (int i = 1; i < env.length; i++) if (env[i] > env[peak]) peak = i;
        int low = 0;
        for (int i = 1; i <= peak; i++) if (env[i] < env[low]) low = i;
        double floor = env[low];
        if (env[peak] < 1e-4 || env[peak] < floor * 2) return t;
        double half = floor + 0.5 * (env[peak] - floor);
        int k = low;
        while (k < peak && env[k] < half) k++;
        return start + (double) Math.max(0, k - 1) * hop / stem.rate();
    }
}
