package dev.dtxconv.pipeline;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dtxconv.env.Ffmpeg;
import dev.dtxconv.env.Sidecar;
import dev.dtxconv.transcribe.LaneAssigner;
import dev.dtxconv.transcribe.LaneAssigner.RawHit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Runs (or reuses cached) decoding, separation, beat tracking and transcription for one input file. */
public final class Analysis {
    private static final ObjectMapper JSON = new ObjectMapper();

    public final Path work, mix, stems;
    private final Sidecar sidecar;

    public Analysis(Path input, Path home, Sidecar sidecar) throws IOException {
        this.sidecar = sidecar;
        this.work = home.resolve("work").resolve(hash(input));
        this.mix = work.resolve("mix.wav");
        this.stems = work.resolve("stems");
        Files.createDirectories(stems);
        if (!Files.exists(mix)) step("Decoding", () -> {
            Path tmp = work.resolve("mix.tmp.wav");
            Ffmpeg.decode(input, tmp);
            return Files.move(tmp, mix);
        });
    }

    public void separate() throws IOException {
        if (!Files.exists(stems.resolve("drums.wav")))
            step("Separating drums (Demucs)", () -> sidecar.run("separate", mix, stems));
        if (!Files.exists(stems.resolve("crash.wav")))
            step("Splitting drum kit (DrumSep)", () -> sidecar.run("drumsep", stems.resolve("drums.wav"), stems));
    }

    public double[][] beats() throws IOException {
        JsonNode j = cached("beats.json", "Tracking beats", () -> sidecar.run("beats", mix, null));
        return new double[][]{doubles(j.path("beats")), doubles(j.path("downbeats"))};
    }

    public List<RawHit> hits() throws IOException {
        JsonNode j = cached("hits-all.json", "Transcribing drums (ADTOF)", () -> sidecar.run("drums", stems.resolve("drums.wav"), null));
        List<RawHit> out = new ArrayList<>();
        for (JsonNode h : j.path("hits")) {
            String cls = h.path("c").asText();
            if (h.path("p").asDouble() >= LaneAssigner.threshold(cls)) out.add(new RawHit(h.path("t").asDouble(), cls));
        }
        return out;
    }

    private interface Task<T> { T run() throws IOException; }

    private JsonNode cached(String name, String label, Task<JsonNode> task) throws IOException {
        Path f = work.resolve(name);
        if (Files.exists(f)) return JSON.readTree(f.toFile());
        JsonNode j = step(label, task);
        JSON.writeValue(f.toFile(), j);
        return j;
    }

    private static <T> T step(String label, Task<T> task) throws IOException {
        System.err.println("» " + label + "...");
        long t0 = System.nanoTime();
        T r = task.run();
        System.err.printf("  done in %.1fs%n", (System.nanoTime() - t0) / 1e9);
        return r;
    }

    private static double[] doubles(JsonNode arr) {
        double[] d = new double[arr.size()];
        for (int i = 0; i < d.length; i++) d[i] = arr.get(i).asDouble();
        return d;
    }

    private static String hash(Path file) throws IOException {
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-1"))) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(((DigestInputStream) in).getMessageDigest().digest()).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
