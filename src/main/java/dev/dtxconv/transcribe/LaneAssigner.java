package dev.dtxconv.transcribe;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Stems;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Turns 5-class detector hits (BD, SD, TT, HH, CY) into DTX lanes using the DrumSep stems. */
public final class LaneAssigner {
    public record RawHit(double t, String cls) {}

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
        List<Double> crashes = new ArrayList<>();
        for (RawHit h : raw) {
            Lane lane = Lane.valueOf(h.cls());
            double t = Onsets.refine(stems.get(lane.stem), h.t());
            if (lane == Lane.CY) crashes.add(t);
            else out.add(new Hit(t, lane));
        }
        out.addAll(new Cymbals(stems).crashes(crashes.stream().mapToDouble(Double::doubleValue).sorted().toArray()));
        out.sort(Comparator.comparingDouble(Hit::time));
        return out;
    }

    private double[] times(List<RawHit> raw, String cls, String stem) {
        Audio a = stems.get(stem);
        return raw.stream().filter(h -> h.cls().equals(cls)).mapToDouble(h -> Onsets.refine(a, h.t())).sorted().toArray();
    }
}
