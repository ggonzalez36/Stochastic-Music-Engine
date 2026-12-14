# Changelog

## Unreleased

### Changed: the preview limiter ramps its gain instead of stepping it

`--preview` WAVs sound slightly different. The master limiter used to drop its gain in a single step
about 4 ms before each peak that needed limiting (in practice, most kicks), because its attack
envelope was always overridden by the look-ahead minimum. That step put clicks and distortion into the
preview. The gain now ramps down in a straight line over the 4 ms look-ahead and still reaches the
needed reduction exactly at the peak, so peaks stay at the −1 dBFS ceiling. MIDI output is unchanged.
On the five genre previews (seed 1) the largest sample-to-sample gain change fell from 0.11–0.18 to
about 0.001, with the same peak and loudness. `LimiterTest` checks it.
### Changed: tracks rendered from a seed are different now

`--seed N` and `--variants K` still render the same track every time for the same seed, but not the
track that earlier versions rendered for that seed. MIDI, production sheets and `--preview` WAVs all
change. To render a track you kept from an earlier version again, check out that version.

Why: each random stream (hats, lead, riff, ...) was seeded with `seed * 0x9E3779B97F4A7C15L + hash`.
That constant is the internal step of `SplittableRandom`, so seed N+1 replayed the streams of seed N
shifted by one draw, and `--variants` gave near copies instead of independent versions. Seeds now
go through the SplitMix64 finalizer (`render/Seeds.java`), and so does the preview's noise
generator, which started every small seed near -1. `ScoreRandomTest` and `NoiseSeedTest` check it.
