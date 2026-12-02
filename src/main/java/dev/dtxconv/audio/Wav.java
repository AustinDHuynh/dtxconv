package dev.dtxconv.audio;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/** Minimal RIFF/WAVE reader (PCM 16/24/32, float 32/64) and writer (PCM 16, float 32). */
public final class Wav {
    private Wav() {}

    public static Audio read(Path path) throws IOException {
        ByteBuffer buf = ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.getInt(0) != 0x46464952 || buf.getInt(8) != 0x45564157) throw new IOException("Not a WAV: " + path);
        int pos = 12, format = 0, channels = 0, rate = 0, bits = 0;
        while (pos + 8 <= buf.limit()) {
            int id = buf.getInt(pos);
            long size = Integer.toUnsignedLong(buf.getInt(pos + 4));
            int body = pos + 8;
            if (id == 0x20746d66) { // "fmt "
                format = buf.getShort(body) & 0xffff;
                channels = buf.getShort(body + 2);
                rate = buf.getInt(body + 4);
                bits = buf.getShort(body + 14);
                if (format == 0xfffe) format = buf.getShort(body + 24) & 0xffff;
            } else if (id == 0x61746164) { // "data"
                long avail = Math.min(size, buf.limit() - body);
                return decode(buf, body, avail, format, channels, rate, bits);
            }
            pos = (int) (body + size + (size & 1));
        }
        throw new IOException("No data chunk: " + path);
    }

    private static Audio decode(ByteBuffer b, int off, long len, int fmt, int chs, int rate, int bits) throws IOException {
        int bps = bits / 8;
        int frames = (int) (len / ((long) bps * chs));
        Audio a = Audio.silent(chs, frames, rate);
        int p = off;
        for (int i = 0; i < frames; i++) {
            for (int c = 0; c < chs; c++, p += bps) {
                a.ch()[c][i] = switch (fmt * 100 + bits) {
                    case 116 -> b.getShort(p) / 32768f;
                    case 124 -> ((b.get(p) & 0xff) | (b.get(p + 1) & 0xff) << 8 | b.get(p + 2) << 16) / 8388608f;
                    case 132 -> b.getInt(p) / 2147483648f;
                    case 332 -> b.getFloat(p);
                    case 364 -> (float) b.getDouble(p);
                    default -> throw new IOException("Unsupported WAV format " + fmt + "/" + bits);
                };
            }
        }
        return a;
    }

    public static void write16(Path path, Audio a) throws IOException {
        write(path, a, false);
    }

    public static void writeFloat(Path path, Audio a) throws IOException {
        write(path, a, true);
    }

    private static void write(Path path, Audio a, boolean flt) throws IOException {
        int chs = a.ch().length, bps = flt ? 4 : 2, frames = a.frames();
        long data = (long) frames * chs * bps;
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(0x46464952).putInt((int) (36 + data)).putInt(0x45564157)
                .putInt(0x20746d66).putInt(16).putShort((short) (flt ? 3 : 1)).putShort((short) chs)
                .putInt(a.rate()).putInt(a.rate() * chs * bps).putShort((short) (chs * bps)).putShort((short) (bps * 8))
                .putInt(0x61746164).putInt((int) data);
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path), 1 << 16)) {
            out.write(h.array());
            ByteBuffer row = ByteBuffer.allocate(chs * bps).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < frames; i++) {
                row.clear();
                for (float[] c : a.ch()) {
                    if (flt) row.putFloat(c[i]);
                    else row.putShort((short) Math.round(Math.max(-1f, Math.min(1f, c[i])) * 32767f));
                }
                out.write(row.array());
            }
        }
    }
}
