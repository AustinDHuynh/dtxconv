package dev.dtxconv.audio;

public final class Dsp {
    private Dsp() {}

    /** In-place radix-2 FFT; length must be a power of two. */
    public static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int u = i + k, v = u + len / 2;
                    double xr = re[v] * cr - im[v] * ci, xi = re[v] * ci + im[v] * cr;
                    re[v] = re[u] - xr; im[v] = im[u] - xi;
                    re[u] += xr; im[u] += xi;
                    double nr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = nr;
                }
            }
        }
    }

    /** Magnitude spectrum (size/2 bins of rate/size Hz) of a Hann-windowed mono frame starting at t. */
    public static double[] spectrum(Audio a, double t, int size) {
        double[] re = new double[size], im = new double[size];
        int start = a.frameAt(t);
        for (int i = 0; i < size && start + i < a.frames(); i++) {
            double s = 0;
            for (float[] c : a.ch()) s += c[start + i];
            re[i] = s * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (size - 1)));
        }
        fft(re, im);
        double[] mag = new double[size / 2];
        for (int k = 0; k < mag.length; k++) mag[k] = Math.hypot(re[k], im[k]);
        return mag;
    }

    /** Mono amplitude envelope: mean |x| per hop-sized frame over [t0, t1). */
    public static double[] envelope(Audio a, double t0, double t1, int hop) {
        int s = a.frameAt(t0), e = a.frameAt(t1);
        double[] env = new double[Math.max(0, (e - s) / hop)];
        for (int f = 0; f < env.length; f++) {
            double sum = 0;
            for (float[] c : a.ch())
                for (int i = s + f * hop, end = i + hop; i < end; i++) sum += Math.abs(c[i]);
            env[f] = sum / (hop * a.ch().length);
        }
        return env;
    }
}
