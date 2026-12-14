package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every genre over several seeds against the rules a releasable, DJ-mixable track must follow.
 */
class GenreRulesTest {

    private static final String CASES = "com.algorithmic.music.render.Songs#genresAndSeeds";
    private static final String NAME = "{0} seed {1}";

    @ParameterizedTest(name = NAME)
    @MethodSource(CASES)
    void structureIsDjFriendly(String genre, long seed) {
        Song song = Songs.of(Songs.genre(genre), seed);
        Arrangement a = song.arrangement();
        String at = Songs.label(song);

        for (Section s : a.sections()) {
            assertEquals(0, s.bars() % 8, at + "section " + s.name() + " is not a multiple of 8 bars");
        }
        double minutes = song.durationSeconds() / 60;
        assertTrue(minutes >= 4.5 && minutes <= 8, at + "length " + minutes + " min is outside 4.5..8 min");
        assertTrue(a.sections().stream().filter(s -> s.kind() == Section.Kind.DROP).count() >= 2, at + "needs two drops");
        assertTrue(a.sections().stream().anyMatch(s -> s.kind() == Section.Kind.BREAKDOWN), at + "needs a breakdown");
    }

    /** First and last 32 bars: only drum tracks may sound. */
    @ParameterizedTest(name = NAME)
    @MethodSource(CASES)
    void djZonesAreDrumsOnly(String genre, long seed) {
        Song song = Songs.of(Songs.genre(genre), seed);
        long zone = Arrangement.DJ_ZONE_BARS * song.ticksPerBar();
        long end = song.totalTicks();

        for (Map.Entry<Part, PartTrack> e : song.tracks().entrySet()) {
            if (e.getKey().isDrum()) continue;
            for (PartTrack.Note n : e.getValue().notes()) {
                assertTrue(n.start() >= zone && n.end() <= end - zone,
                    Songs.label(song) + e.getKey() + " note at tick " + n.start() + " sounds inside a drums-only DJ zone");
            }
        }
    }

    @ParameterizedTest(name = NAME)
    @MethodSource(CASES)
    void notesAreInKeyAndInRange(String genre, long seed) {
        Song song = Songs.of(Songs.genre(genre), seed);
        String at = Songs.label(song);
        long end = song.totalTicks();

        for (Map.Entry<Part, PartTrack> e : song.tracks().entrySet()) {
            Part part = e.getKey();
            long[] lastEndByPitch = new long[128];
            Arrays.fill(lastEndByPitch, -1);
            PartTrack.Note previousMono = null;
            for (PartTrack.Note n : e.getValue().notes()) {
                assertTrue(n.end() <= end, at + part + " note runs past the end of the track");
                assertTrue(n.start() >= lastEndByPitch[n.pitch()], at + part + " has overlapping notes on pitch " + n.pitch());
                lastEndByPitch[n.pitch()] = n.end();
                if (part.isDrum()) {
                    assertEquals(part.drumNote(), n.pitch(), at + part + " uses the wrong drum note");
                    continue;
                }
                assertTrue(song.key().contains(n.pitch()), at + part + " note " + n.pitch() + " is outside " + song.key().displayName());
                switch (part) {
                    case BASS, RUMBLE -> {
                        assertTrue(n.pitch() <= 52, at + part + " note " + n.pitch() + " is too high for a bass");
                        if (previousMono != null) {
                            assertTrue(n.start() >= previousMono.end(), at + part + " must be monophonic (overlap at tick " + n.start() + ")");
                        }
                        previousMono = n;
                    }
                    case LEAD, ARP, CHORDS, PAD -> assertTrue(n.pitch() >= 48, at + part + " note " + n.pitch() + " is too low (muddy)");
                    default -> { }
                }
            }
        }
    }

