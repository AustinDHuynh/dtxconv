package dev.dtxconv.chart;

import dev.dtxconv.rhythm.TempoMap;
import dev.dtxconv.transcribe.Hit;
import dev.dtxconv.transcribe.Lane;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuantizerTest {
    static TempoMap map() {
        double[] t = new double[65];
        for (int i = 0; i < t.length; i++) t[i] = i * 0.5;
        return new TempoMap(t, 4, 4, 0, true);
    }

    @Test
    void snapsToSixteenthsAndTriplets() {
        TempoMap m = map();
        Note sixteenth = Quantizer.snap(new Hit(10 * 0.5 + 0.125 + 0.006, Lane.SD), m);
        assertEquals(10, sixteenth.beat());
        assertEquals(1, sixteenth.num());
        assertEquals(4, sixteenth.den());
        Note triplet = Quantizer.snap(new Hit(10 * 0.5 + 0.5 / 3 - 0.004, Lane.SD), m);
        assertEquals(1, triplet.num());
        assertEquals(3, triplet.den());
        Note next = Quantizer.snap(new Hit(11 * 0.5 - 0.003, Lane.BD), m);
        assertEquals(11, next.beat());
        assertEquals(0, next.num());
    }

    @Test
    void dropsDuplicatesOnSamePad() {
        List<Note> notes = Quantizer.quantize(List.of(
                new Hit(5.0, Lane.HH), new Hit(5.02, Lane.HHO), new Hit(5.0, Lane.BD), new Hit(5.005, Lane.SD)), map());
        assertEquals(3, notes.size());
        assertEquals(Lane.HH, notes.getFirst().lane());
    }

    @Test
    void keepsHatPedalWithAHandStroke() {
        List<Note> notes = Quantizer.quantize(List.of(new Hit(5.0, Lane.HH), new Hit(5.002, Lane.LP)), map());
        assertEquals(List.of(Lane.HH, Lane.LP), notes.stream().map(Note::lane).toList());
    }
}
