package dev.dtxconv.transcribe;

/** A detected drum hit at song time {@code time} seconds; {@code strength} is its confidence relative to its lane's threshold (1 when unknown). */
public record Hit(double time, Lane lane, double strength) {
    public Hit(double time, Lane lane) {
        this(time, lane, 1);
    }
}
