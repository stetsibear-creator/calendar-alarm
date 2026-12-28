#!/usr/bin/env python3
"""Writes every home screen icon (picture x colors). Run from the repo root: python3 tools/make_icons.py [sheet.png]"""
import math, os, re, sys

RES = "app/src/main/res"
# name, background top, bottom, main, dark, accent, second accent.  The first five keep their old order.
SCHEMES = [
    ("Indigo", "#8F9BFF", "#3B46B5", "#FFFFFF", "#1D2250", "#FFB547", "#C9D0FF"),
    ("Black", "#4A4A4A", "#0A0A0A", "#F4F4F4", "#161616", "#FF9F43", "#9AA0A6"),
    ("Forest", "#5BD39A", "#0E5C40", "#F6FFF9", "#0A3326", "#FFC857", "#B5EBCF"),
    ("Ember", "#FFA062", "#B53A1E", "#FFF6EC", "#4A160B", "#FFD23F", "#FFC3A0"),
    ("Plum", "#C79BFF", "#59309A", "#FBF6FF", "#2A1250", "#FF9ECF", "#DCC6FF"),
    ("Ocean", "#4FD3E8", "#0B4F7A", "#F2FDFF", "#062A44", "#FFB86B", "#A6E8F4"),
    ("Midnight", "#1B2452", "#05070F", "#DCE3FF", "#0A0D18", "#FFD66B", "#8E97FF"),
    ("Rose", "#FF9BB8", "#A8285A", "#FFF5F8", "#4E0F2B", "#FFD166", "#FFC6D6"),
    ("Snow", "#FFFFFF", "#D3D9EC", "#39429C", "#FFFFFF", "#F08C00", "#7C86D9"),
    ("Gold", "#3A2F18", "#0B0905", "#F5C96A", "#1A1408", "#FFF0C2", "#B98A2E"),
    ("Red", "#FF6B6B", "#8E1220", "#FFF5F5", "#3D060C", "#FFD166", "#FFB3B8"),
    ("Sky", "#CFEBFF", "#6FB4F0", "#FFFFFF", "#123A63", "#FF7A59", "#2F6FB0"),
    ("Teal", "#2EC4B6", "#05524C", "#F0FFFD", "#032E2B", "#FF9F1C", "#A7F0E8"),
    ("Neon", "#1A0533", "#05010D", "#39F3FF", "#12021F", "#FF2BD6", "#C6FF3D"),
    ("Sand", "#F6E3C1", "#D6B07A", "#5A3A1B", "#FFF8EA", "#C0462B", "#8A6434"),
    ("Slate", "#7B8794", "#2B333D", "#F2F4F7", "#171C22", "#4FD1C5", "#C3CCD6"),
    # Added later. Their icons are numbered after the first 16 colors' ones, so no older icon changes its number.
    ("Pink", "#FF7AC6", "#B0166F", "#FFF3FA", "#4A0630", "#FFE066", "#FFB8E0"),
    ("Hot pink", "#FF2E93", "#5B0036", "#FFFFFF", "#33001E", "#5CF2FF", "#FF9CCB"),
    ("Lavender", "#E9DDFF", "#B49AF0", "#FFFFFF", "#38236B", "#FF7FB0", "#7C5CC4"),
    ("Violet", "#8A4DFF", "#2A0A73", "#F7F2FF", "#1B0548", "#FFC24B", "#BFA0FF"),
    ("Royal", "#3F6BFF", "#0A1E80", "#F3F6FF", "#071350", "#FFD23F", "#A5B9FF"),
    ("Navy", "#1F3A68", "#07142B", "#EAF1FF", "#050E1F", "#FF8A4C", "#7FA3DE"),
    ("Ice", "#F2FCFF", "#A9DDF0", "#1D6C8C", "#F7FDFF", "#FF6F91", "#5FB3CF"),
    ("Turquoise", "#4FF0DC", "#0C8F8A", "#F2FFFD", "#04413F", "#FF6B6B", "#B4FBF1"),
    ("Mint", "#D6FFE9", "#79D9AB", "#155E41", "#F5FFFA", "#FF7A59", "#3E9C74"),
    ("Lime", "#C8F54A", "#5E9A06", "#FBFFEF", "#24400A", "#FF4F79", "#E6FFA0"),
    ("Olive", "#A3A65A", "#3F421A", "#FBFBEC", "#22240D", "#FFB347", "#D5D79C"),
    ("Yellow", "#FFE94D", "#F0A800", "#3B2A00", "#FFFBE0", "#D7263D", "#8A6500"),
    ("Amber", "#FFC14D", "#B85A00", "#FFF9EE", "#472200", "#2EC4B6", "#FFE0A6"),
    ("Orange", "#FF8A1F", "#A83200", "#FFF7F0", "#431300", "#FFE45E", "#FFC48F"),
    ("Coral", "#FF9A8B", "#D9485F", "#FFF6F4", "#5A1220", "#FFE08A", "#FFCFC7"),
    ("Peach", "#FFE5D4", "#FFB38F", "#8C3B21", "#FFF9F5", "#2A9D8F", "#D9764F"),
    ("Wine", "#9B2C4E", "#3A0719", "#FFF0F4", "#24040F", "#F5C26B", "#DE8CA5"),
    ("Chocolate", "#8B5A3C", "#2E1709", "#FFF4E8", "#1C0D04", "#FFB65C", "#D3A583"),
    ("Copper", "#2B1A12", "#0C0603", "#E8935A", "#160B06", "#FFD9B8", "#A85C2F"),
    ("Silver", "#F0F2F5", "#A6AEB9", "#2F3845", "#FBFCFD", "#D7263D", "#6C7786"),
    ("White gold", "#FFFDF5", "#EADFC0", "#8A6A1F", "#FFFEFA", "#C79A2E", "#B99A55"),
    ("Blood", "#2A0508", "#080001", "#FF3B4E", "#160204", "#FFD9DC", "#A01522"),
    ("Toxic", "#0F1F0A", "#030702", "#8CFF3C", "#081205", "#F5FF6B", "#3FA51A"),
    ("Sunset", "#FF9A56", "#6A1B9A", "#FFF8F2", "#35094F", "#FFE45E", "#FFB0C8"),
    ("Aurora", "#22E1A2", "#3B1C8C", "#F4FFFB", "#1A0B47", "#FF8AD8", "#9DF5D7"),
    ("Cotton candy", "#FFB3E6", "#8FC7FF", "#FFFFFF", "#4B3A78", "#FF5FA2", "#6C8FD6"),
    ("Fire", "#FFD23F", "#C2150C", "#FFFBF0", "#4A0705", "#5A0A00", "#FF8A3D"),
    ("Deep sea", "#0A3D3A", "#02100F", "#6FF5E0", "#031A18", "#FFB84D", "#1E8F83"),
]

