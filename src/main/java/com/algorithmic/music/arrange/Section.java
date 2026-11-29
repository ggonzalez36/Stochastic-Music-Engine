package com.algorithmic.music.arrange;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * One block of the arrangement (intro, drop, breakdown...).
 *
 * @param name      Label written to the MIDI marker track and the track sheet.
 * @param kind      Musical function; composers use it to pick patterns.
 * @param bars      Length in 4/4 bars; always a multiple of 8 so DJ phrases line up.
 * @param parts     Parts that play in this section.
 * @param energy    0..1, scales velocities and filter openings.
 * @param buildBars Bars at the end of the section that carry a build-up (snare roll, riser,
 *                  filter sweep); 0 for none.
 */
public record Section(String name, Kind kind, int bars, Set<Part> parts, double energy, int buildBars) {

    public enum Kind { INTRO, GROOVE, BUILD, DROP, BREAKDOWN, OUTRO }

    public Section {
        if (bars <= 0 || bars % 8 != 0) {
            throw new IllegalArgumentException("Section '" + name + "' must be a positive multiple of 8 bars, got " + bars);
        }
        if (energy < 0 || energy > 1) throw new IllegalArgumentException("energy must be 0..1");
        if (buildBars < 0 || buildBars > bars) throw new IllegalArgumentException("buildBars out of range");
        parts = parts.isEmpty() ? Collections.unmodifiableSet(EnumSet.noneOf(Part.class))
                                : Collections.unmodifiableSet(EnumSet.copyOf(parts));
    }

    public static Section of(String name, Kind kind, int bars, double energy, Part... parts) {
        EnumSet<Part> set = EnumSet.noneOf(Part.class);
        for (Part p : parts) set.add(p);
        return new Section(name, kind, bars, set, energy, 0);
    }

    /** Copy with a build-up over the last {@code n} bars. */
    public Section withBuild(int n) {
        return new Section(name, kind, bars, parts, energy, n);
    }

    public boolean has(Part part) {
        return parts.contains(part);
    }

    /** True when only drum parts play: what a DJ needs in the mix-in and mix-out zones. */
    public boolean isDrumsOnly() {
        return parts.stream().allMatch(Part::isDrum);
    }
}
