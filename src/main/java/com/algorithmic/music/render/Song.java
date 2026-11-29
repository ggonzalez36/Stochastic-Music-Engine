package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.compose.Key;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A fully composed track, ready to export: metadata, arrangement, and one {@link PartTrack} per part.
 *
 * @param genreId      Short id, for example "acid-techno".
 * @param genreName    Display name, for example "Acid Techno".
 * @param workingTitle Placeholder title; the artist renames it before release.
 * @param bpm          Fixed tempo. DJ tracks never change tempo.
 * @param key          Key of the track.
 * @param ppq          MIDI resolution (ticks per quarter note).
 * @param seed         Random seed; the same seed always renders the same track.
 * @param arrangement  Section layout.
 * @param tracks       Composed parts, in export order.
 * @param soundNotes   Sound-design guidance per part, for the track sheet.
 */
public record Song(
    String genreId,
    String genreName,
    String workingTitle,
    double bpm,
    Key key,
    int ppq,
    long seed,
    Arrangement arrangement,
    Map<Part, PartTrack> tracks,
    Map<Part, String> soundNotes,
    List<String> productionNotes
) {
    public Song {
        tracks = Collections.unmodifiableMap(new EnumMap<>(tracks));
        soundNotes = soundNotes.isEmpty() ? Map.of() : Collections.unmodifiableMap(new EnumMap<>(soundNotes));
        productionNotes = List.copyOf(productionNotes);
    }

    public long ticksPerBar() {
        return ppq * 4L;
    }

    public long totalTicks() {
        return arrangement.totalBars() * ticksPerBar();
    }

    /** Length in seconds. */
    public double durationSeconds() {
        return arrangement.totalBars() * 4 * 60.0 / bpm;
    }

    /** Seconds at which a 0-based bar starts. */
    public double secondsAtBar(int bar) {
        return bar * 4 * 60.0 / bpm;
    }

    /** File-name stem: genre_BPMbpm_KEY_seedN, for example "acid-techno_138bpm_9A_seed7". */
    public String fileStem() {
        String bpmText = bpm == Math.rint(bpm) ? String.valueOf((long) bpm) : String.valueOf(bpm);
        return genreId + "_" + bpmText + "bpm_" + key.camelot() + "_seed" + seed;
    }
}