# Colors that were there from the start: picture x 16 + color. The others follow after all of those.
FIRST = 16

# Pictures added after all those colors: their icons come last, so again no older icon changes its number.
EARLY = 12
LATER = 528

def number(i, j):
    if i >= EARLY:
        return LATER + (i - EARLY) * len(SCHEMES) + j
    return i * FIRST + j if j < FIRST else EARLY * FIRST + i * (len(SCHEMES) - FIRST) + j - FIRST

# The icon a new install shows, and the app's own fixed one in the manifest: the alarm clock in Midnight, his pick.
DEFAULT = 22

def p(d, fill=None, stroke=None, w=0):
    return (d, fill, stroke, w)

def c(x, y, r, fill=None, stroke=None, w=0):
    return p(f"M{x - r},{y} a{r},{r} 0 1,0 {2 * r},0 a{r},{r} 0 1,0 {-2 * r},0 Z", fill, stroke, w)

def clock(x, y, r):
    """A plain clock face showing ten past ten."""
    return [
        c(x, y, r, "M", "D", 3),
        p(f"M{x},{y - r + 4} L{x},{y - r + 8} M{x},{y + r - 4} L{x},{y + r - 8} M{x - r + 4},{y} L{x - r + 8},{y} M{x + r - 4},{y} L{x + r - 8},{y}", stroke="D", w=2),
        p(f"M{x - r * 0.45},{y - r * 0.32} L{x},{y} L{x + r * 0.58},{y - r * 0.4}", stroke="D", w=3.6),
        c(x, y, 3, "A"),
    ]

def alarm_clock():
    return [
        p("M34,82 L42,73 M74,82 L66,73", stroke="M", w=6),
        p("M22,38 C20,26 32,20 42,27 Z M86,38 C88,26 76,20 66,27 Z", "A"),
        p("M54,28 L54,20 M46,20 L62,20", stroke="M", w=4),
    ] + clock(54, 54, 26)

