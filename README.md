# dtxconv

Converts an audio file into a **keysounded DTXMania drum chart**. Every chip plays the real drum hit sliced from the song, and missed notes are silent.

Pipeline (everything runs locally):

1. **Decode** the input with ffmpeg.
2. **Separate the drums** with Demucs (htdemucs, or htdemucs_ft on GPU).
3. **Split the kit** with DrumSep MDX23C into kick, snare, toms, hh, ride and crash.
4. **Track beats and downbeats** with Beat This!, then build the tempo map: fixed BPM, or per-beat BPM when the tempo drifts.
5. **Transcribe the drums** with ADTOF, then refine each lane with the DrumSep stems:
   - **Hi-hat, ride and crash:** the stem with the most energy, compared with that stem's typical hit level, decides. ADTOF's call adds only a bias. Moving one of ADTOF's hi-hats to the crash needs stronger evidence, because hi-hat bleeds into the crash stem. Close calls are settled by timbre: ring time, and how noisy or pitched the sound is.
   - **Open or closed hi-hat:** decided by how long the hit rings, compared with the song's typical hat.
   - **Left bass drum:** runs of kicks less than 110 ms apart alternate between the right and left pedal, as hand-made charts do.
   - **High, low and floor tom:** groups of body pitch (measured 30–200 ms after the hit) and stereo position.
   - **Left or right crash:** two groups of brightness, ring time and stereo position. The split is used only when the groups are clearly separate.
6. **Quantize** each note to the 1/16, triplet or 1/32 grid. The beat grid is first shifted to line up with the drum attacks.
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

### Notes

- **Measure 000** is a lead-in of at least 2 s. The BGM is delayed to line up with it.
- **Charts over 1294 keysounds** redefine `#WAVzz` slots before the measures that use them (DTXMania's "infinite definition").
