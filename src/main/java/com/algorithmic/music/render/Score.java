package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.compose.Key;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Mutable workspace a genre composer writes into, bar by bar, before freezing it into a {@link Song}.
 *
 * <p>Time is addressed as (bar, 16th-note step) on a {@value #PPQ}-PPQ grid, fine enough for
 * slides, flams and 32nd-note snare rolls. Randomness comes from {@link #random(String)}: one
 * independent, seeded stream per named use, so changing how one part is composed never changes
 * the notes of another part rendered from the same seed.
 */
public final class Score {

    public static final int PPQ = 96;
    public static final int STEP = PPQ / 4;     // one 16th note
    public static final int BAR = PPQ * 4;      // one 4/4 bar

    private final Arrangement arrangement;
    private final Key key;
    private final double bpm;
    private final long seed;
    private final Map<Part, PartTrack> tracks = new EnumMap<>(Part.class);
    private final Map<Part, String> soundNotes = new EnumMap<>(Part.class);
    private final List<String> productionNotes = new ArrayList<>();

    public Score(Arrangement arrangement, Key key, double bpm, long seed) {
        this.arrangement = arrangement;
        this.key = key;
        this.bpm = bpm;
        this.seed = seed;
    }

    public Arrangement arrangement() {
        return arrangement;
    }

    public Key key() {
        return key;
    }

    public double bpm() {
        return bpm;
    }

    public int totalBars() {
        return arrangement.totalBars();
    }

    /** Independent seeded random stream for one purpose (for example "lead-motif"). */
    public SplittableRandom random(String stream) {
        return new SplittableRandom(seed * 0x9E3779B97F4A7C15L + stream.hashCode());
    }

    public Section section(int bar) {
        return arrangement.sectionAt(bar);
    }

    /** Whether a part plays at {@code bar}: it is in the section and has already made its entry. */
    public boolean plays(Part part, int bar) {
        Section s = section(bar);
        return s.has(part) && barInSection(bar) >= s.entryOf(part);
    }

    /** 0-based bar index inside its section. */
    public int barInSection(int bar) {
        return bar - arrangement.startBar(arrangement.indexAt(bar));
    }

    /** Bars left in the section after this one (0 on the section's last bar). */
    public int barsToSectionEnd(int bar) {
        return section(bar).bars() - barInSection(bar) - 1;
    }

    /** True when {@code bar} lies in the build-up zone at the end of its section. */
    public boolean inBuild(int bar) {
        return barsToSectionEnd(bar) < section(bar).buildBars();
    }

    /** True on the first bar of a section. */
    public boolean sectionStart(int bar) {
        return barInSection(bar) == 0;
    }

    /** Section after the one containing {@code bar}, or null at the end of the track. */
    public Section nextSection(int bar) {
        int index = arrangement.indexAt(bar) + 1;
        return index < arrangement.sections().size() ? arrangement.sections().get(index) : null;
    }

    public static long tick(int bar, double step) {
        return bar * (long) BAR + Math.round(step * STEP);
    }

    public PartTrack track(Part part) {
        return tracks.computeIfAbsent(part, PartTrack::new);
    }

    /** Pitched note at (bar, step) lasting {@code steps} 16ths. */
    public void note(Part part, int bar, double step, double steps, int pitch, int velocity) {
        long start = tick(bar, step);
        long length = Math.max(1, Math.round(steps * STEP));
        noteTicks(part, start, length, pitch, velocity);
    }

    /**
     * Pitched note in raw ticks, for slides and other off-grid lengths. A note never rings past
     * the end of the arrangement, nor past its section when the part stops there: this keeps the
     * drums-only DJ zones clean and stops tails bleeding into a breakdown.
     */
    public void noteTicks(Part part, long start, long length, int pitch, int velocity) {
        long end = start + Math.max(1, length);
        int bar = (int) (start / BAR);
        if (bar < totalBars()) {
            int sectionIndex = arrangement.indexAt(bar);
            long sectionEnd = (long) (arrangement.startBar(sectionIndex) + arrangement.sections().get(sectionIndex).bars()) * BAR;
            boolean continues = sectionEnd / BAR < totalBars() && plays(part, (int) (sectionEnd / BAR));
            if (end > sectionEnd && !continues) end = sectionEnd;
        }
        end = Math.min(end, (long) totalBars() * BAR);
        if (end <= start) return;
        track(part).add(start, end - start, pitch, velocity);
    }

    /** Drum hit on the part's General MIDI note, half a 16th long (drum samples are one-shots). */
    public void hit(Part part, int bar, double step, int velocity) {
        if (!part.isDrum()) throw new IllegalArgumentException(part + " is not a drum part");
        note(part, bar, step, 0.5, part.drumNote(), velocity);
    }

    public void control(Part part, long tick, int controller, int value) {
        track(part).control(tick, controller, value);
    }

    public void describe(Part part, String soundDesign) {
        soundNotes.put(part, soundDesign);
    }

    public void productionNote(String note) {
        productionNotes.add(note);
    }

    public Song toSong(String genreId, String genreName, String workingTitle) {
        Map<Part, PartTrack> nonEmpty = new EnumMap<>(Part.class);
        tracks.forEach((part, track) -> {
            if (!track.isEmpty()) nonEmpty.put(part, track);
        });
        return new Song(genreId, genreName, workingTitle, bpm, key, PPQ, seed, arrangement,
            nonEmpty, soundNotes, productionNotes);
    }
}
