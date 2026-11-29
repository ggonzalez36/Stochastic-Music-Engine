package com.algorithmic.music.arrange;

import java.util.List;

/**
 * Ordered list of sections making up a full track.
 *
 * <p>DJ rules enforced here, so every rendered track can be mixed on a controller:
 * <ul>
 *     <li>every section is a multiple of 8 bars, so phrase changes land where a DJ expects them;</li>
 *     <li>the first and last {@value #DJ_ZONE_BARS} bars are drums only, so two tracks can overlap
 *         during a transition without their basslines or melodies clashing.</li>
 * </ul>
 */
public record Arrangement(List<Section> sections) {

    public static final int DJ_ZONE_BARS = 32;

    public Arrangement {
        sections = List.copyOf(sections);
        if (sections.isEmpty()) throw new IllegalArgumentException("Arrangement needs sections");
        int bars = sections.stream().mapToInt(Section::bars).sum();
        if (bars < DJ_ZONE_BARS * 2 + 8) throw new IllegalArgumentException("Track too short: " + bars + " bars");
        checkDrumsOnly(sections, true);
        checkDrumsOnly(sections.reversed(), false);
    }

    private static void checkDrumsOnly(List<Section> ordered, boolean intro) {
        int covered = 0;
        for (Section s : ordered) {
            if (covered >= DJ_ZONE_BARS) return;
            if (!s.isDrumsOnly()) {
                throw new IllegalArgumentException((intro ? "Intro" : "Outro") + " section '" + s.name()
                    + "' falls inside the " + DJ_ZONE_BARS + "-bar DJ zone but is not drums only");
            }
            covered += s.bars();
        }
    }

    public int totalBars() {
        return sections.stream().mapToInt(Section::bars).sum();
    }

    /** First bar (0-based) of the section at {@code index}. */
    public int startBar(int index) {
        int bar = 0;
        for (int i = 0; i < index; i++) bar += sections.get(i).bars();
        return bar;
    }

    /** Section that contains a 0-based bar. */
    public Section sectionAt(int bar) {
        return sections.get(indexAt(bar));
    }

    /** Index of the section that contains a 0-based bar. */
    public int indexAt(int bar) {
        if (bar < 0) throw new IllegalArgumentException("Negative bar: " + bar);
        int start = 0;
        for (int i = 0; i < sections.size(); i++) {
            start += sections.get(i).bars();
            if (bar < start) return i;
        }
        throw new IllegalArgumentException("Bar " + bar + " is past the end (" + totalBars() + " bars)");
    }
}
