"""Render VoiceBoard's legacy launcher PNGs (Android 7.x, no adaptive icons).

Uses the same geometry as app/src/voiceboard/res/drawable/ic_launcher_foreground.xml
(108-unit adaptive canvas; the visible area is the centre 72 units).
    python tools/voiceboard/render_icon_pngs.py
"""
import math
import pathlib

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "app" / "src" / "voiceboard" / "res"
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
INK, IVORY, CORAL = (0, 0, 0, 255), (44, 44, 46, 255), (198, 244, 50, 255)  # black, graphite face, lime edge
MIC = (198, 244, 50, 255)  # lime
SS = 8  # supersampling


def render(size: int, round_mask: bool) -> Image.Image:
    big = size * SS
    k = big / 72.0  # 72 visible units -> image

    def p(x, y):  # adaptive canvas units -> pixels (visible area starts at 18)
        return ((x - 18) * k, (y - 18) * k)

    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # background shape
    if round_mask:
        d.ellipse([0, 0, big - 1, big - 1], fill=INK)
    else:
        d.rounded_rectangle([0, 0, big - 1, big - 1], radius=big * 0.18, fill=INK)
    # scale the key a bit down for legacy icons so it doesn't touch the edges
    def q(x, y):
        cx, cy = 54, 55
        s = 0.86
        return p(cx + (x - cx) * s, cy + (y - cy) * s)

    def rect(x0, y0, x1, y1, r, fill):
        a, b = q(x0, y0), q(x1, y1)
        d.rounded_rectangle([a[0], a[1], b[0], b[1]], radius=r * k * 0.86, fill=fill)

    rect(26, 30, 82, 86, 14, CORAL)
    rect(26, 24, 82, 80, 14, IVORY)
    # mic capsule
    a, b = q(48, 36), q(60, 56)
    d.rounded_rectangle([a[0], a[1], b[0], b[1]], radius=6 * k * 0.86, fill=MIC)
    w = 3.5 * k * 0.86
    # holder arc (lower half of circle centre (54,50) r 11)
    pts = [q(54 + 11 * math.cos(math.radians(t)), 50 + 11 * math.sin(math.radians(t))) for t in range(0, 181, 3)]
    d.line(pts, fill=MIC, width=round(w), joint="curve")
    for x, y in (pts[0], pts[-1]):
        d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=MIC)
    for (x0, y0), (x1, y1) in ((q(54, 61), q(54, 67)), (q(48.5, 67), q(59.5, 67))):
        d.line([x0, y0, x1, y1], fill=MIC, width=round(w))
        for x, y in ((x0, y0), (x1, y1)):
            d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=MIC)
    return img.resize((size, size), Image.LANCZOS)


def main() -> None:
    for density, size in SIZES.items():
        folder = OUT / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        render(size, False).save(folder / "ic_launcher.png", optimize=True)
        render(size, True).save(folder / "ic_launcher_round.png", optimize=True)
    preview = render(512, False)
    preview.save(ROOT / "art" / "voiceboard_icon_512.png")
    print("rendered", ", ".join(SIZES))


if __name__ == "__main__":
    main()
