package com.avragramm.rap;

import java.util.Random;

/**
 * Rap Lab beats, synthesised on the phone (no samples, nothing borrowed): a 4-bar loop per style,
 * 48 kHz mono 16-bit. Kick = pitch-swept sine, snare / clap / hats = shaped noise, 808 = gliding sine,
 * Lo-Fi chords = soft triangles with vinyl crackle.
 */
public final class RapBeats {

    private RapBeats() {
    }

    public static final int SR = 48000;
    public static final int BOOM_BAP = 0, TRAP = 1, LOFI = 2, DRILL = 3;
    public static final String[] NAMES = {"Boom Bap", "Trap", "Lo-Fi", "Drill"};
    public static final String[] EMOJI = {"🥁", "💎", "☕", "🔪"};
    public static final int[] BPM = {90, 140, 80, 142};

    private static final short[][] cache = new short[4][];

    public static synchronized short[] loop(int style) {
        if (cache[style] == null) cache[style] = render(style);
        return cache[style];
    }

    /** Samples per beat (quarter note). */
    public static double beatLen(int style) {
        return SR * 60.0 / BPM[style];
    }

    private static float[] buf;
    private static double step; // samples per 16th

    private static short[] render(int style) {
        double beat = beatLen(style);
        step = beat / 4;
        int len = (int) Math.round(beat * 16); // 4 bars of 4/4
        buf = new float[len];
        Random rnd = new Random(1234 + style);
        switch (style) {
            case BOOM_BAP: boomBap(rnd); break;
            case TRAP: trap(rnd, false); break;
            case LOFI: lofi(rnd); break;
            default: trap(rnd, true); break;
        }
        float peak = 1e-6f;
        for (float v : buf) peak = Math.max(peak, Math.abs(v));
        float g = 0.85f / peak;
        short[] out = new short[len];
        for (int i = 0; i < len; i++) {
            float v = buf[i] * g;
            v = (float) Math.tanh(v * 1.1f); // glue
            out[i] = (short) Math.max(-32767, Math.min(32767, v * 30000));
        }
        // short fade at the loop seam
        for (int i = 0; i < 96; i++) {
            float f = i / 96f;
            out[i] = (short) (out[i] * f);
            out[len - 1 - i] = (short) (out[len - 1 - i] * f);
        }
        buf = null;
        return out;
    }

    private static int at(double sixteenth) {
        return (int) Math.round(sixteenth * step);
    }

    private static void add(int start, float[] s, float gain) {
        for (int i = 0; i < s.length; i++) {
            int k = start + i;
            if (k >= buf.length) k -= buf.length; // wrap tails around the loop
            buf[k] += s[i] * gain;
        }
    }

