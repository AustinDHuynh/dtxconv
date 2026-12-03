"""Builds the training set: renders one chart per song folder, separates its drums with Demucs, stores audio + labels.

Resumable: items that already have labels.json are skipped, so it can be re-run as more songs are downloaded.
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import time

import numpy as np
import soundfile as sf

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, "..", "src", "main", "resources", "sidecar")]
import dtx  # noqa: E402
import dtxside  # noqa: E402
import render  # noqa: E402

# Shares of songs held out: validation picks checkpoints and thresholds, test is only for eval.py.
TEST, VAL = 0.10, 0.20
DEMUCS = "htdemucs_ft.yaml"
SKIPPED = "skipped.txt"  # marks a song that can never yield labels, so re-runs pass over it


def home():
    return os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "dtxconv")


def song_id(song):
    h = hashlib.sha1(song.encode("utf-8")).hexdigest()
    return re.sub(r"[^A-Za-z0-9]+", "_", song).strip("_")[:40] + "-" + h[:6]


def split_of(song):
    h = int(hashlib.sha1(song.encode("utf-8")).hexdigest()[:8], 16) / 2 ** 32
    return "test" if h < TEST else "val" if h < VAL else "train"


def pick(folder):
    """The chart with the most drum notes (full length, hardest difficulty), or None."""
    best = None
    for f in os.listdir(folder):
        if not f.lower().endswith(".dtx"):
            continue
        try:
            c = dtx.read(os.path.join(folder, f))
        except Exception as e:
            print(f"  unreadable {f}: {e}", flush=True)
            continue
        key = (len(c.drums()), c.dlevel())
        if key[0] and (best is None or key > best[0]):
            best = (key, c)
    return best and best[1]


def leak(sep, labels):
    """Drum-stem level away from any label, relative to the level at labels: high means unlabelled drums."""
    hop = int(0.05 * render.RATE)
    frames = np.sqrt(np.add.reduceat(sep ** 2, np.arange(0, len(sep), hop)) / hop)
    near = np.zeros(len(frames), bool)
    for t, _ in labels:
        i = int(t * render.RATE) // hop
        near[max(0, i - 3):i + 4] = True
    on, off = frames[near], frames[~near]
    return float(np.median(off) / (np.median(on) + 1e-9)) if len(off) and len(on) else 0.0


def ogg(path, mono):
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(render.RATE), "-ac", "1", "-i", "-",
                    "-q:a", "5", path], input=mono.astype(np.float32).tobytes(), check=True)


def prepare(sep, chart, song, out):
    t0 = time.time()
    accomp, drums, labels, dropped = render.render(chart)
    if len(labels) < 0.5 * len(chart.drums()):
        reason = f"only {len(labels)} of {len(chart.drums())} drum chips make a sound"
        os.makedirs(out, exist_ok=True)
        with open(os.path.join(out, SKIPPED), "w", encoding="utf-8") as f:
            f.write(reason + "\n")
        print(f"  skipped: {reason}", flush=True)
        return None
    mix = accomp + drums
    scale = min(1.0, 0.99 / (np.abs(mix).max() + 1e-9))
    mix, accomp, drums = mix * scale, accomp * scale, drums * scale
    stem = sep.separate_numpy(mix.T, render.RATE)
    drums_sep = next(v for k, v in stem.items() if k.strip().lower() == "drums").T.mean(0)
    os.makedirs(out, exist_ok=True)
    sf.write(os.path.join(out, "sep.flac"), np.clip(drums_sep, -1, 1), render.RATE, subtype="PCM_16")
    sf.write(os.path.join(out, "clean.flac"), drums.mean(0), render.RATE, subtype="PCM_16")
    sf.write(os.path.join(out, "accomp.flac"), accomp.mean(0), render.RATE, subtype="PCM_16")
    if split_of(song) == "test":
        ogg(os.path.join(out, "mix.ogg"), mix.mean(0))
    meta = {"song": song, "chart": chart.path, "split": split_of(song), "seconds": mix.shape[1] / render.RATE,
            "dropped": dropped, "leak": leak(drums_sep, labels), "labels": labels}
    with open(os.path.join(out, "labels.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f)
    print(f"  {len(labels)} notes, {meta['seconds']:.0f}s, leak {meta['leak']:.2f}, dropped {dropped}, "
          f"{time.time() - t0:.0f}s", flush=True)
    return meta


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--songs", default=os.path.expanduser("~/Documents/dtxmania-4.19.0/FavorDTX"))
    p.add_argument("--out", default=os.path.join(home(), "dataset"))
    p.add_argument("--limit", type=int, default=0, help="stop after this many new items")
    a = p.parse_args()
    os.makedirs(a.out, exist_ok=True)
    sep, done = None, 0
    for song in sorted(os.listdir(a.songs)):
        folder, out = os.path.join(a.songs, song), os.path.join(a.out, song_id(song))
        if not os.path.isdir(folder) or any(os.path.exists(os.path.join(out, f)) for f in ("labels.json", SKIPPED)):
            continue
        chart = pick(folder)
        if chart is None:
            continue
        print(f"{song} / {os.path.basename(chart.path)}", flush=True)
        if sep is None:
            sep = dtxside.separator(os.path.join(home(), "models"), DEMUCS, "drums")
        try:
            meta = prepare(sep, chart, song, out)
        except Exception as e:
            # A failed separation (e.g. out of GPU memory) can leave audio_separator to reload the full model bag,
            # so start again from a fresh, drums-only separator. The song is retried on the next run.
            print(f"  failed: {e!r}", flush=True)
            sep = None
            continue
        if meta is None:
            continue
        done += 1
        if a.limit and done >= a.limit:
            break


if __name__ == "__main__":
    np.seterr(all="ignore")
    main()
