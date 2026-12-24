#!/usr/bin/env python3
"""Writes every home screen icon (picture x colors). Run from the repo root: python3 tools/make_icons.py [sheet.png]"""
import os, re, sys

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
]

def p(d, fill=None, stroke=None, w=0):
    return (d, fill, stroke, w)

def c(x, y, r, fill=None, stroke=None, w=0):
    return p(f"M{x - r},{y} a{r},{r} 0 1,0 {2 * r},0 a{r},{r} 0 1,0 {-2 * r},0 Z", fill, stroke, w)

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

def fox():
    return [
        p("M25,24 L43,36 C50,34 58,34 65,36 L83,24 C85,36 84,44 81,50 L90,62 C78,66 70,76 54,86 C38,76 30,66 18,62 L27,50 C24,44 23,36 25,24 Z", "A"),
        p("M30,31 L39,38 L31,45 Z", "D"), p("M78,31 L69,38 L77,45 Z", "D"),
        p("M18,62 C30,58 42,62 54,74 C66,62 78,58 90,62 C78,66 70,76 54,86 C38,76 30,66 18,62 Z", "M"),
        p("M36,52 q6,-5 12,0 q-6,5 -12,0 Z", "D"), p("M60,52 q6,-5 12,0 q-6,5 -12,0 Z", "D"),
        c(43, 51, 1.2, "M"), c(67, 51, 1.2, "M"),
        p("M48,74 C50,71 58,71 60,74 L54,80 Z", "D"),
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

def moon():
    return [
        p("M58,24 C40,24 24,38 24,56 C24,73 38,86 55,86 C69,86 80,78 85,66 C78,70 68,71 60,68 C46,63 40,49 45,38 C48,31 52,27 58,24 Z", "M"),
        # nightcap
        p("M44,37 C48,22 66,18 76,26 C82,31 83,38 82,44 C76,36 70,34 62,35 C56,35 50,37 45,41 Z", "A"),
        c(82, 47, 5, "B"),
        p("M33,56 q5,4 10,0", stroke="D", w=2.6),
        p("M38,69 q4,4 9,2", stroke="D", w=2.4),
        p("M70,48 L73,54 L79,55 L74,59 L76,65 L70,62 L64,65 L66,59 L61,55 L67,54 Z", "A"),
        c(84, 58, 2, "M"), c(29, 31, 2.4, "B"), c(37, 24, 1.4, "M"),
    ]

def lighthouse():
    return [
        p("M54,35 L18,22 L18,46 Z M54,35 L90,22 L90,46 Z", "B"),
        p("M45,30 L54,20 L63,30 Z", "A"),
        p("M46,30 L62,30 L62,42 L46,42 Z", "M"), p("M50,32 L58,32 L58,40 L50,40 Z", "A"),
        p("M42,42 L66,42 L66,46 L42,46 Z", "M"),
        p("M45,46 L63,46 L68,78 L40,78 Z", "M"),
        p("M44,53 L64,53 L65,60 L43,60 Z M42,67 L66,67 L67,73 L41,73 Z", "A"),
        p("M51,78 L51,72 C51,68 57,68 57,72 L57,78 Z", "D"),
        p("M28,82 C34,72 74,72 80,82 Z", "D"),
        p("M16,84 q8,-6 16,0 q8,6 16,0 q8,-6 16,0 q8,6 16,0 q6,-5 12,-2", stroke="M", w=3),
    ]

PICTURES = [("Owl", owl), ("Rooster", rooster), ("Fox", fox), ("Sunrise", sunrise), ("Moon", moon), ("Lighthouse", lighthouse)]
SCALE = 0.86
HEAD = '<?xml version="1.0" encoding="utf-8"?>\n'
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'

def colors(s):
    return {"M": s[3], "D": s[4], "A": s[5], "B": s[6]}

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

def main():
    for f in os.listdir(f"{RES}/drawable"):
        if re.fullmatch(r"ic_(fg|bg)[\d_]*\.xml", f):
            os.remove(f"{RES}/drawable/{f}")
    n = len(SCHEMES)
    for j, s in enumerate(SCHEMES):
        write(f"{RES}/drawable/ic_bg{j}.xml", HEAD + f'<shape {NS}>\n    <gradient android:angle="270" android:startColor="{s[1]}" android:endColor="{s[2]}" />\n</shape>\n')
    aliases = []
    for i, (_, shapes) in enumerate(PICTURES):
        for j, s in enumerate(SCHEMES):
            k = i * n + j
            name = "ic_launcher" + (str(k) if k else "")
            write(f"{RES}/drawable/ic_fg{k}.xml", vector(shapes(), s))
            write(f"{RES}/mipmap-anydpi-v26/{name}.xml", HEAD + f'<adaptive-icon {NS}>\n    <background android:drawable="@drawable/ic_bg{j}" />\n    <foreground android:drawable="@drawable/ic_fg{k}" />\n</adaptive-icon>\n')
            aliases.append(f'''        <activity-alias
            android:name=".Icon{k}"
            android:targetActivity=".MainActivity"
            android:icon="@mipmap/{name}"
            android:enabled="{"true" if k == 0 else "false"}"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity-alias>
''')
    path = "app/src/main/AndroidManifest.xml"
    text = open(path).read()
    block = re.compile(r"[ \t]*<activity-alias\b.*?</activity-alias>\n\n?", re.S)
    first = block.search(text).start()
    text = block.sub("", text)
    write(path, text[:first] + "\n".join(aliases) + "\n" + text[first:])
    rows = ",\n".join("        " + ", ".join("R.mipmap.ic_launcher" + (str(i * n + j) if i * n + j else "") for j in range(n)) for i in range(len(PICTURES)))
    write("app/src/main/java/com/fatherman/calendaralarm/AppIcons.kt", f'''package com.fatherman.calendaralarm

/** Written by tools/make_icons.py. Icon number = picture x number of colors + color. */
object IconList {{
    val pictures = listOf({", ".join(f'"{a}"' for a, _ in PICTURES)})
    val colors = listOf({", ".join(f'"{s[0]}"' for s in SCHEMES)})
    val images = intArrayOf(
{rows}
    )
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
