package com.algorithmic.music.live;

import com.algorithmic.music.compose.Progression;
import com.algorithmic.music.compose.StepPattern;
import com.algorithmic.music.domain.model.Duration;
import com.algorithmic.music.domain.model.NoteEvent;
import com.algorithmic.music.domain.model.Pitch;
import com.algorithmic.music.domain.model.Velocity;
import com.algorithmic.music.domain.model.VoiceType;
import com.algorithmic.music.engine.VoiceGenerator;
import com.algorithmic.music.port.OutputPort;
import com.algorithmic.music.timing.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/**
 * Plays a {@link LiveProgram} on the engine's clock and hot-swaps new versions of it.
 *
 * <p>A new program is queued with {@link #submit} and takes over on the next bar that is a
 * multiple of its {@code quantize} setting, so edits always land on the grid and never cut a
 * pattern mid-bar. Mute and solo act immediately. Everything here runs on the clock thread except
 * {@code submit}, {@code mute}, {@code solo} and the status getters, which are thread-safe.
 */
public final class LivePlayer implements VoiceGenerator {

    /** Clock resolution: 24 ticks per quarter (6 per 16th) leaves room for swing. */
    public static final int PPQ = 24;
    private static final int STEP = PPQ / 4;
    private static final int BAR = PPQ * 4;

    private final OutputPort port;
    private final Consumer<String> log;
    private final DoubleConsumer tempoListener;

    private final AtomicReference<LiveProgram> current = new AtomicReference<>();
    private final AtomicReference<LiveProgram> pending = new AtomicReference<>();
    private final Set<String> muted = ConcurrentHashMap.newKeySet();
    private volatile String solo;
    private volatile long currentBar;
    private volatile int version;

    // Clock-thread state.
    private final Map<String, Integer> hitCounters = new HashMap<>();
    private final Map<String, List<Integer>> lastVoicing = new HashMap<>();
    private final Map<String, Integer> lastControlValue = new HashMap<>();
    private final Set<String> failedTracks = new HashSet<>();
    private final SplittableRandom random = new SplittableRandom(20_26);

    /**
     * @param port          Where CC automation is sent (notes go through the engine).
     * @param log           Receives one-line status messages.
     * @param tempoListener Called when a newly applied program has a different tempo.
     */
    public LivePlayer(OutputPort port, Consumer<String> log, DoubleConsumer tempoListener) {
        this.port = port;
        this.log = log;
        this.tempoListener = tempoListener;
    }

    /** Queues a new program. The first one starts at once; later ones wait for the bar line. */
    public void submit(LiveProgram program) {
        if (current.compareAndSet(null, program)) {
            version++;
            tempoListener.accept(program.bpm());
            log.accept("loaded v" + version + " (" + program.tracks().size() + " tracks)");
            return;
        }
        pending.set(program);
        log.accept("queued: plays from the next " + (program.quantizeBars() == 1 ? "bar" : program.quantizeBars() + "-bar line"));
    }

    /** Applies a queued program right away (used while stopped). */
    public void applyPendingNow() {
        LiveProgram next = pending.getAndSet(null);
        if (next != null) swap(next, currentBar);
    }

    public void mute(String track, boolean mute) {
        if (mute) muted.add(track.toLowerCase(Locale.ROOT)); else muted.remove(track.toLowerCase(Locale.ROOT));
    }

    public void solo(String track) {
        solo = track == null ? null : track.toLowerCase(Locale.ROOT);
    }

    public Set<String> muted() {
        return Set.copyOf(muted);
    }

    public String soloed() {
        return solo;
    }

    public LiveProgram program() {
        return current.get();
    }

    /** The most recently submitted program: the queued one if any, else the one playing. */
    public LiveProgram latestProgram() {
        LiveProgram next = pending.get();
        return next != null ? next : current.get();
    }

    public long currentBar() {
        return currentBar;
    }

    public int version() {
        return version;
    }

    @Override
    public VoiceType voiceType() {
        return VoiceType.LEAD;
    }

    @Override
    public void reset() {
        hitCounters.clear();
        lastVoicing.clear();
        lastControlValue.clear();
        failedTracks.clear();
    }

