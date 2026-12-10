package dev.dtxconv.chart;

import dev.dtxconv.rhythm.TempoMap;
import dev.dtxconv.transcribe.Hit;
import dev.dtxconv.transcribe.Lane;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** A drummer has two hands: no more than two hand pads may sound on one grid position or within {@link #WINDOW}. */
public final class Hands {
    public record Result(List<Hit> played, List<Hit> dropped) {}

    static final Set<Lane> HAND = EnumSet.of(Lane.HH, Lane.HHO, Lane.SD, Lane.HT, Lane.LT, Lane.FT, Lane.CY, Lane.LC, Lane.RD);
    /** Hand-made charts never put three hand pads this close together. */
    static final double WINDOW = 0.06;
    /** Hits further apart than this never share a grid position. */
    static final double REACH = 0.25;
    /** The weaker hit has less confidence; on a tie, toms go first, then hats and ride, then snare, then crashes. */
    static final Comparator<Hit> WEAKER = Comparator.comparingDouble(Hit::strength).thenComparingInt(h -> switch (h.lane()) {
        case CY, LC -> 3;
        case SD -> 2;
        case HH, HHO, RD -> 1;
        default -> 0;
    });

    private Hands() {}

    public static Result limit(List<Hit> hits, TempoMap map) {
        List<Hit> sorted = hits.stream().sorted(Comparator.comparingDouble(Hit::time)).toList();
        List<Hit> hands = new ArrayList<>();
        Set<Hit> dropped = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Hit h : sorted) {
            if (!HAND.contains(h.lane())) continue;
            double at = Quantizer.snap(h, map).position();
            List<Hit> group = new ArrayList<>(List.of(h));
            for (int i = hands.size() - 1; i >= 0 && h.time() - hands.get(i).time() < REACH; i--) {
                Hit k = hands.get(i);
                if (h.time() - k.time() < WINDOW || Quantizer.snap(k, map).position() == at) group.add(k);
            }
            hands.add(h);
            while (group.stream().map(g -> g.lane().pad()).distinct().count() > 2) {
                Hit weakest = Collections.min(group, WEAKER);
                group.remove(weakest);
                hands.remove(weakest);
                dropped.add(weakest);
            }
        }
        return new Result(sorted.stream().filter(h -> !dropped.contains(h)).toList(),
                sorted.stream().filter(dropped::contains).toList());
    }
}
