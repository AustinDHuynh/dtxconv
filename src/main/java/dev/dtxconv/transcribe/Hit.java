package dev.dtxconv.transcribe;

/** A detected drum hit at song time {@code time} seconds. */
public record Hit(double time, Lane lane) {}
