package com.algorithmic.music.arrange;

/**
 * Instrument roles of a rendered track. Each part becomes its own track in the exported MIDI file,
 * so in the DAW every drum sound and every synth can get its own sample, plugin and mixer channel.
 *
 * <p>Drum parts share MIDI channel 10 and use General MIDI note numbers only so the GM preview
 * sounds right; in the DAW each drum track is meant to trigger its own sample.
 */
public enum Part {
    KICK("Kick", true, 36, -1),
    CLAP("Clap", true, 39, -1),
    SNARE("Snare", true, 38, -1),
    CLOSED_HAT("Closed Hat", true, 42, -1),
    OPEN_HAT("Open Hat", true, 46, -1),
    RIDE("Ride", true, 51, -1),
    PERC("Perc", true, 37, -1),
    SHAKER("Shaker", true, 70, -1),
    TOM("Tom Fill", true, 45, -1),
    CRASH("Crash", true, 49, -1),

    RUMBLE("Rumble", false, -1, 38),
    BASS("Bass", false, -1, 38),
    ACID("Acid 303", false, -1, 87),
    LEAD("Lead", false, -1, 81),
    ARP("Arp", false, -1, 80),
    PAD("Pad", false, -1, 89),
    CHORDS("Chords", false, -1, 90),
    RISER("FX Riser", false, -1, 119);

    public static final int DRUM_CHANNEL = 9;

    private final String trackName;
    private final boolean drum;
    private final int drumNote;
    private final int gmProgram;

    Part(String trackName, boolean drum, int drumNote, int gmProgram) {
        this.trackName = trackName;
        this.drum = drum;
        this.drumNote = drumNote;
        this.gmProgram = gmProgram;
    }

    public String trackName() {
        return trackName;
    }

    public boolean isDrum() {
        return drum;
    }

    /** General MIDI drum note for drum parts, -1 for pitched parts. */
    public int drumNote() {
        return drumNote;
    }

    /** General MIDI program (0-based) used by the preview for pitched parts, -1 for drums. */
    public int gmProgram() {
        return gmProgram;
    }

    /** MIDI channel, 0-based: drums share channel 10, pitched parts get one channel each. */
    public int channel() {
        if (drum) return DRUM_CHANNEL;
        int index = ordinal() - RUMBLE.ordinal();
        return index < DRUM_CHANNEL ? index : index + 1;
    }
}
