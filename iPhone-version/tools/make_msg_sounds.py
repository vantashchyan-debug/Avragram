"""Synthesizes Avragram's own message sent / received sounds (no recordings of anyone else).
   make_msg_sounds.py <out dir>  →  avra_snd_<id>.wav (22.05 kHz mono 16-bit, under 1 s)"""
import os, sys, wave
import numpy as np

R = 22050
rng = np.random.default_rng(7)

def t(sec): return np.arange(int(R * sec)) / R
def env(n, att, dec):
    x = np.arange(n) / R; e = np.exp(-x / dec); a = int(att * R)
    if a > 0: e[:a] *= np.linspace(0, 1, a)
    return e
def lp(y, a):
    out = np.empty_like(y); s = 0.0
    for i, v in enumerate(y): s += a * (v - s); out[i] = s
    return out
def tone(f, sec, dec, att=0.002, harm=((1, 1.0),)):
    x = t(sec); y = sum(a * np.sin(2 * np.pi * f * k * x) for k, a in harm)
    return y * env(len(x), att, dec)
def sweep(f0, f1, sec, dec, att=0.002, shape=1.0):
    x = t(sec); f = f0 + (f1 - f0) * (x / sec) ** shape
    return np.sin(2 * np.pi * np.cumsum(f) / R) * env(len(x), att, dec)
def square(f, sec, dec, duty=0.5):
    x = t(sec); y = np.where((x * f) % 1.0 < duty, 1.0, -1.0)
    return y * env(len(x), 0.001, dec) * 0.5
def place(total, *parts):
    y = np.zeros(int(R * total))
    for off, s in parts:
        i = int(R * off); n = min(len(s), len(y) - i); y[i:i + n] += s[:n]
    return y
def noise(sec): return rng.standard_normal(int(R * sec))
BELL = ((1, 1.0), (2.76, 0.45), (5.4, 0.25), (8.93, 0.12))
MARIMBA = ((1, 1.0), (4.0, 0.25), (10.0, 0.05))

S = {
    # soft
    "bubble":   lambda: sweep(380, 980, 0.16, 0.05, shape=2.0) * 0.9,
    "drop":     lambda: sweep(1500, 520, 0.18, 0.06, shape=0.5) * 0.8 + place(0.18, (0.03, tone(1900, 0.1, 0.02) * 0.15)),
    "click":    lambda: place(0.09, (0, lp(noise(0.02), 0.6) * env(int(R * 0.02), 0.0005, 0.004) * 1.2), (0.0, tone(2400, 0.05, 0.008) * 0.4)),
    "whoosh":   lambda: lp(noise(0.35), 0.22) * np.sin(np.pi * np.clip(t(0.35) / 0.35, 0, 1)) ** 2 * 1.4 + sweep(700, 260, 0.35, 0.3) * 0.06,
    # 8-bit / game
    "pew":      lambda: (lambda x: np.where((np.cumsum(1800 - 1500 * x / 0.2) / R) % 1 < 0.5, 1.0, -1.0) * env(len(x), 0.001, 0.08) * 0.45)(t(0.2)),
    "coin":     lambda: place(0.35, (0, square(988, 0.08, 0.2)), (0.07, square(1319, 0.28, 0.12))),
    "jump":     lambda: (lambda x: np.where((np.cumsum(300 + 900 * (x / 0.22) ** 0.6) / R) % 1 < 0.25, 1.0, -1.0) * env(len(x), 0.001, 0.12) * 0.4)(t(0.22)),
    # melodic
    "bell":     lambda: tone(1320, 0.9, 0.28, harm=BELL) * 0.5,
    "marimba":  lambda: place(0.45, (0, tone(784, 0.4, 0.09, harm=MARIMBA)), (0.09, tone(1047, 0.35, 0.09, harm=MARIMBA) * 0.8)) * 0.7,
    "harp":     lambda: place(0.7, *[(i * 0.05, tone(f, 0.55, 0.22, harm=((1, 1), (2, .3), (3, .1))) * 0.35) for i, f in enumerate((523, 659, 784, 1047))]),
    "twotone":  lambda: place(0.4, (0, tone(880, 0.16, 0.08, harm=((1, 1), (3, .15)))), (0.14, tone(1175, 0.24, 0.1, harm=((1, 1), (3, .15))))) * 0.6,
    # for themes
    "gothic":   lambda: (tone(392, 0.95, 0.4, harm=((1, 1.0), (2.0, .5), (2.4, .35), (3.0, .3), (4.2, .2), (5.4, .1))) * 0.45),
    "glitch":   lambda: place(0.3, *[(i * 0.045, square(f, 0.04, 0.03, duty=d) * 0.8) for i, (f, d) in enumerate(((1600, .3), (420, .5), (2600, .2), (900, .5), (3200, .15), (700, .4)))]),
    "windchime": lambda: place(0.95, *[(o, tone(f, 0.7, 0.3, harm=BELL) * 0.22) for o, f in ((0, 2093), (0.08, 2637), (0.19, 3136), (0.27, 2349))]),
    "digital":  lambda: place(0.32, *[(i * 0.06, tone(f, 0.05, 0.03) * 0.5) for i, f in enumerate((1800, 2400, 1800, 3000, 2400))]),
}

def write(path, y):
    y = y / max(1e-9, np.abs(y).max()) * 0.8
    fade = min(len(y), int(R * 0.01)); y[-fade:] *= np.linspace(1, 0, fade)
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(R)
        w.writeframes((y * 32767).astype("<i2").tobytes())

out = sys.argv[1]; os.makedirs(out, exist_ok=True)
for name, make in S.items():
    write(os.path.join(out, "avra_snd_%s.wav" % name), np.asarray(make(), dtype=float))
print(len(S), "sounds")