def hourglass():
    return [
        p("M32,22 L76,22 M32,86 L76,86", stroke="A", w=7),
        p("M36,25 L72,25 C72,40 62,46 58,54 C62,62 72,68 72,83 L36,83 C36,68 46,62 50,54 C46,46 36,40 36,25 Z", "M"),
        p("M43,36 L65,36 C62,43 57,46 54,51 C51,46 46,43 43,36 Z", "A"),
        p("M54,54 L54,70", stroke="A", w=2),
        p("M40,81 C42,70 50,68 54,66 C58,68 66,70 68,81 Z", "A"),
    ]

def stopwatch():
    return [
        p("M54,30 L54,21 M46,19 L62,19 M75,35 L80,30", stroke="M", w=5),
        c(54, 57, 29, "M", "D", 3),
        c(54, 57, 22, "D"),
        p("M54,57 L68,44", stroke="A", w=4),
        p("M54,39 L54,43 M72,57 L68,57 M54,75 L54,71 M36,57 L40,57", stroke="M", w=2.4),
        c(54, 57, 3.4, "A"),
    ]

def pocket_watch():
    return [
        c(54, 24, 6, None, "A", 3.4),
        p("M49,29 L59,29 L59,36 L49,36 Z", "A"),
        c(54, 60, 28, "A"),
    ] + clock(54, 60, 22) + [p("M60,21 C74,14 86,26 84,44", stroke="B", w=2.4)]

def hex_clock():
    return [
        p("M54,18 L85,36 L85,72 L54,90 L23,72 L23,36 Z", "M", "A", 4),
        p("M54,26 L54,31 M54,77 L54,82 M30,54 L35,54 M73,54 L78,54", stroke="D", w=3),
        p("M40,45 L54,54 L70,42", stroke="D", w=4.4),
        c(54, 54, 4, "A"),
    ]

def digital_clock():
    seg = "M32,44 L32,64 M39,44 h9 v10 h-9 v10 h9 M60,44 h9 v20 h-9 Z M75,44 L75,54 h7 M82,44 L82,64"
    return [
        p("M26,30 L82,30 C88,30 92,34 92,40 L92,68 C92,74 88,78 82,78 L26,78 C20,78 16,74 16,68 L16,40 C16,34 20,30 26,30 Z", "D", "M", 3),
        p("M28,82 L34,78 M80,82 L74,78", stroke="M", w=5),
        p(seg, stroke="A", w=3.6),
        c(54, 49, 2.2, "A"), c(54, 59, 2.2, "A"),
    ]

def bell():
    return [
        p("M54,22 C40,22 34,34 34,48 C34,62 30,68 24,74 L84,74 C78,68 74,62 74,48 C74,34 68,22 54,22 Z", "M"),
        c(54, 20, 5, "M"),
        p("M46,78 C47,88 61,88 62,78 Z", "A"),
        p("M24,44 C24,34 28,28 33,24 M84,44 C84,34 80,28 75,24", stroke="A", w=4),
    ] + [c(54, 48, 13, "D"), p("M54,40 L54,48 L60,52", stroke="A", w=2.6)]

def cuckoo_clock():
    return [
        p("M54,16 L86,42 L22,42 Z", "A"),
        p("M30,42 L78,42 L78,76 L30,76 Z", "M"),
        p("M48,30 L60,30 L60,40 L48,40 Z", "D"), c(54, 35, 3.4, "B"),
        c(54, 59, 13, "D"), p("M54,51 L54,59 L61,62", stroke="M", w=2.6),
        p("M42,76 L42,86 M66,76 L66,82", stroke="B", w=2),
        p("M38,86 h8 l-4,8 Z M62,82 h8 l-4,8 Z", "A"),
    ]

def plate(cx, cy, rx, ry, th=7):
    """A thick round dial seen at a slant."""
    return [
        p(f"M{cx - rx},{cy} L{cx - rx},{cy + th} C{cx - rx},{cy + th + ry * 1.33:.2f} {cx + rx},{cy + th + ry * 1.33:.2f} {cx + rx},{cy + th} L{cx + rx},{cy} Z", "B"),
        p(f"M{cx - rx},{cy} a{rx},{ry} 0 1,0 {2 * rx},0 a{rx},{ry} 0 1,0 {-2 * rx},0 Z", "M"),
    ]

