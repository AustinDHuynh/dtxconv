package dev.dtxconv.env;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class Ffmpeg {
    public static final int RATE = 44100;

    private Ffmpeg() {}

    public static void decode(Path in, Path wav) throws IOException {
        ffmpeg("-i", in.toString(), "-vn", "-ac", "2", "-ar", "" + RATE, "-c:a", "pcm_f32le", wav.toString());
    }

    /** Encodes to Ogg Vorbis, optionally starting at {@code start} seconds for {@code length} seconds. */
    public static void toOgg(Path in, Path ogg, double start, double length) throws IOException {
        List<String> args = new ArrayList<>();
        if (length > 0) args.addAll(List.of("-ss", fmt(start), "-t", fmt(length)));
        args.addAll(List.of("-i", in.toString()));
        if (length > 0) args.addAll(List.of("-af", "afade=t=in:d=1,afade=t=out:st=" + fmt(length - 2) + ":d=2"));
        args.addAll(List.of("-c:a", "libvorbis", "-q:a", "6", ogg.toString()));
        ffmpeg(args.toArray(String[]::new));
    }

    /** Tags (null when absent) and whether the file carries embedded cover art. */
    public record Probe(String title, String artist, boolean hasArt) {}

    public static Probe probe(Path in) throws IOException {
        String json = Proc.run(List.of("ffprobe", "-v", "quiet", "-print_format", "json", "-show_format", "-show_streams", in.toString()));
        JsonNode root = new ObjectMapper().readTree(json);
        List<JsonNode> tagSets = new ArrayList<>(List.of(root.path("format").path("tags")));
        boolean art = false;
        for (JsonNode s : root.path("streams")) {
            tagSets.add(s.path("tags"));
            art |= s.path("codec_type").asText().equals("video");
        }
        return new Probe(tag(tagSets, "title"), tag(tagSets, "artist"), art);
    }

    /** Extracts the embedded cover as a JPEG no wider than 1024 px. */
    public static void coverArt(Path in, Path jpg) throws IOException {
        ffmpeg("-i", in.toString(), "-an", "-map", "0:v:0", "-frames:v", "1", "-vf", "scale='min(1024,iw)':-2", "-q:v", "2", jpg.toString());
    }

    private static String tag(List<JsonNode> tagSets, String key) {
        for (JsonNode tags : tagSets) {
            for (var it = tags.properties().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (e.getKey().equalsIgnoreCase(key) && !e.getValue().asText().isBlank()) return e.getValue().asText().trim();
            }
        }
        return null;
    }

    private static void ffmpeg(String... args) throws IOException {
        List<String> cmd = new ArrayList<>(List.of("ffmpeg", "-y", "-v", "error"));
        cmd.addAll(List.of(args));
        Proc.run(cmd);
    }

    private static String fmt(double s) {
        return String.format(java.util.Locale.ROOT, "%.3f", Math.max(0, s));
    }
}
