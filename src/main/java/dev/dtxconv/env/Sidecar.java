package dev.dtxconv.env;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The uv-managed Python environment that runs the ML models. */
public final class Sidecar {
    /** 2.7.x is the last line whose CUDA 11.8 wheels still carry sm_50 kernels (Maxwell, e.g. GTX 970). */
    static final String TORCH = "2.7.1";
    static final List<String> PACKAGES = List.of(
            "audio-separator[cpu]==0.49.1", "soundfile",
            "beat_this @ https://github.com/CPJKU/beat_this/archive/main.zip",
            "adtof_pytorch @ git+https://github.com/xavriley/ADTOF-pytorch");

    private final Path home;
    private final String device;

    public Sidecar(Path home, String device) {
        this.home = home;
        this.device = device;
    }

    public static Path defaultHome() {
        String base = System.getenv("LOCALAPPDATA");
        return Path.of(base != null ? base : System.getProperty("user.home"), "dtxconv");
    }

    public Path python() {
        Path win = home.resolve("venv/Scripts/python.exe");
        return Files.exists(win) ? win : home.resolve("venv/bin/python");
    }

    public void install(boolean gpu) throws IOException {
        Files.createDirectories(home);
        Proc.run(List.of("uv", "venv", "--python", "3.11", "--allow-existing", home.resolve("venv").toString()));
        String index = "https://download.pytorch.org/whl/" + (gpu ? "cu118" : "cpu");
        uvInstall(List.of("torch==" + TORCH, "torchaudio==" + TORCH, "--index-url", index));
        uvInstall(PACKAGES);
    }

    private void uvInstall(List<String> args) throws IOException {
        List<String> cmd = new ArrayList<>(List.of("uv", "pip", "install", "--python", python().toString()));
        cmd.addAll(args);
        Proc.run(cmd);
    }

    public Path models() {
        return home.resolve("models");
    }

    public JsonNode run(String stage, Path input, Path out, String... extra) throws IOException {
        List<String> cmd = new ArrayList<>(List.of(python().toString(), "-I", script().toString(), stage,
                "--models", models().toString(), "--device", device));
        if (input != null) cmd.addAll(List.of("--input", input.toString()));
        if (out != null) cmd.addAll(List.of("--out", out.toString()));
        cmd.addAll(List.of(extra));
        String stdout = Proc.run(cmd).strip();
        return new ObjectMapper().readTree(stdout.substring(stdout.lastIndexOf('\n') + 1));
    }

    private Path script() throws IOException {
        Path target = home.resolve("dtxside.py");
        try (InputStream in = Sidecar.class.getResourceAsStream("/sidecar/dtxside.py")) {
            if (in == null) throw new IOException("Missing bundled sidecar script");
            byte[] bytes = in.readAllBytes();
            if (!Files.exists(target) || !java.util.Arrays.equals(Files.readAllBytes(target), bytes)) Files.write(target, bytes);
        }
        return target;
    }
}