    @Override
    public List<NoteEvent> onTick(TickEvent tick) {
        long t = tick.tickIndex();
        int tickInBar = (int) (t % BAR);
        long bar = t / BAR;
        currentBar = bar;

        if (tickInBar == 0) {
            LiveProgram next = pending.get();
            if (next != null && bar % next.quantizeBars() == 0 && pending.compareAndSet(next, null)) {
                swap(next, bar);
            }
        }
        LiveProgram program = current.get();
        if (program == null) return List.of();

        int swingTicks = (int) Math.round((program.swing() / 50.0 - 1.0) * STEP);
        List<NoteEvent> events = new ArrayList<>();
        List<NoteEvent> trackEvents = new ArrayList<>();
        for (LiveTrack track : program.tracks()) {
            // One failing track must not take the others down: the engine drops the whole tick if
            // this method throws, so each track's notes are kept only if the track completes.
            trackEvents.clear();
            try {
                playTrack(program, track, bar, tickInBar, swingTicks, t, trackEvents);
                events.addAll(trackEvents);
            } catch (RuntimeException e) {
                if (failedTracks.add(track.name())) {
                    log.accept("track '" + track.name() + "' (line " + track.line() + ") failed and is skipped: " + e.getMessage());
                }
            }
        }
        return events;
    }

    private void playTrack(LiveProgram program, LiveTrack track, long bar, int tickInBar, int swingTicks,
                           long t, List<NoteEvent> out) {
        if (tickInBar % STEP == 0) sendControls(track, bar, tickInBar);
        if (!audible(track)) return;
        for (StepPattern.Hit hit : track.pattern().hitsInBar((int) bar)) {
            int hitTick = hit.step() * STEP + (hit.step() % 2 == 1 ? swingTicks : 0);
            if (hitTick != tickInBar) continue;
            if (track.probability() < 1.0 && random.nextDouble() >= track.probability()) continue;
            play(program, track, hit, bar, t, out);
        }
    }

    private boolean audible(LiveTrack track) {
        String name = track.name().toLowerCase(Locale.ROOT);
        String s = solo;
        if (s != null) return s.equals(name);
        return !muted.contains(name);
    }

    private void swap(LiveProgram next, long bar) {
        LiveProgram previous = current.getAndSet(next);
        version++;
        failedTracks.clear();
        if (previous == null || previous.bpm() != next.bpm()) tempoListener.accept(next.bpm());
        log.accept("bar " + (bar + 1) + ": now playing v" + version + " (" + next.tracks().size() + " tracks)");
    }

    private void play(LiveProgram program, LiveTrack track, StepPattern.Hit hit, long bar, long tick, List<NoteEvent> out) {
        int velocity = hit.level().velocity(track.velocity());
        VoiceType voice = track.kind() == LiveTrack.Kind.DRUM ? VoiceType.DRUMS : VoiceType.LEAD;
        double defaultLength = track.kind() == LiveTrack.Kind.DRUM ? 0.5 : 1.0;
        double steps = track.lengthSteps() > 0 ? track.lengthSteps() : hit.length() > 1 ? hit.length() : defaultLength;
        Duration duration = Duration.ofBeats(steps / 4.0, 4);

        List<Integer> pitches = new ArrayList<>(4);
        switch (track.kind()) {
            case DRUM -> pitches.add(track.drumNote());
            case NOTES -> {
                int n = next(track);
                int degree = track.degrees().get(n % track.degrees().size());
                pitches.add(program.key().midi(degree, track.octave()) + program.transpose());
            }
            case ROOTS -> pitches.add(program.key().midi(chordRoot(track, bar), track.octave()) + program.transpose());
            case CHORDS -> {
                Progression chord = new Progression(program.key(), 1, chordRoot(track, bar));
                int tonic = program.key().midi(0, track.octave());
                List<Integer> voicing = chord.voicing(0, track.chordVoices(), tonic - 7, tonic + 19,
                    lastVoicing.get(track.name()));
                lastVoicing.put(track.name(), voicing);
                for (int p : voicing) pitches.add(p + program.transpose());
            }
            case ARP -> {
                int voices = track.chordVoices();
                int index = next(track) % (voices * 2);
                int degree = chordRoot(track, bar) + 2 * (index % voices) + 7 * (index / voices);
                pitches.add(program.key().midi(degree, track.octave()) + program.transpose());
            }
        }
        for (int pitch : pitches) {
            if (pitch < 0 || pitch > 127) continue;
            out.add(new NoteEvent(voice, track.channel(), Pitch.of(pitch), Velocity.of(velocity), duration, tick));
        }
    }

    private int chordRoot(LiveTrack track, long bar) {
        List<Integer> roots = track.chordRoots();
        return roots.get((int) ((bar / track.barsPerChord()) % roots.size()));
    }

    private int next(LiveTrack track) {
        int n = hitCounters.getOrDefault(track.name(), 0);
        hitCounters.put(track.name(), n + 1);
        return n;
    }

    private void sendControls(LiveTrack track, long bar, int tickInBar) {
        for (LiveTrack.Control control : track.controls()) {
            int value = control.valueAt(bar + tickInBar / (double) BAR);
            String key = track.channel() + ":" + control.controller();
            Integer last = lastControlValue.get(key);
            if (last == null || last != value) {
                lastControlValue.put(key, value);
                port.controlChange(track.channel(), control.controller(), value);
            }
        }
    }
}
