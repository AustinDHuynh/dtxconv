package dev.dtxconv.transcribe;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Stems;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Turns 5-class detector hits (BD, SD, TT, HH, CY) into DTX lanes using the DrumSep stems. */
public final class LaneAssigner {
    /** A detector peak; {@code p} is its strength above the local average, {@code strength} that over its class's threshold. */
    public record RawHit(double t, String cls, double p, double strength) {
        public RawHit(double t, String cls, double p) {
            this(t, cls, p, 1);
        }

        public RawHit(double t, String cls) {
            this(t, cls, 1);
        }
    }

    /** Lane-model peaks closer than this on mutually exclusive lanes are one hit. */
    static final double SAME_HIT = 0.03;

    /** ADTOF peak thresholds per class; its defaults except toms, which it under-reports. */
    static final Map<String, Double> THRESHOLD = Map.of("BD", 0.22, "SD", 0.24, "TT", 0.2, "HH", 0.22, "CY", 0.30);

    public static double threshold(String cls) {
        return THRESHOLD.getOrDefault(cls, 0.3);
    }

    private final Stems stems;

    public LaneAssigner(Stems stems) {
        this.stems = stems;
    }

    public List<Hit> assign(List<RawHit> raw) {
        List<Hit> out = new ArrayList<>();
        for (Lane lane : new Lane[]{Lane.BD, Lane.SD})
            for (double t : times(raw, lane.name(), lane.stem)) out.add(new Hit(t, lane));
        out.addAll(Toms.assign(stems.get("toms"), times(raw, "TT", "toms")));
        out.addAll(new Cymbals(stems).assign(raw));
        out.sort(Comparator.comparingDouble(Hit::time));
        return out;
    }

    /** For hits already named by DTX lane (the trained model): only onset refinement and the left/right crash split. */
    public List<Hit> direct(List<RawHit> raw) {
        List<Hit> out = new ArrayList<>();
        List<RawHit> crashes = new ArrayList<>();
        for (RawHit h : strongest(raw)) {
            Lane lane = Lane.valueOf(h.cls());
            double t = Onsets.refine(stems.get(lane.stem), h.t());
            if (lane == Lane.CY) crashes.add(new RawHit(t, h.cls(), h.p(), h.strength()));
            else out.add(new Hit(t, lane, h.strength()));
        }
        crashes.sort(Comparator.comparingDouble(RawHit::t));
        List<Hit> sides = new Cymbals(stems).crashes(crashes.stream().mapToDouble(RawHit::t).toArray());
        for (int i = 0; i < sides.size(); i++) out.add(new Hit(sides.get(i).time(), sides.get(i).lane(), crashes.get(i).strength()));
        out.sort(Comparator.comparingDouble(Hit::time));
        return out;
    }

    /**
     * Each lane has its own output, so one stroke can fire several lanes that cannot sound together
     * (closed and open hat, two toms, crash and ride); only the strongest of those is kept.
     */
    static List<RawHit> strongest(List<RawHit> raw) {
        List<RawHit> sorted = raw.stream().sorted(Comparator.comparingDouble(RawHit::t)).toList();
        List<RawHit> kept = new ArrayList<>();
        for (RawHit h : sorted) {
            int rival = -1;
            for (int i = kept.size() - 1; i >= 0 && h.t() - kept.get(i).t() < SAME_HIT; i--)
                if (family(kept.get(i).cls()).equals(family(h.cls()))) rival = i;
            if (rival < 0) kept.add(h);
            else if (h.p() > kept.get(rival).p()) kept.set(rival, h);
        }
        return kept;
    }

    private static String family(String lane) {
        return switch (lane) {
            case "HH", "HHO" -> "hat";
            case "HT", "LT", "FT" -> "tom";
            case "CY", "RD" -> "cymbal";
            default -> lane;
        };
    }

    private double[] times(List<RawHit> raw, String cls, String stem) {
        Audio a = stems.get(stem);
        return raw.stream().filter(h -> h.cls().equals(cls)).mapToDouble(h -> Onsets.refine(a, h.t())).sorted().toArray();
    }
}
