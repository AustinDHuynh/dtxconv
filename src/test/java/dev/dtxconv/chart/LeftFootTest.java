package dev.dtxconv.chart;

import dev.dtxconv.transcribe.Lane;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LeftFootTest {
    static Note kick(double t) {
        return new Note(Lane.BD, 0, 0, 1, t);
    }

    @Test
    void alternatesFastRunsAndPairs() {
        List<Note> in = new ArrayList<>(List.of(kick(1.0), kick(2.0), kick(2.08),
                kick(3.0), kick(3.08), kick(3.16), kick(3.24), new Note(Lane.SD, 0, 0, 1, 3.0)));
        List<Lane> lanes = LeftFoot.alternate(in).stream().filter(n -> n.lane() != Lane.SD)
                .sorted(Comparator.comparingDouble(Note::onset)).map(Note::lane).toList();
        assertEquals(List.of(Lane.BD, Lane.BD, Lane.LBD, Lane.BD, Lane.LBD, Lane.BD, Lane.LBD), lanes);
    }

    @Test
    void alternationRestartsAfterAKickKeptOnTheRight() {
        List<Note> in = List.of(kick(3.0), kick(3.08), kick(3.16), kick(3.24), new Note(Lane.LP, 0, 0, 1, 3.03));
        List<Lane> lanes = LeftFoot.alternate(in).stream().filter(n -> n.lane() != Lane.LP)
                .sorted(Comparator.comparingDouble(Note::onset)).map(Note::lane).toList();
        assertEquals(List.of(Lane.BD, Lane.BD, Lane.LBD, Lane.BD), lanes);
    }

    @Test
    void keepsKicksOnTheRightWhileTheHatPedalPlays() {
        List<Note> in = List.of(kick(2.0), kick(2.08), new Note(Lane.LP, 0, 0, 1, 2.1));
        List<Lane> lanes = LeftFoot.alternate(in).stream().filter(n -> n.lane() != Lane.LP).map(Note::lane).toList();
        assertEquals(List.of(Lane.BD, Lane.BD), lanes);
    }
}
