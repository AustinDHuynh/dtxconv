package dev.dtxconv.rhythm;

import java.util.Arrays;

/**
 * Beat grid on the chart timeline (chart time = song time + pad).
 * Measure 000 is a constant-tempo lead-in of {@code leadBeats}; later measures hold {@code beatsPerBar}.
 */
public record TempoMap(double[] beatTimes, int leadBeats, int beatsPerBar, double pad, boolean fixed) {

    public int beats() {
        return beatTimes.length - 1;
    }

    public double timeAt(double beat) {
        int i = (int) Math.max(0, Math.min(beats() - 1, Math.floor(beat)));
        return beatTimes[i] + (beat - i) * (beatTimes[i + 1] - beatTimes[i]);
    }

    public double beatAt(double time) {
        int i = Arrays.binarySearch(beatTimes, time);
        if (i < 0) i = -i - 2;
        i = Math.max(0, Math.min(beats() - 1, i));
        return i + (time - beatTimes[i]) / (beatTimes[i + 1] - beatTimes[i]);
    }

    public double beatLength(int beat) {
        int i = Math.max(0, Math.min(beats() - 1, beat));
        return beatTimes[i + 1] - beatTimes[i];
    }

    public double bpm(int beat) {
        return 60.0 / beatLength(beat);
    }

    public int measureOf(int beat) {
        return beat < leadBeats ? 0 : 1 + (beat - leadBeats) / beatsPerBar;
    }

    public int firstBeat(int measure) {
        return measure == 0 ? 0 : leadBeats + (measure - 1) * beatsPerBar;
    }

    public int beatsIn(int measure) {
        return measure == 0 ? leadBeats : beatsPerBar;
    }

    public int measures() {
        return measureOf(beats() - 1) + 1;
    }
}
