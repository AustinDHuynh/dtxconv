"""Fine-tunes ADTOF's Frame_RNN to predict DTX lanes, using the dataset built by prepare.py.

Writes the best checkpoint (by validation F1) to <models>/dtxdrums.pt, with per-lane thresholds tuned on validation.
"""
import argparse
import json
import os
import random
import sys
import time

import numpy as np
import soundfile as sf
import torch

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.join(HERE, "..", "src", "main", "resources", "sidecar")]
import dtxside  # noqa: E402
from prepare import home  # noqa: E402
from score import match  # noqa: E402

RATE, FPS, HOP = 44100, 100, 441
LANES = dtxside.LANES
LANE_OF = {**{l: i for i, l in enumerate(LANES)}, "LBD": LANES.index("BD"), "LC": LANES.index("CY")}
WINDOW = 0.03  # onset tolerance for validation F1
THRESHOLDS = np.round(np.arange(0.05, 0.61, 0.01), 2)


class Features(torch.nn.Module):
    """GPU port of adtof_pytorch.audio.AudioProcessor: log-filtered magnitude spectrogram at 100 fps."""

    def __init__(self):
        super().__init__()
        from adtof_pytorch.audio import create_adtof_processor
        self.register_buffer("fb", torch.from_numpy(create_adtof_processor().filterbank))
        self.register_buffer("window", torch.hann_window(2048, periodic=False))

    def forward(self, wave):  # (B, n) -> (B, frames, bins, 1)
        spec = torch.stft(wave, 2048, HOP, window=self.window, center=True, pad_mode="constant", return_complex=True)
        mag = spec.abs()[:, :1024]
        return torch.log10(1 + torch.einsum("fk,bkt->btf", self.fb, mag)).unsqueeze(-1)


def load_items(root, max_leak):
    items = []
    for d in sorted(os.listdir(root)):
        f = os.path.join(root, d, "labels.json")
        if os.path.exists(f):
            with open(f, encoding="utf-8") as fh:
                m = json.load(fh)
            m["dir"] = os.path.join(root, d)
            m["times"] = np.array([t for t, _ in m["labels"]], np.float64)
            m["lanes"] = np.array([LANE_OF[l] for _, l in m["labels"]], np.int64)
            if m["leak"] <= max_leak:
                items.append(m)
    return items


def target(item, start, frames):
    y = np.zeros((frames, len(LANES)), np.float32)
    sel = (item["times"] >= start - 0.02) & (item["times"] < start + frames / FPS + 0.02)
    for t, lane in zip(item["times"][sel], item["lanes"][sel]):
        f = int(round((t - start) * FPS))
        for g, v in ((f - 1, 0.5), (f + 1, 0.5), (f, 1.0)):
            if 0 <= g < frames:
                y[g, lane] = max(y[g, lane], v)
    return y


