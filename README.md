# Stochastic Music Engine (Java, Markov Chains, MIDI)

[![CI](https://github.com/ggonzalez36/Stochastic-Music-Engine/actions/workflows/ci.yml/badge.svg)](https://github.com/ggonzalez36/Stochastic-Music-Engine/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

An algorithmic music generator written in Java 25. It learns note transitions from small built-in corpora with **order-2 Markov chains**, samples the next note in $O(1)$ with **Vose's alias method**, sequences four voices (lead, bass, pads, drums) on a drift-free clock with virtual-thread note-offs, and sends the result as **MIDI** to the Java software synthesizer or to a DAW (Ableton Live, Logic Pro, Reaper, FL Studio, Bitwig) through a virtual MIDI port. The code follows **Domain-Driven Design (DDD)** naming and a **ports-and-adapters (hexagonal)** design, so composition logic is independent from MIDI output.

There are three ways to use it:

| Mode | Command | What you get |
|---|---|---|
| **Render tracks** | `render.bat all` (Windows) or `./render.sh all` (Linux, macOS) | Complete, DJ-ready tracks in five genres (techno, melodic techno, acid techno, trance, hard trance) as multitrack MIDI for your DAW, plus a production sheet per track. See [section 6](#6-rendering-dj-ready-tracks). |
| **Live coding** | `live.bat live\techno.live` or `./live.sh live/techno.live` | A shell that plays a pattern script and reloads it every time you save, so you make music by editing code while it plays. See [section 7](#7-live-coding-shell). |
| **Generative stream** | `run.bat` or `./run.sh` | The original endless acid-techno generator, streamed live over MIDI. |

**Guía en español:** [docs/GUIA-ES.md](docs/GUIA-ES.md) explica paso a paso cómo generar los tracks, producirlos en el DAW, mezclarlos en una DDJ y tocar en vivo editando código.

> **Scope:** personal project; the training corpora are small hand-written note sequences.
> - **Implemented:** order-2 Markov chain with backoff to order-1 and a global prior, Vose's alias sampler (seedable for reproducible output), immutable value objects (Java records), a park-then-spin precision clock on an absolute timeline, four voice generators with an 8-section song conductor, virtual-thread note scheduling, and MIDI / logging / composite output adapters. An offline renderer composes full tracks in five genres with DJ-safe arrangements and exports type-1 MIDI. A live-coding shell hot-reloads pattern scripts on the bar line. A JUnit 5 suite (`./mvnw verify`) covers the maths, every genre over five seeds, MIDI export, the live language and hot swap, the clock and the engine; CI runs it on Linux, Windows and macOS.
> - **Measured (clock only, MIDI driver not included):** `bench.sh` / `bench.bat` measure how late each tick of `PrecisionClock` fires. On a 4-vCPU Linux cloud VM with JDK 25 (two runs of 10,000 ticks at 133 BPM and PPQ 24), the median was 5–6 µs and p99 39–46 µs, but p99.9 was 1.2–2.6 ms and the maximum 9–18 ms: 11 and 21 of 10,000 ticks were more than 1 ms late. Jitter is not zero. The tail comes from the OS preempting the clock thread and changes a lot from run to run (with every core busy, the maximum was 38 ms in one run and 5.5 ms in the next), so live timing depends on the OS scheduler, the load on the machine and the MIDI driver. [Option 4](#option-4-measure-clock-jitter) has the full table and the commands to reproduce it. An earlier 60 s run on a Windows 10 desktop (about 530 ticks at PPQ 4, measured before the benchmark existed) gave a median of about 10 µs, p99 about 4 ms and max about 8 ms.
> - **Sound:** the renderer writes MIDI for your DAW and, with `--preview`, a mixed and mastered WAV made by a built-in synth engine (909-style drums tuned to the key, sub rumble, monophonic 303, supersaws, sidechain, reverb, delay and a limiter). The preview is good for judging and comparing tracks; a release still benefits from your own sounds, mix and master in a DAW.
> - **Planned:** the extra libraries described in the [Roadmap](#8-roadmap-upcoming-sound-libraries--genre-expansions).

---

## 1. Architectural Blueprint (Hexagonal & DDD)

```
                                      +---------------------------------------------+
                                      |            DOMAIN / CORE MODEL              |
                                      |  (Java Records: Pitch, Duration, Velocity)   |
                                      +----------------------+----------------------+
                                                             |
                                      +----------------------v----------------------+
                                      |             MATHEMATICAL CORE               |
                                      |  * Order-2 Markov Chain (Harmonic Context)  |
                                      |  * Vose's Alias Method O(1) Discrete Sampler|
                                      |  * Hierarchical Backoff (Order 2 -> 1 -> 0) |
                                      +----------------------+----------------------+
                                                             |
                                      +----------------------v----------------------+
                                      |         POLYPHONIC ENGINE & LOOM            |
                                      |  * Drift-Free Timeline Reference             |
                                      |  * PrecisionClock (LockSupport + SpinWait)  |
                                      |  * Virtual-Thread Note-Off Scheduling       |
                                      |  * Macro-Arrangement Song Conductor         |
                                      +----------------------+----------------------+
                                                             |
                                          [ OUTBOUND PORT: OutputPort ]
                                                             |
                           +---------------------------------+---------------------------------+
                           |                                                                   |
            +--------------v--------------+                                     +--------------v--------------+
            |      PRIMARY ADAPTER        |                                     |     DIAGNOSTIC ADAPTER      |
            |   JavaSoundMidiAdapter      |                                     |    LoggingOutputAdapter     |
            |  (ShortMessage NOTE_ON/OFF) |                                     | (Latency & Jitter Tracing)  |
            +--------------+--------------+                                     +-----------------------------+
                           |
            +--------------v--------------+
            | VIRTUAL MIDI BUS / HARDWARE |
            |  (IAC / loopMIDI / LoopBe)  |
            +--------------+--------------+
                           |
            +--------------v--------------+
            |             DAW             |
            | (Ableton / Logic / Reaper)  |
            +-----------------------------+
```

---

## 2. Core Modules & Technical Specifications

### A. Domain & Mathematical Core
1. **2nd-Order Markov Chain (Cadena de Markov de Orden 2)**:
   - Conditioned on a 2-state compound history: $P(S_t \mid S_{t-2}, S_{t-1})$.
   - Reduces the aimless, memoryless wandering of order-1 chains and captures more melodic direction, cadences and tension intervals from the corpus.
   - **Hierarchical Backoff** (a simplified Katz-style scheme, without probability discounting):
     $$\text{Level 2: } (S_{t-2}, S_{t-1}) \to S_t \quad\xrightarrow{\text{fallback}}\quad \text{Level 1: } S_{t-1} \to S_t \quad\xrightarrow{\text{fallback}}\quad \text{Level 0: Global Prior Scale Vocabulary}$$
     Once trained, generation never reaches a dead end or absorbing state.

2. **Vose's Alias Method ($O(1)$ Sampling)**:
   - Compiles empirical frequency distributions into probability and alias tables in $O(N)$ preprocessing time.
   - Samples each subsequent note in **$O(1)$ time** (two random numbers and one comparison), using `ThreadLocalRandom` to avoid lock contention across virtual threads. Constant-time sampling keeps per-tick work small and predictable.

3. **Immutability with Java Records**:
   - `Pitch`: MIDI note numbers $[0..127]$, fundamental frequency in Hertz ($440 \cdot 2^{(n-69)/12}$), enharmonic matching, pitch classes, and octave indexing.
   - `Duration`: Rhythmic subdivisions, PPQ tick representations, and real-time nanosecond conversions.
   - `Velocity`: Dynamic markings (ppp to fff), normalized amplitude scaling, and metric groove accentuations.
   - `NoteEvent`: Channel routing, temporal tick stamps, duration, and voice attribution.
   - `TransitionState<T>`: Generic compound history tuple $(S_{t-2}, S_{t-1})$ for n-gram contexts.

---

### B. Concurrency & Timing (Virtual Threads)
1. **Precision Clock (`PrecisionClock`)**:
   - **No `Thread.sleep()`**: Avoids coarse OS sleep quantization, which can add milliseconds of jitter on common schedulers.
   - **Drift-Free Timeline**: Operates on an absolute timeline reference ($t_k = t_0 + k \cdot \Delta t_{\text{tick}}$). Processing latency on tick $k$ does not propagate to tick $k+1$.
   - **Hybrid Park/Spin**: Employs `LockSupport.parkNanos()` for the coarse interval, followed by a `Thread.onSpinWait()` loop during the final 2 ms, because OS timers (notably on Windows) overshoot a park by up to several milliseconds. This costs up to 2 ms of one core per tick: about 2% at PPQ 4 (the generative stream) and about 11% at PPQ 24 (the live shell).
   - **Dedicated platform thread**: The clock loop runs on a max-priority platform thread. A parked virtual thread is resumed through the shared ForkJoinPool scheduler; in a 60 s run of `run.bat` on Windows it measured p99 15 ms and max 40 ms, against 4 ms and 8 ms for the platform thread. `Thread.MAX_PRIORITY` is only a hint, and Linux ignores it for unprivileged processes.

2. **Polyphonic Orchestration**:
   - Evaluates the voices in order on every tick, on the clock thread. Each voice does O(1) work per tick, so this is cheaper and more predictable than forking threads per tick:
     - **Voice 1 (Acid 303 Lead / Pluck Arp)**: MIDI Channel 1 (index 0). D Phrygian / Minor sequences with squelch accents and progressive 16-bar filter sweeps.
     - **Voice 2 (Heavy Rolling 16th Bass & Sub-Rumble)**: MIDI Channel 2 (index 1). Relentless galloping 16th motor with kick sidechaining and offbeat 8th drives.
     - **Voice 3 (Industrial Rave Stabs & Dark Drones)**: MIDI Channel 3 (index 2). Sharp syncopated rave stabs during drops and sustained dark pads during breakdowns.
     - **Voice 4 (Crushing 909 Techno Drums)**: MIDI Channel 10 (index 9). Punchy 4-on-the-floor kick, kick sub-rumble, searing offbeat 909 open hi-hat, layered claps, and ride cymbals.
   - **Asynchronous Note-Offs**: Each active note starts a short-lived virtual thread that parks for the note's gate length (92% of its duration) before sending `NOTE_OFF`, which keeps scheduling simple without a separate timing queue.
   - **Retrigger safety**: The engine tracks which keys (channel + pitch) are sounding. A key that is retriggered while still sounding is released first and its pending `NOTE_OFF` is cancelled, so a late `NOTE_OFF` can never cut a newer note of the same pitch.
   - **16th-note grid at any PPQ**: Voices read `TickEvent.sixteenthInBar()`, so a PPQ that is a multiple of 4 (4, 8, 24, 96) plays the same patterns.

---

### C. Ports & Adapters (Hexagonal Architecture)
1. **`OutputPort`**: Interface defining reactive output contracts (`send`, `noteOn`, `noteOff`, `allNotesOff`).
2. **`JavaSoundMidiAdapter`**:
   - Dispatches raw byte packets via Java Sound API (`javax.sound.midi.ShortMessage`).
   - Automatically detects virtual loopback ports:
     - **macOS**: `IAC Driver`
     - **Windows**: `loopMIDI`, `LoopBe1`, `VirtualMIDI`
     - **Linux**: `ALSA Virtual RawMIDI`
   - Gracefully falls back to the Java Runtime internal software synthesizer (`Gervill` / `Microsoft GS Wavetable Synth`) if no virtual loopback cable is open.
3. **`LoggingOutputAdapter`**:
   - Diagnostic tracing with `LongAdder` and `DoubleAdder`. Calculates observed jitter ($\text{actualNanos} - \text{scheduledNanos}$).
4. **`CompositeOutputAdapter`**:
   - Transparent fan-out dispatcher to broadcast simultaneously to both MIDI ports and telemetry loggers.

---

## 3. Project Structure

```
Stochastic-Music-Engine/
├── pom.xml
├── README.md
├── run.bat / run.sh                 # Generative stream (Windows / Linux, macOS)
├── render.bat / render.sh           # Offline renderer: DJ-ready tracks per genre
├── live.bat / live.sh               # Live-coding shell
├── bench.bat / bench.sh             # Clock jitter benchmark
├── build.bat / build.sh             # Compile into bin/ without Maven
├── mvnw, mvnw.cmd                   # Maven Wrapper: builds and tests with only a JDK installed
├── live/                            # Example live scripts, one per genre
└── src/
    ├── test/java/...                # JUnit 5 tests, one package per main package
    └── main/
        └── java/
            └── com/
                └── algorithmic/
                    └── music/
                        ├── Main.java                        # Executable CLI Runner
                        ├── RenderMain.java                  # Offline renderer CLI
                        ├── compose/                         # Key, Scale, Progression, StepPattern, MotifGenerator
                        ├── arrange/                         # Part, Section, Arrangement (DJ-safe layout)
                        ├── render/                          # Score, Song, MIDI export, track sheet, GM preview
                        ├── audio/                           # Studio preview: synths, drums, mix, effects, master
                        ├── genre/                           # Techno, Melodic Techno, Acid, Trance, Hard Trance
                        ├── live/                            # LiveScript parser, LivePlayer, LiveShell
                        ├── bench/
                        │   └── JitterBenchmark.java         # Clock jitter percentiles (p50 ... max)
                        ├── domain/
                        │   ├── model/
                        │   │   ├── Pitch.java               # Value Object: MIDI, Hz, Octaves
                        │   │   ├── Duration.java            # Value Object: Ticks, Beats, Nanos
                        │   │   ├── Velocity.java            # Value Object: Dynamics, Velocity
                        │   │   ├── NoteEvent.java           # Immutable Event Record
                        │   │   ├── VoiceType.java           # Polyphonic Voice Enum
                        │   │   └── TransitionState.java     # Markov (S_{t-2}, S_{t-1}) Context
                        │   └── markov/
                        │       ├── AliasMethod.java         # Vose's Alias Method O(1) Sampler
                        │       ├── TransitionDistribution.java # Cumulative Empirical Frequencies
                        │       ├── MarkovChainOrder2.java   # Order-2 Chain with Backoff
                        │       └── ScaleCorpus.java         # D Phrygian & Acid Techno Corpora
                        ├── timing/
                        │   ├── TickEvent.java               # High-res Tick Record & Jitter Metas
                        │   └── PrecisionClock.java          # Park/spin precision clock
                        ├── song/
                        │   ├── SongSection.java             # 8-Section Macro-Arrangement Enum
                        │   └── TechnoSongConductor.java     # Track Director & Terminal HUD
                        ├── engine/
                        │   ├── VoiceGenerator.java          # Voice Strategy Interface
                        │   ├── LeadVoiceGenerator.java      # Acid 303 Synth Generator
                        │   ├── BassVoiceGenerator.java      # Rolling 16th Rumble Bass Generator
                        │   ├── PadVoiceGenerator.java       # Rave Stabs & Dark Drone Generator
                        │   ├── DrumVoiceGenerator.java      # 909 Techno Percussion Generator
                        │   └── ReactivePolyphonicEngine.java# Virtual-thread polyphonic engine
                        ├── port/
                        │   └── OutputPort.java              # Hexagonal Outbound Contract
                        └── adapter/
                            ├── JavaSoundMidiAdapter.java    # Java Sound MIDI Adapter
                            ├── LoggingOutputAdapter.java    # Latency & Diagnostic Adapter
                            └── CompositeOutputAdapter.java  # Fan-out Multi-port Dispatcher
```

---

## 4. Compilation & Execution

### Prerequisites
- **JDK 25 or newer** (e.g. Eclipse Temurin or Amazon Corretto). Both Maven and the scripts compile with `--release 25`. The code uses unnamed variables (`_`), which became final in Java 22, so it does not compile on JDK 21.
- The scripts (`.bat` on Windows, `.sh` on Linux and macOS) use the JDK in `JAVA_HOME` when it is set, and otherwise `java`/`javac` from the `PATH`. They compile into `bin/` with `javac`, so they do not need Maven.

### Option 1: Scripts
On Windows, double-click **`run.bat`** in the project root, or execute from PowerShell / CMD. On Linux and macOS, use `./run.sh` with the same arguments.
```powershell
# Continuous live playback:
.\run.bat

# Timed sample playback (e.g., 30 or 60 seconds):
.\run.bat 30
.\run.bat 60

# Print every NOTE_ON / NOTE_OFF (adds console I/O to the clock thread, so timing gets worse):
.\run.bat 30 --verbose
```

### Option 2: Run with Maven
```bash
mvn clean compile exec:java          # generative stream (Main), inside Maven's JVM
```

The `render`, `live` and `bench` profiles start a separate JVM, so they can pass the flags the renderer needs (`-Xmx3g`, `--add-exports`). Program arguments go in `-Dargs` (`mvnw.cmd` on Windows):
```bash
./mvnw -q -Prender compile exec:exec -Dargs="techno --seed 1 --preview"
./mvnw -q -Plive compile exec:exec -Dargs="live/techno.live --log"
./mvnw -q -Pbench compile exec:exec -Dargs="--ppq 24 --ticks 10000"
```

### Option 3: Run the Tests
Only a JDK 25 is needed; the Maven Wrapper downloads Maven on first use.
```bash
./mvnw verify            # Linux / macOS  (Windows: mvnw.cmd verify)
./mvnw verify -Pslow     # also renders and checks the studio preview of every genre (~1-2 min, 3 GB heap)
```

| Test | What it checks |
|---|---|
| `AliasMethodTest`, `MarkovChainOrder2Test` | Sampling frequencies, order-2 context, backoff, seeded reproducibility |
| `GenreRulesTest` | Every genre x 5 seeds: structure, drums-only DJ zones, key, ranges, kick grid, consonance with the bass, determinism |
| `MidiExporterTest` | Exported MIDI read back: tempo, markers, every note at its tick, no stuck notes |
| `LiveScriptTest`, `LivePlayerTest` | Example scripts, error lines, bar-line hot swap, quantize, mute/solo, swing, harmony, CC LFOs (simulated clock) |
| `PrecisionClockTest`, `TickEventTest`, `ReactivePolyphonicEngineTest` | Tick order and absolute grid, tempo changes, stop, retrigger and note-off handling |
| `JitterBenchmarkTest` | Percentile maths and options of the jitter benchmark (the benchmark itself is not a test) |
| `StudioPreviewTest` (`-Pslow`) | Preview WAV: no clipping, -1 dBFS peak, loudness, breakdown contrast, byte-identical re-renders |

Tests are deterministic (seeded) and headless: none needs an audio or MIDI device.

### Option 4: Measure Clock Jitter
`JitterBenchmark` runs the real `PrecisionClock` and records how late each tick fires against its scheduled time (`actualNanos - scheduledNanos`). The listener only stores that number, so the result describes the clock and the OS scheduler, not the voices or the MIDI driver. Warmup ticks are discarded.

```bash
./bench.sh                                   # 133 BPM, PPQ 24 (the live shell), 10,000 ticks, about 3.5 min
./bench.sh --ppq 4 --ticks 3000              # PPQ 4, the grid of the generative stream, about 6 min
./bench.sh --load 4 --csv out/jitter.csv     # 4 busy threads compete for the CPU; raw samples to a CSV
./mvnw -q -Pbench compile exec:exec -Dargs="--ppq 24"   # the same through Maven
```
On Windows, use `bench.bat` with the same options.

Results from two runs of each command on a 4-vCPU Linux cloud VM (kernel 6.1, Temurin 25.0.5.1), 133 BPM:

| Run | Ticks | p50 | p90 | p99 | p99.9 | Max | Ticks > 1 ms late |
|---|---|---|---|---|---|---|---|
| PPQ 24, idle (1) | 10,000 | 5.4 µs | 7.3 µs | 39 µs | 1.17 ms | 9.34 ms | 11 |
| PPQ 24, idle (2) | 10,000 | 6.0 µs | 8.8 µs | 46 µs | 2.55 ms | 18.0 ms | 21 |
| PPQ 4, idle (1) | 3,000 | 6.6 µs | 9.1 µs | 38 µs | 1.02 ms | 3.64 ms | 4 |
| PPQ 4, idle (2) | 3,000 | 6.2 µs | 8.7 µs | 52 µs | 1.02 ms | 3.24 ms | 4 |
| PPQ 24, 4 busy threads (1) | 10,000 | 3.9 µs | 7.1 µs | 22 µs | 1.70 ms | 38.2 ms | 14 |
| PPQ 24, 4 busy threads (2) | 10,000 | 4.0 µs | 7.5 µs | 24 µs | 78 µs | 5.47 ms | 5 |

How to read it:
- Up to p99 the clock is within tens of microseconds. In the last 0.1 % of ticks the OS preempts the thread, and that tail is milliseconds long.
- p99.9 rests on the 10 slowest ticks of 10,000 (3 of 3,000 at PPQ 4), and the maximum on one tick, so both move a lot between runs, as the pairs above show. Use more `--ticks` and several runs before comparing tails.
- A cloud VM shares its CPUs with other guests, so a desktop may do better or worse. These figures are not from Windows or macOS; run `bench.bat` or `./bench.sh` there to compare.
- `Thread.MAX_PRIORITY` has no effect on Linux without privileges, so a loaded machine affects the clock directly.
- After a stall of at least one tick and 20 ms, the clock re-anchors its timeline instead of firing the overdue ticks in a burst. The benchmark still counts the full delay of that tick and prints how many times it happened.

---

## 5. Connecting to a DAW

To stream the engine's polyphonic MIDI output directly into your DAW:

### A. Configure a Virtual MIDI Bus
1. **Windows**: Install [loopMIDI](https://www.tobias-erichsen.de/software/loopmidi.html) or [LoopBe1](https://www.nerds.de/en/loopbe1.html). Create a port named `loopMIDI Port 1`.
2. **macOS**: Open **Audio MIDI Setup** > **Show MIDI Studio** > Double-click **IAC Driver** > Check **Device is online**.
3. **Linux**: Load the ALSA virmidi module: `sudo modprobe snd-virmidi`.

### B. Route Channels in your DAW
1. **Ableton Live / Logic / Reaper / FL Studio**:
   - Open DAW MIDI Preferences and enable `Input: loopMIDI` (or `IAC Driver`).
   - **Track 1**: Set MIDI From to `loopMIDI Port 1`, **Channel 1**. Load an Acid 303 / Saw Synth preset (e.g. Roland Cloud TB-303, Phoscyon, Diva, Serum).
   - **Track 2**: Set MIDI From to `loopMIDI Port 1`, **Channel 2**. Load a Rolling Sub-Bass / Moog Bass with light saturation.
   - **Track 3**: Set MIDI From to `loopMIDI Port 1`, **Channel 3**. Load an Industrial Rave Stab / Dark Drone preset.
   - **Track 4**: Set MIDI From to `loopMIDI Port 1`, **Channel 10**. Load a 909 / Warehouse Drum Kit (Punchy Kick, Searing Offbeat 909 Open Hat, Crisp Claps).
   - Set all tracks to **Input Monitor (In)**.
2. Launch `.\run.bat`. The engine streams a generated four-voice acid techno track into your DAW in real time.

---

## 6. Rendering DJ-Ready Tracks

The renderer composes a complete track (about 5–7 minutes) in one of five genres and writes it to disk, faster than real time. It produces MIDI rather than audio on purpose: release-quality sound comes from real synths, samples, mixing and mastering in a DAW, and MIDI keeps every note editable.

### A. Render

```powershell
.\render.bat all                              # one track per genre (seed 1)
.\render.bat trance --variants 5              # five trance versions, seeds 1..5, to pick the best
.\render.bat acid-techno --seed 42 --preview  # one track plus a quick preview WAV
```
On Linux and macOS, use `./render.sh` with the same options (for example `./render.sh all`).

| Option | Meaning |
|---|---|
| `GENRE` | `all`, `techno`, `melodic-techno`, `acid-techno`, `trance` or `hard-trance` |
| `--seed N` | Random seed. **The same seed always gives exactly the same track**, so a version you like can be rendered again at any time. Seeds rendered before the change in [CHANGELOG.md](CHANGELOG.md) give different tracks now. |
| `--variants K` | Render K versions with seeds N .. N+K-1. Adjacent seeds give independent tracks. |
| `--out DIR` | Output folder (default `output\`, ignored by git). |
| `--preview` | Also write a mixed and mastered WAV with the built-in synth engine (see [6.E](#e-the-studio-preview-engine)). About 15 seconds per track. |
| `--preview-gm` | Also write a plain General MIDI WAV with the JDK synth (sounds like an old game console; only useful to check notes). |

For each track, `output\<genre>\` gets three files named `<genre>_<bpm>bpm_<camelot>_seed<N>`:

| File | Contents |
|---|---|
| `.mid` | Type-1 MIDI, one track per instrument. Every drum sound is a separate track, so each one gets its own sample and mixer channel. Includes the tempo, key signature, a marker per section and filter automation (CC 74 cutoff, CC 71 resonance). |
| `.md` | Production sheet (in Spanish): structure with bar numbers and timestamps, suggested rekordbox/Serato cue points, how to mix it on a DJ controller, compatible Camelot keys, a sound-design suggestion per track, and a mix and master checklist. |
| `_preview.wav` | Only with `--preview`. |

### B. The Five Genres

| Genre | BPM | Key (Camelot) | Signature elements |
|---|---|---|---|
| Techno | 132 | F minor (4A) | Dark and kick-driven: sub rumble pedal, elements entering one by one inside sections, a hypnotic riff under a mostly closed filter that only opens fully at the peak, a 32-bar breakdown that rebuilds into the second drop |
| Melodic Techno | 124 | D minor (7A) | Rolling 16th bass on i–VI–III–VII, filtered arp opening across the track, minor-seventh pads, an emotive hook exposed in a 32-bar breakdown |
| Acid Techno | 138 | E phrygian (9A) | TB-303 line with accents, slides and octave jumps; long cutoff/resonance sweeps; a mutated pattern takes over the last drop |
| Trance | 138 | A minor (8A) | Am–F–C–G, rolling bass, pluck arp, supersaw trance gate, anthem lead in a 32-bar breakdown with a 16-bar snare roll |
| Hard Trance | 148 | F# minor (11A) | Pounding kick, off-beat bass with octave jumps, driving 16th riff, off-beat supersaw stabs |

### C. Built for DJs

Every arrangement follows the rules DJs rely on, and `GenreRulesTest` checks them on every genre and seed:

- **Drums-only intro and outro of 32 bars.** Two tracks can overlap during a transition without their basslines or melodies clashing.
- **Sections in multiples of 8 bars** (intro, groove, build, drop, breakdown, second drop, outro), so phrase changes land where a DJ expects them, with a fill and a crash at phrase boundaries.
- **Fixed tempo and one key per track**, labelled with its Camelot code for harmonic mixing.
- **Builds:** snare rolls that accelerate from quarters to 32nds, noise risers with a cutoff ramp, and a missing last kick before each drop.
- **Musical checks:** every pitched note is in key, and every lead, arp, acid and chord note on a beat is consonant with the bass note sounding there.

How the melodies are made: an order-2 Markov chain trained on genre-specific phrases proposes the notes, and the composer shapes them like a hook. A two-bar idea is stated, answered, restated and resolved (A A' A A''), and notes on strong beats snap to chord tones. Chords are voice-led, so pads move smoothly instead of jumping.

### D. From MIDI to a Release

1. **Import** the `.mid` into your DAW. Ableton Live, FL Studio, Logic, Bitwig, Reaper and Studio One all create one track per instrument; Reaper, Logic, Cubase and Studio One also import the section markers.
2. **Load sounds** following the sheet: a drum sample on each drum track, and synths on the pitched tracks. Map CC 74 / CC 71 to each synth's cutoff and resonance (MIDI learn).
3. **Make it yours:** edit notes, swap sounds, add vocals or FX. The arrangement is a solid starting point, not a finished master.
4. **Mix and master** with the checklist in the sheet: sidechain to the kick, high-pass non-bass parts, mono low end, around −8 to −6 LUFS integrated for club play, true peak at or below −1 dBTP.
5. **Export** WAV 24-bit / 44.1 kHz, analyse it in rekordbox and set the cue points listed in the sheet.

### E. The Studio Preview Engine

`--preview` renders the song with synthesisers written for this project (package `audio`), offline and deterministically (same seed, same WAV):

| Stage | What it does |
|---|---|
| Drums | 909-style voices from oscillators and noise. The kick is a pitch-swept sine with a short hold-and-decay body and a click, **tuned to the track's tonic**, with a different character per genre (round in melodic techno, distorted with a longer tail in hard trance). Hats and rides use six detuned square oscillators plus filtered noise; claps are three noise bursts and a room tail. Each sound is synthesised once (four noise variants, played round-robin) and placed on every hit. |
| Synths | Subtractive bass with a filter envelope; a saturated sub **rumble**; a **monophonic 303** whose overlapping notes glide and whose accents open the filter, driven by the CC 74/71 automation; detuned stereo leads; plucks; 5-voice pads and 7-voice **supersaws** spread across the stereo field. Filters are zero-delay state-variable filters updated at control rate. |
| Mix | Per-part level, pan, reverb and delay sends, with genre-specific trims (the riff sits under the groove in techno; the lead is up front in trance). **Sidechain** ducking from every kick on bass, rumble, pads and chords. |
| Effects | Freeverb-style reverb with a low cut on its input, and a tempo-synced (dotted 8th) ping-pong delay with filtered feedback. |
| Master | Mono below 150 Hz, gain to about −9.5 dB RMS on the loudest 8 bars, gentle saturation, a look-ahead limiter at −1 dBFS, and 16-bit WAV with dither. |

Synth parts render on parallel threads; a six-minute track takes about 15 seconds on an 8-thread desktop.

---

## 7. Live-Coding Shell

Write a short script that describes a groove, start the shell, and **edit the script while it plays**. Every time you save, the new version starts on the next bar (or the next `quantize` line), so changes always land on the grid. If the script has an error, the last good version keeps playing and the shell prints the line and the reason, so a typo never stops the music.

### A. Start

```powershell
.\live.bat live\techno.live                              # plays to the first virtual MIDI port, else the Java synth
.\live.bat live\acid.live --port "loopMIDI Port 1"       # a specific MIDI port (route it to your DAW)
.\live.bat live\trance.live --log                        # no MIDI: print every note (testing without audio)
```
On Linux and macOS, use `./live.sh live/techno.live` with the same options.

Then type `play`, open the `.live` file in any editor (`edit` opens it with the system default), change something and save. Example scripts for each genre are in `live\`.

To play your DAW's instruments live, create a loopMIDI port (section 5), pass it with `--port`, and arm one DAW track per MIDI channel: drums arrive on channel 10, and pitched tracks get channels 1, 2, 3... in script order, or the one you set with `ch`. Once a track has a channel it keeps it on every save, so adding or reordering tracks mid-set never moves a part to another instrument.

### B. Script Language

One statement per line; `#` starts a comment. **Commenting a line out is the quickest way to drop a part.**

```text
bpm 132                 # tempo, 40-300
key F minor             # tonic + scale: minor | harmonic | phrygian | dorian
quantize 4              # edits start on the next 4-bar line (default 1 = next bar)
swing 58                # 50 straight ... 66 triplet feel ... 75 max
transpose -2            # shift every pitched track

kick   x... x... x... x...
hat    xoxo Xoxo xoxo Xoxo  vel 70 prob 0.9
bass   .xxx .xxx .xxx .xxx  roots i VI III VII bars 2 oct 1
riff   x..x ..x. x..x .x..  notes 0 3 0 5 3 7  oct 3 len 1.5 cc 74 lfo 16 40 115
stab   ...x .... ..x. ....  chords i VI III VII oct 4
arp    xxxx xxxx xxxx xxxx  arp i iv oct 4
pad    x___ ____ ____ ____  chords i7 VI7 bars 2 oct 3 len 32
```

**Step patterns** use one symbol per 16th note, so 16 symbols make one bar. Longer patterns span several bars, and shorter ones repeat inside the bar (`x.` is straight 8ths). Spaces and `|` are only for readability.

| Symbol | Meaning |
|---|---|
| `x` | hit at the track's velocity |
| `X` | accent (louder) |
| `o` | ghost note (softer) |
| `.` or `-` | rest |
| `_` | hold the previous hit one more step |

**Track names:** `kick clap snare hat ohat ride perc rim shaker tom crash cowbell` are drums (General MIDI notes on channel 10). Any other name is a pitched track and needs one of `notes`, `roots`, `chords` or `arp`.

| Option | Meaning |
|---|---|
| `notes 0 3 5 7` | Scale degrees, cycled hit by hit: 0 = tonic, 7 = tonic an octave up, negative numbers go below |
| `roots i VI III VII` | The root of each chord, one chord per `bars` bars (basslines) |
| `chords i VI III VII` | Full chords, voice-led; add `7` for sevenths (`i7`) |
| `arp i iv` | Walk up the chord tones hit by hit |
| `bars N` | Bars per chord (default 1) |
| `oct N` | Octave of the tonic for the track |
| `vel N` | Base velocity 1–127 |
| `len STEPS` | Note length in 16ths (for example `0.5` staccato, `32` two bars) |
| `prob P` | Chance 0–1 that each hit plays: instant variation |
| `ch N` | MIDI channel 1–16 |
| `note N` | MIDI note for a drum track (custom sample mapping) |
| `cc NUM VALUE` | Send a fixed controller value |
| `cc NUM lfo BARS MIN MAX` | Sine sweep of a controller over BARS bars, for example a filter cutoff on `cc 74` |

Chord numerals refer to the key's scale degrees and are case-insensitive: in a minor key `i` is the minor tonic and `VI` the major sixth chord.

### C. Shell Commands

| Command | Action |
|---|---|
| `load FILE` / `new FILE` | Load a script and watch it, or create one from a starter template |
| `edit` | Open the current script in the system editor |
| `play` / `stop` | Start from bar 1, stop and send All Notes Off |
| `bpm N` | Change the tempo now (40–300); the script's `bpm` applies again on its next save |
| `mute T [T..]` / `unmute T` | Silence or restore tracks immediately |
| `solo T` / `unsolo` | Hear one track alone |
| `status` | Bar, version, tempo, key and every track with its mute/solo state |
| `reload` | Re-read the script without saving |
| `quit` | Leave |

### D. A Live Set in Practice

1. Start from an example (`live\acid.live`) and `play`.
2. Build up: uncomment lines one by one and save, each lands on the next bar.
3. Use `quantize 4` or `8` when you want changes to wait for the phrase.
4. Create tension with `prob` on hats and percussion, an LFO on `cc 74`, or by muting the kick for a breakdown (`mute kick`) and bringing it back on the drop.
5. Record the MIDI in your DAW while you play, and the performance becomes a track you can arrange and release.

---

## 8. Roadmap: Upcoming Sound Libraries & Genre Expansions

The engine has been architected under a **decoupled Hexagonal Architecture**, allowing the addition of new genre-specific libraries, training corpora, and expression modules without altering the precision clock (`PrecisionClock`) or the polyphonic core (`ReactivePolyphonicEngine`).

**Already delivered** by the renderer and the live shell (sections 6 and 7): 303 slides with CC 74/71 filter automation (acid techno), 32-bar breakdowns with pads and seventh chords (melodic techno and trance), and swing (live shell). The rest is still planned:

```
                                +-------------------------------------------------------+
                                |          GENRE LIBRARIES & EXPANSION ROADMAP          |
                                +---------------------------+---------------------------+
                                                            |
                 +--------------------------+---------------+--------------------------+
                 |                          |                                          |
  +--------------v-------------+ +----------v----------------+ +-----------------------v---+
  |     ACID TECHNO LIBRARY    | | PROGRESSIVE TECHNO LIBRARY | |  HOUSE / DEEP LIBRARY     |
  | * Roland TB-303 Emulation  | | * Cinematic Arpeggios     | | * Swing / Shuffle Groove  |
  | * MIDI Slides & Portamento | | * Extended Dm9, Bbmaj7#11 | | * Korg M1 Organ Stabs     |
  | * CC 74 (Cutoff/Resonance) | | * 32-Bar Deep Breakdowns  | | * Jackin' Chicago Drums   |
  +----------------------------+ +---------------------------+ +---------------------------+
                 |                                                         |
                 +--------------------------+------------------------------+
                                            |
                              +-------------v--------------+
                              |   VOICES & SPEECH LIBRARY  |
                              | * Stochastic Vocal Chops   |
                              | * Spoken Word Dark Speech  |
                              | * Formant & Pitch Bends    |
                              +----------------------------+
```

### 1. Acid Techno Library (TB-303 Emulation & Extreme Resonance)
*   **Slide & Portamento Articulation**: MIDI Legato / CC 65 (*Portamento On/Off*) and note overlapping to emulate the pitch-sliding glide of the Roland TB-303.
*   **Real-Time Analog Filter Automation**: Continuous stochastic generation of **MIDI CC 74 (Filter Cutoff)** and **CC 71 (Resonance)** curves, delivering tempo-synced acid squelches and resonance chirps.
*   **Dissonant Phrygian / Locrian Corpora**: High-tension melodic patterns utilizing minor 2nd intervals and industrial tritones ($D \leftrightarrow E\flat$ and $D \leftrightarrow A\flat$).

### 2. Progressive Techno & Melodic Deep Library
*   **Long-Evolution Arpeggiators**: Hypnotic melodic motifs engineered to develop across 32 or 64-bar macro-cycles.
*   **Extended Harmonic Composition**: Suspended 9th, 11th, and 13th chords ($Dm9$, $Bbmaj7\sharp 11$, $Fmaj7$, $Csus2$, $Asus4$).
*   **Cinematic Tension Conductors**: Extended 32-bar breakdowns where kick and bass completely drop out to make space for massive atmospheric reverb pads.

### 3. House, Tech House & Deep House Library
*   **Quantization Engine with Swing / Shuffle**:
    *   Micro-timing offset algorithm for even 16th notes ($t_{\text{swing}} = t_{\text{grid}} + \Delta_{\text{shuffle}}$), configurable between **54% and 68% swing**.
    *   Recreates the infectious, bouncy groove characteristic of Chicago House, UK Garage, and modern Tech House (Fisher, Michael Bibi, Chris Lake).
*   **Chord Stabs & M1 Organ Bass**:
    *   Fast-attack minor chord bursts for syncopated dancefloor stabs.
    *   Elastic basslines with syncopated 8th-note grooves and tied notes.
*   **Jackin' Drum Machines**:
    *   Clap and snare layers with humanized dynamics and semi-open hi-hats with variable decay times.

### 4. Voices & Stochastic Vocal Chops Library (Voices & Speech)
*   **Dedicated Sampler Channel (MIDI Channel 4 or 5)**:
    *   Stochastic trigger mapping for sampler instruments (Kontakt, Ableton Simpler, Serato Sample) to fire pitch-accurate vocal chops.
*   **Intelligent Vocal Phrasing Algorithm**:
    *   Structured Call-and-Response patterns to avoid robotic or monotone loops.
*   **Spoken Word & Dark Industrial Speech**:
    *   Scheduled triggering of robotic, dark, or poetic spoken-word phrases during breakdowns, modulated with pitch bend and mod wheel (CC 1).

---

### How New Libraries Integrate into the Codebase
Thanks to clean separation of concerns:
1.  **New rendered genre**: Extend `BaseGenre` (package `genre`) with an arrangement, key, drum patterns and the pitched parts, then register it in `Genres`. `GenreRulesTest` checks it against the DJ and harmony rules automatically. `TechnoGenre` is the shortest example.
2.  **New Scales & Harmonies**: Add a `Scale`, or train a `MotifGenerator` on new degree sequences inside the genre.
3.  **New live-stream voice roles**: Implement the `VoiceGenerator` interface (e.g., `HouseGrooveVoiceGenerator`, `VocalChopVoiceGenerator`).
4.  **Unchanged Sequencer Core**: The precision clock and the MIDI adapters do not need to change to drive a new genre library.

---

## License

Released under the [MIT License](LICENSE). Copyright (c) 2026 ggonzalez36.