    /** Every bar of a section with a kick has four kicks, or three on the pull-back bar before a drop. */
    @ParameterizedTest(name = NAME)
    @MethodSource(CASES)
    void kickIsFourOnTheFloor(String genre, long seed) {
        Song song = Songs.of(Songs.genre(genre), seed);
        String at = Songs.label(song);
        PartTrack kick = song.tracks().get(Part.KICK);
        assertNotNull(kick, at + "no kick track");

        int[] perBar = new int[song.arrangement().totalBars()];
        for (PartTrack.Note n : kick.notes()) perBar[(int) (n.start() / song.ticksPerBar())]++;
        Arrangement a = song.arrangement();
        for (int bar = 0; bar < perBar.length; bar++) {
            Section s = a.sectionAt(bar);
            if (!s.has(Part.KICK)) {
                assertEquals(0, perBar[bar], at + "kick in bar " + (bar + 1) + " of " + s.name());
                continue;
            }
            int index = a.indexAt(bar);
            boolean lastBar = bar == a.startBar(index) + s.bars() - 1;
            boolean beforeDrop = lastBar && index + 1 < a.sections().size()
                && a.sections().get(index + 1).kind() == Section.Kind.DROP;
            assertEquals(beforeDrop ? 3 : 4, perBar[bar], at + "kicks in bar " + (bar + 1));
        }
    }

    /**
     * Hooks must agree with the bass: on beats 1–4, every lead, arp, acid and chord note must form
     * a consonant interval (unison/octave, third, fifth, sixth or minor seventh) with the bass note
     * sounding there. Pads are exempt: their major sevenths are intended colour.
     */
    @ParameterizedTest(name = NAME)
    @MethodSource(CASES)
    void hooksAreConsonantWithTheBass(String genre, long seed) {
        Song song = Songs.of(Songs.genre(genre), seed);
        PartTrack bass = song.tracks().containsKey(Part.BASS) ? song.tracks().get(Part.BASS) : song.tracks().get(Part.RUMBLE);
        if (bass == null) return;
        List<PartTrack.Note> bassNotes = bass.notes();
        long beat = Score.PPQ;

        for (Part part : List.of(Part.LEAD, Part.ARP, Part.ACID, Part.CHORDS)) {
            PartTrack track = song.tracks().get(part);
            if (track == null) continue;
            for (PartTrack.Note n : track.notes()) {
                if (n.start() % beat != 0) continue;
                Integer root = bassAround(bassNotes, n.start(), beat);
                if (root == null) continue;
                int interval = Math.floorMod(n.pitch() - root, 12);
                boolean consonant = interval == 0 || interval == 3 || interval == 4 || interval == 7
                    || interval == 8 || interval == 9 || interval == 10;
                assertTrue(consonant, Songs.label(song) + part + " note " + n.pitch() + " at bar "
                    + (n.start() / song.ticksPerBar() + 1) + " clashes with bass " + root + " (interval " + interval + " semitones)");
            }
        }
    }

    @ParameterizedTest(name = NAME)
    @MethodSource(CASES)
    void sameSeedRendersIdenticalMidi(String genre, long seed) throws Exception {
        Song song = Songs.of(Songs.genre(genre), seed);

        assertArrayEquals(Songs.midiBytes(song), Songs.midiBytes(Songs.genre(genre).compose(seed)));
    }

    @ParameterizedTest(name = NAME)
    @MethodSource(CASES)
    void nextSeedRendersADifferentTrack(String genre, long seed) throws Exception {
        byte[] midi = Songs.midiBytes(Songs.of(Songs.genre(genre), seed));
        byte[] next = Songs.midiBytes(Songs.of(Songs.genre(genre), seed + 1));

        assertFalse(Arrays.equals(midi, next), "seeds " + seed + " and " + (seed + 1) + " gave the same MIDI");
    }

    /** Pitch of the bass note that starts within the same beat as {@code tick}, or null. */
    private static Integer bassAround(List<PartTrack.Note> bassNotes, long tick, long beat) {
        for (PartTrack.Note b : bassNotes) {
            if (b.start() >= tick + beat) return null;
            if (b.start() >= tick || b.end() > tick) return b.pitch();
        }
        return null;
    }
}