    private static float[] kick(float f0, float f1, float decay) {
        int n = (int) (SR * decay * 1.6f);
        float[] s = new float[n];
        double ph = 0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) SR;
            float f = f1 + (f0 - f1) * (float) Math.exp(-t * 35);
            ph += 2 * Math.PI * f / SR;
            float env = (float) Math.exp(-t / decay);
            s[i] = (float) Math.sin(ph) * env + (i < 120 ? 0.3f * (1 - i / 120f) : 0);
        }
        return s;
    }

    private static float[] noise(Random r, float decay, float tone, float toneMix, float hp) {
        int n = (int) (SR * decay * 4);
        float[] s = new float[n];
        float prev = 0, lp = 0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) SR;
            float w = r.nextFloat() * 2 - 1;
            float h = w - prev; // crude high-pass
            prev = w;
            float x = h * hp + w * (1 - hp);
            lp += (x - lp) * 0.6f;
            float env = (float) Math.exp(-t / decay);
            float body = tone > 0 ? (float) Math.sin(2 * Math.PI * tone * t) * (float) Math.exp(-t / (decay * 0.6f)) : 0;
            s[i] = (lp * (1 - toneMix) + body * toneMix) * env;
        }
        return s;
    }

    private static float[] bass(float note, float lenSec, float glideTo) {
        int n = (int) (SR * lenSec);
        float[] s = new float[n];
        double ph = 0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) SR;
            float f = glideTo > 0 && t > lenSec * 0.55f ? note + (glideTo - note) * Math.min(1, (t - lenSec * 0.55f) / 0.08f) : note;
            ph += 2 * Math.PI * f / SR;
            float env = Math.min(1, t * 200) * (float) Math.exp(-t / (lenSec * 0.9f)) * (i > n - 240 ? (n - i) / 240f : 1);
            float v = (float) Math.sin(ph);
            s[i] = (float) Math.tanh(v * 1.8f) * env;
        }
        return s;
    }

    private static float[] chord(float[] notes, float lenSec) {
        int n = (int) (SR * lenSec);
        float[] s = new float[n];
        for (float f : notes) {
            double ph = 0;
            float lp = 0;
            for (int i = 0; i < n; i++) {
                ph += f / SR;
                float tri = (float) (4 * Math.abs(ph - Math.floor(ph + 0.5)) - 1);
                lp += (tri - lp) * 0.08f;
                float t = i / (float) SR;
                float env = Math.min(1, t * 20) * (float) Math.exp(-t / (lenSec * 1.2f)) * (i > n - 960 ? (n - i) / 960f : 1);
                s[i] += lp * env / notes.length;
            }
        }
        return s;
    }

    private static float hz(int midi) {
        return (float) (440 * Math.pow(2, (midi - 69) / 12.0));
    }

    private static void boomBap(Random r) {
        float[] k = kick(120, 48, 0.18f), sn = noise(r, 0.09f, 190, 0.35f, 0.4f), hat = noise(r, 0.025f, 0, 0, 0.95f);
        int[] bassLine = {36, 36, 39, 34};
        for (int bar = 0; bar < 4; bar++) {
            int b = bar * 16;
            add(at(b), k, 1f);
            add(at(b + 7), k, 0.7f);
            add(at(b + 10), k, 0.9f);
            add(at(b + 4), sn, 0.75f);
            add(at(b + 12), sn, 0.75f);
            for (int i = 0; i < 16; i += 2) add(at(b + i + (i % 4 == 2 ? 0.12 : 0)), hat, i % 4 == 0 ? 0.22f : 0.15f); // swing
            add(at(b), bass(hz(bassLine[bar]), (float) (step * 6 / SR), 0), 0.45f);
            add(at(b + 10), bass(hz(bassLine[bar]), (float) (step * 4 / SR), 0), 0.35f);
        }
    }

    private static void trap(Random r, boolean drill) {
        float[] k = kick(140, 42, 0.12f), clap = noise(r, 0.07f, 0, 0, 0.6f), hat = noise(r, 0.018f, 0, 0, 0.97f);
        int[] roots = drill ? new int[]{31, 31, 34, 29} : new int[]{33, 33, 29, 31};
        for (int bar = 0; bar < 4; bar++) {
            int b = bar * 16;
            add(at(b), k, 1f);
            if (drill) {
                add(at(b + 6), k, 0.8f);
                add(at(b + 11), k, 0.7f);
                add(at(b + 6), clap, 0.7f); // drill: snare on the 3 of a half-time bar, shifted
                add(at(b + 14), clap, 0.7f);
            } else {
                add(at(b + 10), k, 0.85f);
                add(at(b + 8), clap, 0.75f);
            }
            for (int i = 0; i < 16; i++) {
                if (drill) {
                    if (i % 3 != 1) add(at(b + i), hat, 0.16f); // triplet-feel gaps
                } else {
                    add(at(b + i), hat, i % 2 == 0 ? 0.18f : 0.12f);
                    if (bar % 2 == 1 && i >= 12) add(at(b + i + 0.5), hat, 0.1f); // rolls
                }
            }
            float root = hz(roots[bar]);
            add(at(b), bass(root, (float) (step * (drill ? 5 : 7) / SR), drill ? hz(roots[bar] + 5) : 0), 0.6f);
            add(at(b + (drill ? 8 : 10)), bass(root, (float) (step * 5 / SR), drill ? hz(roots[bar] - 2) : 0), 0.5f);
        }
    }

    private static void lofi(Random r) {
        float[] k = kick(100, 50, 0.16f), sn = noise(r, 0.07f, 200, 0.4f, 0.3f), hat = noise(r, 0.02f, 0, 0, 0.9f);
        int[][] chords = {{57, 60, 64, 67}, {53, 57, 60, 64}, {55, 59, 62, 65}, {52, 55, 59, 62}};
        for (int bar = 0; bar < 4; bar++) {
            int b = bar * 16;
            add(at(b), k, 0.9f);
            add(at(b + 9), k, 0.6f);
            add(at(b + 4), sn, 0.55f);
            add(at(b + 12), sn, 0.55f);
            for (int i = 0; i < 16; i += 2) add(at(b + i + (i % 4 == 2 ? 0.18 : 0)), hat, 0.1f);
            float[] notes = new float[4];
            for (int i = 0; i < 4; i++) notes[i] = hz(chords[bar][i]);
            add(at(b), chord(notes, (float) (step * 16 / SR)), 0.5f);
            add(at(b), bass(hz(chords[bar][0] - 24), (float) (step * 8 / SR), 0), 0.35f);
        }
        // vinyl crackle
        for (int i = 0; i < buf.length; i++) {
            if (r.nextInt(2400) == 0) buf[i] += (r.nextFloat() - 0.5f) * 0.25f;
            buf[i] += (r.nextFloat() - 0.5f) * 0.004f;
        }
    }
}
