"""Scores a converted chart against a hand-made one: per-lane onset F1 and a lane confusion table.

The two charts have different lead-ins, so the global offset is found first from all onsets.
"""
import argparse
import bisect
import collections
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import dtx  # noqa: E402

# Left bass drum and left crash are layout choices, not different sounds.
MERGE = {"LBD": "BD", "LC": "CY"}
MISS = "-"


def notes(chips, strict=False):
    lanes = collections.defaultdict(list)
    for c in chips:
        lane = dtx.DRUMS[c.ch]
        lanes[lane if strict else MERGE.get(lane, lane)].append(c.t)
    return {k: sorted(v) for k, v in lanes.items()}


def offset(ref, est, lo=-2.0, hi=10.0, bin=0.002):
    """The shift d that makes est - d line up with ref, from a histogram of same-lane pairwise differences.

    Pairs across lanes would let a steady groove line up half a beat off (kicks on snares, hats on hats)."""
    hist = collections.Counter()
    for lane, ts in est.items():
        r = ref.get(lane, [])
        for t in ts:
            for x in r[bisect.bisect_left(r, t - hi):bisect.bisect_right(r, t - lo)]:
                hist[round((t - x) / bin)] += 1
    if not hist:
        return 0.0
    best = max(hist, key=lambda k: hist[k - 1] + hist[k] + hist[k + 1])
    return best * bin


def match(ref, est, window):
    """Greedy one-to-one matching of two sorted time lists; returns matched index pairs."""
    pairs, i, j = [], 0, 0
    while i < len(ref) and j < len(est):
        d = est[j] - ref[i]
        if abs(d) <= window:
            pairs.append((i, j))
            i += 1
            j += 1
        elif d < 0:
            j += 1
        else:
            i += 1
    return pairs


def confusion(ref, est, window=0.04):
    """Counter of (ref lane, est lane); MISS marks a missed or extra note. est is already offset-corrected."""
    out = collections.Counter()
    left_ref, left_est = [], []
    for lane in set(ref) | set(est):
        r, e = ref.get(lane, []), est.get(lane, [])
        pairs = match(r, e, window)
        out[(lane, lane)] += len(pairs)
        mr, me = {i for i, _ in pairs}, {j for _, j in pairs}
        left_ref += [(t, lane) for i, t in enumerate(r) if i not in mr]
        left_est += [(t, lane) for j, t in enumerate(e) if j not in me]
    left_ref.sort()
    left_est.sort()
    pairs = match([t for t, _ in left_ref], [t for t, _ in left_est], window)
    for i, j in pairs:
        out[(left_ref[i][1], left_est[j][1])] += 1
    mr, me = {i for i, _ in pairs}, {j for _, j in pairs}
    for i, (_, lane) in enumerate(left_ref):
        if i not in mr:
            out[(lane, MISS)] += 1
    for j, (_, lane) in enumerate(left_est):
        if j not in me:
            out[(MISS, lane)] += 1
    return out


def score(ref_chips, est_path, window=0.04, strict=False):
    """ref_chips: the reference chart's drum chips (callers may leave out ones that make no sound)."""
    ref, est = notes(ref_chips, strict), notes(dtx.read(est_path).drums(), strict)
    d = offset(ref, est)
    return confusion(ref, {k: [t - d for t in v] for k, v in est.items()}, window), d


def report(c, out=sys.stdout):
    lanes = sorted(({a for a, _ in c} | {b for _, b in c}) - {MISS})
    tp_all = sum(c[(l, l)] for l in lanes)
    n_ref = sum(v for (a, _), v in c.items() if a != MISS)
    n_est = sum(v for (_, b), v in c.items() if b != MISS)
    timed = sum(v for (a, b), v in c.items() if MISS not in (a, b))
    print(f"{'lane':5} {'ref':>6} {'est':>6} {'P':>6} {'R':>6} {'F1':>6}  confused as", file=out)
    for l in lanes:
        tp = c[(l, l)]
        nr = sum(v for (a, _), v in c.items() if a == l)
        ne = sum(v for (_, b), v in c.items() if b == l)
        p, r = tp / ne if ne else 0, tp / nr if nr else 0
        f = 2 * p * r / (p + r) if p + r else 0
        wrong = sorted(((v, b) for (a, b), v in c.items() if a == l and b not in (l, MISS)), reverse=True)[:3]
        print(f"{l:5} {nr:6} {ne:6} {p:6.3f} {r:6.3f} {f:6.3f}  " + ", ".join(f"{b} {v}" for v, b in wrong), file=out)
    p, r = tp_all / n_est if n_est else 0, tp_all / n_ref if n_ref else 0
    print(f"{'all':5} {n_ref:6} {n_est:6} {p:6.3f} {r:6.3f} {2 * p * r / (p + r) if p + r else 0:6.3f}", file=out)
    print(f"lane accuracy (time-matched notes on the right lane): {tp_all / timed if timed else 0:.3f}", file=out)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("ref")
    p.add_argument("est")
    p.add_argument("--window", type=float, default=0.04)
    p.add_argument("--strict", action="store_true", help="keep LBD/LC separate from BD/CY")
    a = p.parse_args()
    c, d = score(dtx.read(a.ref).drums(), a.est, a.window, a.strict)
    print(f"offset {d:.3f}s")
    report(c)


if __name__ == "__main__":
    main()