def beam(x, y, r0, r1, angles, color="A", w=4):
    """Short lines out from a point, at the given angles (0 is right, 90 is up)."""
    out = []
    for a in angles:
        co, si = math.cos(math.radians(a)), math.sin(math.radians(a))
        out.append(f"M{x + r0 * co:.2f},{y - r0 * si:.2f} L{x + r1 * co:.2f},{y - r1 * si:.2f}")
    return p(" ".join(out), stroke=color, w=w)

def marks(cx, cy, rx, ry, angles, a, b, w, color="D"):
    """Hour marks on a slanted dial (angles clockwise from the right)."""
    out = []
    for t in angles:
        co, si = math.cos(math.radians(t)), math.sin(math.radians(t))
        out.append(f"M{cx + a * rx * co:.2f},{cy + a * ry * si:.2f} L{cx + b * rx * co:.2f},{cy + b * ry * si:.2f}")
    return p(" ".join(out), stroke=color, w=w)

def sundial():
    """Seen from above: a round face with hour lines, the pointer and its shadow away from the sun."""
    face = [
        c(54, 56, 35, "B"),
        c(54, 53, 35, "M"),
        c(54, 53, 28, None, "D", 1.6),
        marks(54, 53, 35, 35, range(0, 360, 30), 0.8, 0.93, 2.6),
        marks(54, 62, 25, 25, [], 0, 1, 1),
    ][:-1]
    lines = " ".join(f"M54,62 L{54 + 25 * math.cos(math.radians(t)):.2f},{53 + 25 * math.sin(math.radians(t)):.2f}" for t in [200, 230, 310, 340, 20, 160])
    face.append(p(lines, stroke="B", w=1.6))
    top = [
        c(31, 29, 7, "A"),
        beam(31, 29, 10, 14, [90, 135, 180, 225, 45]),
        p("M54,40 L54,66 L76,68 Z", "S"),
        p("M54,40 L54,66 L44,56 Z", "B", "D", 2),
    ]
    return fit(fit(face, 0.88, 3, 4) + top, 0.94, 0, -0.9)

def owl():
    return [
        p("M29,26 C37,29 45,32 54,37 C63,32 71,29 79,26 C80,34 80,40 82,47 C85,66 72,82 54,82 C36,82 23,66 26,47 C28,40 28,34 29,26 Z", "M"),
        c(41, 52, 12, "D"), c(67, 52, 12, "D"),
        p("M41,45 L41,52 L46,55", stroke="M", w=2.6), p("M67,45 L67,52 L72,55", stroke="M", w=2.6),
        p("M49,62 L59,62 L54,72 Z", "A"),
        p("M36,68 q4,4 8,0 M64,68 q4,4 8,0 M42,75 q4,4 8,0 M58,75 q4,4 8,0", stroke="B", w=2),
    ]

def rooster():
    return [
        # sunrise behind him
        p("M22,74 C22,56 36,42 54,42 C72,42 86,56 86,74 Z", "B"),
        # comb
        p("M46,34 C40,27 44,20 50,24 C50,16 60,15 61,23 C66,18 74,23 68,31 C66,34 60,36 54,36 Z", "A"),
        # head and neck
        p("M50,31 C62,28 72,37 71,48 C70,57 72,66 80,80 L36,80 C44,68 40,58 40,48 C40,39 43,33 50,31 Z", "M"),
        # beak, open and crowing
        p("M42,40 L24,37 L41,48 Z", "A"), p("M42,50 L28,54 L42,54 Z", "A"),
        # wattle
        p("M43,55 C36,58 36,69 43,68 C49,67 48,58 46,54 Z", "A"),
        c(53, 43, 3.6, "D"), c(54.2, 41.8, 1.2, "M"),
        p("M53,64 q6,6 4,14 M63,61 q7,8 6,17", stroke="B", w=2),
    ]

def sunrise():
    return [
        c(54, 52, 19, "A"),
        p("M54,52 L54,40 M54,52 L63,57", stroke="D", w=3),
        p("M54,26 L54,19 M35,33 L30,28 M73,33 L78,28 M28,50 L21,50 M80,50 L87,50", stroke="A", w=3.4),
        p("M14,82 L38,54 L52,70 L68,50 L94,82 Z", "B"),
        p("M38,54 L45,62 L40,61 L36,65 L32,61 Z M68,50 L76,60 L70,59 L66,64 L61,58 Z", "M"),
        p("M14,86 C30,70 46,78 56,82 C68,74 82,72 94,80 L94,94 L14,94 Z", "M"),
    ]

