package com.algorithmic.music.audio;

/**
 * The mix buses of a render: stereo dry bus, mono sends to reverb and delay, and the kick's
 * sidechain envelope. Instruments write through a {@link Channel}, which applies the part's
 * level, pan, sends and sidechain ducking.
 */
final class Mix {

    final int frames;
    final float[] left;
    final float[] right;
    final float[] reverbSend;
    final float[] delaySend;
    /** 1.0 right on a kick, decaying to 0 before the next one: how hard to duck at each frame. */
    final float[] kickEnvelope;

    Mix(int frames) {
        this(frames, new float[frames]);
    }

    private Mix(int frames, float[] kickEnvelope) {
        this.frames = frames;
        this.left = new float[frames];
        this.right = new float[frames];
        this.reverbSend = new float[frames];
        this.delaySend = new float[frames];
        this.kickEnvelope = kickEnvelope;
    }

    /** An empty mix of the same length sharing this mix's sidechain, for a worker thread. */
    Mix worker() {
        return new Mix(frames, kickEnvelope);
    }

    /** Sums a worker's buses into this mix. */
    void addAll(Mix other) {
        for (int i = 0; i < frames; i++) {
            left[i] += other.left[i];
            right[i] += other.right[i];
            reverbSend[i] += other.reverbSend[i];
            delaySend[i] += other.delaySend[i];
        }
    }

    /**
     * Builds the sidechain envelope from kick start times: an instant duck with a 2 ms ramp, then
     * an exponential release, which is the classic pumping shape of club music.
     */
    void buildSidechain(double[] kickSeconds, double releaseSeconds) {
        int ramp = (int) (0.002 * Dsp.SAMPLE_RATE);
        for (double start : kickSeconds) {
            int from = (int) Math.round(start * Dsp.SAMPLE_RATE);
            int to = Math.min(frames, from + (int) (releaseSeconds * 6 * Dsp.SAMPLE_RATE));
            for (int f = Math.max(0, from - ramp); f < to; f++) {
                double t = (f - from) / (double) Dsp.SAMPLE_RATE;
                double value = f < from ? 1.0 - (from - f) / (double) ramp : Math.exp(-t / releaseSeconds);
                if (value > kickEnvelope[f]) kickEnvelope[f] = (float) value;
            }
        }
    }

    Channel channel(double gainDb, double pan, double reverb, double delay, double sidechain) {
        return new Channel(gainDb, pan, reverb, delay, sidechain);
    }

    /** One mixer strip. Pan is -1 (left) .. +1 (right), equal-power. */
    final class Channel {
        private final double gain;
        private final double panLeft;
        private final double panRight;
        private final double reverb;
        private final double delay;
        private final double sidechain;

        private Channel(double gainDb, double pan, double reverb, double delay, double sidechain) {
            this.gain = Dsp.dbToGain(gainDb);
            double angle = (Math.clamp(pan, -1.0, 1.0) + 1) * Math.PI / 4;
            this.panLeft = Math.cos(angle) * Math.sqrt(2);
            this.panRight = Math.sin(angle) * Math.sqrt(2);
            this.reverb = reverb;
            this.delay = delay;
            this.sidechain = sidechain;
        }

        /** Adds a mono sample at a frame (ignored outside the buffer). */
        void add(int frame, double sample) {
            add(frame, sample, sample);
        }

        /** Adds a stereo sample at a frame. */
        void add(int frame, double sampleLeft, double sampleRight) {
            if (frame < 0 || frame >= frames) return;
            double duck = 1.0 - sidechain * kickEnvelope[frame];
            double l = sampleLeft * gain * duck * panLeft;
            double r = sampleRight * gain * duck * panRight;
            left[frame] += (float) l;
            right[frame] += (float) r;
            double mono = (l + r) * 0.5;
            if (reverb > 0) reverbSend[frame] += (float) (mono * reverb);
            if (delay > 0) delaySend[frame] += (float) (mono * delay);
        }
    }
}
