# dtxconv

Converts an audio file into a **keysounded DTXMania drum chart**. Every chip plays the real drum hit sliced from the song, and missed notes are silent.

  
*Motherlode* by Kevin MacLeod, converted with no manual edits.

https://github.com/user-attachments/assets/abeedb6b-5a79-4c07-89c1-d1b5ab441591

Pipeline (everything runs locally):

1. **Decode** the input with ffmpeg.
2. **Separate the drums** with Demucs htdemucs_ft. Only its drums specialist runs, so it costs one model.
3. **Split the kit** with DrumSep MDX23C into kick, snare, toms, hh, ride and crash.
4. **Track beats and downbeats** with Beat This!, then build the tempo map: fixed BPM, or per-beat BPM when the tempo drifts.
5. **Transcribe the drums** with ADTOF, then refine each lane with the DrumSep stems:
   - **Hi-hat, ride and crash:** the stem with the most energy, compared with that stem's typical hit level, decides. ADTOF's call adds only a bias. Moving one of ADTOF's hi-hats to the crash needs stronger evidence, because hi-hat bleeds into the crash stem. Close calls are settled by timbre: ring time, and how noisy or pitched the sound is.
   - **Open or closed hi-hat:** decided by how long the hit rings, compared with the song's typical hat.
   - **Left bass drum:** runs of kicks less than 110 ms apart alternate between the right and left pedal, as hand-made charts do.
   - **High, low and floor tom:** groups of body pitch (measured 30–200 ms after the hit) and stereo position.
   - **Left or right crash:** two groups of brightness, ring time and stereo position. The split is used only when the groups are clearly separate.
6. **Quantize** each note to the 1/16, triplet or 1/32 grid. The beat grid is first shifted to line up with the drum attacks. A drummer has two hands, so no more than two hand pads may sound on one grid position or within 60 ms. The least confident extra hit is dropped, and its sound stays in the BGM.
7. **Mark fill-ins (channel 53):** a fill is a tom or snare run where the hi-hat or ride stops, ending in a crash on the next downbeat.
8. **Choose the preview:** the loudest, densest 20 seconds that start on a bar line.
9. **Slice keysounds.** The slices cover each stem back to back, and every slice is subtracted from the BGM, so BGM plus all chips reproduces the original mix.
10. **Write the song folder:** `master.dtx` (UTF-16LE), `SET.DEF`, `bgm.ogg`, `pre.ogg` and `chips/*.wav`. If the input has embedded cover art, `jacket.jpg` is added and used for `#PREIMAGE`, `#STAGEFILE` and `#BACKGROUND`.

## Requirements

- JDK 25
- [ffmpeg](https://ffmpeg.org) and [uv](https://docs.astral.sh/uv/) on `PATH`. Run `winget install Gyan.FFmpeg astral-sh.uv`.

## Usage

```sh
./gradlew installDist
build/install/dtxconv/bin/dtxconv setup            # one-time: Python 3.11 venv + models (~3 GB)
build/install/dtxconv/bin/dtxconv setup --gpu      # alternative: CUDA 11.8 torch, for NVIDIA GPUs from GTX 900 (Maxwell) on
build/install/dtxconv/bin/dtxconv convert song.mp3 -o path/to/dtxmania/songs [--device auto|cpu|cuda] [--tempo auto|fixed|variable]
```

With `--device auto` (the default), the GPU is used when the venv has CUDA. A GTX 970 converts a 4-minute song in about 3 minutes, against about 15 on CPU.

ML results are cached in `%LOCALAPPDATA%/dtxconv/work/<hash>`, so re-running a song only redoes the chart steps.

## Training the lane model

ADTOF only gives 5 classes. `train/` fine-tunes it to the 10 DTX lanes (HH, HHO, SD, BD, HT, LT, FT, CY, RD, LP), using hand-made DTX charts as labels. Once `%LOCALAPPDATA%/dtxconv/models/dtxdrums.pt` exists, `convert` uses it instead of ADTOF and the tom, cymbal and open-hat heuristics. Pass `--detector adtof` to compare.

The scripts run with the sidecar venv: `PY=%LOCALAPPDATA%/dtxconv/venv/Scripts/python.exe`.

1. `$PY -I train/prepare.py --songs <folder of DTX song folders>` takes one chart per song. It renders the chart's BGM and chips, runs Demucs on the mix, and stores the drum stem and labels in `%LOCALAPPDATA%/dtxconv/dataset`. It resumes where it left off. Songs are split by name: 80% train, 10% validation, 10% test. ffmpeg can't read the BandJAM `.xa` samples of GITADORA ports. Decode them first to `<name>.xa.wav` beside each file, for example with [bjxa](https://github.com/dridi/bjxa). Otherwise those songs are skipped.
2. `$PY -I train/train.py` starts from ADTOF's weights and keeps the best epoch by validation F1. It then tunes per-lane thresholds on the validation songs and writes `dtxdrums.pt`. Logs go to `train/runs/`.
3. `$PY -I train/eval.py --detector adtof|auto` converts the test songs and scores each one against its hand-made chart, with per-lane F1 and a lane confusion table. `train/score.py ref.dtx out.dtx` scores a single pair.

On 54 held-out songs (462 charts in all), the lane model reaches 0.939 lane accuracy (time-matched notes on the right lane) and 0.876 note F1 at ±40 ms. Stock ADTOF with the stem heuristics reaches 0.853 and 0.776. Toms are the weakest lanes, at about 0.5 F1 each.

### Notes

- **Measure 000** is a lead-in of at least 2 s. The BGM is delayed to line up with it.
- **Keysounds are at least 100 ms long,** padded with silence. DTXMania panics when it seeks past the end of a shorter clip, which happens when a chip is triggered a few milliseconds late.
- **Charts over 1294 keysounds** redefine `#WAVzz` slots before the measures that use them (DTXMania's "infinite definition").

## License and credits

dtxconv's code is under the [MIT License](LICENSE). The models it downloads keep their own licenses:

- [Demucs](https://github.com/facebookresearch/demucs) (htdemucs_ft) by Meta, MIT.
- [DrumSep MDX23C](https://github.com/jarredou/models) by aufr33 and jarredou, run through [python-audio-separator](https://github.com/karaokenerds/python-audio-separator) (MIT).
- [Beat This!](https://github.com/CPJKU/beat_this) by CPJKU, MIT.
- [ADTOF](https://github.com/MZehren/ADTOF) by Zehren, Alunno and Bientinesi, CC BY-NC-SA 4.0, through the PyTorch port [ADTOF-pytorch](https://github.com/xavriley/ADTOF-pytorch) by Xavier Riley.
  - M. Zehren, M. Alunno and P. Bientinesi, "ADTOF: A large dataset of non-synthetic music for automatic drum transcription," ISMIR 2021.
  - M. Zehren, M. Alunno and P. Bientinesi, "High-Quality and Reproducible Automatic Drum Transcription from Crowdsourced Data," Signals 4(4), 2023.

The lane model (`dtxdrums.pt`) is fine-tuned from ADTOF's weights and is not distributed. Any copy of it falls under CC BY-NC-SA 4.0. The `Features` class in `train/train.py` reproduces ADTOF's input spectrogram and is covered by the same license.

The demo uses "Motherlode" by Kevin MacLeod ([incompetech.com](https://incompetech.com)), licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
