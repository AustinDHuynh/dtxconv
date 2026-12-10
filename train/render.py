"""Renders a DTX chart to audio: an accompaniment bus, a drum bus, and drum labels aligned to the sample attacks."""
import os
import subprocess

import numpy as np
import soundfile as sf

import dtx

RATE = 44100
CHOKE = 0.02  # seconds: a closed hat or pedal cuts a ringing open hat with this fade
ATTACK = 0.05  # a sample's attack is where it first reaches this share of its peak


def load(path):
    try:
        y, sr = sf.read(path, dtype="float32", always_2d=True)
        y = y.T
    except Exception:
        pcm = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "f32le", "-ac", "2", "-ar", str(RATE), "-"],
                             capture_output=True, check=True).stdout
        y, sr = np.frombuffer(pcm, np.float32).reshape(-1, 2).T, RATE
    if sr != RATE:
        import librosa
        y = librosa.resample(y, orig_sr=sr, target_sr=RATE)
    return y if y.shape[0] == 2 else np.repeat(y[:1], 2, axis=0)


class Bank:
    """Decoded samples of one chart folder, with the attack offset of each."""

    def __init__(self, folder):
        self.folder, self.cache = folder, {}

    def get(self, name):
        if name not in self.cache:
            path = os.path.join(self.folder, name) if name else ""
            if path.lower().endswith(".xa") and os.path.isfile(path + ".wav"):
                path += ".wav"  # BandJAM XA, which ffmpeg can't read, decoded beforehand to a WAV beside it
            y = None
            if os.path.isfile(path):
                try:
                    y = load(path)
                except Exception:
                    pass
            peak = float(np.abs(y).max()) if y is not None and y.size else 0
            onset = int(np.argmax(np.abs(y).max(0) >= ATTACK * peak)) / RATE if peak > 1e-4 else 0
            self.cache[name] = (y if peak > 1e-4 else None, onset)
        return self.cache[name]


def gains(chart, chip):
    vol = chart.volume.get(chip.id, 100) / 100
    pan = chart.pan.get(chip.id, 0)
    return vol * min(1, (100 - pan) / 100), vol * min(1, (100 + pan) / 100)


def audible(bank, chart, chip):
    """Whether the chip makes a sound: its sample exists, is not silent, and its volume is above zero."""
    return bank.get(chip.wav)[0] is not None and max(gains(chart, chip)) > 0


def render(chart):
    """Returns (accomp, drums, labels, dropped): two stereo buses, [(t, lane)] and the number of chips left out."""
    bank = Bank(os.path.dirname(chart.path))
    drum_wavs = {c.wav for c in chart.drums()}
    placed, labels, dropped = [], [], 0
    closers = [c.t for c in chart.chips if c.ch in (0x11, 0x1B)]
    for c in chart.chips:
        drum = c.ch in dtx.DRUMS
        if not drum and c.ch != 0x01 and c.wav in drum_wavs:
            dropped += 1  # an unplayable chip using a drum sample would be heard but not labelled
            continue
        if not audible(bank, chart, c):
            dropped += drum
            continue
        y, onset = bank.get(c.wav)
        g = gains(chart, c)
        end = None
        if c.ch == 0x18:
            nxt = next((t for t in closers if t > c.t), None)
            end = None if nxt is None else nxt - c.t
        placed.append((c.t, drum, y, g, end))
        if drum:
            labels.append((round(c.t + onset, 4), dtx.DRUMS[c.ch]))
    n = int(max((t + y.shape[1] / RATE for t, _, y, _, _ in placed), default=0) * RATE) + 1
    buses = np.zeros((2, 2, n), np.float32)
    for t, drum, y, g, end in placed:
        s = int(round(t * RATE))
        y = y * np.array(g, np.float32)[:, None]
        if end is not None and end * RATE < y.shape[1]:
            cut, fade = int(end * RATE), int(CHOKE * RATE)
            y = y[:, :cut + fade].copy()
            y[:, cut:] *= np.linspace(1, 0, y.shape[1] - cut, dtype=np.float32)
        buses[int(drum), :, s:s + y.shape[1]] += y[:, :n - s]
    labels.sort()
    return buses[0], buses[1], labels, dropped
