package dev.dtxconv.chart;

import dev.dtxconv.transcribe.Lane;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Double-pedal layout: fast kick runs alternate right (BD) and left (LBD) foot, as hand-made charts do. */
public final class LeftFoot {
    static final double MAX_GAP = 0.11;
    static final int MIN_RUN = 2;

    private LeftFoot() {}

    public static List<Note> alternate(List<Note> notes) {
        List<Note> out = new ArrayList<>(notes.stream().filter(n -> n.lane() != Lane.BD).toList());
        List<Note> kicks = notes.stream().filter(n -> n.lane() == Lane.BD).sorted(Comparator.comparingDouble(Note::onset)).toList();
        double[] pedal = notes.stream().filter(n -> n.lane() == Lane.LP).mapToDouble(Note::onset).toArray();
        for (int i = 0; i < kicks.size(); ) {
            int j = i + 1;
            while (j < kicks.size() && kicks.get(j).onset() - kicks.get(j - 1).onset() < MAX_GAP) j++;
            boolean lastLeft = true; // so each run starts on the right foot
            for (int k = i; k < j; k++) {
                Note n = kicks.get(k);
                // The left foot is busy on the hi-hat pedal; the alternation then continues from the right foot.
                boolean busy = java.util.Arrays.stream(pedal).anyMatch(p -> Math.abs(p - n.onset()) < MAX_GAP);
                boolean left = j - i >= MIN_RUN && !lastLeft && !busy;
                lastLeft = left;
                out.add(left ? new Note(Lane.LBD, n.beat(), n.num(), n.den(), n.onset()) : n);
            }
            i = j;
        }
        return out;
    }
}
