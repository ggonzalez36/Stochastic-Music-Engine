package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Writes the production sheet that goes with each MIDI file (in Spanish, for the artist): tempo,
 * key and Camelot code, structure with bar numbers and timestamps, suggested rekordbox/Serato
 * cue points, how to mix it on a DJ controller, per-part sound design, and a mix/master checklist.
 */
public final class TrackSheetWriter {

    private TrackSheetWriter() {}

    public static void write(Song song, Path file, String midiFileName) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, render(song, midiFileName), StandardCharsets.UTF_8);
    }

    public static String render(Song song, String midiFileName) {
        StringBuilder md = new StringBuilder();
        List<Section> sections = song.arrangement().sections();
        int bars = song.arrangement().totalBars();

        md.append("# ").append(song.workingTitle()).append("\n\n");
        md.append("| Dato | Valor |\n|---|---|\n");
        md.append("| Género | ").append(song.genreName()).append(" |\n");
        md.append("| BPM | ").append(fmtBpm(song.bpm())).append(" (fijo) |\n");
        md.append("| Tonalidad | ").append(spanishKey(song)).append(" — **").append(song.key().camelot()).append("** (Camelot) |\n");
        md.append("| Duración | ").append(mmss(song.durationSeconds())).append(" (").append(bars).append(" compases de 4/4) |\n");
        md.append("| Semilla | ").append(song.seed()).append(" (misma semilla = mismo track) |\n");
        md.append("| MIDI | `").append(midiFileName).append("` (tipo 1, ").append(song.tracks().size())
          .append(" pistas, ").append(song.ppq()).append(" PPQ) |\n\n");

        md.append("## Estructura\n\n");
        md.append("| # | Sección | Compases | Inicio | Qué suena |\n|---|---|---|---|---|\n");
        for (int i = 0; i < sections.size(); i++) {
            Section s = sections.get(i);
            int start = song.arrangement().startBar(i);
            md.append("| ").append(i + 1).append(" | ").append(s.name())
              .append(" | ").append(start + 1).append("–").append(start + s.bars())
              .append(" | ").append(mmss(song.secondsAtBar(start)))
              .append(" | ").append(s.parts().stream()
                  .map(p -> s.entryOf(p) == 0 ? p.trackName()
                      : p.trackName() + " (desde el compás " + (start + s.entryOf(p) + 1) + ")")
                  .collect(Collectors.joining(", ")))
              .append(s.buildBars() > 0 ? " · build en los últimos " + s.buildBars() + " compases" : "")
              .append(" |\n");
        }

        md.append("\n## Cue points sugeridos (rekordbox / Serato)\n\n");
        md.append("| Cue | Compás | Tiempo | Uso |\n|---|---|---|---|\n");
        appendCue(md, song, "A", 0, "Entrada de mezcla: 32 compases de solo batería");
        int firstPitched = firstBar(song, s -> !s.isDrumsOnly());
        if (firstPitched >= 0) appendCue(md, song, "B", firstPitched, "Entra el bajo / primer elemento tonal: termina aquí la transición");
        int drop = firstBar(song, s -> s.kind() == Section.Kind.DROP);
        if (drop >= 0) appendCue(md, song, "C", drop, "Primer drop");
        int breakdown = firstBar(song, s -> s.kind() == Section.Kind.BREAKDOWN);
        if (breakdown >= 0) appendCue(md, song, "D", breakdown, "Breakdown (sin kick)");
        int secondDrop = nthBar(song, s -> s.kind() == Section.Kind.DROP, 2);
        if (secondDrop >= 0) appendCue(md, song, "E", secondDrop, "Segundo drop");
        appendCue(md, song, "F", bars - 32, "Salida de mezcla: desde aquí 32 compases de solo batería");
        md.append("\nPon además un memory cue al inicio de cada sección: todas duran múltiplos de 8 compases.\n");

        md.append("\n## Cómo mezclarlo en la DDJ\n\n");
        md.append("- **Entrada:** lanza este track en el cue A cuando al track anterior le queden 32 compases. ")
          .append("Los dos primeros bloques son solo batería, así que no chocan bajos ni melodías.\n");
        md.append("- **Salida:** desde el cue F solo queda batería. Ahí entra el siguiente track.\n");
        md.append("- **Bajo:** en la transición corta los graves (EQ LOW) de uno de los dos decks; nunca dos kicks con graves a la vez.\n");
        md.append("- **Mezcla armónica:** combina bien con ").append(String.join(", ", camelotNeighbours(song.key().camelot())))
          .append(" (mismo número o ±1).\n");
        md.append("- **Tempo:** fijo en ").append(fmtBpm(song.bpm())).append(" BPM; el beatgrid de rekordbox debe caer en el compás 1.\n");

        md.append("\n## Pistas del MIDI y diseño de sonido\n\n");
        md.append("| Pista | Canal MIDI | Notas | Sonido recomendado |\n|---|---|---|---|\n");
        for (Map.Entry<Part, PartTrack> e : song.tracks().entrySet()) {
            Part p = e.getKey();
            md.append("| ").append(p.trackName()).append(" | ").append(p.channel() + 1)
              .append(" | ").append(e.getValue().notes().size())
              .append(" | ").append(song.soundNotes().getOrDefault(p, defaultSound(p, song)))
              .append(" |\n");
        }
        boolean hasCc = song.tracks().values().stream().anyMatch(t -> !t.controls().isEmpty());
        if (hasCc) {
            md.append("\n**Automatización incluida:** CC 74 = cutoff del filtro, CC 71 = resonancia. ")
              .append("En tu DAW asigna (MIDI learn) esos CC a los parámetros del sinte de esa pista.\n");
        }

        if (!song.productionNotes().isEmpty()) {
            md.append("\n## Notas de producción\n\n");
            for (String n : song.productionNotes()) md.append("- ").append(n).append("\n");
        }

        md.append("\n## Lista de mezcla y máster\n\n");
        md.append("1. Una pista de audio por cada pista MIDI (stems): kick, bajo y sintes por separado.\n");
        md.append("2. Sidechain del bajo, rumble, pads y acordes al kick (compresor o volume shaper, 1/4).\n");
        md.append("3. Filtro pasa-altos (~120–150 Hz) en todo lo que no sea kick, bajo ni rumble.\n");
        md.append("4. Kick y bajo en mono por debajo de ~150 Hz.\n");
        md.append("5. Máster para club: unos −8 a −6 LUFS integrados, true peak ≤ −1 dBTP.\n");
        md.append("6. Exporta WAV 24 bits / 44,1 kHz para tu USB de DJ y para la distribuidora.\n");
        md.append("7. Analiza el WAV en rekordbox y comprueba que detecta ").append(fmtBpm(song.bpm()))
          .append(" BPM y ").append(song.key().camelot()).append(".\n");
        return md.toString();
    }

    private static String spanishKey(Song song) {
        String name = song.key().displayName().replace("minor", "menor");
        return name.replace("(phrygian)", "(frigio)").replace("(dorian)", "(dórico)")
            .replace("(harmonic minor)", "(armónica)").replace("(harmonic menor)", "(armónica)");
    }

    /** Guidance for parts the genre did not describe itself. */
    private static String defaultSound(Part part, Song song) {
        String tonic = song.key().tonicName();
        return switch (part) {
            case KICK -> "Kick con pegada, afinado a " + tonic + "; cola corta para dejar sitio al bajo.";
            case CLAP -> "Clap con reverb corta (plate); puedes doblarlo con un snare.";
            case SNARE -> "Snare para fills y el roll del build; reverb que crece con el roll.";
            case CLOSED_HAT -> "Hat cerrado (909 o sample), las ghost notes ya vienen más suaves.";
            case OPEN_HAT -> "Open hat en contratiempo; cola corta.";
            case RIDE -> "Ride para dar brillo en los drops; recorta graves.";
            case PERC -> "Percusión seca (rim, clave, conga) con algo de panning y delay.";
            case SHAKER -> "Shaker en 16avos, bajo de volumen.";
            case TOM -> "Toms para los fills; reverb media.";
            case CRASH -> "Crash o impact al inicio de cada sección, con cola larga.";
            case RISER -> "Riser de ruido blanco; asigna CC 74 al filtro del ruido.";
            default -> "";
        };
    }

    private static void appendCue(StringBuilder md, Song song, String cue, int bar, String use) {
        md.append("| ").append(cue).append(" | ").append(bar + 1).append(" | ")
          .append(mmss(song.secondsAtBar(bar))).append(" | ").append(use).append(" |\n");
    }

    private static int firstBar(Song song, java.util.function.Predicate<Section> test) {
        return nthBar(song, test, 1);
    }

    private static int nthBar(Song song, java.util.function.Predicate<Section> test, int n) {
        List<Section> sections = song.arrangement().sections();
        int found = 0;
        for (int i = 0; i < sections.size(); i++) {
            if (test.test(sections.get(i)) && ++found == n) return song.arrangement().startBar(i);
        }
        return -1;
    }

    static List<String> camelotNeighbours(String code) {
        int number = Integer.parseInt(code.substring(0, code.length() - 1));
        char letter = code.charAt(code.length() - 1);
        char other = letter == 'A' ? 'B' : 'A';
        int down = number == 1 ? 12 : number - 1;
        int up = number == 12 ? 1 : number + 1;
        return List.of(code, down + "" + letter, up + "" + letter, number + "" + other);
    }

    private static String mmss(double seconds) {
        long s = Math.round(seconds);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static String fmtBpm(double bpm) {
        return bpm == Math.rint(bpm) ? String.valueOf((long) bpm) : String.format(Locale.ROOT, "%.1f", bpm);
    }
}
