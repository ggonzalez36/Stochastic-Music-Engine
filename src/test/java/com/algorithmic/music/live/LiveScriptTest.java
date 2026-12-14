package com.algorithmic.music.live;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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
}
