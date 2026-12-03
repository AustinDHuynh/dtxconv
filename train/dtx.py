"""Minimal DTX reader: headers, WAV table and chips with absolute times."""
import re
from dataclasses import dataclass, field

DRUMS = {0x11: "HH", 0x12: "SD", 0x13: "BD", 0x14: "HT", 0x15: "LT", 0x16: "CY", 0x17: "FT",
         0x18: "HHO", 0x19: "RD", 0x1A: "LC", 0x1B: "LP", 0x1C: "LBD"}
# Channels that sound without being played: BGM, guitar and bass keysounds, and SE.
ACCOMP = {0x01, *range(0x20, 0x28), *range(0xA0, 0xA8), *range(0x61, 0x6A), *range(0x70, 0x7A),
          *range(0x80, 0x8A), *range(0x90, 0x93)}
MEASURE = re.compile(r"#(\d{3})([0-9A-Fa-f]{2})\s*:\s*([^;]*)")
HEADER = re.compile(r"#([A-Za-z0-9]+)(?:\s*:\s*|\s+)(.*)")
INDEXED = re.compile(r"(WAVVOL|WAVPAN|VOLUME|WAV|PAN|BPM)([0-9A-Za-z]{2})$")


@dataclass
class Chip:
    t: float
    ch: int
    id: str
    wav: str | None


@dataclass
class Chart:
    path: str
    headers: dict = field(default_factory=dict)
    chips: list = field(default_factory=list)
    wavs: dict = field(default_factory=dict)
    volume: dict = field(default_factory=dict)
    pan: dict = field(default_factory=dict)

    def dlevel(self):
        m = re.match(r"\d+", self.headers.get("DLEVEL", ""))
        return int(m.group()) if m else 0

    def drums(self):
        return [c for c in self.chips if c.ch in DRUMS]


def decode(b):
    if b[:2] in (b"\xff\xfe", b"\xfe\xff"):
        return b.decode("utf-16")
    try:
        return b.decode("utf-8-sig")
    except UnicodeDecodeError:
        return b.decode("cp932", "replace")


def read(path):
    with open(path, "rb") as f:
        text = decode(f.read())
    c = Chart(path)
    bpms, bars, tempo, raw = {}, {}, [], []
    for line in text.splitlines():
        line = line.strip()
        m = MEASURE.match(line)
        if m:
            measure, ch, data = int(m.group(1)), int(m.group(2), 16), re.sub(r"[\s_]", "", m.group(3))
            if ch == 0x02:
                bars[measure] = float(data)
                continue
            n = len(data) // 2
            for i in range(n):
                v = data[2 * i:2 * i + 2].upper()
                if v == "00":
                    continue
                if ch in (0x03, 0x08):
                    tempo.append((measure, i / n, ch, v))
                elif ch in DRUMS or ch in ACCOMP:
                    raw.append((measure, i / n, ch, v, c.wavs.get(v)))
            continue
        m = HEADER.match(line)
        if not m:
            continue
        key, value = m.group(1).upper(), m.group(2).strip()
        k = INDEXED.match(key)
        if not k:
            c.headers[key] = value
            continue
        kind, idx = k.group(1), k.group(2)
        if kind == "WAV":
            c.wavs[idx] = re.split(r"\s+;", value)[0]
        elif kind == "BPM":
            bpms[idx] = float(value.split()[0])
        else:
            try:
                (c.volume if "VOL" in kind else c.pan)[idx] = int(float(value.split()[0]))
            except (ValueError, IndexError):
                pass
    base = float(c.headers.get("BASEBPM", "0") or 0)
    start = float(re.split(r"\s", c.headers.get("BPM", "120"))[0] or 120)
    changes = {}
    for measure, frac, ch, v in tempo:
        bpm = int(v, 16) if ch == 0x03 else bpms.get(v)
        if bpm:
            changes.setdefault(measure, []).append((frac, base + bpm))
    clock = Clock(start, bars, changes, max([r[0] for r in raw] + [0]))
    c.chips = sorted((Chip(clock.time(m, f), ch, v, w or c.wavs.get(v)) for m, f, ch, v, w in raw), key=lambda x: x.t)
    return c


class Clock:
    """Measure/fraction to seconds. Bar lengths persist until changed (DTXMania semantics, unlike BMS)."""

    def __init__(self, bpm, bars, changes, last):
        self.segs, t, length = [], 0.0, 1.0
        for m in range(last + 1):
            length = bars.get(m, length)
            seg = [(0.0, bpm, t)]
            for f, b in sorted(changes.get(m, [])):
                f0, b0, t0 = seg[-1]
                seg.append((f, b, t0 + (f - f0) * 240 * length / b0))
            self.segs.append((length, seg))
            f0, bpm, t0 = seg[-1]
            t = t0 + (1 - f0) * 240 * length / bpm

    def time(self, measure, frac):
        length, seg = self.segs[measure]
        f0, b0, t0 = next(s for s in reversed(seg) if s[0] <= frac)
        return t0 + (frac - f0) * 240 * length / b0
