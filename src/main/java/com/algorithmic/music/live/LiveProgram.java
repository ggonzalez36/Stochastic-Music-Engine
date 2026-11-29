package com.algorithmic.music.live;

import com.algorithmic.music.compose.Key;

import java.util.List;

/**
 * A compiled live script: global settings plus its tracks. Immutable, so the player can swap a
 * whole new version in atomically at a bar line.
 *
 * @param bpm          Tempo.
 * @param key          Key that scale degrees and chord numerals refer to.
 * @param quantizeBars Edits take effect on the next multiple of this many bars.
 * @param swing        MPC-style swing, 50 (straight) to 75; 66 is a triplet feel.
 * @param transpose    Semitones added to every pitched note.
 * @param tracks       Tracks, in script order.
 */
public record LiveProgram(double bpm, Key key, int quantizeBars, double swing, int transpose, List<LiveTrack> tracks) {

    public LiveProgram {
        tracks = List.copyOf(tracks);
    }
}
