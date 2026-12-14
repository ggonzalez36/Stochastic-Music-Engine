package com.algorithmic.music.render;

import com.algorithmic.music.adapter.JavaSoundMidiFileWriter;
import com.algorithmic.music.genre.GenreProfile;
import com.algorithmic.music.genre.Genres;
import org.junit.jupiter.params.provider.Arguments;

import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/** Composed songs shared by the render tests. Composing is deterministic, so caching is safe. */
final class Songs {

    static final int SEEDS = 5;

    private static final Map<String, Song> CACHE = new ConcurrentHashMap<>();

    private Songs() {}

    static Song of(GenreProfile genre, long seed) {
        return CACHE.computeIfAbsent(genre.id() + "#" + seed, _ -> genre.compose(seed));
    }

    /** Every genre with seeds 1..{@value #SEEDS}, as (genre id, seed) test arguments. */
    static Stream<Arguments> genresAndSeeds() {
        return Genres.all().stream()
            .flatMap(g -> LongStream.rangeClosed(1, SEEDS).mapToObj(seed -> Arguments.of(g.id(), seed)));
    }

    static Stream<String> genreIds() {
        return Genres.all().stream().map(GenreProfile::id);
    }

    static GenreProfile genre(String id) {
        return Genres.find(id).orElseThrow(() -> new IllegalArgumentException("unknown genre " + id));
    }

    static byte[] midiBytes(Song song) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new JavaSoundMidiFileWriter().write(MidiExporter.toMidiFile(song), out);
        return out.toByteArray();
    }

    static String label(Song song) {
        return "[" + song.genreName() + " seed " + song.seed() + "] ";
    }
}
