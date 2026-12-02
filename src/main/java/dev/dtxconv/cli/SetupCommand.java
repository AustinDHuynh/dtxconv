package dev.dtxconv.cli;

import dev.dtxconv.env.Proc;
import dev.dtxconv.env.Sidecar;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.util.concurrent.Callable;

@Command(name = "setup", description = "Installs or checks the Python ML environment (needs uv and ffmpeg on PATH).")
final class SetupCommand implements Callable<Integer> {
    @Option(names = "--gpu", description = "Install CUDA 11.8 PyTorch (NVIDIA GPUs from Maxwell/GTX 900 on).")
    boolean gpu;

    @Option(names = "--check", description = "Only report the current environment.")
    boolean check;

    @Override
    public Integer call() throws Exception {
        for (String tool : new String[]{"ffmpeg", "ffprobe"}) {
            if (!Proc.available(tool)) {
                System.err.println(tool + " not found on PATH (winget install Gyan.FFmpeg)");
                return 1;
            }
        }
        Sidecar sidecar = new Sidecar(Sidecar.defaultHome(), "cpu");
        if (!check) sidecar.install(gpu);
        System.out.println("python: " + sidecar.python());
        System.out.println("torch:  " + sidecar.run("check", null, null));
        return 0;
    }
}
