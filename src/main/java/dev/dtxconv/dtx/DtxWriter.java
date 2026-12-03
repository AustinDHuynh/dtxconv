package dev.dtxconv.dtx;

import dev.dtxconv.chart.Fills.Fill;
import dev.dtxconv.chart.Note;
import dev.dtxconv.keysound.Slicer.Slice;
import dev.dtxconv.rhythm.TempoMap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Writes a DTX file (UTF-16LE with BOM, CRLF), the encoding DTXMania 4 / DTXCreatorAL use. */
public final class DtxWriter {
    /** {@code image} (may be null) is used as jacket, loading screen and play background. */
    public record Meta(String title, String artist, int dlevel, String preview, String image, String bgm, String chipDir) {}

    static final int BGM_ID = 1, FIRST_WAV = 2, WAV_SLOTS = Base36.MAX - 1;

    private final TempoMap map;
    private final Map<Integer, Map<Integer, MeasureLine>> measures = new TreeMap<>();
    private final Map<Integer, List<String>> wavDefs = new TreeMap<>();

    private DtxWriter(TempoMap map) {
        this.map = map;
    }

    public static void write(Path file, Meta meta, TempoMap map, List<Slice> slices, List<Fill> fills) throws IOException {
        new DtxWriter(map).render(file, meta, slices, fills);
    }

    private void render(Path file, Meta meta, List<Slice> slices, List<Fill> fills) throws IOException {
        List<String> out = new ArrayList<>(List.of("; Created by dtxconv", "",
                "#TITLE: " + meta.title(), "#ARTIST: " + meta.artist(), "#PREVIEW: " + meta.preview()));
        if (meta.image() != null)
            for (String key : List.of("PREIMAGE", "STAGEFILE", "BACKGROUND")) out.add("#" + key + ": " + meta.image());
        BpmTrack bpm = new BpmTrack(map);
        out.add("#BPM: " + bpm.initial);
        out.add("#DLEVEL: " + meta.dlevel());
        out.add("");
        out.add("#WAV" + Base36.of(BGM_ID) + ": " + meta.bgm());
        out.add("#BGMWAV: " + Base36.of(BGM_ID));
        bpm.ids.forEach((v, id) -> out.add("#BPM" + id + ": " + v));

        List<Slice> order = new ArrayList<>(slices);
        order.sort(Comparator.comparingDouble((Slice s) -> s.note().position()).thenComparingInt(s -> s.note().lane().channel));
        boolean redefine = order.size() > WAV_SLOTS;
        for (int i = 0; i < order.size(); i++) {
            Note n = order.get(i).note();
            String id = Base36.of(FIRST_WAV + i % WAV_SLOTS);
            int m = chip(n.lane().channel, n.beat(), n.num(), n.den(), id);
            String def = "#WAV" + id + ": " + meta.chipDir() + "/" + order.get(i).file();
            wavDefs.computeIfAbsent(redefine ? m : -1, k -> new ArrayList<>()).add(def);
        }
        bpm.changes.forEach((beat, id) -> chip(0x08, beat, 0, 1, id));
        for (Fill f : fills) {
            chip(0x53, f.startBeat(), 0, 1, "01");
            chip(0x53, f.endBeat(), 0, 1, "02");
        }
        chip(0x01, 0, 0, 1, Base36.of(BGM_ID));
        out.addAll(wavDefs.getOrDefault(-1, List.of()));
        out.add("");

        // DTXMania keeps a bar length until the next #xxx02 (unlike BMS), so every change is written, including back to 1.
        int lastBeats = 4;
        for (int m = 0; m < map.measures(); m++) {
            out.addAll(wavDefs.getOrDefault(m, List.of()));
            int beats = map.beatsIn(m);
            if (beats != lastBeats) out.add("#%03d02: %s".formatted(m, BpmTrack.format(beats / 4.0, 4)));
            lastBeats = beats;
            for (var e : measures.getOrDefault(m, Map.of()).entrySet())
                out.add("#%03d%02X: %s".formatted(m, e.getKey(), e.getValue().render()));
        }
        Files.write(file, bom(String.join("\r\n", out) + "\r\n"));
    }

    public static void writeSetDef(Path dir, String title, String dtxFile) throws IOException {
        String text = String.join("\r\n", "#TITLE: " + title, "", "#L4LABEL: MASTER", "#L4FILE: " + dtxFile, "");
        Files.write(dir.resolve("SET.DEF"), bom(text));
    }

    /** Places a chip at beat + num/den; returns its measure. */
    private int chip(int channel, int beat, int num, int den, String id) {
        int m = map.measureOf(beat);
        int inMeasure = beat - map.firstBeat(m);
        measures.computeIfAbsent(m, k -> new TreeMap<>()).computeIfAbsent(channel, k -> new MeasureLine())
                .put(inMeasure * den + num, map.beatsIn(m) * den, id);
        return m;
    }

    static byte[] bom(String text) {
        byte[] body = text.getBytes(StandardCharsets.UTF_16LE);
        byte[] out = new byte[body.length + 2];
        out[0] = (byte) 0xFF;
        out[1] = (byte) 0xFE;
        System.arraycopy(body, 0, out, 2, body.length);
        return out;
    }
}
