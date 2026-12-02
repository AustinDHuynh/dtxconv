package dev.dtxconv.chart;

import dev.dtxconv.transcribe.Lane;

/** A chart note at beat {@code beat + num/den}; {@code onset} is the source hit's song time. */
public record Note(Lane lane, int beat, int num, int den, double onset) {

    public double position() {
        return beat + (double) num / den;
    }
}
