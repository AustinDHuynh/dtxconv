package dev.dtxconv.transcribe;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Dsp;

/** Per-hit timbre features measured on a single stem. */
final class Timbre {
    static final int FRAME = 2048;

    private Timbre() {}

    /** Late/early energy ratio: ~0 for choked or short sounds, approaching 1 for long rings. NaN if the next hit is too close. */
    static double ring(Audio a, double t, double next) {
        double end = Math.min(next, t + 0.3);
        if (end < t + 0.12) return Double.NaN;
        double early = a.rms(t, t + 0.04);
        return early < 1e-6 ? Double.NaN : a.rms(t + 0.08, end) / early;
    }

    /** Spectral centroid in Hz. */
    static double centroid(Audio a, double t) {
        double[] mag = Dsp.spectrum(a, t, FRAME);
        double binHz = (double) a.rate() / FRAME, num = 0, den = 1e-12;
        for (int k = 1; k < mag.length; k++) {
            num += k * binHz * mag[k];
            den += mag[k];
        }
        return num / den;
    }

    /** Spectral flatness over 1-12 kHz: near 1 for noisy wash (crash), lower for pitched/bell tones (ride). */
    static double flatness(Audio a, double t) {
        double[] mag = Dsp.spectrum(a, t + 0.01, FRAME);
        double binHz = (double) a.rate() / FRAME, logSum = 0, sum = 0;
        int n = 0;
        for (int k = (int) (1000 / binHz); k < Math.min(mag.length, 12000 / binHz); k++, n++) {
            double m = mag[k] + 1e-12;
            logSum += Math.log(m);
            sum += m;
        }
        return n == 0 ? 0 : Math.exp(logSum / n) / (sum / n);
    }

    /** Stereo position from -1 (left) to 1 (right). */
    static double pan(Audio a, double t) {
        double l = a.rms(0, t, t + 0.15), r = a.rms(1, t, t + 0.15);
        return (r - l) / Math.max(1e-9, r + l);
    }

    /** Fundamental (Hz) of the ringing body 30-200 ms after the hit, by normalised autocorrelation over 50-400 Hz. */
    static double fundamental(Audio a, double t) {
        int s = a.frameAt(t + 0.03), e = a.frameAt(t + 0.2);
        double[] x = new double[Math.max(0, e - s)];
        for (int i = 0; i < x.length; i++) for (float[] c : a.ch()) x[i] += c[s + i];
        int minLag = a.rate() / 400, maxLag = Math.min(a.rate() / 50, x.length / 2);
        if (maxLag <= minLag + 1) return 0;
        double[] r = new double[maxLag + 2];
        double best = -1;
        for (int lag = minLag; lag <= maxLag + 1; lag++) {
            double xy = 0, xx = 1e-12, yy = 1e-12;
            for (int i = 0; i + lag < x.length; i++) {
                xy += x[i] * x[i + lag];
                xx += x[i] * x[i];
                yy += x[i + lag] * x[i + lag];
            }
            r[lag] = xy / Math.sqrt(xx * yy);
            if (lag <= maxLag) best = Math.max(best, r[lag]);
        }
        for (int lag = minLag + 1; lag <= maxLag; lag++)
            if (r[lag] >= 0.9 * best && r[lag] >= r[lag - 1] && r[lag] >= r[lag + 1]) return (double) a.rate() / lag;
        return 0;
    }
}