def fit(shapes, k, dx=0, dy=0):
    """The shapes at [k] of their size around the middle, then moved."""
    def path(d):
        out, cmd, n = [], "", 0
        for t in re.findall(r"[A-Za-z]|-?\d*\.?\d+", d):
            if t.isalpha():
                cmd, n = t, 0
                out.append(t)
                continue
            v, big = float(t), cmd.isupper()
            i = n % 7 if cmd in "aA" else n
            n += 1
            if cmd in "aA" and i in (2, 3, 4):
                out.append(t)
                continue
            if cmd in "aA" and i < 2:
                out.append("%.2f" % (v * k))
                continue
            x = (i == 5) if cmd in "aA" else i % 2 == 0
            out.append("%.2f" % ((54 + (v - 54) * k + (dx if x else dy)) if big else v * k))
        return " ".join(out)
    return [(path(d), f, st, round(w * k, 2)) for d, f, st, w in shapes]

def star(x, y, r, fill="A"):
    """A star with four points."""
    k = r * 0.2
    return p(f"M{x},{y - r} Q{x + k},{y - k} {x + r},{y} Q{x + k},{y + k} {x},{y + r} Q{x - k},{y + k} {x - r},{y} Q{x - k},{y - k} {x},{y - r} Z", fill)

def sundial_sunrise():
    """A low sun at the upper right, the shadow falling to the front left."""
    return fit([
        c(74, 37, 11, "A"),
        beam(74, 37, 15, 20, [90, 135, 45, 0, 315]),
        *plate(54, 68, 38, 16),
        marks(54, 68, 38, 16, [0, 35, 60, 90, 120, 150, 180], 0.74, 0.92, 2.6),
        p("M62,61 L58,73 L25,76 Z", "S"),
        p("M58,73 L62,61 L62,32 Z", "M", "D", 2.4),
    ], 0.94, 0, -0.9)

def sundial_stone():
    """A stone plate with Roman hour numbers, drawn as strokes."""
    numbers = " ".join([
        "M18,59.5 L18,64.5 M20.5,59.5 L25.5,64.5 M25.5,59.5 L20.5,64.5",
        "M27.5,47.5 L32.5,52.5 M32.5,47.5 L27.5,52.5 M35,47.5 L35,52.5",
        "M43,42.5 L48,47.5 M48,42.5 L43,47.5 M50.5,42.5 L50.5,47.5 M53.5,42.5 L53.5,47.5",
        "M75,47.5 L75,52.5",
        "M83,59.5 L83,64.5 M86,59.5 L86,64.5 M89,59.5 L89,64.5",
        "M73,74.5 L73,79.5 M75.5,74.5 L78,79.5 L80.5,74.5",
        "M24,74.5 L26.5,79.5 L29,74.5 M31.5,74.5 L31.5,79.5 M34.5,74.5 L34.5,79.5 M37.5,74.5 L37.5,79.5",
    ])
    return fit([
        c(33, 32, 8, "A"),
        beam(33, 32, 12, 16, [90, 135, 180, 225, 45]),
        *plate(54, 62, 38, 22),
        p("M27,62 a27,15 0 1,0 54,0 a27,15 0 1,0 -54,0 Z", stroke="D", w=1.6),
        p(numbers, stroke="D", w=1.7),
        p("M46,70 L76,69 L63,58 Z", "S"),
        p("M46,70 L63,58 L63,30 Z", "B", "D", 2.2),
    ], 0.94, 0, -0.9)

def ringing_clock():
    """An alarm clock tilted by its own ringing."""
    return [
        p("M37,81 L31,88 M66,85 L70,92", stroke="M", w=6),
        p("M24,45 C18,33 29,23 40,28 Z M72,24 C81,18 93,27 89,40 Z", "A"),
        p("M57,30 L59,19", stroke="M", w=4), c(59.5, 17, 4, "A"),
        c(54, 58, 28, "M", "D", 3),
        p("M54,37 L54,42 M54,79 L54,74 M33,58 L38,58 M75,58 L70,58", stroke="D", w=3),
        p("M54,58 L54,45 M54,58 L64,64", stroke="D", w=4.4), c(54, 58, 3.4, "A"),
        p("M18,52 C16,58 16,64 18,70 M90,48 C93,55 93,63 91,70", stroke="A", w=3.6),
    ]

