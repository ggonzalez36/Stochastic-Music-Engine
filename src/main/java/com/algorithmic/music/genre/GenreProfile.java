package com.algorithmic.music.genre;

import com.algorithmic.music.render.Song;

/**
 * A genre the offline renderer can compose a full, DJ-ready track in.
 */
public interface GenreProfile {

    /** Short id used on the command line and in file names, for example "melodic-techno". */
    String id();

    /** Display name, for example "Melodic Techno". */
    String displayName();

    double bpm();

    /** Composes a complete track. The same seed always gives the same track. */
    Song compose(long seed);
}
