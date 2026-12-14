# Guía práctica (español)

Esta guía cuenta cómo pasar de este repositorio a un track publicado que puedas mezclar en tu DDJ, y cómo tocar en vivo editando código. Los detalles técnicos están en el [README](../README.md).

Necesitas el **JDK 25**, un DAW (Ableton Live, FL Studio, Logic, Bitwig o Reaper) y, para tocar en vivo con tus sintes, **[loopMIDI](https://www.tobias-erichsen.de/software/loopmidi.html)**.

---

## 1. Generar los tracks

En PowerShell, desde la carpeta del proyecto:

```powershell
.\render.bat all
```

En Linux o macOS, desde una terminal, los scripts terminan en `.sh` y aceptan las mismas opciones: `./render.sh all`, `./live.sh live/techno.live`.

Crea `output\` con una carpeta por género (techno, melodic-techno, acid-techno, trance, hard-trance). En cada una hay:

- **`.mid`**: el track completo, con una pista por instrumento y cada sonido de batería por separado.
- **`.md`**: la hoja de producción, con la estructura, el tiempo de cada sección, los cue points para rekordbox, cómo mezclarlo, los sonidos recomendados y la lista de mezcla y máster.

### Elegir la mejor versión

Cada semilla (`--seed`) da un track distinto, y **la misma semilla siempre da el mismo track**. Genera varias, escucha y quédate con la que más te guste:

```powershell
.\render.bat trance --variants 10 --preview
```

`--preview` agrega un WAV mezclado y masterizado con el motor de síntesis del proyecto: batería tipo 909 afinada a la tónica, rumble, 303 con slides, supersaws, sidechain, reverb, delay y limitador. Sirve para juzgar y comparar versiones. Tarda unos 15 segundos por track y cada WAV ocupa unos 60 MB. Para el lanzamiento final, lo ideal sigue siendo producirlo con tus sonidos en el DAW.

Apunta el número de semilla que elijas: con él puedes volver a generar exactamente ese track cuando quieras, con esta misma versión del programa. Las semillas de versiones anteriores a la del [CHANGELOG](../CHANGELOG.md) dan ahora tracks distintos: si guardaste una semilla de antes, conserva también el `.mid`.

---

## 2. Producirlo en tu DAW

1. Arrastra el `.mid` a tu DAW: se crea una pista por instrumento.
2. Carga los sonidos siguiendo la tabla **«Pistas del MIDI y diseño de sonido»** de la hoja: un sample en cada pista de batería y un sinte en cada pista melódica (por ejemplo Serum, Diva o una emulación de 303).
3. El filtro viene automatizado (CC 74 = cutoff, CC 71 = resonancia). Con **MIDI learn** asigna esos CC al cutoff y la resonancia de cada sinte.
4. Hazlo tuyo: cambia notas, sonidos, agrega FX o voces. Lo generado es una base sólida, no el master final.
5. Mezcla y masteriza con la lista del final de la hoja: sidechain al kick, pasa-altos en lo que no sea grave, graves en mono, unos −8 a −6 LUFS y true peak ≤ −1 dBTP.
6. Exporta **WAV 24 bits / 44,1 kHz**.

---

## 3. Mezclarlo en tu DDJ

Todos los tracks están diseñados para mezclarse:

- **Los primeros y los últimos 32 compases son solo batería.** Durante la transición no chocan bajos ni melodías.
- **Cada sección dura múltiplos de 8 compases**, así que los cambios caen donde los esperas.
- **El tempo es fijo** y la tonalidad viene con su código **Camelot** (por ejemplo 8A). Mezcla con el mismo número, ±1, o la otra letra.

En rekordbox (o Serato):

1. Analiza el WAV y comprueba que detecta el BPM y la tonalidad de la hoja.
2. Revisa que el beatgrid caiga en el compás 1.
3. Pon los **hot cues** de la hoja: A = entrada, B = entra el bajo, C = drop, D = breakdown, E = segundo drop, F = salida.
4. **Entrada:** lanza el track nuevo en el cue A cuando al anterior le queden 32 compases.
5. **Salida:** desde el cue F solo queda batería, que es el momento de traer el siguiente track.
6. En la transición, corta los graves (EQ LOW) de uno de los dos decks.

---

## 4. Publicarlo como artista

- Ponle tu título: el que trae el MIDI es provisional.
- Revisa las condiciones de tu distribuidora (DistroKid, Amuse, Too Lost…) sobre música hecha con ayuda de algoritmos. Aquí el algoritmo es tuyo y la producción, el sonido y la mezcla los haces tú en el DAW.
- Guarda la semilla y el `.mid` de cada lanzamiento junto al proyecto del DAW.

---

## 5. Tocar en vivo editando código

### Arrancar

```powershell
.\live.bat live\techno.live
```

Escribe `play`. Abre `live\techno.live` en tu editor (o escribe `edit`), cambia algo y **guarda**: el cambio entra en el siguiente compás sin cortar la música. Si te equivocas al escribir, sigue sonando la última versión buena y el shell te dice la línea del error.

### Que suene con los sintes de tu DAW

1. Crea un puerto en loopMIDI (por ejemplo `loopMIDI Port 1`).
2. En el DAW, activa ese puerto como entrada MIDI y crea una pista por canal: la batería llega por el canal 10 y cada pista melódica por el 1, 2, 3… en el orden del script (o el que pongas con `ch`). Una vez asignado, cada pista conserva su canal al guardar, así que añadir o reordenar pistas en directo no cambia el instrumento de las demás.
3. Arranca con ese puerto:

```powershell
.\live.bat live\acid.live --port "loopMIDI Port 1"
```

4. Graba en el DAW mientras tocas, y tu sesión en vivo se convierte en un track.

### Lo básico del lenguaje

```text
bpm 132
key F minor
quantize 4                    # los cambios esperan a la próxima frase de 4 compases

kick   x... x... x... x...    # x golpe, X acento, o suave, . silencio, _ sostener
hat    xoxo Xoxo xoxo Xoxo  vel 70 prob 0.9
bass   .xxx .xxx .xxx .xxx  roots i VI III VII bars 2 oct 1
riff   x..x ..x. x..x .x..  notes 0 3 0 5 3 7  oct 3 cc 74 lfo 16 40 115
stab   ...x .... ..x. ....  chords i VI III VII oct 4
```

- Cada símbolo es un 16avo, así que 16 símbolos son un compás.
- `notes` son grados de la escala (0 = tónica, 7 = tónica una octava arriba).
- `roots`, `chords` y `arp` usan números romanos (`i VI III VII`).
- **Comentar una línea con `#` quita ese instrumento**: es la forma más rápida de construir y deconstruir.

### Comandos del shell

| Comando | Qué hace |
|---|---|
| `play` / `stop` | Empezar desde el compás 1 / parar |
| `mute kick` / `unmute kick` | Silenciar / devolver una pista al instante (ideal para un breakdown) |
| `solo bass` / `unsolo` | Escuchar una pista sola |
| `bpm 128` | Cambiar el tempo ya |
| `status` | Ver qué suena |
| `new mi-set.live` | Crear un script nuevo desde una plantilla |
| `quit` | Salir |

Todos los detalles (opciones, swing, LFOs, probabilidad) están en la [sección 7 del README](../README.md#7-live-coding-shell).
