package dev.dtxconv.env;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class Proc {
    private Proc() {}

    /** Runs a command, streaming its stderr to ours, and returns its stdout. */
    public static String run(List<String> cmd) throws IOException {
        Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        p.getOutputStream().close();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            int code = p.waitFor();
            if (code != 0) throw new IOException("Command failed (" + code + "): " + String.join(" ", cmd));
        } catch (InterruptedException e) {
            p.destroy();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted: " + cmd.getFirst(), e);
        }
        return out;
    }

    public static boolean available(String exe) {
        try {
            run(List.of(exe, "-version"));
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
