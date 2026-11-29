# Synthesises the AvraChess "time stop" sounds (res/raw/chess_ts_*.ogg). Fully synthetic, no samples.
# usage: python3 make_timestop_sounds.py <out_dir>
import numpy as np, wave, os, subprocess, sys
R = 44100
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True)
rng = np.random.default_rng(1987)


def t(sec): return np.arange(int(R * sec)) / R


def lowpass(y, a):
    # one-pole, vectorised via cumulative trick is unstable; keep simple loop but on short signals
    out = np.empty_like(y); s = 0.0
    for i, v in enumerate(y):
        s += a * (v - s); out[i] = s
    return out


def place(total, *parts):
    y = np.zeros(int(R * total))
    for off, s in parts:
        i = int(R * off); n = min(len(s), len(y) - i)
        if n > 0: y[i:i + n] += s[:n]
    return y


def reverb(y, length=1.6, mix=0.35, damp=0.25):
    ir_t = t(length); ir = rng.standard_normal(len(ir_t)) * np.exp(-ir_t / (length / 5))
    ir = lowpass(ir, damp); ir /= np.abs(ir).sum() / 8
    wet = np.convolve(y, ir)
    dry = np.concatenate([y, np.zeros(len(wet) - len(y))])
    return dry + mix * wet


def sweep(f0, f1, dur, shape='sin'):
    x = t(dur); f = f0 * (f1 / f0) ** (x / dur)
    ph = 2 * np.pi * np.cumsum(f) / R
    if shape == 'saw': return 2 * ((ph / (2 * np.pi)) % 1) - 1
    return np.sin(ph)


def env(n, a, d):
    e = np.ones(n); na = int(R * a); nd = int(R * d)
    if na: e[:na] = np.linspace(0, 1, na) ** 2
    if nd: e[-nd:] *= np.linspace(1, 0, nd) ** 1.5
    return e


def tick(pitch=1.0, amp=1.0):
    x = t(0.06)
    return amp * (np.sin(2 * np.pi * 3100 * pitch * x) * 0.6 + np.sin(2 * np.pi * 1850 * pitch * x) * 0.4) * np.exp(-x / 0.006)


def boom(f=48, dur=1.4, amp=1.0):
    x = t(dur)
    body = np.sin(2 * np.pi * np.cumsum(f * (1 + 1.8 * np.exp(-x / 0.05))) / R) * np.exp(-x / 0.45)
    hit = lowpass(rng.standard_normal(len(x)), 0.08) * np.exp(-x / 0.04) * 2.5
    return amp * (body + hit)


def norm(y, peak=0.85): return y / np.max(np.abs(y)) * peak


S = {}

# --- time stops: a reversed shimmering swell, a deep boom and a clock that winds down and freezes
swell = (sweep(180, 2400, 1.1) * 0.25 + lowpass(rng.standard_normal(int(R * 1.1)), 0.35) * 0.6) * env(int(R * 1.1), 1.0, 0.02)
stop = place(4.2, (0, swell), (1.08, boom(42, 2.0, 1.2)), (1.08, sweep(900, 60, 1.6) * np.exp(-t(1.6) / 0.5) * 0.35))
for i, dt in enumerate([0.0, 0.32, 0.70, 1.15, 1.70]):
    stop += place(4.2, (1.5 + dt, tick(1.0 - i * 0.05, 0.55 - i * 0.07)))
S['stop'] = reverb(stop, 2.2, 0.45)

# --- the king leaps out: a rising whoosh
n = int(R * 0.9)
wh = lowpass(rng.standard_normal(n), 0.05) * np.sin(np.linspace(0, np.pi, n)) ** 2
wh = wh * 3 + sweep(120, 900, 0.9) * 0.15 * np.sin(np.linspace(0, np.pi, n))
S['jump'] = reverb(wh, 0.8, 0.25)

# --- the battle roar: a detuned, overdriven sawtooth chord that climbs and wobbles
d = 2.0; x = t(d); vib = 1 + 0.03 * np.sin(2 * np.pi * 7.5 * x)
roar = np.zeros(len(x))
for k, base in enumerate([220, 277, 330, 440, 554]):
    f = base * vib * (1 + 0.5 * (x / d) ** 0.6)
    ph = 2 * np.pi * np.cumsum(f) / R
    roar += (2 * ((ph / (2 * np.pi)) % 1) - 1) * (0.8 - k * 0.1)
roar = np.tanh(roar * 1.6) * env(len(x), 0.05, 0.5)
roar = lowpass(roar, 0.5) + lowpass(rng.standard_normal(len(x)), 0.3) * 0.25 * env(len(x), 0.05, 0.5)
S['wry'] = reverb(roar, 1.2, 0.3)

# --- the road roller: a falling whistle, a heavy metal crash and a grinding rumble
fall = sweep(2200, 300, 1.0) * 0.35 * np.linspace(0.2, 1, int(R * 1.0))
x = t(0.7)
clang = sum(np.sin(2 * np.pi * f * x) * a * np.exp(-x / dcy) for f, a, dcy in [(173, 1, 0.5), (412, 0.8, 0.35), (967, 0.6, 0.2), (1733, 0.4, 0.12), (2871, 0.25, 0.08)])
x = t(1.8)
rumble = lowpass(rng.standard_normal(len(x)), 0.02) * 6 * (1 + 0.5 * np.sin(2 * np.pi * 11 * x)) * np.exp(-x / 0.8)
S['roller'] = reverb(place(3.4, (0, fall), (1.0, boom(36, 2.2, 1.4)), (1.0, clang * 0.7), (1.05, rumble)), 1.8, 0.35)

# --- time resumes: the stop sound played backwards, then the clock starts ticking again
back = place(2.6, (0, S['stop'][::-1][-int(R * 1.6):] * np.linspace(0, 1, int(R * 1.6))))
for i in range(4): back += place(2.6, (1.65 + i * 0.25, tick(1.0, 0.45)))
S['resume'] = back

for name, y in S.items():
    y = norm(y, 0.8)
    m = int(R * 0.04); y[-m:] *= np.linspace(1, 0, m)
    wav = os.path.join(OUT, '_ts.wav')
    with wave.open(wav, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(R)
        w.writeframes((y * 32767).astype('<i2').tobytes())
    subprocess.check_call(['ffmpeg', '-loglevel', 'error', '-y', '-i', wav, '-c:a', 'libvorbis', '-q:a', '4', os.path.join(OUT, 'chess_ts_%s.ogg' % name)])
os.remove(os.path.join(OUT, '_ts.wav'))
print('ok')
