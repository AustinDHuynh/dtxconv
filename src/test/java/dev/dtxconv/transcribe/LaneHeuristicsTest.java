package dev.dtxconv.transcribe;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Stems;
import dev.dtxconv.audio.Wav;
import dev.dtxconv.transcribe.LaneAssigner.RawHit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

class LaneHeuristicsTest {
    static final int RATE = 44100;
    static final Random RNG = new Random(7);

    /** Adds a hit at t: tone(seconds since hit) shaped by exp decay, panned (-1..1). */
    static void hit(Audio a, double t, double decay, double pan, DoubleUnaryOperator tone) {
        int s = a.frameAt(t);
        for (int i = 0; s + i < a.frames() && i < RATE * 2; i++) {
            double x = i / (double) RATE, v = tone.applyAsDouble(x) * Math.exp(-x / decay) * 0.5;
            a.ch()[0][s + i] += (float) (v * (1 - pan) / 2);
            a.ch()[1][s + i] += (float) (v * (1 + pan) / 2);
        }
    }

    static DoubleUnaryOperator sine(double hz) {
        return x -> Math.sin(2 * Math.PI * hz * x);
    }

    static DoubleUnaryOperator noise() {
        return x -> RNG.nextGaussian() * 0.5;
    }

    @Test
    void tomsOrderedByPitch() {
        Audio toms = Audio.silent(2, RATE * 12, RATE);
        double[] hz = {220, 150, 100};
        Lane[] expect = {Lane.HT, Lane.LT, Lane.FT};
        double[] t = new double[9];
        for (int i = 0; i < t.length; i++) {
            t[i] = 0.5 + i;
            hit(toms, t[i], 0.25, -0.3 + 0.3 * (i % 3), sine(hz[i % 3]));
        }
        List<Hit> hits = Toms.assign(toms, t);
        for (int i = 0; i < t.length; i++) assertEquals(expect[i % 3], hits.get(i).lane(), "hit " + i);
    }

    @Test
    void singleCrashIsNotSplit(@TempDir Path dir) throws Exception {
        Audio crash = Audio.silent(2, RATE * 20, RATE);
        List<RawHit> raw = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            hit(crash, 1 + i * 1.5, 0.7 + 0.1 * RNG.nextDouble(), 0.2 + 0.05 * RNG.nextGaussian(), noise());
            raw.add(new RawHit(1 + i * 1.5, "CY"));
        }
        for (String s : new String[]{"hh", "ride"}) Wav.writeFloat(dir.resolve(s + ".wav"), Audio.silent(2, RATE * 20, RATE));
        Wav.writeFloat(dir.resolve("crash.wav"), crash);
        assertTrue(new Cymbals(new Stems(dir)).assign(raw).stream().allMatch(h -> h.lane() == Lane.CY));
    }

    @Test
    void cymbalsFollowStemsAndCrashesSplit(@TempDir Path dir) throws Exception {
        Audio hh = Audio.silent(2, RATE * 20, RATE), ride = Audio.silent(2, RATE * 20, RATE), crash = Audio.silent(2, RATE * 20, RATE);
        List<RawHit> raw = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            hit(hh, 0.5 + i * 0.5, 0.02, 0, noise());
            raw.add(new RawHit(0.5 + i * 0.5, "CY"));
        }
        for (int i = 0; i < 4; i++) {
            hit(ride, 4 + i * 0.6, 0.4, 0.3, x -> Math.sin(2 * Math.PI * 3200 * x) + 0.1 * RNG.nextGaussian());
            raw.add(new RawHit(4 + i * 0.6, "HH"));
        }
        for (int i = 0; i < 8; i++) {
            boolean left = i % 2 == 0;
            hit(crash, 7 + i * 1.5, 0.8, left ? -0.7 : 0.7, noise());
            raw.add(new RawHit(7 + i * 1.5, "CY"));
        }
        Wav.writeFloat(dir.resolve("hh.wav"), hh);
        Wav.writeFloat(dir.resolve("ride.wav"), ride);
        Wav.writeFloat(dir.resolve("crash.wav"), crash);

        List<Hit> hits = new Cymbals(new Stems(dir)).assign(raw);
        hits.sort((a, b) -> Double.compare(a.time(), b.time()));

        assertEquals(18, hits.size());
        for (int i = 0; i < 6; i++) assertEquals(Lane.HH, hits.get(i).lane(), "hat " + i);
        for (int i = 6; i < 10; i++) assertEquals(Lane.RD, hits.get(i).lane(), "ride " + i);
        for (int i = 10; i < 18; i++) assertEquals(i % 2 == 0 ? Lane.LC : Lane.CY, hits.get(i).lane(), "crash " + i);
    }

    @Test
    void laneModelKeepsTheStrongestOfExclusiveLanes() {
        List<RawHit> kept = LaneAssigner.strongest(List.of(new RawHit(1.0, "HH", 0.25), new RawHit(1.01, "HHO", 0.6),
                new RawHit(1.0, "BD", 0.5), new RawHit(2.0, "CY", 0.7), new RawHit(2.0, "RD", 0.3),
                new RawHit(3.0, "HT", 0.4), new RawHit(3.1, "LT", 0.4)));
        assertEquals(List.of("BD", "CY", "HHO", "HT", "LT"), kept.stream().map(RawHit::cls).sorted().toList());
    }
}
