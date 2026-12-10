package dev.dtxconv.chart;

import dev.dtxconv.transcribe.Hit;
import dev.dtxconv.transcribe.Lane;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HandsTest {
    static List<Lane> lanes(List<Hit> hits) {
        return hits.stream().map(Hit::lane).sorted().toList();
    }

    @Test
    void dropsTheWeakestOfThreeHandPads() {
        var r = Hands.limit(List.of(new Hit(5.0, Lane.CY, 2), new Hit(5.0, Lane.FT, 1.5), new Hit(5.003, Lane.SD, 1.8),
                new Hit(5.0, Lane.BD, 1)), QuantizerTest.map());
        assertEquals(List.of(Lane.SD, Lane.BD, Lane.CY), lanes(r.played()));
        assertEquals(List.of(Lane.FT), lanes(r.dropped()));
    }

    @Test
    void breaksTiesByPad() {
        var r = Hands.limit(List.of(new Hit(5.0, Lane.CY), new Hit(5.0, Lane.HT), new Hit(5.0, Lane.SD)), QuantizerTest.map());
        assertEquals(List.of(Lane.HT), lanes(r.dropped()));
    }

    @Test
    void countsThreePadsInAQuickRun() {
        var r = Hands.limit(List.of(new Hit(5.0, Lane.HT, 1.2), new Hit(5.03, Lane.LT, 1.1), new Hit(5.05, Lane.FT, 1.3)), QuantizerTest.map());
        assertEquals(List.of(Lane.LT), lanes(r.dropped()));
    }

    @Test
    void keepsTwoHandsAndFeetAndOpenClosedHatAsOnePad() {
        List<Hit> hits = List.of(new Hit(5.0, Lane.HH), new Hit(5.0, Lane.HHO), new Hit(5.0, Lane.SD),
                new Hit(5.0, Lane.BD), new Hit(5.0, Lane.LP), new Hit(5.25, Lane.CY), new Hit(5.25, Lane.FT));
        assertTrue(Hands.limit(hits, QuantizerTest.map()).dropped().isEmpty());
    }
}
