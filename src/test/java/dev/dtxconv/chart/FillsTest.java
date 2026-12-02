package dev.dtxconv.chart;

import dev.dtxconv.transcribe.Lane;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FillsTest {
    static void groove(List<Note> notes, int from, int to) {
        for (int b = from; b < to; b++)
            for (int k = 0; k < 2; k++) notes.add(new Note(Lane.HH, b, k, 2, 0));
    }

    @Test
    void detectsTomFillIntoCrash() {
        List<Note> notes = new ArrayList<>();
        groove(notes, 4, 14);
        for (int b = 14; b < 16; b++)
            for (int k = 0; k < 4; k++) notes.add(new Note(k < 2 ? Lane.SD : Lane.HT, b, k, 4, 0));
        notes.add(new Note(Lane.CY, 16, 0, 1, 0));
        groove(notes, 16, 24);
        var fills = Fills.detect(notes, QuantizerTest.map());
        assertEquals(List.of(new Fills.Fill(14, 16)), fills);
    }

    @Test
    void ignoresCrashAfterPlainGroove() {
        List<Note> notes = new ArrayList<>();
        groove(notes, 4, 16);
        notes.add(new Note(Lane.CY, 16, 0, 1, 0));
        assertTrue(Fills.detect(notes, QuantizerTest.map()).isEmpty());
    }
}
