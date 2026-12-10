package dev.dtxconv.pipeline;

import dev.dtxconv.audio.Audio;
import dev.dtxconv.audio.Stems;
import dev.dtxconv.audio.Wav;
import dev.dtxconv.chart.Difficulty;
import dev.dtxconv.chart.Fills;
import dev.dtxconv.chart.Hands;
import dev.dtxconv.chart.LeftFoot;
import dev.dtxconv.chart.Note;
import dev.dtxconv.chart.Quantizer;
import dev.dtxconv.dtx.DtxWriter;
import dev.dtxconv.env.Ffmpeg;
import dev.dtxconv.keysound.Slicer;
import dev.dtxconv.rhythm.TempoMap;
import dev.dtxconv.rhythm.TempoMapBuilder;
import dev.dtxconv.transcribe.Hit;
import dev.dtxconv.transcribe.LaneAssigner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public final class Converter {
    /** {@code art} is a file with embedded cover art, or null. */
    public record Options(Path outRoot, TempoMapBuilder.Mode tempo, String title, String artist, Path art) {}

    static final String CHIPS = "chips", JACKET = "jacket.jpg";

    private Converter() {}

    /** Converts the analysed input into a song folder under {@code outRoot}; returns that folder. */
    public static Path convert(Options o, Analysis a) throws IOException {
        a.separate();
        Audio mix = Wav.read(a.mix);
        double[][] beats = a.beats();
        Stems stems = new Stems(a.stems);
        LaneAssigner assigner = new LaneAssigner(stems);
        List<Hit> hits = a.laneModel() ? assigner.direct(a.hits()) : assigner.assign(a.hits());
        TempoMap map = TempoMapBuilder.build(beats[0], beats[1], mix.seconds(), o.tempo());
        double phase = Quantizer.phaseError(hits, map);
        map = TempoMapBuilder.build(shift(beats[0], phase), shift(beats[1], phase), mix.seconds(), o.tempo());
        Hands.Result hands = Hands.limit(hits, map);
        List<Note> notes = LeftFoot.alternate(Quantizer.quantize(hands.played(), map));
        List<Fills.Fill> fills = Fills.detect(notes, map);
        double previewStart = Preview.start(mix, notes, map);

        Path dir = o.outRoot().resolve(folderName(o.artist(), o.title()));
        Path chips = dir.resolve(CHIPS);
        Files.createDirectories(chips);
        try (var old = Files.list(chips)) {
            for (Path p : old.toList()) Files.delete(p);
        }
        System.err.println("» Cutting keysounds...");
        Slicer slicer = new Slicer(mix, chips);
        List<Slicer.Slice> slices = new ArrayList<>();
        Map<String, List<Note>> byStem = notes.stream().collect(Collectors.groupingBy(n -> n.lane().stem));
        for (var e : byStem.entrySet()) {
            // A dropped hit ends the slice before it, so its sound stays in the BGM.
            double[] cuts = hands.dropped().stream().filter(h -> h.lane().stem.equals(e.getKey())).mapToDouble(Hit::time).toArray();
            slices.addAll(slicer.cut(stems.get(e.getKey()), e.getValue(), cuts));
            stems.release(e.getKey());
        }

        System.err.println("» Encoding BGM and preview...");
        Path bgmWav = a.work.resolve("bgm.wav");
        Wav.writeFloat(bgmWav, delay(mix, map.pad() + Slicer.PRE));
        Ffmpeg.toOgg(bgmWav, dir.resolve("bgm.ogg"), 0, 0);
        Ffmpeg.toOgg(a.mix, dir.resolve("pre.ogg"), previewStart, Preview.LENGTH);
        if (o.art() != null) {
            Ffmpeg.coverArt(o.art(), dir.resolve(JACKET));
            Jacket.trimBorders(dir.resolve(JACKET));
        }

        var meta = new DtxWriter.Meta(o.title(), o.artist(), Difficulty.level(notes), "pre.ogg",
                o.art() != null ? JACKET : null, "bgm.ogg", CHIPS);
        DtxWriter.write(dir.resolve("master.dtx"), meta, map, slices, fills);
        DtxWriter.writeSetDef(dir, o.title(), "master.dtx");
        report(map, notes, meta.dlevel());
        if (!hands.dropped().isEmpty()) System.err.printf("  dropped %d hits that needed a third hand%n", hands.dropped().size());
        System.err.printf("  fills: %d, preview at %.1fs, art: %s%n", fills.size(), previewStart, o.art() != null ? "embedded" : "none");
        return dir;
    }

    static double[] shift(double[] times, double by) {
        return java.util.Arrays.stream(times).map(t -> t + by).toArray();
    }

    static Audio delay(Audio a, double seconds) {
        int pad = (int) Math.round(seconds * a.rate());
        Audio out = Audio.silent(a.ch().length, a.frames() + pad, a.rate());
        for (int c = 0; c < a.ch().length; c++) System.arraycopy(a.ch()[c], 0, out.ch()[c], pad, a.frames());
        return out;
    }

    static String folderName(String artist, String title) {
        String name = (artist == null || artist.isBlank() ? "" : artist + " - ") + title;
        return name.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").strip();
    }

    private static void report(TempoMap map, List<Note> notes, int level) {
        Map<String, Long> lanes = new TreeMap<>(notes.stream().collect(Collectors.groupingBy(n -> n.lane().name(), Collectors.counting())));
        double[] err = notes.stream()
                .mapToDouble(n -> Math.abs(map.timeAt(n.position()) - map.pad() - n.onset()) * 1000).sorted().toArray();
        System.err.printf("  tempo: %s, %.2f BPM start, %d/4, lead-in %.2fs%n",
                map.fixed() ? "fixed" : "variable", map.bpm(map.leadBeats()), map.beatsPerBar(), map.pad());
        System.err.printf("  notes: %d %s, DLEVEL %d%n", notes.size(), lanes, level);
        if (err.length > 0)
            System.err.printf("  quantize shift: median %.1f ms, p95 %.1f ms%n", err[err.length / 2], err[err.length * 95 / 100]);
    }
}
