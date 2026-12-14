package com.algorithmic.music.live;

import com.algorithmic.music.compose.Key;
import com.algorithmic.music.compose.Progression;
import com.algorithmic.music.compose.Scale;
import com.algorithmic.music.compose.StepPattern;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parser for live scripts ({@code .live} files). One statement per line, {@code #} starts a comment.
 *
 * <pre>
 * bpm 132                      tempo
 * key F minor                  tonic + scale: minor | harmonic | phrygian | dorian
 * quantize 4                   edits land on the next 4-bar line (default 1)
 * swing 58                     50 = straight ... 66 = triplet feel
 * transpose -2                 shift every pitched track by semitones
 *
 * kick   x... x... x... x...                      drum: kick clap snare hat ohat ride perc shaker tom crash
 * hat    xoxo Xoxo xoxo Xoxo  vel 70 prob 0.9     x normal, X accent, o ghost, . rest, _ hold
 * bass   .xxx .xxx .xxx .xxx  notes 0 oct 1       scale degrees, cycled hit by hit
 * lead   x..x ..x. x..x .x..  notes 0 3 5 7 4  oct 3 len 2 cc 74 lfo 8 30 110
 * stab   ...x .... ..x. ....  chords i VI III VII bars 2 oct 4
 * arp    xxxx xxxx xxxx xxxx  arp i iv oct 4
 * bass   .xxx .xxx .xxx .xxx  roots i VI III VII bars 2 oct 1     root of each chord
 * </pre>
 *
 * Options: {@code vel N}, {@code oct N}, {@code len STEPS}, {@code ch N} (1-16), {@code prob P},
 * {@code note N} (MIDI note for a drum), {@code bars N} (bars per chord), {@code cc NUM VALUE} or
 * {@code cc NUM lfo PERIOD_BARS MIN MAX}. Chord numerals are case-insensitive and may end in 7
 * for a seventh chord ({@code i7}).
 */
public final class LiveScript {

    /** A script error with the 1-based line it was found on. */
    public static final class ScriptException extends Exception {
        private static final long serialVersionUID = 1L;
        private final int line;

        public ScriptException(int line, String message) {
            super("line " + line + ": " + message);
            this.line = line;
        }

        public int line() {
            return line;
        }
    }

    private static final Map<String, Integer> DRUMS = Map.ofEntries(
        Map.entry("kick", 36), Map.entry("clap", 39), Map.entry("snare", 38), Map.entry("hat", 42),
        Map.entry("ohat", 46), Map.entry("ride", 51), Map.entry("perc", 37), Map.entry("shaker", 70),
        Map.entry("tom", 45), Map.entry("crash", 49), Map.entry("rim", 37), Map.entry("cowbell", 56)
    );
    private static final Set<String> OPTIONS = Set.of(
        "vel", "oct", "len", "ch", "prob", "note", "notes", "roots", "chords", "arp", "bars", "cc");
    private static final String[] NUMERALS = {"i", "ii", "iii", "iv", "v", "vi", "vii"};
    private static final int DRUM_CHANNEL = 9;
    /** Tempo range accepted by scripts and by the shell's {@code bpm} command. */
    public static final double MIN_BPM = 40;
    public static final double MAX_BPM = 300;

    private LiveScript() {}

    public static LiveProgram parse(String source) throws ScriptException {
        return parse(source, null);
    }

    /**
     * Parses a new version of a script. Pitched tracks without an explicit {@code ch} keep the
     * channel they had in {@code previous}, so adding or reordering tracks mid-set never moves an
     * existing part onto another instrument.
     *
     * @param previous The version currently playing (or queued), or null for a fresh start.
     */
    public static LiveProgram parse(String source, LiveProgram previous) throws ScriptException {
        double bpm = 130;
        Key key = Key.of("A", Scale.NATURAL_MINOR);
        int quantize = 1;
        double swing = 50;
        int transpose = 0;
        List<PendingTrack> pending = new ArrayList<>();
        Set<String> names = new HashSet<>();

        // Windows Notepad saves UTF-8 with a byte order mark, which would otherwise glue onto line 1.
        if (source.startsWith("\uFEFF")) source = source.substring(1);
        String[] lines = source.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            int lineNo = i + 1;
            String line = stripComment(lines[i]).strip();
            if (line.isEmpty()) continue;
            String[] tokens = line.split("\\s+");
            String head = tokens[0].toLowerCase(Locale.ROOT);
            switch (head) {
                case "bpm" -> {
                    bpm = number(tokens, 1, lineNo, "bpm");
                    if (!isValidBpm(bpm)) throw new ScriptException(lineNo, "bpm must be between " + (int) MIN_BPM + " and " + (int) MAX_BPM);
                }
                case "key" -> key = parseKey(tokens, lineNo);
                case "quantize" -> {
                    quantize = (int) number(tokens, 1, lineNo, "quantize");
                    if (quantize < 1 || quantize > 64) throw new ScriptException(lineNo, "quantize must be 1..64 bars");
                }
                case "swing" -> {
                    swing = number(tokens, 1, lineNo, "swing");
                    if (swing < 50 || swing > 75) throw new ScriptException(lineNo, "swing must be 50..75");
                }
                case "transpose" -> {
                    transpose = (int) number(tokens, 1, lineNo, "transpose");
                    if (Math.abs(transpose) > 24) throw new ScriptException(lineNo, "transpose must be -24..24");
                }
                default -> {
                    if (!names.add(head)) throw new ScriptException(lineNo, "track '" + tokens[0] + "' is defined twice");
                    pending.add(parseTrack(tokens, lineNo));
                }
            }
        }

        // Pitched tracks keep their channel from the previous version when it is still free; new ones
        // get the lowest free channels in script order (skipping 10, the drum channel).
        Map<String, Integer> previousChannels = new HashMap<>();
        if (previous != null) {
            for (LiveTrack t : previous.tracks()) {
                if (t.kind() != LiveTrack.Kind.DRUM) previousChannels.put(t.name().toLowerCase(Locale.ROOT), t.channel());
            }
        }
        List<LiveTrack> tracks = new ArrayList<>();
        int nextChannel = 0;
        Set<Integer> used = new HashSet<>();
        for (PendingTrack p : pending) if (p.channel >= 0) used.add(p.channel);
        Map<PendingTrack, Integer> kept = new HashMap<>();
        for (PendingTrack p : pending) {
            if (p.channel >= 0 || p.kind == LiveTrack.Kind.DRUM) continue;
            Integer old = previousChannels.get(p.name.toLowerCase(Locale.ROOT));
            if (old != null && old != DRUM_CHANNEL && used.add(old)) kept.put(p, old);
        }
        for (PendingTrack p : pending) {
            int channel = kept.getOrDefault(p, p.channel);
            if (channel < 0) {
                if (p.kind == LiveTrack.Kind.DRUM) {
                    channel = DRUM_CHANNEL;
                } else {
                    while (nextChannel == DRUM_CHANNEL || used.contains(nextChannel)) nextChannel++;
                    if (nextChannel > 15) throw new ScriptException(p.line, "no free MIDI channel left");
                    channel = nextChannel++;
                }
            }
            tracks.add(p.build(key, channel));
        }
        return new LiveProgram(bpm, key, quantize, swing, transpose, tracks);
    }

    // ------------------------------------------------------------------ tracks

    private static final class PendingTrack {
        String name;
        int line;
        LiveTrack.Kind kind;
        StepPattern pattern;
        int channel = -1;
        int drumNote = -1;
        List<Integer> degrees = List.of();
        List<Integer> chordRoots = List.of();
        int chordVoices = 3;
        int barsPerChord = 1;
        Integer octave;
        int velocity = 100;
        double length;
        double probability = 1.0;
        List<LiveTrack.Control> controls = new ArrayList<>();

        LiveTrack build(Key key, int resolvedChannel) throws ScriptException {
            int oct = octave != null ? octave : switch (kind) {
                case DRUM -> 0;
                case ROOTS -> 1;
                case NOTES -> 3;
                case CHORDS, ARP -> 4;
            };
            // Fail now, not on stage: every pitch this track can produce must exist in MIDI.
            if (kind != LiveTrack.Kind.DRUM) {
                try {
                    for (int d : degrees) key.midi(d, oct);
                    for (int r : chordRoots) key.midi(r + 2 * chordVoices + 7, oct);
                } catch (IllegalArgumentException e) {
                    throw new ScriptException(line, "track '" + name + "': notes out of MIDI range at oct " + oct);
                }
            }
            if (kind == LiveTrack.Kind.CHORDS) {
                // Same search range as LivePlayer, so a chord that cannot be voiced fails here.
                int tonic = key.midi(0, oct);
                for (int r : chordRoots) {
                    try {
                        new Progression(key, 1, r).voicing(0, chordVoices, tonic - 7, tonic + 19, null);
                    } catch (IllegalStateException e) {
                        throw new ScriptException(line, "track '" + name + "': chord " + NUMERALS[r].toUpperCase(Locale.ROOT)
                            + " has no voicing at oct " + oct + " (try oct 1..6)");
                    }
                }
            }
            return new LiveTrack(name, line, kind, pattern, resolvedChannel, drumNote, degrees, chordRoots,
                chordVoices, barsPerChord, oct, velocity, length, probability, controls);
        }
    }

    private static PendingTrack parseTrack(String[] tokens, int lineNo) throws ScriptException {
        PendingTrack t = new PendingTrack();
        t.name = tokens[0];
        t.line = lineNo;
        String lower = t.name.toLowerCase(Locale.ROOT);
        if (DRUMS.containsKey(lower)) {
            t.kind = LiveTrack.Kind.DRUM;
            t.drumNote = DRUMS.get(lower);
        }

        int i = 1;
        StringBuilder pattern = new StringBuilder();
        while (i < tokens.length && !OPTIONS.contains(tokens[i].toLowerCase(Locale.ROOT))) {
            if (!tokens[i].matches("[xXo._|-]+")) {
                throw new ScriptException(lineNo, "'" + tokens[i] + "' is neither a step pattern (x X o . _) nor an option ("
                    + String.join(", ", OPTIONS.stream().sorted().toList()) + ")");
            }
            pattern.append(tokens[i]);
            i++;
        }
        if (pattern.isEmpty()) {
            throw new ScriptException(lineNo, "track '" + t.name + "' needs a step pattern, e.g. x... x... x... x...");
        }
        try {
            t.pattern = StepPattern.parse(pattern.toString());
        } catch (IllegalArgumentException e) {
            throw new ScriptException(lineNo, e.getMessage());
        }

        while (i < tokens.length) {
            String option = tokens[i].toLowerCase(Locale.ROOT);
            i++;
            switch (option) {
                case "vel" -> t.velocity = clampInt(number(tokens, i++, lineNo, "vel"), 1, 127, lineNo, "vel");
                case "oct" -> t.octave = clampInt(number(tokens, i++, lineNo, "oct"), -1, 8, lineNo, "oct");
                case "len" -> {
                    t.length = number(tokens, i++, lineNo, "len");
                    if (t.length <= 0 || t.length > 64) throw new ScriptException(lineNo, "len must be > 0 and <= 64 steps");
                }
                case "ch" -> t.channel = clampInt(number(tokens, i++, lineNo, "ch"), 1, 16, lineNo, "ch") - 1;
                case "prob" -> {
                    t.probability = number(tokens, i++, lineNo, "prob");
                    if (t.probability < 0 || t.probability > 1) throw new ScriptException(lineNo, "prob must be 0..1");
                }
                case "note" -> {
                    t.drumNote = clampInt(number(tokens, i++, lineNo, "note"), 0, 127, lineNo, "note");
                    t.kind = LiveTrack.Kind.DRUM;
                }
                case "bars" -> t.barsPerChord = clampInt(number(tokens, i++, lineNo, "bars"), 1, 16, lineNo, "bars");
                case "notes" -> {
                    List<Integer> degrees = new ArrayList<>();
                    while (i < tokens.length && !OPTIONS.contains(tokens[i].toLowerCase(Locale.ROOT))) {
                        degrees.add((int) parseNumber(tokens[i], lineNo, "notes"));
                        i++;
                    }
                    if (degrees.isEmpty()) throw new ScriptException(lineNo, "notes needs at least one scale degree");
                    t.degrees = degrees;
                    t.kind = LiveTrack.Kind.NOTES;
                }
                case "chords", "arp", "roots" -> {
                    List<Integer> roots = new ArrayList<>();
                    while (i < tokens.length && !OPTIONS.contains(tokens[i].toLowerCase(Locale.ROOT))) {
                        String numeral = tokens[i].toLowerCase(Locale.ROOT);
                        if (numeral.endsWith("7")) {
                            t.chordVoices = 4;
                            numeral = numeral.substring(0, numeral.length() - 1);
                        }
                        roots.add(numeral(numeral, lineNo));
                        i++;
                    }
                    if (roots.isEmpty()) throw new ScriptException(lineNo, option + " needs chord numerals, e.g. i VI III VII");
                    t.chordRoots = roots;
                    t.kind = switch (option) {
                        case "arp" -> LiveTrack.Kind.ARP;
                        case "roots" -> LiveTrack.Kind.ROOTS;
                        default -> LiveTrack.Kind.CHORDS;
                    };
                }
                case "cc" -> {
                    int controller = clampInt(number(tokens, i++, lineNo, "cc"), 0, 127, lineNo, "cc");
                    if (i < tokens.length && tokens[i].equalsIgnoreCase("lfo")) {
                        i++;
                        double period = number(tokens, i++, lineNo, "lfo period");
                        int min = clampInt(number(tokens, i++, lineNo, "lfo min"), 0, 127, lineNo, "lfo min");
                        int max = clampInt(number(tokens, i++, lineNo, "lfo max"), 0, 127, lineNo, "lfo max");
                        if (period <= 0) throw new ScriptException(lineNo, "lfo period must be > 0 bars");
                        t.controls.add(new LiveTrack.Control(controller, min, max, period));
                    } else {
                        int value = clampInt(number(tokens, i++, lineNo, "cc value"), 0, 127, lineNo, "cc value");
                        t.controls.add(new LiveTrack.Control(controller, value, value, 0));
                    }
                }
                default -> throw new ScriptException(lineNo, "unknown option '" + tokens[i - 1] + "' (expected one of "
                    + String.join(", ", OPTIONS.stream().sorted().toList()) + ")");
            }
        }

        if (t.kind == null) {
            throw new ScriptException(lineNo, "track '" + t.name + "' is not a drum name, so it needs notes, chords or arp");
        }
        return t;
    }

    // ------------------------------------------------------------------ helpers

    /** True for a finite tempo in {@link #MIN_BPM}..{@link #MAX_BPM}; false for NaN and infinities. */
    public static boolean isValidBpm(double bpm) {
        return bpm >= MIN_BPM && bpm <= MAX_BPM;
    }

    private static Key parseKey(String[] tokens, int lineNo) throws ScriptException {
        if (tokens.length < 2) throw new ScriptException(lineNo, "key needs a tonic, e.g. key F minor");
        Scale scale = Scale.NATURAL_MINOR;
        if (tokens.length >= 3) {
            scale = switch (tokens[2].toLowerCase(Locale.ROOT)) {
                case "minor", "min", "m" -> Scale.NATURAL_MINOR;
                case "harmonic" -> Scale.HARMONIC_MINOR;
                case "phrygian" -> Scale.PHRYGIAN;
                case "dorian" -> Scale.DORIAN;
                default -> throw new ScriptException(lineNo, "unknown scale '" + tokens[2] + "' (minor, harmonic, phrygian, dorian)");
            };
        }
        try {
            return Key.of(tokens[1], scale);
        } catch (IllegalArgumentException e) {
            throw new ScriptException(lineNo, e.getMessage());
        }
    }

    private static int numeral(String numeral, int lineNo) throws ScriptException {
        for (int d = 0; d < NUMERALS.length; d++) {
            if (NUMERALS[d].equals(numeral)) return d;
        }
        throw new ScriptException(lineNo, "unknown chord numeral '" + numeral + "' (use i ii iii iv v vi vii)");
    }

    private static String stripComment(String line) {
        int hash = line.indexOf('#');
        return hash >= 0 ? line.substring(0, hash) : line;
    }

    private static double number(String[] tokens, int index, int lineNo, String what) throws ScriptException {
        if (index >= tokens.length) throw new ScriptException(lineNo, what + " needs a value");
        return parseNumber(tokens[index], lineNo, what);
    }

    private static double parseNumber(String token, int lineNo, String what) throws ScriptException {
        try {
            return Double.parseDouble(token);
        } catch (NumberFormatException e) {
            throw new ScriptException(lineNo, what + ": '" + token + "' is not a number");
        }
    }

    private static int clampInt(double value, int min, int max, int lineNo, String what) throws ScriptException {
        if (value != Math.rint(value) || value < min || value > max) {
            throw new ScriptException(lineNo, what + " must be a whole number " + min + ".." + max);
        }
        return (int) value;
    }
}
