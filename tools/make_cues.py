#!/usr/bin/env python3
"""Makes the fourteen reality check sounds, for the Lucid page (wav) and for notifications (ogg). Run from the repo root.
Seven warm instruments and seven from nature. All are low, start softly and end by themselves: nothing bright, quick or
game-like. "Rising tones" follows the three rising beeps used in lab studies that cue lucid dreams (400, 600, 800 Hz)."""
import subprocess, wave
import numpy as np

SR = 22050

def secs(t): return np.zeros(int(t * SR))

def soft(n, t):
    k = min(n, int(t * SR))
    e = np.ones(n)
    e[:k] = np.sin(np.linspace(0, np.pi / 2, k)) ** 2
    return e

def tone(b, at, f, dec, amp, parts, attack=.06):
    """A struck tone at [at] s; [parts] are (times the pitch, loudness). Higher parts die away sooner."""
    s = int(at * SR)
    n = len(b) - s
    t = np.arange(n) / SR
    v = sum(a * np.sin(2 * np.pi * f * m * t) * np.exp(-t * i * 2.2 / dec) for i, (m, a) in enumerate(parts))
    b[s:s + n] += amp * v * np.exp(-t / dec) * soft(n, attack)

def room(b, wet=.3):
    """A small room, so it sounds less like a machine."""
    out = b.copy()
    for d, g in ((.031, .5), (.047, .4), (.071, .3), (.113, .22), (.163, .15), (.229, .1)):
        k = int(d * SR)
        out[k:] += wet * g * b[:-k]
    return out

BOWL = [(1, 1), (1.004, .7), (2.71, .22), (2.72, .15), (5.1, .03)]
BELL = [(1, 1), (2, .25), (2.76, .1)]
WOOD = [(1, 1), (3.9, .08)]
KAL = [(1, 1), (2, .12), (5.8, .02)]
HARP = [(1, 1), (2, .3), (3, .1)]

def bowl():
    b = secs(4.5); tone(b, 0, 196, 1.3, 1, BOWL, .09); return room(b)
def bell():
    b = secs(3.8); tone(b, 0, 262, .9, .9, BELL, .07); tone(b, .9, 392, .9, .7, BELL, .08); return room(b)
def rising():
    b = secs(2.6)
    for i, f in enumerate((400, 600, 800)):
        n = int(.5 * SR); s = int(i * .65 * SR); t = np.arange(n) / SR
        b[s:s + n] += (.55 + .2 * i) * np.sin(2 * np.pi * f * t) * np.sin(np.pi * t / .5) ** 2
    return room(b)
def marimba():
    b = secs(2.8); tone(b, 0, 196, .45, .8, WOOD, .02); tone(b, .55, 262, .55, 1, WOOD, .02); return room(b)
def kalimba():
    b = secs(3.2)
    for at, f, a in ((0, 294, .8), (.45, 370, .8), (.9, 440, 1)): tone(b, at, f, .6, a, KAL, .025)
    return room(b)
def harp():
    b = secs(3.6)
    for at, f in ((0, 196), (.28, 247), (.56, 294), (.84, 392)): tone(b, at, f, .8, .7, HARP, .03)
    return room(b)
def swell():
    n = int(4 * SR); t = np.arange(n) / SR
    v = sum(a * (np.sin(2 * np.pi * f * t) + np.sin(2 * np.pi * (f * 1.003) * t)) for f, a in ((147, 1), (220, .7), (294, .45)))
    return room(v * np.sin(np.pi * t / 4) ** 2)

def low(x, f):
    """Lets the low part of [x] through, up to about [f] Hz; [f] may change over time."""
    a = 1 - np.exp(-2 * np.pi * np.broadcast_to(f, x.shape) / SR)
    y = np.empty_like(x); v = 0.0
    for i in range(len(x)):
        v += a[i] * (x[i] - v); y[i] = v
    return y

def noise(t, seed): return np.random.default_rng(seed).standard_normal(int(t * SR))

def shape(b, rise, fall):
    """Comes up over [rise] s and goes away over [fall] s."""
    n = len(b); t = np.arange(n) / SR; end = n / SR
    return b * np.sin(np.pi / 2 * np.clip(t / rise, 0, 1)) ** 2 * np.sin(np.pi / 2 * np.clip((end - t) / fall, 0, 1)) ** 2

