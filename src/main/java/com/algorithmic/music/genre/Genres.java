package com.algorithmic.music.genre;

import java.util.List;
import java.util.Optional;

/**
 * Registry of the genres the renderer can compose.
 */
public final class Genres {

    private static final List<GenreProfile> ALL = List.of(
        new TechnoGenre(),
        new MelodicTechnoGenre(),
        new AcidTechnoGenre(),
        new TranceGenre(),
        new HardTranceGenre()
    );

    private Genres() {}

    public static List<GenreProfile> all() {
        return ALL;
    }

    public static Optional<GenreProfile> find(String id) {
        return ALL.stream().filter(g -> g.id().equalsIgnoreCase(id)).findFirst();
    }
}
