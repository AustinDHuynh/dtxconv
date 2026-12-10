package dev.dtxconv.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(name = "dtxconv", mixinStandardHelpOptions = true, version = "dtxconv 0.1",
        description = "Converts audio into keysounded DTXMania drum charts.",
        subcommands = {ConvertCommand.class, SetupCommand.class})
public final class Main {
    public static void main(String[] args) {
        System.exit(new CommandLine(new Main()).setCaseInsensitiveEnumValuesAllowed(true).execute(WindowsArgs.recover(args)));
    }
}