def drops(b, seed, count, lo, hi, dec, amp, first=.05):
    """Single drops at uneven times: a short ring whose pitch bends up, as water does."""
    r = np.random.default_rng(seed)
    for at in np.sort(r.uniform(first, len(b) / SR - .5, count)):
        s = int(at * SR); n = int(6 * dec * SR); t = np.arange(n) / SR
        f = r.uniform(lo, hi)
        ph = 2 * np.pi * np.cumsum(f * (1 + .5 * t / (6 * dec))) / SR
        b[s:s + n] += amp * r.uniform(.4, 1) * np.sin(ph[:len(b) - s]) * (np.exp(-t / dec) * soft(n, .006))[:len(b) - s]
    return b

def rain():
    x = noise(5, 1); b = low(x - low(x, 250), 1800) * .5
    return shape(drops(b, 2, 45, 500, 1100, .012, .35), 1.2, 1.6)
def ocean():
    x = noise(5.5, 3); t = np.arange(len(x)) / SR
    swellshape = np.where(t < 2.6, (t / 2.6) ** 2, np.exp(-(t - 2.6) / 1.1))
    return shape(low(low(x, 180 + 1300 * swellshape), 2500) * (.05 + swellshape), .5, 1.2)
def wind():
    x = noise(5, 4); t = np.arange(len(x)) / SR
    gust = np.sin(np.pi * t / 5) ** 2 * (1 + .25 * np.sin(2 * np.pi * .9 * t))
    b = low(x - low(x, 200), 350 + 500 * gust) * gust
    return shape(b + .12 * low(noise(5, 5) - low(noise(5, 5), 1500), 4000) * gust ** 2, 1.2, 1.4)
def stream():
    x = noise(5, 6); b = low(x - low(x, 300), 900) * .35
    return shape(drops(b, 7, 110, 300, 750, .02, .25), 1, 1.4)
def fire():
    x = noise(5, 8); b = low(x, 220) * 2.2
    r = np.random.default_rng(9)
    for at in r.uniform(.1, 4.4, 38):
        s = int(at * SR); n = int(.012 * SR); t = np.arange(n) / SR
        b[s:s + n] += r.uniform(.15, .8) * low(r.standard_normal(n), 2200) * np.exp(-t / .003)
    return shape(b, 1, 1.3)
def slow_drops():
    b = secs(4.2)
    for at, f, a in ((0.05, 430, .7), (1.15, 520, .85), (2.25, 390, 1)):
        s = int(at * SR); n = int(.3 * SR); t = np.arange(n) / SR
        ph = 2 * np.pi * np.cumsum(f * (1 + .9 * (t / .3) ** 1.5)) / SR
        b[s:s + n] += a * np.sin(ph) * np.exp(-t / .07) * soft(n, .012)
    return room(b, 1.0)
def leaves():
    x = noise(5, 10); b = low(x - low(x, 600), 2200) * .25
    return shape(drops(b, 11, 26, 220, 500, .018, .6, .3), 1, 1.5)

# Key: (name shown, sound). The keys stay, so what he had ticked stays ticked.
ALL = dict(rc1=("Singing bowl", bowl), rc2=("Two soft bells", bell), rc3=("Rising tones", rising), rc4=("Low marimba", marimba),
           rc5=("Kalimba", kalimba), rc6=("Soft harp", harp), rc7=("Warm swell", swell), rc8=("Soft rain", rain), rc9=("Ocean wave", ocean),
           rc10=("Wind in trees", wind), rc11=("Stream", stream), rc12=("Campfire", fire), rc13=("Slow water drops", slow_drops),
           rc14=("Rain on leaves", leaves))

def save(name, b):
    k = int(.25 * SR)
    b = b.copy(); b[-k:] *= np.linspace(1, 0, k) ** 2
    # About as loud as each other: by how strong they are overall, never past full.
    b = b * min(.8 / np.abs(b).max(), .2 / np.sqrt(np.mean(b ** 2)))
    path = f"app/src/main/assets/lucid/cues/{name}.wav"
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes((b * 32767).astype("<i2").tobytes())
    ogg(path, f"n_{name}")
    return round(len(b) / SR * 1000)

def ogg(path, name):
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", path, "-c:a", "libvorbis", "-q:a", "4", f"app/src/main/res/raw/{name}.ogg"], check=True)

if __name__ == "__main__":
    for k, (label, f) in ALL.items(): print(k, label, save(k, f()))
