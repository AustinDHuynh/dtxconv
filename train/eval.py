"""Converts the held-out test songs with dtxconv and scores each result against its hand-made chart."""
import argparse
import collections
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import dtx  # noqa: E402
import render  # noqa: E402
import score  # noqa: E402
from prepare import home  # noqa: E402

# Java is run directly: on Windows, the .bat launcher mangles arguments when its own path contains spaces.
LIB = os.path.join(HERE, "..", "build", "install", "dtxconv", "lib")
DTXCONV = ["java", "-Xmx4g", "--enable-native-access=ALL-UNNAMED", "-cp", os.path.join(LIB, "*"), "dev.dtxconv.cli.Main"]


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--data", default=os.path.join(home(), "dataset"))
    p.add_argument("--detector", default="auto", choices=["auto", "adtof"])
    p.add_argument("--limit", type=int, default=0)
    p.add_argument("--window", type=float, default=0.04)
    a = p.parse_args()
    out_root = os.path.join(home(), "eval", a.detector)
    total, n = collections.Counter(), 0
    for d in sorted(os.listdir(a.data)):
        meta = os.path.join(a.data, d, "labels.json")
        mix = os.path.join(a.data, d, "mix.ogg")
        if not os.path.exists(meta) or not os.path.exists(mix):
            continue
        with open(meta, encoding="utf-8") as f:
            m = json.load(f)
        r = subprocess.run([*DTXCONV, "convert", mix, "-o", out_root, "--title", d, "--artist", "", "--detector", a.detector],
                           capture_output=True, text=True, encoding="utf-8", errors="replace")
        if r.returncode != 0:
            print(f"{d}: convert failed\n{r.stderr[-2000:]}", flush=True)
            continue
        # Chips with no sound are not in mix.ogg, so no detector could find them.
        chart = dtx.read(m["chart"])
        bank = render.Bank(os.path.dirname(m["chart"]))
        ref = [c for c in chart.drums() if render.audible(bank, chart, c)]
        c, _ = score.score(ref, os.path.join(r.stdout.strip().splitlines()[-1], "master.dtx"), a.window)
        total += c
        ok = sum(v for (x, y), v in c.items() if x == y)
        refs = sum(v for (x, _), v in c.items() if x != score.MISS)
        ests = sum(v for (_, y), v in c.items() if y != score.MISS)
        print(f"{d}: F1 {2 * ok / max(1, refs + ests):.3f}", flush=True)
        n += 1
        if a.limit and n >= a.limit:
            break
    print(f"\n{n} songs, detector {a.detector}")
    score.report(total)


if __name__ == "__main__":
    main()
