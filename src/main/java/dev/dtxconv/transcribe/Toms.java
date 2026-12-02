package dev.dtxconv.transcribe;

import dev.dtxconv.audio.Audio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Assigns tom hits to HT/LT/FT by clustering body pitch (semitones) together with stereo position. */
final class Toms {
    static final double PAN_WEIGHT = 6;
    static final double MERGE_SEMITONES = 2.5;
    static final double MERGE_PAN = 0.15 * PAN_WEIGHT;

    private Toms() {}

    static List<Hit> assign(Audio toms, double[] t) {
        if (t.length == 0) return List.of();
        double[] pitch = new double[t.length];
        for (int i = 0; i < t.length; i++) {
            double hz = Timbre.fundamental(toms, t[i]);
            pitch[i] = hz > 0 ? 12 * Math.log(hz / 440) / Math.log(2) : Double.NaN;
        }
        double fallback = median(pitch);
        double[][] f = new double[t.length][];
        for (int i = 0; i < t.length; i++)
            f[i] = new double[]{Double.isFinite(pitch[i]) ? pitch[i] : fallback, Timbre.pan(toms, t[i]) * PAN_WEIGHT};

        Cluster.Result r = Cluster.kmeans(f, 3);
        int k = r.centers().length;
        int[] group = new int[k];
        for (int j = 0; j < k; j++) {
            group[j] = j;
            for (int i = 0; i < j; i++) {
                double[] a = r.centers()[i], b = r.centers()[j];
                if (Math.abs(a[0] - b[0]) < MERGE_SEMITONES && Math.abs(a[1] - b[1]) < MERGE_PAN) { group[j] = group[i]; break; }
            }
        }
        double[] groupPitch = new double[k];
        int[] groupSize = new int[k];
        for (int j = 0; j < k; j++) {
            groupPitch[group[j]] += r.centers()[j][0] * r.sizes()[j];
            groupSize[group[j]] += r.sizes()[j];
        }
        List<Integer> used = new ArrayList<>();
        for (int g = 0; g < k; g++) if (groupSize[g] > 0) used.add(g);
        used.sort(Comparator.comparingDouble(g -> -groupPitch[g] / groupSize[g]));
        Lane[] lanes = switch (used.size()) {
            case 1 -> new Lane[]{Lane.HT};
            case 2 -> new Lane[]{Lane.HT, Lane.FT};
            default -> new Lane[]{Lane.HT, Lane.LT, Lane.FT};
        };
        List<Hit> out = new ArrayList<>();
        for (int i = 0; i < t.length; i++) out.add(new Hit(t[i], lanes[used.indexOf(group[r.labels()[i]])]));
        return out;
    }

    private static double median(double[] v) {
        double[] s = Arrays.stream(v).filter(Double::isFinite).sorted().toArray();
        return s.length == 0 ? 0 : s[s.length / 2];
    }
}
