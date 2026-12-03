"""dtxconv ML sidecar: stem separation, beat tracking and drum transcription. Prints one JSON result to stdout."""
import argparse
import json
import logging
import os
import sys

import numpy as np
import soundfile as sf

DRUMSEP = "MDX23C-DrumSep-aufr33-jarredou.ckpt"
ADTOF_CLASSES = {35: "BD", 38: "SD", 47: "TT", 42: "HH", 49: "CY"}
# Peaks above this are all returned with their strength; per-class thresholds are applied by the Java side.
FLOOR = 0.08
CHECKPOINT = "dtxdrums.pt"
LANES = ["HH", "HHO", "SD", "BD", "HT", "LT", "FT", "CY", "RD", "LP"]
# Row of ADTOF's (BD, SD, TT, HH, CY) head that each lane's row starts from.
ADTOF_ROW = {"BD": 0, "SD": 1, "HT": 2, "LT": 2, "FT": 2, "HH": 3, "HHO": 3, "LP": 3, "CY": 4, "RD": 4}


def log(msg):
    print(f"[sidecar] {msg}", file=sys.stderr, flush=True)


def device(name):
    import torch
    return "cuda" if name in ("auto", "cuda") and torch.cuda.is_available() else "cpu"


def separator(models, model, single=None):
    from audio_separator.separator import Separator
    sep = Separator(log_level=logging.WARNING, model_file_dir=models, normalization_threshold=1.0,
                    output_single_stem=single,
                    demucs_params={"segment_size": "Default", "shifts": 1, "overlap": 0.25, "segments_enabled": True},
                    mdxc_params={"segment_size": 256, "override_model_segment_size": False, "batch_size": None,
                                 "overlap": 2, "pitch_shift": 0})
    sep.load_model(model_filename=model)
    inst = sep.model_instance
    if single and hasattr(inst, "_ensure_model_loaded"):
        inst._ensure_model_loaded()
        bag = inst.demucs_model_instance
        # htdemucs_ft is one specialist per source with one-hot weights: for a single stem, the others add nothing.
        k = bag.sources.index(single) if single in getattr(bag, "sources", []) else -1
        rows = [i for i, w in enumerate(getattr(bag, "weights", None) or []) if list(w).count(0) == len(w) - 1 and w[k]]
        if hasattr(bag, "models") and k >= 0 and rows:
            import torch
            bag.models = torch.nn.ModuleList([bag.models[rows[0]]])
            bag.weights = [[1.0] * len(bag.sources)]
    return sep


def split(a, model, stems):
    audio, rate = sf.read(a.input, dtype="float32", always_2d=True)
    sep = separator(a.models, model, stems[0] if len(stems) == 1 else None)
    log(f"separating with {model} on {sep.torch_device}")
    out = sep.separate_numpy(audio, rate)
    os.makedirs(a.out, exist_ok=True)
    written = {}
    for name, data in out.items():
        key = name.strip().lower()
        if key in stems:
            path = os.path.join(a.out, f"{key}.wav")
            sf.write(path, data, sep.sample_rate, subtype="FLOAT")
            written[key] = path
    missing = set(stems) - written.keys()
    if missing:
        raise RuntimeError(f"model returned {list(out)}; missing {missing}")
    return written


def separate(a):
    # htdemucs_ft costs one model here (only its drums specialist runs), so CPU and GPU use the same separation,
    # which is also what the lane model was trained on.
    model = a.model if a.model != "auto" else "htdemucs_ft.yaml"
    return split(a, model, ["drums"])


def drumsep(a):
    return split(a, DRUMSEP, ["kick", "snare", "toms", "hh", "ride", "crash"])


def beats(a):
    from beat_this.inference import File2Beats
    log("tracking beats")
    b, d = File2Beats(checkpoint_path="final0", device=device(a.device), dbn=False)(a.input)
    return {"beats": [float(x) for x in b], "downbeats": [float(x) for x in d]}


def lane_model(from_adtof=True):
    """ADTOF's Frame_RNN with a DTX-lane head; each lane row starts as its nearest ADTOF class."""
    import torch
    from adtof_pytorch import calculate_n_bins, create_frame_rnn_model, get_default_weights_path, load_pytorch_weights
    m = create_frame_rnn_model(calculate_n_bins())
    if from_adtof:
        load_pytorch_weights(m, get_default_weights_path())
    old = m.output_layer
    m.output_layer = torch.nn.Linear(old.in_features, len(LANES))
    rows = [ADTOF_ROW[lane] for lane in LANES]
    with torch.no_grad():
        m.output_layer.weight.copy_(old.weight[rows])
        m.output_layer.bias.copy_(old.bias[rows])
    return m


def peaks(frames, names):
    """Every activation peak above FLOOR, with its strength above the local average (what thresholds apply to)."""
    from adtof_pytorch.post_processing import PeakPicker
    picker = PeakPicker(thresholds=FLOOR, fps=100)
    found, proc = picker.pick(frames, labels=list(range(len(names))))[0], picker.processors
    hits = []
    for col, name in enumerate(names):
        act = frames[:, col]
        rel = act - proc._moving_average(act, round(proc.pre_avg * 100), round(proc.post_avg * 100))
        for t in found[col]:
            hits.append({"t": float(t), "c": name, "p": float(rel[min(len(rel) - 1, int(round(t * 100)))])})
    hits.sort(key=lambda h: h["t"])
    return hits


def drums(a):
    ckpt = os.path.join(a.models, CHECKPOINT)
    if a.model != "adtof" and os.path.exists(ckpt):
        import torch
        from adtof_pytorch import load_audio_for_model
        log("transcribing drums (dtx lanes)")
        state = torch.load(ckpt, map_location="cpu")
        m = lane_model(False)
        m.load_state_dict(state["state_dict"])
        m.to(device(a.device)).eval()
        with torch.no_grad():
            frames = m(load_audio_for_model(a.input).to(device(a.device)))[0].cpu().numpy()
        return {"hits": peaks(frames, state["lanes"]), "thresholds": state["thresholds"]}
    from adtof_pytorch import transcribe_to_midi
    from adtof_pytorch.post_processing import LABELS_5
    log("transcribing drums")
    pred = transcribe_to_midi(a.input, os.devnull, device=device(a.device), return_activations=True)
    return {"hits": peaks(pred[0], [ADTOF_CLASSES[p] for p in LABELS_5])}


def main():
    p = argparse.ArgumentParser()
    p.add_argument("stage", choices=["separate", "drumsep", "beats", "drums", "check"])
    p.add_argument("--input")
    p.add_argument("--out")
    p.add_argument("--models", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "models"))
    p.add_argument("--model", default="auto")
    p.add_argument("--device", default="cpu")
    a = p.parse_args()
    if a.stage == "check":
        import torch
        result = {"torch": torch.__version__, "cuda": torch.cuda.is_available(),
                  "arch": torch.cuda.get_arch_list() if torch.cuda.is_available() else []}
    else:
        result = globals()[a.stage](a)
    print(json.dumps(result))


if __name__ == "__main__":
    np.seterr(all="ignore")
    main()
