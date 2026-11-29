package com.avragramm.rap;

/**
 * Real-time voice effects of Rap Lab for the microphone stream (mono 16-bit, any sample rate):
 * <ul>
 *  <li>CLEAN — untouched;</li>
 *  <li>AUTOTUNE — pitch detected by autocorrelation every 10 ms and snapped hard to the nearest semitone
 *      with a two-head delay-line pitch shifter (the "robotic" tuned voice);</li>
 *  <li>ECHO — "concert": a slap-back echo plus a small room of comb filters.</li>
 * </ul>
 * One instance per stream; not thread-safe.
 */
public final class RapFx {

    public static final int CLEAN = 0, AUTOTUNE = 1, ECHO = 2;

    private int rate;
    // autotune
    private float[] ring;
    private int w;
    private double phase;
    private float ratio = 1f, targetRatio = 1f;
    private final float[] analysis = new float[512];
    private int sinceAnalysis;
    // echo
    private float[] delay;
    private int dpos;
    private float[][] combs;
    private int[] cpos;
    private float lp;

    private void init(int sampleRate) {
        rate = sampleRate;
        ring = new float[4096];
        w = 0;
        delay = new float[(int) (sampleRate * 0.24f)];
        dpos = 0;
        int[] ms = {29, 37, 43, 51};
        combs = new float[ms.length][];
        cpos = new int[ms.length];
        for (int i = 0; i < ms.length; i++) combs[i] = new float[sampleRate * ms[i] / 1000];
    }

    public void process(short[] s, int n, int sampleRate, int fx) {
        if (fx == CLEAN || n <= 0) return;
        if (rate != sampleRate || ring == null) init(sampleRate);
        if (fx == AUTOTUNE) autotune(s, n);
        else echo(s, n);
    }

    // ---- autotune ---------------------------------------------------------------------------------

    private void autotune(short[] s, int n) {
        int size = ring.length;
        float win = 1600f; // delay window of the two heads, samples
        for (int i = 0; i < n; i++) {
            ring[w] = s[i];
            if (++sinceAnalysis >= rate / 100) {
                sinceAnalysis = 0;
                detect();
            }
            ratio += (targetRatio - ratio) * 0.02f; // quick glide = the tuned effect
            // classic delay-line shifter: the delay ramps, two heads half a window apart, sine crossfade
            phase += (1 - ratio) / win;
            phase -= Math.floor(phase);
            double pb = phase + 0.5;
            pb -= Math.floor(pb);
            float a = sample(w - 8 - phase * win), b = sample(w - 8 - pb * win);
            float out = a * (float) Math.sin(Math.PI * phase) + b * (float) Math.sin(Math.PI * pb);
            s[i] = clip(out);
            w = (w + 1) % size;
        }
    }

    private float sample(double pos) {
        int size = ring.length;
        int i = (int) pos;
        float f = (float) (pos - i);
        float a = ring[((i % size) + size) % size], b = ring[(((i + 1) % size) + size) % size];
        return a + (b - a) * f;
    }

    private void detect() {
        int dec = Math.max(1, rate / 12000); // analyse at ~12 kHz
        int size = ring.length;
        int len = analysis.length;
        float energy = 0;
        for (int i = 0; i < len; i++) {
            int k = ((w - (len - i) * dec) % size + size) % size;
            analysis[i] = ring[k];
            energy += analysis[i] * analysis[i];
        }
        if (energy / len < 400 * 400) { // silence / breath: leave the pitch alone
            targetRatio = 1f;
            return;
        }
        float sr = rate / (float) dec;
        int minLag = (int) (sr / 450), maxLag = Math.min(len / 2, (int) (sr / 75));
        float best = 0;
        int bestLag = 0;
        for (int lag = minLag; lag <= maxLag; lag++) {
            float c = 0, e1 = 0, e2 = 0;
            for (int i = 0; i + lag < len; i++) {
                c += analysis[i] * analysis[i + lag];
                e1 += analysis[i] * analysis[i];
                e2 += analysis[i + lag] * analysis[i + lag];
            }
            float r = c / (float) Math.sqrt(e1 * e2 + 1e-6);
            if (r > best) {
                best = r;
                bestLag = lag;
            }
        }
        if (best < 0.55f || bestLag == 0) {
            targetRatio = 1f;
            return;
        }
        float f0 = sr / bestLag;
        double midi = 69 + 12 * Math.log(f0 / 440.0) / Math.log(2);
        double snapped = Math.round(midi);
        float target = (float) (440 * Math.pow(2, (snapped - 69) / 12.0));
        targetRatio = Math.max(0.8f, Math.min(1.25f, target / f0));
    }

    // ---- echo / concert ---------------------------------------------------------------------------

    private void echo(short[] s, int n) {
        for (int i = 0; i < n; i++) {
            float x = s[i];
            float d = delay[dpos];
            delay[dpos] = x + d * 0.38f;
            dpos = (dpos + 1) % delay.length;
            float room = 0;
            for (int c = 0; c < combs.length; c++) {
                float[] cb = combs[c];
                float y = cb[cpos[c]];
                cb[cpos[c]] = x + y * 0.62f;
                cpos[c] = (cpos[c] + 1) % cb.length;
                room += y;
            }
            lp += (room / combs.length - lp) * 0.35f;
            s[i] = clip(x * 0.8f + d * 0.42f + lp * 0.35f);
        }
    }

    private static short clip(float v) {
        return (short) Math.max(-32768, Math.min(32767, Math.round(v)));
    }
}
