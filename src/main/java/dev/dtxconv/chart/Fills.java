package dev.dtxconv.chart;

import dev.dtxconv.rhythm.TempoMap;
import dev.dtxconv.transcribe.Lane;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Finds drum fills: tom/snare runs where timekeeping stops, resolving into a crash on the next downbeat. */
public final class Fills {
    public record Fill(int startBeat, int endBeat) {}

    static final int[] SPANS = {4, 2, 1};
    static final Set<Lane> FILL = EnumSet.of(Lane.SD, Lane.HT, Lane.LT, Lane.FT);
    static final Set<Lane> TOMS = EnumSet.of(Lane.HT, Lane.LT, Lane.FT);
    static final Set<Lane> KEEP = EnumSet.of(Lane.HH, Lane.HHO, Lane.RD);

    private Fills() {}

    public static List<Fill> detect(List<Note> notes, TempoMap map) {
        List<Fill> out = new ArrayList<>();
        for (int m = 2; m < map.measures(); m++) {
            int down = map.firstBeat(m);
            boolean crash = notes.stream().anyMatch(n -> n.beat() == down && n.num() == 0 && (n.lane() == Lane.CY || n.lane() == Lane.LC));
            if (!crash) continue;
            for (int span : SPANS) {
                if (span <= map.beatsIn(m - 1) && qualifies(notes, down - span, down, span)) {
                    out.add(new Fill(down - span, down));
                    break;
                }
            }
        }
        return out;
    }

    static boolean qualifies(List<Note> notes, int from, int to, int span) {
        int fill = 0, toms = 0, keep = 0;
        for (Note n : notes) {
            if (n.beat() < from || n.beat() >= to) continue;
            if (FILL.contains(n.lane())) fill++;
            if (TOMS.contains(n.lane())) toms++;
            if (KEEP.contains(n.lane())) keep++;
        }
        return fill >= 3 * span && keep <= span && (toms > 0 || fill >= 4 * span);
    }
}