class Crops(torch.utils.data.Dataset):
    """Random fixed-length crops, songs weighted by length: separated (or clean) drums, accompaniment, targets."""

    def __init__(self, items, seconds, steps, clean_share):
        self.items, self.n, self.steps, self.clean = items, int(seconds * RATE), steps, clean_share
        self.weights = np.array([m["seconds"] for m in items]) / sum(m["seconds"] for m in items)

    def __len__(self):
        return self.steps

    def __getitem__(self, _):
        m = self.items[np.random.choice(len(self.items), p=self.weights)]
        total = int(m["seconds"] * RATE)
        s = random.randint(0, max(0, total - self.n))
        src = "clean.flac" if random.random() < self.clean else "sep.flac"
        return self.read(m, src, s), self.read(m, "accomp.flac", s), target(m, s / RATE, 1 + self.n // HOP)

    def read(self, m, name, start):
        x = sf.read(os.path.join(m["dir"], name), start=start, stop=start + self.n, dtype="float32")[0]
        return np.pad(x, (0, self.n - len(x)))


def augment(drums, accomp):
    b = drums.shape[0]
    rnd = lambda lo, hi: torch.empty(b, 1, device=drums.device).uniform_(lo, hi)
    x = drums + accomp * rnd(0, 0.15) * (torch.rand(b, 1, device=drums.device) < 0.5)
    tilt = torch.nn.functional.pad(x[:, 1:] - x[:, :-1], (1, 0))
    return (x + rnd(-0.4, 0.4) * tilt) * 10 ** (rnd(-6, 6) / 20)


@torch.no_grad()
def activations(model, feats, m, dev, chunk=3000, pad=100):
    wave = torch.from_numpy(sf.read(os.path.join(m["dir"], "sep.flac"), dtype="float32")[0]).to(dev)[None]
    x = feats(wave)
    out = []
    for s in range(0, x.shape[1], chunk):
        a = max(0, s - pad)
        y = model(x[:, a:s + chunk + pad])[0]
        out.append(y[s - a:s - a + min(chunk, x.shape[1] - s)])
    return torch.cat(out).cpu().numpy()


def counts(hits, m, i, threshold):
    """True positives, detections and reference notes of lane i at one threshold."""
    ref = m["times"][m["lanes"] == i]
    est = [h["t"] for h in hits if h["c"] == LANES[i] and h["p"] >= threshold]
    return np.array([len(match(list(ref), est, WINDOW)), len(est), len(ref)])


def lane_counts(hits, m, thresholds):
    return np.stack([counts(hits, m, i, thresholds[i]) for i in range(len(LANES))])


def f1(c):
    p = c[:, 0] / np.maximum(c[:, 1], 1)
    r = c[:, 0] / np.maximum(c[:, 2], 1)
    return np.where(p + r > 0, 2 * p * r / np.maximum(p + r, 1e-9), 0)


def validate(model, feats, items, dev, thresholds):
    model.eval()
    hits = [dtxside.peaks(activations(model, feats, m, dev), LANES) for m in items]
    c = sum(lane_counts(h, m, thresholds) for h, m in zip(hits, items))
    return f1(c), hits


def tune(hits, items):
    """Per lane, the threshold with the best validation F1."""
    best = []
    for i in range(len(LANES)):
        scores = [f1(sum(counts(h, m, i, t) for h, m in zip(hits, items))[None])[0] for t in THRESHOLDS]
        best.append(float(THRESHOLDS[int(np.argmax(scores))]))
    return best


def save(path, model, thresholds, val):
    torch.save({"state_dict": model.state_dict(), "lanes": LANES, "thresholds": dict(zip(LANES, thresholds)),
                "version": time.strftime("%Y%m%d-%H%M%S"), "val": dict(zip(LANES, map(float, val)))}, path)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--data", default=os.path.join(home(), "dataset"))
    p.add_argument("--out", default=os.path.join(home(), "models", dtxside.CHECKPOINT))
    p.add_argument("--init", help="start from this checkpoint instead of ADTOF's weights")
    p.add_argument("--epochs", type=int, default=40)
    p.add_argument("--steps", type=int, default=500, help="batches per epoch")
    p.add_argument("--batch", type=int, default=16)
    p.add_argument("--seconds", type=float, default=4.0)
    p.add_argument("--freeze", type=int, default=3, help="epochs with the CNN frozen")
    p.add_argument("--patience", type=int, default=8)
    p.add_argument("--clean-share", type=float, default=0.3)
    p.add_argument("--max-leak", type=float, default=0.6)
    p.add_argument("--workers", type=int, default=2)
    a = p.parse_args()

    dev = "cuda" if torch.cuda.is_available() else "cpu"
    items = load_items(a.data, a.max_leak)
    train = [m for m in items if m["split"] == "train"]
    val = [m for m in items if m["split"] == "val"]
    if not train or not val:
        sys.exit(f"need train and validation songs, found {len(train)} and {len(val)}: prepare more songs or raise --max-leak")
    print(f"{len(train)} train / {len(val)} val songs, {sum(m['seconds'] for m in train) / 3600:.1f} h train audio")
    counts = np.bincount(np.concatenate([m["lanes"] for m in train]), minlength=len(LANES))
    weight = torch.tensor(np.clip(counts.mean() / np.maximum(counts, 1), 1, 10), dtype=torch.float32, device=dev)
    print("notes per lane", dict(zip(LANES, counts.tolist())))

    model = dtxside.lane_model(from_adtof=a.init is None)
    if a.init:
        model.load_state_dict(torch.load(a.init, map_location="cpu")["state_dict"])
    model.to(dev)
    feats = Features().to(dev)
    head = list(model.output_layer.parameters())
    body = [q for n, q in model.named_parameters() if not n.startswith("output_layer")]
    opt = torch.optim.AdamW([{"params": body, "lr": 1e-4}, {"params": head, "lr": 1e-3}], weight_decay=1e-4)
    sched = torch.optim.lr_scheduler.CosineAnnealingLR(opt, a.epochs * a.steps)
    loader = torch.utils.data.DataLoader(Crops(train, a.seconds, a.steps * a.batch, a.clean_share), batch_size=a.batch,
                                         num_workers=a.workers, persistent_workers=a.workers > 0)
    run = os.path.join(HERE, "runs", time.strftime("%Y%m%d-%H%M%S"))
    os.makedirs(run, exist_ok=True)
    log = open(os.path.join(run, "log.tsv"), "w", encoding="utf-8")
    log.write("epoch\tloss\tval_f1\t" + "\t".join(LANES) + "\n")
    best, stale = -1.0, 0
    default = np.full(len(LANES), 0.2)
    for epoch in range(a.epochs):
        frozen = epoch < a.freeze
        model.train()
        for q in model.cnn_blocks.parameters():
            q.requires_grad = not frozen
        if frozen:
            model.cnn_blocks.eval()
        total, t0 = 0.0, time.time()
        for drums, accomp, y in loader:
            x = feats(augment(drums.to(dev), accomp.to(dev)))
            y = y.to(dev)
            pred = model(x).clamp(1e-6, 1 - 1e-6)
            loss = -(weight * y * pred.log() + (1 - y) * (1 - pred).log())[:, 5:-5].mean()
            opt.zero_grad()
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 5)
            opt.step()
            sched.step()
            total += loss.item()
        scores, _ = validate(model, feats, val, dev, default)
        mean = float(scores.mean())
        print(f"epoch {epoch + 1}: loss {total / a.steps:.4f}, val F1 {mean:.3f} "
              + " ".join(f"{l} {s:.2f}" for l, s in zip(LANES, scores)) + f" ({time.time() - t0:.0f}s)", flush=True)
        log.write(f"{epoch + 1}\t{total / a.steps:.5f}\t{mean:.4f}\t" + "\t".join(f"{s:.4f}" for s in scores) + "\n")
        log.flush()
        if mean > best:
            best, stale = mean, 0
            torch.save(model.state_dict(), os.path.join(run, "best.pt"))
        else:
            stale += 1
            if stale >= a.patience:
                break

    model.load_state_dict(torch.load(os.path.join(run, "best.pt")))
    _, hits = validate(model, feats, val, dev, default)
    thresholds = tune(hits, val)
    scores, _ = validate(model, feats, val, dev, np.array(thresholds))
    print("thresholds", dict(zip(LANES, thresholds)))
    print(f"tuned val F1 {scores.mean():.3f} " + " ".join(f"{l} {s:.2f}" for l, s in zip(LANES, scores)))
    save(os.path.join(run, dtxside.CHECKPOINT), model, thresholds, scores)
    save(a.out, model, thresholds, scores)
    print(f"saved {a.out}")


if __name__ == "__main__":
    main()
