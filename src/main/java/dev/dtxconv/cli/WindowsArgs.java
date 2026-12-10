package dev.dtxconv.cli;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * The Windows java launcher decodes arguments with the ANSI code page, which turns e.g. Japanese titles
 * and file names into '?'. This re-reads them from the UTF-16 command line. It expects the main class
 * to be named on the command line, as the start scripts and train/eval.py do; otherwise the arguments are kept.
 */
final class WindowsArgs {
    private WindowsArgs() {}

    static String[] recover(String[] args) {
        if (args.length == 0 || !System.getProperty("os.name").startsWith("Windows")) return args;
        try (Arena arena = Arena.ofConfined()) {
            Linker linker = Linker.nativeLinker();
            SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", arena), shell32 = SymbolLookup.libraryLookup("shell32", arena);
            MethodHandle commandLine = linker.downcallHandle(kernel32.findOrThrow("GetCommandLineW"), FunctionDescriptor.of(ADDRESS));
            MethodHandle split = linker.downcallHandle(shell32.findOrThrow("CommandLineToArgvW"), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
            MethodHandle free = linker.downcallHandle(kernel32.findOrThrow("LocalFree"), FunctionDescriptor.of(ADDRESS, ADDRESS));
            MemorySegment count = arena.allocate(JAVA_INT);
            MemorySegment argv = (MemorySegment) split.invokeExact((MemorySegment) commandLine.invokeExact(), count);
            if (argv.equals(MemorySegment.NULL)) return args;
            int n = count.get(JAVA_INT, 0);
            String[] all = new String[n];
            MemorySegment table = argv.reinterpret(n * ADDRESS.byteSize());
            for (int i = 0; i < n; i++) all[i] = table.getAtIndex(ADDRESS, i).reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_16LE);
            MemorySegment ignored = (MemorySegment) free.invokeExact(argv);
            // The launcher also expands '?' and '*' as file wildcards, so the count can differ: the arguments follow the main class.
            int main = Arrays.asList(all).indexOf(Main.class.getName());
            return main < 0 ? args : Arrays.copyOfRange(all, main + 1, n);
        } catch (Throwable t) {
            return args;
        }
    }
}