def coffee():
    """A mug with a clock on it and steam above."""
    return [
        p("M42,34 C36,28 48,24 42,16 M55,34 C49,28 61,24 55,16 M68,34 C62,28 74,24 68,16", stroke="B", w=4),
        p("M76,50 C94,46 94,74 74,71", stroke="M", w=6.4),
        p("M28,40 L80,40 L78,74 C77,83 72,87 65,87 L43,87 C36,87 31,83 30,74 Z", "M"),
        p("M28,40 L80,40 L79.6,46 L28.4,46 Z", "A"),
        c(54, 65, 14, "D"),
        p("M54,56 L54,65 L61,69", stroke="A", w=3.2),
    ]

def moon_stars():
    """A crescent moon over a cloud, with stars."""
    return [
        p("M60,19 A30,30 0 1,0 84,60 A25,25 0 0,1 60,19 Z", "A"),
        star(74, 34, 10, "M"), star(88, 50, 5, "M"), star(27, 27, 5, "M"),
        p("M34,88 C20,88 19,72 32,71 C34,59 52,58 56,68 C66,63 76,70 74,77 C82,78 81,88 73,88 Z", "M"),
    ]

def night_hills():
    """The moon over mountains and pine trees."""
    return [
        c(66, 37, 15, "A"), c(61, 33, 3, "B"), c(70, 42, 2.4, "B"), c(71, 32, 1.8, "B"),
        star(32, 28, 7, "M"), star(45, 41, 4, "M"), star(24, 46, 4, "M"),
        p("M0,94 L36,50 L52,68 L64,56 L108,96 L108,108 L0,108 Z", "B"),
        p("M36,50 L44.9,60 L39,59 L35.5,64 L28,60 Z", "M"),
        p("M0,86 C30,74 60,78 108,82 L108,108 L0,108 Z", "D"),
        p("M28,62 L36,74 L32,74 L39,85 L17,85 L24,74 L20,74 Z M76,58 L85,72 L81,72 L89,85 L63,85 L71,72 L67,72 Z", "D"),
    ]

def moon_clock():
    """A crescent moon holding a clock."""
    return [
        p("M62,17 A37,37 0 1,0 90,66 A31,31 0 0,1 62,17 Z", "A"),
        c(63, 51, 20, "M", "D", 3),
        p("M63,37 L63,40 M63,65 L63,62 M49,51 L52,51 M77,51 L74,51", stroke="D", w=2.6),
        p("M63,51 L63,42 M63,51 L70,55", stroke="D", w=3.6), c(63, 51, 2.8, "A"),
        star(83, 28, 7, "M"), star(92, 44, 3.6, "M"),
    ]

def sleepy_clock():
    """An alarm clock asleep, in a nightcap."""
    return [
        p("M36,82 L30,89 M68,82 L74,89", stroke="M", w=6),
        c(52, 62, 27, "M", "D", 3),
        p("M38,60 q5,5 10,0 M56,60 q5,5 10,0", stroke="D", w=3.2),
        p("M48,72 q4,4 8,0", stroke="D", w=3),
        p("M28,46 C32,26 54,16 70,24 C80,28 86,38 86,50 C80,42 76,40 71,41 L76,46 Z", "A"),
        p("M27,47 C40,38 62,37 77,46", stroke="B", w=8),
        c(86, 53, 5.4, "B"),
        p("M20,20 h9 l-9,10 h9 M36,14 h6 l-6,7 h6", stroke="M", w=3),
    ]

PICTURES = [("Owl", owl), ("Alarm clock", alarm_clock), ("Rooster", rooster), ("Sunrise", sunrise), ("Hourglass", hourglass),
            ("Stopwatch", stopwatch), ("Pocket watch", pocket_watch), ("Hex clock", hex_clock), ("Digital clock", digital_clock),
            ("Bell", bell), ("Cuckoo clock", cuckoo_clock), ("Sundial", sundial),
            ("Sundial sunrise", sundial_sunrise), ("Stone sundial", sundial_stone), ("Ringing clock", lambda: fit(ringing_clock(), 0.84, 0, 0)), ("Coffee", lambda: fit(coffee(), 0.88, -2, 2)),
            ("Moon and stars", lambda: fit(moon_stars(), 0.92, 0, 0)), ("Night hills", night_hills), ("Moon clock", lambda: fit(moon_clock(), 0.86, -1, 1)), ("Sleepy clock", lambda: fit(sleepy_clock(), 0.84, 1, 1))]
