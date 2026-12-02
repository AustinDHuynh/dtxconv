package dev.dtxconv.audio;

public record Audio(float[][] ch, int rate) {

    public static Audio silent(int channels, int frames, int rate) {
        return new Audio(new float[channels][frames], rate);
    }

    public int frames() {
        return ch[0].length;
    }

    public double seconds() {
        return (double) frames() / rate;
    }

    public int frameAt(double sec) {
        return (int) Math.max(0, Math.min(frames(), Math.round(sec * rate)));
    }

    /** Mono RMS over [t0, t1) seconds. */
    public double rms(double t0, double t1) {
        int a = frameAt(t0), b = frameAt(t1);
        if (b <= a) return 0;
        double sum = 0;
        for (float[] c : ch)
            for (int i = a; i < b; i++) sum += c[i] * c[i];
        return Math.sqrt(sum / ((b - a) * ch.length));
    }

    /** Per-channel RMS over [t0, t1) seconds. */
    public double rms(int channel, double t0, double t1) {
        int a = frameAt(t0), b = frameAt(t1);
        if (b <= a) return 0;
        double sum = 0;
        float[] c = ch[Math.min(channel, ch.length - 1)];
        for (int i = a; i < b; i++) sum += c[i] * c[i];
        return Math.sqrt(sum / (b - a));
    }
}
