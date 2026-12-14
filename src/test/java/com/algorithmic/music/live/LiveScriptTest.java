package com.algorithmic.music.live;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveScriptTest {

    /** Maven runs tests from the project root, where the example scripts live. */
    private static final Path EXAMPLES = Path.of("live");

    static List<Path> examples() throws IOException {
        try (Stream<Path> files = Files.list(EXAMPLES)) {
            return files.filter(f -> f.toString().endsWith(".live")).sorted().toList();
        }
    }

    @Test
    void everyGenreHasAnExampleScript() throws IOException {
        assertTrue(Files.isDirectory(EXAMPLES), "example folder not found: " + EXAMPLES.toAbsolutePath());
        assertTrue(examples().size() >= 5, "expected the five genre examples, found " + examples());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("examples")
    void exampleScriptParses(Path script) throws Exception {
        LiveProgram program = LiveScript.parse(Files.readString(script));

        assertFalse(program.tracks().isEmpty(), script + " has no tracks");
    }

    @ParameterizedTest(name = "line {1}: {2}")
    @CsvSource(delimiter = '|', textBlock = """
        bpm 130\\nkick x... x...\\nbass .xxx notes | 3 | notes needs
        kick x... x... velo 90                     | 1 | neither a step pattern
        bpm 130\\n\\nlead x..x                     | 3 | needs notes, chords or arp
        key H minor                                | 1 | Unknown tonic
        kick x...\\nkick x.x.                      | 2 | defined twice
        stab x... chords i IX                      | 1 | unknown chord numeral
        hat xqxo                                   | 1 | neither a step pattern
        """)
    void errorsPointAtTheLine(String script, int line, String fragment) {
        LiveScript.ScriptException e = assertThrows(LiveScript.ScriptException.class,
            () -> LiveScript.parse(script.replace("\\n", "\n")));

        assertEquals(line, e.line(), e::getMessage);
        assertTrue(e.getMessage().contains(fragment), () -> "expected '" + fragment + "' in: " + e.getMessage());
    }

    private static final String DRUMS = "kick x... x... x... x...\n";

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "-Infinity", "1e9", "39.9", "300.1", "0"})
    void rejectsTemposOutsideTheRange(String bpm) {
        LiveScript.ScriptException e = assertThrows(LiveScript.ScriptException.class,
            () -> LiveScript.parse("bpm " + bpm + "\n" + DRUMS));
        assertEquals(1, e.line());
    }

    @ParameterizedTest
    @ValueSource(doubles = {40, 128.5, 300})
    void acceptsTemposInTheRange(double bpm) throws Exception {
        assertEquals(bpm, LiveScript.parse("bpm " + bpm + "\n" + DRUMS).bpm());
    }

    @Test
    void rejectsAChordThatHasNoVoicingAtItsOctave() {
        LiveScript.ScriptException e = assertThrows(LiveScript.ScriptException.class,
            () -> LiveScript.parse(DRUMS + "stab x... chords VI oct 0"));
        assertEquals(2, e.line());
        assertTrue(e.getMessage().contains("stab"), e.getMessage());
    }

    @Test
    void ignoresAByteOrderMark() throws Exception {
        LiveProgram program = LiveScript.parse("\uFEFFbpm 128\r\n" + DRUMS);

        assertEquals(128, program.bpm());
        assertEquals("kick", program.tracks().getFirst().name());
    }

    @Test
    void reorderingOrAddingTracksKeepsExistingChannels() throws Exception {
        LiveProgram v1 = LiveScript.parse(DRUMS + "bass .x.x notes 0 oct 1\nstab x... chords i oct 4");
        LiveProgram v2 = LiveScript.parse(DRUMS + "lead x.x. notes 0 2 4\nstab x... chords i oct 4\nbass .x.x notes 0 oct 1", v1);

        Map<String, Integer> before = channels(v1);
        Map<String, Integer> after = channels(v2);
        assertEquals(before.get("bass"), after.get("bass"));
        assertEquals(before.get("stab"), after.get("stab"));
        assertEquals(9, after.get("kick"));
        assertFalse(before.containsValue(after.get("lead")), "new track took an existing channel: " + after);
    }

    @Test
    void explicitChannelWinsOverTheKeptOne() throws Exception {
        LiveProgram v1 = LiveScript.parse("bass .x.x notes 0 oct 1\nlead x.x. notes 0");
        LiveProgram v2 = LiveScript.parse("bass .x.x notes 0 oct 1\nlead x.x. notes 0 ch 1", v1);

        assertEquals(0, channels(v2).get("lead"));
        assertTrue(channels(v2).get("bass") != 0, "bass must move off the channel claimed by lead");
    }

    @Test
    void withoutAPreviousVersionChannelsFollowScriptOrder() throws Exception {
        LiveProgram program = LiveScript.parse("bass .x.x notes 0 oct 1\nlead x.x. notes 0");
        assertEquals(Map.of("bass", 0, "lead", 1), channels(program));
    }

    private static Map<String, Integer> channels(LiveProgram program) {
        return program.tracks().stream().collect(Collectors.toMap(LiveTrack::name, LiveTrack::channel));
    }
}
