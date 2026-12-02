package dev.dtxconv.transcribe;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Stems;
import dev.dtxconv.transcribe.LaneAssigner.RawHit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Decides hi-hat / ride / crash for every cymbal-family hit, then open vs closed hats and left vs right crashes. */
final class Cymbals {
    static final double DETECTOR_PRIOR = 1.5, AMBIGUOUS = 1.25;
    /** The detector rarely mistakes a crash for a hat (unlike a ride), so that move needs extra stem evidence. */
    static final double HAT_NOT_CRASH = 3;
    /** A stem's reference level never drops below this share of the loudest one, so bleed-only stems are not boosted. */
    static final double QUIET_STEM = 0.25;
    static final double SHORT_RING = 0.25, LONG_RING = 0.45, NOISY = 0.35;
    /** Open when the tail is this much stronger than the song's typical (closed) hat, and above the absolute floor. */
    static final double OPEN_HH = 0.3, OPEN_REL = 1.6;
    static final double MIN_SPLIT = 2, MIN_SEPARATION = 3, MIN_SHARE = 0.15;
    private static final int HH = 0, RIDE = 1, CRASH = 2;


    private final Audio[] stems;
    Cymbals(Stems s) {
        stems = new Audio[]{s.get("hh"), s.get("ride"), s.get("crash")};
    }

    List<Hit> assign(List<RawHit> raw) {
        List<RawHit> hits = raw.stream().filter(h -> h.cls().equals("HH") || h.cls().equals("CY")).toList();
        double[][] e = new double[hits.size()][3];
        for (int i = 0; i < hits.size(); i++)
            for (int s = 0; s < 3; s++) e[i][s] = stems[s].rms(hits.get(i).t() - 0.005, hits.get(i).t() + 0.05);
        double[] ref = new double[3];
        for (int s = 0; s < 3; s++) {
            final int col = s;
            double[] v = Arrays.stream(e).mapToDouble(r -> r[col]).sorted().toArray();
            ref[s] = Math.max(1e-6, v.length == 0 ? 0 : v[v.length * 9 / 10]);
        }
        double loudest = Arrays.stream(ref).max().orElse(1e-6);
        for (int s = 0; s < 3; s++) ref[s] = Math.max(ref[s], QUIET_STEM * loudest);
        List<List<Double>> times = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (int i = 0; i < hits.size(); i++) {
            RawHit h = hits.get(i);
            double next = i + 1 < hits.size() ? hits.get(i + 1).t() : Double.MAX_VALUE;
            int s = choose(e[i], ref, h.cls().equals("HH"), h.t(), next);
            times.get(s).add(Onsets.refine(stems[s], h.t()));
        }
        List<Hit> out = new ArrayList<>(hiHats(sorted(times.get(HH))));
        for (double t : times.get(RIDE)) out.add(new Hit(t, Lane.RD));
        out.addAll(crashes(sorted(times.get(CRASH))));
        return out;
    }

    private int choose(double[] e, double[] ref, boolean detectorSaysHat, double t, double next) {
        double[] score = new double[3];
        for (int s = 0; s < 3; s++) score[s] = e[s] / ref[s] * ((s == HH) == detectorSaysHat ? DETECTOR_PRIOR : 1);
        if (detectorSaysHat) score[CRASH] /= HAT_NOT_CRASH;
        int best = 0, second = 1;
        for (int s = 0; s < 3; s++) if (score[s] > score[best]) best = s;
        for (int s = 0; s < 3; s++) if (s != best && (second == best || score[s] > score[second])) second = s;
        if (score[best] >= AMBIGUOUS * score[second]) return best;
        return fit(second, t, next) > fit(best, t, next) ? second : best;
    }

    /** How well the hit, as heard in stem {@code s}, matches that instrument's typical envelope and spectrum (0-1). */
    private double fit(int s, double t, double next) {
        double ring = Timbre.ring(stems[s], t, next), flat = Timbre.flatness(stems[s], t);
        return switch (s) {
            case HH -> Double.isNaN(ring) ? 0.5 : ring < SHORT_RING ? 1 : 0;
            case RIDE -> flat < NOISY && (Double.isNaN(ring) || ring > SHORT_RING) ? 1 : 0;
            default -> !Double.isNaN(ring) && ring > LONG_RING ? (flat > NOISY ? 1 : 0.5) : 0;
        };
    }

    private List<Hit> hiHats(double[] t) {
        Audio hh = stems[HH];
        double[] ratio = new double[t.length];
        for (int i = 0; i < t.length; i++) {
            double next = i + 1 < t.length ? t[i + 1] : Double.MAX_VALUE;
            ratio[i] = next > t[i] + 0.15 ? hh.rms(t[i] + 0.09, t[i] + 0.15) / (hh.rms(t[i], t[i] + 0.03) + 1e-9) : 0;
        }
        double[] measured = Arrays.stream(ratio).filter(r -> r > 0).sorted().toArray();
        double cut = Math.max(OPEN_HH, measured.length == 0 ? 0 : OPEN_REL * measured[measured.length / 2]);
        List<Hit> out = new ArrayList<>();
        for (int i = 0; i < t.length; i++) out.add(new Hit(t[i], ratio[i] > cut ? Lane.HHO : Lane.HH));
        return out;
    }

    /** Splits crashes into two instruments when brightness/ring/position form two clearly separate groups. */
    private List<Hit> crashes(double[] t) {
        Audio crash = stems[CRASH];
        double[][] raw = new double[t.length][];
        for (int i = 0; i < t.length; i++) {
            double next = i + 1 < t.length ? t[i + 1] : Double.MAX_VALUE;
            raw[i] = new double[]{Math.log(Timbre.centroid(crash, t[i]) + 1), Timbre.ring(crash, t[i], next), Timbre.pan(crash, t[i])};
        }
        List<Hit> out = new ArrayList<>();
        double[][] x = Cluster.scale(raw, 0.15, 0.2, 0.15);
        Cluster.Result r = t.length >= 4 ? Cluster.kmeans(x, 2) : null;
        boolean split = r != null && r.centers().length == 2
                && Cluster.dist(r.centers()[0], r.centers()[1]) >= MIN_SPLIT
                && Cluster.separation(x, r) >= MIN_SEPARATION
                && Math.min(r.sizes()[0], r.sizes()[1]) >= Math.max(2, MIN_SHARE * t.length);
        int left = split ? leftCluster(raw, r.labels()) : -1;
        for (int i = 0; i < t.length; i++) out.add(new Hit(t[i], split && r.labels()[i] == left ? Lane.LC : Lane.CY));
        return out;
    }

    /** The cluster further left; if both sit at the same position, the brighter (usually smaller) crash. */
    private static int leftCluster(double[][] raw, int[] labels) {
        double[] pan = new double[2], bright = new double[2];
        int[] n = new int[2];
        for (int i = 0; i < raw.length; i++) {
            pan[labels[i]] += raw[i][2];
            bright[labels[i]] += raw[i][0];
            n[labels[i]]++;
        }
        for (int j = 0; j < 2; j++) { pan[j] /= n[j]; bright[j] /= n[j]; }
        if (Math.abs(pan[0] - pan[1]) > 0.05) return pan[0] < pan[1] ? 0 : 1;
        return bright[0] > bright[1] ? 0 : 1;
    }

    private static double[] sorted(List<Double> v) {
        return v.stream().mapToDouble(Double::doubleValue).sorted().toArray();
    }
}
