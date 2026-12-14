package com.algorithmic.music.application;

import com.algorithmic.music.adapter.GervillPreviewRenderer;
import com.algorithmic.music.adapter.JavaSoundMidiFileWriter;
import com.algorithmic.music.adapter.JavaSoundWavWriter;
import com.algorithmic.music.genre.GenreProfile;
import com.algorithmic.music.genre.Genres;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Pins the exact bytes of the exported MIDI file and track sheet for fixed seeds, rendered through
 * the same use case and Java Sound adapters as {@code RenderMain}, so a refactor of the export path
 * cannot change the output unnoticed.
 *
 * <p>A change that is meant to alter the music (or the sheet) will fail here: check the new output
 * by ear or in a DAW, then replace the hashes with the ones printed in the failure message.
 */
class GoldenOutputTest {
    /** SHA-256 of {@code <stem>.mid} and {@code <stem>.md}, recorded with {@code render all --variants 2}. */
    private static final Map<String, String[]> GOLDEN = Map.ofEntries(
        Map.entry("techno_132bpm_4A_seed1", new String[]{
            "cb2f61ad38a653b5d4db721e5ecaa5eacf0854df5e5aadae954551b91ff3d42c",
            "03f3082dc299124bdb05b94d18d85e15eaf24ac4ab218e5da7487e511d1d3388"}),
        Map.entry("techno_132bpm_4A_seed2", new String[]{
            "98adb1038b9a08ade0357aa18ba435df8d2740fec253440d830df85bf12a7d53",
            "a07f2d3cdc8eaaf4c52a85e48026fea3f774ba483b694a7246817911c16cee67"}),
        Map.entry("melodic-techno_124bpm_7A_seed1", new String[]{
            "9a578aa9957ae035f6a0d5af86083c47b01be334408c37e4ff00ab36a7f02454",
            "214dbe85d2ac9438104c7f48a85e5fd4ccfdc0eb53f8c20c4653aca8a39c4f70"}),
        Map.entry("melodic-techno_124bpm_7A_seed2", new String[]{
            "c11228d18c93df6c9f9b11b7a83687f296b5c89b7df5edb21d7fd726d068b81b",
            "6be57440a819a4c35aa9f03926b105a00d3eaf214d9eaa731ecb8da44a152010"}),
        Map.entry("acid-techno_138bpm_9A_seed1", new String[]{
            "f626d61b3da0a4432a929d84f9a374bf73122c1b25f42b92507856e10db02cc6",
            "433cf297f9af256a2034da26f2307a289f026612ef01c5625a9b0ed5b827a450"}),
        Map.entry("acid-techno_138bpm_9A_seed2", new String[]{
            "e934492089e6589b05de50c8ca5162581cfef46c4d70074aa04b5535771c4eb6",
            "868d1c25feb7a7fffd86a0d7dc5ea329aeef50acaa13534204277097fcc04988"}),
        Map.entry("trance_138bpm_8A_seed1", new String[]{
            "3f580aa3521e150c799d4bf00cd76e96442eacd0977c348db6b89cd33ae2aacf",
            "8a6b192c3627c8115b0644e761a5d69452b0846b2aa81555d47f207c27c763e4"}),
        Map.entry("trance_138bpm_8A_seed2", new String[]{
            "bd53653e199070ad687d8b7d98c7a448c927804efadce7dfaf7b43d5bfce05ec",
            "b80d1a40963271665fe3953b3572d93bca999a21975a0d9524612bb6b4adb887"}),
        Map.entry("hard-trance_148bpm_11A_seed1", new String[]{
            "c9c5988c6c00d010779096effc436b07c8ae441d2c81085e152a60728e12117a",
            "55da0b4a4239adc5c148ffa88667408696475593e81422347e7c73cebd35fd1e"}),
        Map.entry("hard-trance_148bpm_11A_seed2", new String[]{
            "1a852530a5dadd2d9f86b7005c80589b7afd4eeb47d75804ac2c9e903fc7c6a6",
            "f5fa9210c7a1757e78596051e4b47b3af85ec7556af19036fdf709ae56a8d87c"})
    );

    static Stream<Arguments> genresAndSeeds() {
        return Genres.all().stream().flatMap(g -> Stream.of(Arguments.of(g.id(), 1L), Arguments.of(g.id(), 2L)));
    }

    @ParameterizedTest(name = "{0} seed {1}")
    @MethodSource("genresAndSeeds")
    void exportedFilesMatchTheRecordedOutput(String genre, long seed, @TempDir Path dir) throws Exception {
        GenreProfile profile = Genres.find(genre).orElseThrow();
        new TrackRenderer(new JavaSoundMidiFileWriter(), new JavaSoundWavWriter(), new GervillPreviewRenderer())
            .render(profile, seed, dir, false, false);
        String stem = profile.compose(seed).fileStem();
        Path midi = dir.resolve(stem + ".mid");

        String[] expected = GOLDEN.get(stem);
        assertNotNull(expected, "no recorded output for " + stem);
        assertEquals(expected[0], sha256(midi), stem + ".mid changed");
        assertEquals(expected[1], sha256(dir.resolve(stem + ".md")), stem + ".md changed");
    }

    static String sha256(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
}