SCALE = 0.86
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n'
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'

def colors(s):
    # S is a shadow: always darker than the main color, whichever way round the scheme is.
    dark = "#" + "".join(f"{int(s[3][i:i + 2], 16) * 3 // 10:02X}" for i in (1, 3, 5))
    return {"M": s[3], "D": s[4], "A": s[5], "B": s[6], "S": dark}

def vector(shapes, s):
    col = colors(s)
    out = [HEAD + f'<vector {NS}\n    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n',
           f'    <group android:pivotX="54" android:pivotY="54" android:scaleX="{SCALE}" android:scaleY="{SCALE}">\n']
    for d, fill, stroke, w in shapes:
        a = f'android:pathData="{d}"'
        if fill:
            a += f' android:fillColor="{col[fill]}"'
        if stroke:
            a += f' android:strokeColor="{col[stroke]}" android:strokeWidth="{w}" android:strokeLineCap="round" android:strokeLineJoin="round"'
        out.append(f"        <path {a} />\n")
    out.append("    </group>\n</vector>\n")
    return "".join(out)

def write(path, text):
    with open(path, "w") as f:
        f.write(text)

def stat(shapes, out):
    """The picture in white alone, as Android wants it for the status bar: dark parts become holes, the second accent half see-through."""
    import io, cairosvg
    from PIL import Image
    col = {"M": "#fff", "A": "#fff", "B": "#8c8c8c", "D": "#000", "S": "#000"}
    paths = "".join(f'<path d="{d}" fill="{col[f] if f else "none"}" stroke="{col[st] if st else "none"}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round"/>' for d, f, st, w in shapes)
    svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108"><rect width="108" height="108" fill="#000"/>{paths}</svg>'
    a = Image.open(io.BytesIO(cairosvg.svg2png(bytestring=svg.encode(), output_width=864))).convert("L")
    a = a.crop(a.getbbox())
    side = max(a.size) + max(a.size) // 12
    full = Image.new("L", (side, side))
    full.paste(a, ((side - a.width) // 2, (side - a.height) // 2))
    full = full.resize((96, 96), Image.LANCZOS)
    white = Image.new("L", (96, 96), 255)
    Image.merge("RGBA", (white, white, white, full)).save(out)

def tint(s):
    """The icon's background, or its main color where white would not show on that."""
    def rgb(h):
        return [int(h[i:i + 2], 16) for i in (1, 3, 5)]
    def luma(c):
        return (c[0] * 299 + c[1] * 587 + c[2] * 114) / 1000
    middle = [(a + b) // 2 for a, b in zip(rgb(s[1]), rgb(s[2]))]
    options = [middle, rgb(s[2]), rgb(s[3]), rgb(s[4])]
    c = next(o for o in options if luma(o) < 150)
    return "0xFF%02X%02X%02X.toInt()" % tuple(c)

def main():
    os.makedirs(f"{RES}/drawable-xxxhdpi", exist_ok=True)
    for i, (_, shapes) in enumerate(PICTURES):
        stat(shapes(), f"{RES}/drawable-xxxhdpi/ic_stat{i}.png")
    for f in os.listdir(f"{RES}/drawable"):
        if re.fullmatch(r"ic_(fg|bg)[\d_]*\.xml", f):
            os.remove(f"{RES}/drawable/{f}")
    n = len(SCHEMES)
    for j, s in enumerate(SCHEMES):
        write(f"{RES}/drawable/ic_bg{j}.xml", HEAD + f'<shape {NS}>\n    <gradient android:angle="270" android:startColor="{s[1]}" android:endColor="{s[2]}" />\n</shape>\n')
    aliases = []
    for i, (_, shapes) in enumerate(PICTURES):
        for j, s in enumerate(SCHEMES):
            k = number(i, j)
            name = "ic_launcher" + (str(k) if k else "")
            write(f"{RES}/drawable/ic_fg{k}.xml", vector(shapes(), s))
            write(f"{RES}/mipmap-anydpi-v26/{name}.xml", HEAD + f'<adaptive-icon {NS}>\n    <background android:drawable="@drawable/ic_bg{j}" />\n    <foreground android:drawable="@drawable/ic_fg{k}" />\n</adaptive-icon>\n')
            aliases.append((k, f'''        <activity-alias
            android:name=".Icon{k}"
            android:targetActivity=".MainActivity"
            android:icon="@mipmap/{name}"
            android:enabled="{"true" if k == DEFAULT else "false"}"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity-alias>
'''))
    path = "app/src/main/AndroidManifest.xml"
    text = open(path).read()
    block = re.compile(r"[ \t]*<activity-alias\b.*?</activity-alias>\n\n?", re.S)
    first = block.search(text).start()
    text = block.sub("", text)
    write(path, text[:first] + "\n".join(a for _, a in sorted(aliases)) + "\n" + text[first:])
    all_k = list(range(len(PICTURES) * n))
    rows = ",\n".join("        " + ", ".join("R.mipmap.ic_launcher" + (str(k) if k else "") for k in all_k[a:a + 12]) for a in range(0, len(all_k), 12))
    write("app/src/main/java/com/fatherman/calendaralarm/AppIcons.kt", f'''package com.fatherman.calendaralarm

/** Written by tools/make_icons.py. Icon numbers never change: colors added later come after all older icons. */
object IconList {{
    const val DEFAULT = {DEFAULT}
    val pictures = listOf({", ".join(f'"{a}"' for a, _ in PICTURES)})
    val colors = listOf({", ".join(f'"{s[0]}"' for s in SCHEMES)})
    val images = intArrayOf(
{rows}
    )
    /** For notifications: each picture in one color, and the color that goes with each set. */
    val stats = intArrayOf({", ".join(f"R.drawable.ic_stat{i}" for i in range(len(PICTURES)))})
    val tints = intArrayOf({", ".join(tint(s) for s in SCHEMES)})
    private const val FIRST = {FIRST}
    private const val EARLY = {EARLY}
    private const val LATER = {LATER}
    private const val old = EARLY * FIRST
    private val added = colors.size - FIRST

    /** Which list of pictures a pick was made from. In list 1, pictures 12 to 15 were sundials that are gone. */
    const val SET = 2

    /** A pick made from an older list: a sundial that is gone becomes the one that stayed, in the same color. */
    fun today(number: Int, set: Int) =
        if (set < 2 && number in LATER until LATER + 4 * colors.size) number(EARLY - 1, color(number)) else number

    fun number(picture: Int, color: Int) = when {{
        picture >= EARLY -> LATER + (picture - EARLY) * colors.size + color
        color < FIRST -> picture * FIRST + color
        else -> old + picture * added + color - FIRST
    }}
    fun picture(number: Int) = if (number >= LATER) EARLY + (number - LATER) / colors.size else if (number < old) number / FIRST else (number - old) / added
    fun color(number: Int) = if (number >= LATER) (number - LATER) % colors.size else if (number < old) number % FIRST else FIRST + (number - old) % added
}}
''')
    if len(sys.argv) > 1:
        sheet(sys.argv[1])

def sheet(out):
    import cairosvg
    body, size = [], 72
    for i, (_, shapes) in enumerate(PICTURES):
        for j, s in enumerate(SCHEMES):
            col = colors(s)
            paths = "".join(f'<path d="{d}" fill="{col[f] if f else "none"}" stroke="{col[st] if st else "none"}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round"/>' for d, f, st, w in shapes())
            body.append(f'<svg x="{j * 78}" y="{i * 78}" width="{size}" height="{size}" viewBox="18 18 72 72"><defs><linearGradient id="g{j}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{s[1]}"/><stop offset="1" stop-color="{s[2]}"/></linearGradient><clipPath id="r"><rect x="18" y="18" width="72" height="72" rx="24"/></clipPath></defs><g clip-path="url(#r)"><rect x="18" y="18" width="72" height="72" fill="url(#g{j})"/><g transform="translate(54 54) scale({SCALE}) translate(-54 -54)">{paths}</g></g></svg>')
    w, h = len(SCHEMES) * 78, len(PICTURES) * 78
    cairosvg.svg2png(bytestring=f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}"><rect width="100%" height="100%" fill="#777"/>{"".join(body)}</svg>'.encode(), write_to=out, output_width=w * 2)

main()
