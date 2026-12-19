# One drawing of icon idea 3 ("Box with download badge"), written out as Android adaptive-icon layers and as an SVG preview.
import sys, os
RES = sys.argv[1]; OUT = sys.argv[2]

def rr(x, y, w, h, r):
    return (f"M{x+r},{y} h{w-2*r} a{r},{r} 0 0 1 {r},{r} v{h-2*r} a{r},{r} 0 0 1 -{r},{r} "
            f"h-{w-2*r} a{r},{r} 0 0 1 -{r},-{r} v-{h-2*r} a{r},{r} 0 0 1 {r},-{r} z")
def circ(cx, cy, r):
    return f"M{cx-r},{cy} a{r},{r} 0 1 0 {2*r},0 a{r},{r} 0 1 0 -{2*r},0 z"
def lin(x1, y1, x2, y2, *stops): return ("linear", (x1, y1, x2, y2), stops)
def rad(cx, cy, r, *stops): return ("radial", (cx, cy, r), stops)

# Artwork in a 256 x 256 space (the same as the canvas preview).
CREAM = lin(0, 66, 0, 128, (0, "#FFFFF6EA"), (1, "#FFF1D9BE"))
ROSE = lin(58, 112, 198, 204, (0, "#FFF3C6AE"), (0.55, "#FFDA977B"), (1, "#FFC4765A"))
shapes = [
    # soft shadow under the box (Android icons can't blur, so a fading oval stands in)
    dict(d="M48,212 a80,15 0 1 0 160,0 a80,15 0 1 0 -160,0 z", fill=rad(128, 212, 80, (0, "#8C000000"), (1, "#00000000")), scaleY=(15/80, 212)),
    dict(d="M66,114 L82,84 H174 L190,114 Z", fill="#FFA9674F"),
    dict(d=rr(80, 66, 80, 62, 9), fill=CREAM, rot=(-9, 118, 96)),
    dict(d=circ(98, 82, 6), fill="#FFF2B27F", rot=(-9, 118, 96)),
    dict(d="M88,116 l16,-16 11,10 8,-7 17,13 z", fill="#FFE7C3A2", rot=(-9, 118, 96)),
    dict(d=rr(118, 72, 76, 58, 9), fill=lin(118, 72, 194, 130, (0, "#FFF9AE69"), (1, "#FFE56B28")), rot=(7, 154, 100)),
    dict(d="M150,89 l15,9 -15,9 z", fill="#EBFFFFFF", rot=(7, 154, 100)),
    dict(d=rr(58, 112, 140, 92, 14), fill=ROSE),
    dict(d=rr(58, 112, 140, 92, 14), fill=rad(135, 176, 82, (0, "#8C8E5F55"), (1, "#008E5F55"))),
    dict(d=rr(58, 112, 140, 16, 8), fill=lin(0, 112, 0, 128, (0, "#62FFFFFF"), (1, "#00FFFFFF"))),
    dict(d=circ(128, 164, 22), fill=lin(106, 142, 150, 186, (0, "#FFF9AE69"), (1, "#FFE56B28"))),
    dict(d=circ(128, 164, 22), stroke=("#80FFFFFF", 1.6)),
    dict(d="M128,153 v20 M119.5,165.5 l8.5,8.5 8.5,-8.5", stroke=("#FFFFFFFF", 4)),
]
# Place the 256 space on the 108 dp icon: the artwork sits well inside the 66 dp safe zone, so every launcher shape shows it whole.
S = 0.30; T = 54 - 128 * S

def argb_to_svg(c):  # "#AARRGGBB" -> ("#RRGGBB", alpha)
    return "#" + c[3:], int(c[1:3], 16) / 255

def vd_fill(f, attr="fillColor"):
    if isinstance(f, str): return f' android:{attr}="{f}"', ""
    kind, g, stops = f
    items = "".join(f'<item android:offset="{o}" android:color="{c}"/>' for o, c in stops)
    if kind == "linear":
        head = f'android:type="linear" android:startX="{g[0]}" android:startY="{g[1]}" android:endX="{g[2]}" android:endY="{g[3]}"'
    else:
        head = f'android:type="radial" android:centerX="{g[0]}" android:centerY="{g[1]}" android:gradientRadius="{g[2]}"'
    return "", f'<aapt:attr name="android:{attr}"><gradient {head}>{items}</gradient></aapt:attr>'

