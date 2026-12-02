package dev.dtxconv.audio;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Lazily loaded, cached stem WAVs ({@code <dir>/<name>.wav}). */
public final class Stems {
    private final Path dir;
    private final Map<String, Audio> cache = new HashMap<>();

    public Stems(Path dir) {
        this.dir = dir;
    }

    public Audio get(String name) {
        return cache.computeIfAbsent(name, n -> {
            try {
                return Wav.read(dir.resolve(n + ".wav"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    public void release(String name) {
        cache.remove(name);
    }
}
