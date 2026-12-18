"""Zene launcher ikon generátor.

Egy forrásból készül:
  * adaptive ikon vektoros foreground/background (API 26+),
  * PNG (webp) fallback a régebbi Androidokhoz.

A látvány: mély indigó -> ibolya -> magenta átmenet, bal felső lágy fénnyel,
középen öt kapszula alakú equalizer-sáv. A jel a biztonságos zónában marad,
ezért egyetlen launcher maszk sem vágja le.
"""

import os
import numpy as np
from PIL import Image, ImageDraw

OUT_RES = "app/src/main/res"

# ---- geometria (108x108 viewportban) ----
CENTER = 54.0
BAR_W = 6.0
BAR_GAP = 5.0
HEIGHTS = (16.0, 30.0, 46.0, 30.0, 16.0)

COL_TOP = (0x15, 0x0C, 0x2E)
COL_MID = (0x5B, 0x21, 0xB6)
COL_ACC = (0xA2, 0x1C, 0xAF)
COL_BOT = (0xF4, 0x3F, 0x5E)

STOPS = (
    (0.00, COL_TOP),
    (0.34, COL_MID),
    (0.68, COL_ACC),
    (1.00, COL_BOT),
)


def bar_xs():
    total = len(HEIGHTS) * BAR_W + (len(HEIGHTS) - 1) * BAR_GAP
    left = CENTER - total / 2
    return [left + i * (BAR_W + BAR_GAP) for i in range(len(HEIGHTS))]


def capsule_path(x, height):
    """Kapszula (teljesen lekerekített sáv) pathData a VectorDrawable-höz.

    A sáv szélessége 2r, ezért a két vég félkör: felül két negyed ív,
    alul kettő, köztük egyenes szakasz.
    """
    r = BAR_W / 2
    top = CENTER - height / 2
    straight = height - 2 * r
    return (
        f"M{x:.2f},{top + r:.2f}"
        f"a{r:.2f},{r:.2f} 0 0 1 {r:.2f},{-r:.2f}"
        f"a{r:.2f},{r:.2f} 0 0 1 {r:.2f},{r:.2f}"
        f"v{straight:.2f}"
        f"a{r:.2f},{r:.2f} 0 0 1 {-r:.2f},{r:.2f}"
        f"a{r:.2f},{r:.2f} 0 0 1 {-r:.2f},{-r:.2f}z"
    )


def write_vector_foreground(path, monochrome=False):
    lines = []
    for x, h in zip(bar_xs(), HEIGHTS):
        if monochrome:
            lines.append(
                '        <path\n'
                '            android:fillColor="#FFFFFFFF"\n'
                f'            android:pathData="{capsule_path(x, h)}" />'
            )
            continue
        lines.append(
            '        <path\n'
            f'            android:pathData="{capsule_path(x, h)}">\n'
            '            <aapt:attr name="android:fillColor">\n'
            '                <gradient\n'
            '                    android:type="linear"\n'
            f'                    android:startX="{CENTER}" android:startY="{CENTER - 24}"\n'
            f'                    android:endX="{CENTER}" android:endY="{CENTER + 24}">\n'
            '                    <item android:color="#FFFFFFFF" android:offset="0.0" />\n'
            '                    <item android:color="#FFE4D6FF" android:offset="1.0" />\n'
            '                </gradient>\n'
            '            </aapt:attr>\n'
            '        </path>'
        )
    body = "\n".join(lines)
    aapt_ns = (
        ''
        if monochrome
        else '    xmlns:aapt="http://schemas.android.com/aapt"\n'
    )
    xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        f'{aapt_ns}'
        '    android:width="108dp"\n'
        '    android:height="108dp"\n'
        '    android:viewportWidth="108"\n'
        '    android:viewportHeight="108">\n'
        f'{body}\n'
        '</vector>\n'
    )
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(xml)


def write_vector_background(path):
    xml = """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

    <path android:pathData="M0,0h108v108H0z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="0"
                android:startY="0"
                android:endX="108"
                android:endY="108">
                <item android:color="#FF150C2E" android:offset="0.0" />
                <item android:color="#FF5B21B6" android:offset="0.34" />
                <item android:color="#FFA21CAF" android:offset="0.68" />
                <item android:color="#FFF43F5E" android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>

    <path android:pathData="M0,0h108v108H0z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="radial"
                android:centerX="22"
                android:centerY="14"
                android:gradientRadius="52">
                <item android:color="#1FFFFFFF" android:offset="0.0" />
                <item android:color="#00FFFFFF" android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>

    <path android:pathData="M0,74h108v34H0z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="54"
                android:startY="74"
                android:endX="54"
                android:endY="108">
                <item android:color="#00000000" android:offset="0.0" />
                <item android:color="#33000000" android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
"""
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(xml)


