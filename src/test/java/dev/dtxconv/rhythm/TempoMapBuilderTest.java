package dev.dtxconv.rhythm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TempoMapBuilderTest {
    static double[] grid(double start, double period, int n, int every) {
        double[] t = new double[(n + every - 1) / every];
        for (int i = 0; i < t.length; i++) t[i] = start + i * every * period;
        return t;
    }

    @Test
    void steadyTempoBecomesFixed() {
        double[] beats = grid(0.8, 0.5, 200, 1);
        for (int i = 0; i < beats.length; i++) beats[i] += (i % 2 == 0 ? 0.004 : -0.004);
        TempoMap m = TempoMapBuilder.build(beats, grid(0.8, 0.5, 200, 4), 100, TempoMapBuilder.Mode.AUTO);
        assertTrue(m.fixed());
        assertEquals(120, m.bpm(m.leadBeats() + 10), 0.05);
        assertEquals(4, m.beatsPerBar());
        assertEquals(0.8 + m.pad(), m.beatTimes()[m.leadBeats()], 0.01);
        assertTrue(m.pad() + 0.8 >= TempoMapBuilder.MIN_LEAD_SECONDS);
    }

    @Test
    void driftingTempoStaysVariable() {
        double[] beats = new double[300];
        for (int i = 1; i < beats.length; i++) beats[i] = beats[i - 1] + 0.5 - i * 0.0004;
        double[] downs = new double[75];
        for (int i = 0; i < downs.length; i++) downs[i] = beats[i * 4];
        TempoMap m = TempoMapBuilder.build(beats, downs, beats[299], TempoMapBuilder.Mode.AUTO);
        assertFalse(m.fixed());
        for (int i = 0; i < 290; i++) assertEquals(beats[i] + m.pad(), m.beatTimes()[m.leadBeats() + i], 0.002);
    }

    @Test
    void detectsTripleMeter() {
        double[] beats = grid(0, 0.4, 120, 1);
        TempoMap m = TempoMapBuilder.build(beats, grid(0, 0.4, 120, 3), 48, TempoMapBuilder.Mode.FIXED);
        assertEquals(3, m.beatsPerBar());
        assertEquals(0, (m.beats() - m.leadBeats()) % 3);
    }

    @Test
    void beatAndTimeAreInverse() {
        TempoMap m = TempoMapBuilder.build(grid(1, 0.45, 100, 1), grid(1, 0.45, 100, 4), 45, TempoMapBuilder.Mode.VARIABLE);
        for (double b = 0; b < m.beats(); b += 0.37) assertEquals(b, m.beatAt(m.timeAt(b)), 1e-9);
    }
}
