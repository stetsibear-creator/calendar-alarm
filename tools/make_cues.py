#!/usr/bin/env python3
"""Makes the reality check sounds rc5 to rc14, for the Lucid page (wav) and for notifications (ogg). Run from the repo root.
Built to be noticed without a jump: every tone starts softly (30 ms or more), many get louder or higher as they go
(a sound that comes closer draws attention), and some have uneven gaps (an unexpected rhythm is noticed more)."""
import subprocess, wave
import numpy as np

SR = 22050

def soft(n, t):
    k = min(n, int(t * SR))
    e = np.ones(n)
    e[:k] = np.sin(np.linspace(0, np.pi / 2, k)) ** 2
    return e

def tone(b, at, f, dec, amp, parts, attack=.03, bend=0., length=None):
    """A struck tone at [at] s; [parts] are (times the pitch, loudness), [bend] how far it glides, in half tones."""
    s = int(at * SR)
    n = min(len(b) - s, int((length or dec * 6) * SR))
    t = np.arange(n) / SR
    glide = f * 2 ** (bend * (1 - np.exp(-t / .35)) / 12)
    ph = 2 * np.pi * np.cumsum(glide) / SR
    v = sum(a * np.sin(ph * m) * np.exp(-t * i * 1.8 / dec) for i, (m, a) in enumerate(parts))
    b[s:s + n] += amp * v * np.exp(-t / dec) * soft(n, attack)

BELL = [(1, 1), (2.76, .3), (5.4, .08)]
WOOD = [(1, 1), (3.9, .22)]
KAL = [(1, 1), (2, .25), (5.8, .06)]
GLASS = [(1, 1), (2.32, .25)]

def hz(note): return 440 * 2 ** ((note - 69) / 12)
def room(b, wet=.25):
    """A small room, so it sounds less like a machine."""
    out = b.copy()
    for d, g in ((.031, .5), (.047, .4), (.071, .3), (.113, .22), (.163, .15)):
        k = int(d * SR)
        out[k:] += wet * g * b[:-k]
    return out

def closer():
    b = np.zeros(int(3.2 * SR))
    for i, a in enumerate((.22, .45, 1)): tone(b, i * .62, hz(74), .5 + .15 * i, a, BELL, .04)
    return b
def hum():
    n = int(2.8 * SR); t = np.arange(n) / SR
    f = hz(57) * 2 ** (np.clip(t / 2.1, 0, 1) ** 1.5 * 12 / 12)
    ph = 2 * np.pi * np.cumsum(f) / SR
    v = np.sin(ph) + .5 * np.sin(2 * ph) + .25 * np.sin(3 * ph) + .3 * np.sin(1.006 * ph)
    e = np.clip(t / 2.1, 0, 1) ** 2 * np.where(t > 2.1, np.exp(-(t - 2.1) / .16), 1)
    return v * e * soft(n, .1)
def taps():
    b = np.zeros(int(2.6 * SR))
    for at, k, a in ((0, 67, .6), (.17, 67, .5), (.62, 72, .8), (.75, 70, .6), (1.32, 76, 1)): tone(b, at, hz(k), .2, a, WOOD, .012)
    return b
def question():
    b = np.zeros(int(3 * SR))
    tone(b, 0, hz(69), .35, .7, KAL, .03); tone(b, .3, hz(73), .35, .8, KAL, .03); tone(b, .95, hz(78), .7, 1, KAL, .035, bend=.6)
    return b
def bird():
    b = np.zeros(int(2.8 * SR))
    for at, f, up, a in ((0, 2300, 3, .4), (.16, 2500, 4, .5), (.75, 2300, 3, .6), (.9, 2600, -4, .7), (1.55, 2400, 5, .9)):
        s = int(at * SR); n = int(.13 * SR); t = np.arange(n) / n
        ph = 2 * np.pi * np.cumsum(f * 2 ** (up * t / 12) * (1 + .012 * np.sin(2 * np.pi * 28 * t * .13))) / SR
        b[s:s + n] += a * np.sin(ph) * np.sin(np.pi * t) ** 1.5
    return room(b, .6)
def water():
    b = np.zeros(int(2.6 * SR))
    for at, f, a in ((0, 620, .5), (.48, 820, .7), (.63, 700, .55), (1.4, 980, 1)):
        s = int(at * SR); n = int(.16 * SR); t = np.arange(n) / SR
        ph = 2 * np.pi * np.cumsum(f * (1 + 1.3 * (t / .16) ** 2)) / SR
        b[s:s + n] += a * np.sin(ph) * np.exp(-t / .045) * soft(n, .008)
    return room(b, .7)
def bend():
    b = np.zeros(int(3.2 * SR))
    tone(b, 0, hz(67), .9, .9, BELL, .05, bend=5); tone(b, .85, hz(72), .9, .8, GLASS, .06, bend=2)
    return b
def puzzle():
    b = np.zeros(int(3 * SR))
    for at, k, a in ((0, 65, .5), (.22, 69, .6), (.36, 72, .7), (.8, 77, .85), (1.3, 82, 1)): tone(b, at, hz(k), .45, a, KAL, .02)
    return b
def whoosh():
    n = int(3 * SR); r = np.random.default_rng(4); t = np.arange(n) / SR
    x = r.standard_normal(n); lo = np.zeros(n); band = np.zeros(n)
    for i in range(1, n):
        f = 2 * np.sin(np.pi * (300 + 1500 * min(1, t[i] / 1.1)) / SR)
        lo[i] = lo[i - 1] + f * band[i - 1]
        band[i] = band[i - 1] + f * (x[i] - lo[i] - .5 * band[i - 1])
    e = np.clip(t / 1.1, 0, 1) ** 2 * np.where(t > 1.1, np.exp(-(t - 1.1) / .12), 1)
    b = band / np.abs(band).max() * e * .55
    tone(b, 1.12, hz(81), .55, .8, GLASS, .03)
    return b
def wobble():
    n = int(3 * SR); t = np.arange(n) / SR
    v = np.zeros(n)
    for f in (hz(64), hz(71)):
        v += np.sin(2 * np.pi * f * t) + np.sin(2 * np.pi * (f + 5 - 1.5 * t) * t)
    return v * np.sin(np.pi * np.clip(t / 3, 0, 1)) ** 1.2 * (.4 + .6 * np.clip(t / 1.8, 0, 1))

ALL = dict(rc5=closer, rc6=hum, rc7=taps, rc8=question, rc9=bird, rc10=water, rc11=bend, rc12=puzzle, rc13=whoosh, rc14=wobble)

def save(name, b):
    k = int(.06 * SR)
    b = b.copy(); b[-k:] *= np.linspace(1, 0, k)
    b = (b / np.abs(b).max() * .8 * 32767).astype("<i2")
    path = f"app/src/main/assets/lucid/cues/{name}.wav"
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(b.tobytes())
    ogg(path, f"n_{name}")

def ogg(path, name):
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", path, "-c:a", "libvorbis", "-q:a", "4", f"app/src/main/res/raw/{name}.ogg"], check=True)

if __name__ == "__main__":
    for k, f in ALL.items(): save(k, f())
