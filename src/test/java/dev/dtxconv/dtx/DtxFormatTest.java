package dev.dtxconv.dtx;

import dev.dtxconv.rhythm.TempoMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DtxFormatTest {
    @Test
    void base36RoundTrips() {
        for (int n = 0; n <= Base36.MAX; n++) assertEquals(n, Base36.parse(Base36.of(n)));
        assertEquals("ZZ", Base36.of(1295));
        assertThrows(IllegalArgumentException.class, () -> Base36.of(1296));
    }

    @Test
    void measureLineUsesSmallestResolution() {
        MeasureLine l = new MeasureLine();
        l.put(0, 16, "01");
        l.put(8, 16, "02");
        assertEquals("0102", l.render());
        l.put(1, 3, "03");
        assertEquals("010003020000", l.render());
    }

    @Test
    void bpmTrackDoesNotDrift() {
        double[] t = new double[401];
        for (int i = 1; i < t.length; i++) t[i] = t[i - 1] + 0.5 + 0.0123 * Math.sin(i * 0.7);
        TempoMap map = new TempoMap(t, 4, 4, 0, false);
        BpmTrack track = new BpmTrack(map);
        double bpm = Double.parseDouble(track.initial), time = t[map.leadBeats()];
        for (int b = map.leadBeats(); b < map.beats(); b++) {
            String id = track.changes.get(b);
            if (id != null) bpm = Double.parseDouble(track.ids.entrySet().stream()
                    .filter(e -> e.getValue().equals(id)).findFirst().orElseThrow().getKey());
            time += 60 / bpm;
            assertEquals(t[b + 1], time, 0.002, "beat " + b);
        }
    }
}
