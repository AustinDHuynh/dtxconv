package dev.dtxconv.cli;

import dev.dtxconv.env.Ffmpeg;
import dev.dtxconv.env.Sidecar;
import dev.dtxconv.pipeline.Analysis;
import dev.dtxconv.pipeline.Converter;
import dev.dtxconv.rhythm.TempoMapBuilder;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.nio.file.Path;
import java.util.concurrent.Callable;

@Command(name = "convert", description = "Converts an audio file into a DTXMania song folder.")
final class ConvertCommand implements Callable<Integer> {
    @Parameters(index = "0", description = "Input audio file (anything ffmpeg can decode).")
    Path input;

    @Option(names = {"-o", "--out"}, description = "Folder to create the song folder in (e.g. your DTXMania songs folder).", defaultValue = ".")
    Path out;

    @Option(names = "--tempo", description = "auto, fixed or variable (default: ${DEFAULT-VALUE}).", defaultValue = "auto")
    TempoMapBuilder.Mode tempo;

    @Option(names = "--device", description = "auto, cpu or cuda (default: ${DEFAULT-VALUE}).", defaultValue = "auto")
    String device;

    @Option(names = "--detector", description = "auto (the trained lane model if installed, else ADTOF) or adtof (default: ${DEFAULT-VALUE}).",
            defaultValue = "auto")
    Analysis.Detector detector;

    @Option(names = "--title", description = "Overrides the title tag.")
    String title;

    @Option(names = "--artist", description = "Overrides the artist tag.")
    String artist;

    @Override
    public Integer call() throws Exception {
        Ffmpeg.Probe probe = Ffmpeg.probe(input);
        String name = input.getFileName().toString().replaceFirst("\\.[^.]+$", "");
        String t = title != null ? title : probe.title() != null ? probe.title() : name;
        String a = artist != null ? artist : probe.artist() != null ? probe.artist() : "";
        Path home = Sidecar.defaultHome();
        Analysis analysis = new Analysis(input, home, new Sidecar(home, device), detector);
        var options = new Converter.Options(out, tempo, t, a, probe.hasArt() ? input : null);
        Path dir = Converter.convert(options, analysis);
        System.out.println(dir.toAbsolutePath());
        return 0;
    }
}
