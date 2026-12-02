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


def log(msg):
    print(f"[sidecar] {msg}", file=sys.stderr, flush=True)


def device(name):
    import torch
    return "cuda" if name in ("auto", "cuda") and torch.cuda.is_available() else "cpu"


def split(a, model, stems):
    from audio_separator.separator import Separator
    audio, rate = sf.read(a.input, dtype="float32", always_2d=True)
    sep = Separator(log_level=logging.WARNING, model_file_dir=a.models, normalization_threshold=1.0,
                    output_single_stem=stems[0] if len(stems) == 1 else None,
                    demucs_params={"segment_size": "Default", "shifts": 1, "overlap": 0.25, "segments_enabled": True},
                    mdxc_params={"segment_size": 256, "override_model_segment_size": False, "batch_size": None,
                                 "overlap": 2, "pitch_shift": 0})
    sep.load_model(model_filename=model)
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
    model = a.model if a.model != "auto" else "htdemucs_ft.yaml" if device(a.device) == "cuda" else "htdemucs.yaml"
    return split(a, model, ["drums"])


def drumsep(a):
    return split(a, DRUMSEP, ["kick", "snare", "toms", "hh", "ride", "crash"])


def beats(a):
    from beat_this.inference import File2Beats
    log("tracking beats")
    b, d = File2Beats(checkpoint_path="final0", device=device(a.device), dbn=False)(a.input)
    return {"beats": [float(x) for x in b], "downbeats": [float(x) for x in d]}


def drums(a):
    from adtof_pytorch import transcribe_to_midi
    from adtof_pytorch.post_processing import PeakPicker, LABELS_5
    log("transcribing drums")
    pred = transcribe_to_midi(a.input, os.devnull, device=device(a.device), return_activations=True)
    picker = PeakPicker(thresholds=FLOOR, fps=100)
    peaks = picker.pick(pred, labels=LABELS_5, label_offset=0)[0]
    frames, proc = pred[0], picker.processors
    hits = []
    for col, pitch in enumerate(LABELS_5):
        act = frames[:, col]
        # Strength above the local average: the quantity ADTOF's own thresholds apply to.
        rel = act - proc._moving_average(act, round(proc.pre_avg * 100), round(proc.post_avg * 100))
        for t in peaks.get(pitch, []):
            hits.append({"t": float(t), "c": ADTOF_CLASSES[pitch], "p": float(rel[min(len(rel) - 1, int(round(t * 100)))])})
    hits.sort(key=lambda h: h["t"])
    return {"hits": hits}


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