def vd_path(s):
    attrs, inner = "", ""
    if "fill" in s:
        a, i = vd_fill(s["fill"]); attrs += a; inner += i
    if "stroke" in s:
        attrs += f' android:strokeColor="{s["stroke"][0]}" android:strokeWidth="{s["stroke"][1]}" android:strokeLineCap="round" android:strokeLineJoin="round"'
    p = f'<path android:pathData="{s["d"]}"{attrs}>{inner}</path>' if inner else f'<path android:pathData="{s["d"]}"{attrs}/>'
    if "rot" in s:
        r, px, py = s["rot"]; p = f'<group android:rotation="{r}" android:pivotX="{px}" android:pivotY="{py}">{p}</group>'
    if "scaleY" in s:
        k, py = s["scaleY"]; p = s_path_unscaled(s)  # oval already drawn flat below
    return p

def s_path_unscaled(s):
    a, i = vd_fill(s["fill"])
    return f'<group android:scaleY="{s["scaleY"][0]}" android:pivotY="{s["scaleY"][1]}" android:pivotX="128"><path android:pathData="M48,212 a80,80 0 1 0 160,0 a80,80 0 1 0 -160,0 z"{a}>{i}</path></group>'

HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android" '
        'xmlns:aapt="http://schemas.android.com/aapt" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n')

fg = HEAD + "<!-- Fitch icon: rose-gold box with photo and video cards and a download badge (idea 3). Drawn in a 256 space, scaled into the safe zone. -->\n"
fg += f'<group android:translateX="{T}" android:translateY="{T}" android:scaleX="{S}" android:scaleY="{S}">\n'
fg += "\n".join(vd_path(s) for s in shapes) + "\n</group>\n</vector>\n"

bg = HEAD + ('<!-- Dark charcoal, lit from the top left, like Tally\'s icon. -->\n<path android:pathData="M0,0h108v108h-108z">'
     '<aapt:attr name="android:fillColor"><gradient android:type="radial" android:centerX="38" android:centerY="27" android:gradientRadius="96">'
     '<item android:offset="0" android:color="#FF3D3B3A"/><item android:offset="1" android:color="#FF0E0D0D"/></gradient></aapt:attr></path>\n</vector>\n')

# Themed icon: one colour; the phone tints it. Cards lighter, box solid, the badge ring cut out with its arrow.
mono_box = rr(58, 112, 140, 92, 14) + " " + circ(128, 164, 22)
mono = HEAD + f'<group android:translateX="{T}" android:translateY="{T}" android:scaleX="{S}" android:scaleY="{S}">\n'
mono += f'<path android:pathData="M66,114 L82,84 H174 L190,114 Z" android:fillColor="#99000000"/>\n'
mono += f'<group android:rotation="-9" android:pivotX="118" android:pivotY="96"><path android:pathData="{rr(80,66,80,62,9)}" android:fillColor="#99000000"/></group>\n'
mono += f'<group android:rotation="7" android:pivotX="154" android:pivotY="100"><path android:pathData="{rr(118,72,76,58,9)}" android:fillColor="#CC000000"/></group>\n'
mono += f'<path android:pathData="{mono_box}" android:fillColor="#FF000000" android:fillType="evenOdd"/>\n'
mono += '<path android:pathData="M128,153 v20 M119.5,165.5 l8.5,8.5 8.5,-8.5" android:strokeColor="#FF000000" android:strokeWidth="4" android:strokeLineCap="round" android:strokeLineJoin="round"/>\n'
mono += "</group>\n</vector>\n"

for name, text in [("ic_launcher_foreground.xml", fg), ("ic_launcher_background.xml", bg), ("ic_launcher_monochrome.xml", mono)]:
    open(os.path.join(RES, "drawable", name), "w").write(text)

# ---- SVG preview of the same layers, in the 108 space ----
gid = [0]
def svg_fill(f, defs):
    if isinstance(f, str):
        c, a = argb_to_svg(f); return f'fill="{c}" fill-opacity="{a:.3f}"'
    kind, g, stops = f; gid[0] += 1; i = f"g{gid[0]}"
    st = "".join(f'<stop offset="{o}" stop-color="{argb_to_svg(c)[0]}" stop-opacity="{argb_to_svg(c)[1]:.3f}"/>' for o, c in stops)
    if kind == "linear":
        defs.append(f'<linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="{g[0]}" y1="{g[1]}" x2="{g[2]}" y2="{g[3]}">{st}</linearGradient>')
    else:
        defs.append(f'<radialGradient id="{i}" gradientUnits="userSpaceOnUse" cx="{g[0]}" cy="{g[1]}" r="{g[2]}">{st}</radialGradient>')
    return f'fill="url(#{i})"'

