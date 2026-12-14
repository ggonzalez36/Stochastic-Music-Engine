# Changelog

## Unreleased

### Changed: render and audio output go through ports

The offline renderer and the studio preview no longer call Java Sound themselves. MIDI files, WAV
files and the General MIDI preview are written by adapters behind the new `MidiFileSink`,
`AudioFileSink` and `MidiPreviewRenderer` ports, and `ArchitectureTest` (ArchUnit) keeps
`javax.sound` inside `adapter/`. Output is byte-identical: `GoldenOutputTest` pins the MIDI files
and sheets, and the slow suite pins the preview WAVs.

The live shell's entry point is now `com.algorithmic.music.LiveMain` (`live.bat` uses it). If you
start the shell with your own `java -cp ... com.algorithmic.music.live.LiveShell` command, change
the class name; the options are the same.

### Changed: tracks rendered from a seed are different now

`--seed N` and `--variants K` still render the same track every time for the same seed, but not the
track that earlier versions rendered for that seed. MIDI, production sheets and `--preview` WAVs all
change. To render a track you kept from an earlier version again, check out that version.

Why: each random stream (hats, lead, riff, ...) was seeded with `seed * 0x9E3779B97F4A7C15L + hash`.
That constant is the internal step of `SplittableRandom`, so seed N+1 replayed the streams of seed N
shifted by one draw, and `--variants` gave near copies instead of independent versions. Seeds now
go through the SplitMix64 finalizer (`render/Seeds.java`), and so does the preview's noise
generator, which started every small seed near -1. `ScoreRandomTest` and `NoiseSeedTest` check it.