# ---- PNG fallback ----
def gradient_rgb(size):
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    tx = xx / max(size - 1, 1)
    ty = yy / max(size - 1, 1)
    t = np.clip(tx * 0.42 + ty * 0.58, 0.0, 1.0)

    cols = np.array([c for _, c in STOPS], dtype=np.float32)
    offsets = np.array([o for o, _ in STOPS], dtype=np.float32)

    col = np.empty((size, size, 3), dtype=np.float32)
    for c in range(3):
        col[..., c] = np.interp(t, offsets, cols[:, c])

    dx = (xx * 108.0 / size - 22) / 52
    dy = (yy * 108.0 / size - 14) / 52
    d = np.clip(np.sqrt(dx * dx + dy * dy), 0.0, 1.0)
    col = col + (255.0 - col) * ((1.0 - d) * 0.12)[..., None]

    # alsó sötétítés, hogy a jel kiemelkedjen
    shade = np.clip((ty - 0.68) / 0.32, 0, 1) * 0.20
    col = col * (1.0 - shade[..., None])

    return Image.fromarray(np.clip(col, 0, 255).astype(np.uint8), "RGB")


def render_png(size, round_icon, ss=4):
    S = size * ss
    unit = S / 108.0

    base = gradient_rgb(S).convert("RGBA")

    mask = Image.new("L", (S, S), 0)
    md = ImageDraw.Draw(mask)
    if round_icon:
        md.ellipse([0, 0, S - 1, S - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * 0.225), fill=255)

    canvas = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    canvas.paste(base, (0, 0), mask)

    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    for x, h in zip(bar_xs(), HEIGHTS):
        left = x * unit
        top = (CENTER - h / 2) * unit
        w = BAR_W * unit
        hh = h * unit
        ld.rounded_rectangle([left, top, left + w, top + hh], radius=w / 2, fill=(255, 255, 255, 255))

    canvas = Image.alpha_composite(canvas, layer)
    return canvas.resize((size, size), Image.LANCZOS)


def main():
    drawable = os.path.join(OUT_RES, "drawable")
    write_vector_background(os.path.join(drawable, "ic_launcher_background.xml"))
    write_vector_foreground(os.path.join(drawable, "ic_launcher_foreground.xml"))
    write_vector_foreground(os.path.join(drawable, "ic_launcher_monochrome.xml"), monochrome=True)

    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for dpi, px in densities.items():
        folder = os.path.join(OUT_RES, "mipmap-" + dpi)
        os.makedirs(folder, exist_ok=True)
        for name, rnd in (("ic_launcher", False), ("ic_launcher_round", True)):
            target = os.path.join(folder, name + ".webp")
            render_png(px, rnd).save(target, "WEBP", lossless=True, quality=100, method=6)
            print("ok", target)

    tmp = "C:/Users/User/AppData/Local/Temp/opencode"
    render_png(432, False).save(os.path.join(tmp, "icon_preview.png"))
    render_png(432, True).save(os.path.join(tmp, "icon_preview_round.png"))

    # előnézet a körbevágott (launcher) nézetről is
    big = render_png(432, False, ss=2)
    circle = Image.new("L", (432, 432), 0)
    ImageDraw.Draw(circle).ellipse([0, 0, 431, 431], fill=255)
    rounded = Image.new("L", (432, 432), 0)
    ImageDraw.Draw(rounded).rounded_rectangle([0, 0, 431, 431], radius=104, fill=255)
    out = Image.new("RGBA", (900, 432), (18, 16, 24, 255))
    clipped = Image.new("RGBA", (432, 432), (18, 16, 24, 255))
    clipped.paste(big, (0, 0), circle)
    out.paste(clipped, (10, 0))
    clipped2 = Image.new("RGBA", (432, 432), (18, 16, 24, 255))
    clipped2.paste(big, (0, 0), rounded)
    out.paste(clipped2, (458, 0))
    out.save(os.path.join(tmp, "icon_mask_preview.png"))


if __name__ == "__main__":
    main()