def svg_art():
    defs, out = [], []
    for s in shapes:
        if "scaleY" in s:
            f = svg_fill(s["fill"], defs)
            out.append(f'<g transform="translate(0 212) scale(1 {s["scaleY"][0]}) translate(0 -212)"><path d="M48,212 a80,80 0 1 0 160,0 a80,80 0 1 0 -160,0 z" {f}/></g>'); continue
        a = svg_fill(s["fill"], defs) if "fill" in s else 'fill="none"'
        if "stroke" in s:
            c, al = argb_to_svg(s["stroke"][0]); a += f' stroke="{c}" stroke-opacity="{al:.3f}" stroke-width="{s["stroke"][1]}" stroke-linecap="round" stroke-linejoin="round"'
        p = f'<path d="{s["d"]}" {a}/>'
        if "rot" in s: p = f'<g transform="rotate({s["rot"][0]} {s["rot"][1]} {s["rot"][2]})">{p}</g>'
        out.append(p)
    return "".join(defs), "".join(out)

d, art = svg_art()
masks = {
    "Circle": '<circle cx="54" cy="54" r="36"/>',
    "Squircle": '<path d="M54,18 C84,18 90,24 90,54 C90,84 84,90 54,90 C24,90 18,84 18,54 C18,24 24,18 54,18 Z"/>',
    "Rounded square": '<rect x="18" y="18" width="72" height="72" rx="16"/>',
    "Square": '<rect x="18" y="18" width="72" height="72" rx="3"/>',
    "Teardrop": '<path d="M54,18 H90 V54 A36,36 0 1 1 54,18 Z"/>',
}
cells = ""
for i, (n, m) in enumerate(masks.items()):
    cells += f'''<div class="c"><svg viewBox="18 18 72 72" width="150" height="150"><defs>{d}<radialGradient id="bg{i}" gradientUnits="userSpaceOnUse" cx="38" cy="27" r="96"><stop offset="0" stop-color="#3D3B3A"/><stop offset="1" stop-color="#0E0D0D"/></radialGradient><clipPath id="m{i}">{m}</clipPath></defs>
<g clip-path="url(#m{i})"><rect width="108" height="108" fill="url(#bg{i})"/><g transform="translate({T} {T}) scale({S})">{art}</g></g></svg><b>{n}</b>
<svg viewBox="18 18 72 72" width="48" height="48"><defs><clipPath id="k{i}">{m}</clipPath></defs><g clip-path="url(#k{i})"><rect width="108" height="108" fill="url(#bg{i})"/><g transform="translate({T} {T}) scale({S})">{art}</g></g></svg></div>'''
mono_svg = f'<svg viewBox="18 18 72 72" width="150" height="150"><circle cx="54" cy="54" r="36" fill="#E8DEF8"/><g transform="translate({T} {T}) scale({S})" fill="#4A3B63"><path d="M66,114 L82,84 H174 L190,114 Z" fill-opacity=".6"/><g transform="rotate(-9 118 96)"><path d="{rr(80,66,80,62,9)}" fill-opacity=".6"/></g><g transform="rotate(7 154 100)"><path d="{rr(118,72,76,58,9)}" fill-opacity=".8"/></g><path d="{mono_box}" fill-rule="evenodd"/><path d="M128,153 v20 M119.5,165.5 l8.5,8.5 8.5,-8.5" stroke="#4A3B63" stroke-width="4" stroke-linecap="round" fill="none"/></g></svg><b>Themed (Android 13+)</b>'
html = f'''<!doctype html><html><head><meta charset="utf-8"><style>body{{margin:0;background:#26163a;font-family:system-ui,sans-serif;color:#f4eee8}}
.w{{padding:28px;display:flex;gap:26px;flex-wrap:wrap}}.c{{display:flex;flex-direction:column;align-items:center;gap:10px;font-size:14px}}h1{{margin:0;padding:24px 28px 0;font-size:20px}}</style></head>
<body><h1>Fitch adaptive icon: how each launcher shape shows it (big and home-screen size)</h1><div class="w">{cells}<div class="c">{mono_svg}</div></div></body></html>'''
open(OUT, "w").write(html)
print("ok")
