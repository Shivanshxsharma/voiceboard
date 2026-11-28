"""Render the README hero banner (art/readme/hero.png) from real app screenshots.

    python tools/voiceboard/render_readme_banner.py      (needs Pillow)
"""
import pathlib

from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parents[2]
ART = ROOT / "art" / "readme"
FONT = ROOT / "app" / "src" / "voiceboard" / "res" / "font" / "vb_space_grotesk.ttf"
W, H = 2000, 1000
BLACK, LIME, SNOW, MIST, GRAPHITE = (0, 0, 0), (198, 244, 50), (245, 245, 245), (154, 154, 160), (28, 28, 30)


def font(size: int, weight: int) -> ImageFont.FreeTypeFont:
    f = ImageFont.truetype(str(FONT), size)
    try:
        f.set_variation_by_axes([weight])
    except Exception:
        pass
    return f


def phone(shot: pathlib.Path, width: int) -> Image.Image:
    img = Image.open(shot).convert("RGB")
    h = int(img.height * width / img.width)
    img = img.resize((width, h), Image.LANCZOS)
    bezel = 14
    frame = Image.new("RGBA", (width + 2 * bezel, h + 2 * bezel), (0, 0, 0, 0))
    d = ImageDraw.Draw(frame)
    d.rounded_rectangle([0, 0, frame.width - 1, frame.height - 1], radius=58, fill=(44, 44, 46, 255))
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, width - 1, h - 1], radius=46, fill=255)
    frame.paste(img, (bezel, bezel), mask)
    return frame


def main() -> None:
    canvas = Image.new("RGB", (W, H), BLACK)
    d = ImageDraw.Draw(canvas)

    # logo tile + wordmark
    d.rounded_rectangle([120, 250, 232, 362], radius=30, fill=LIME)
    # a simple mic on the tile
    cx, cy = 176, 300
    d.rounded_rectangle([cx - 14, cy - 34, cx + 14, cy + 10], radius=14, fill=(11, 11, 11))
    d.arc([cx - 26, cy - 22, cx + 26, cy + 30], start=0, end=180, fill=(11, 11, 11), width=7)
    d.line([cx, cy + 30, cx, cy + 44], fill=(11, 11, 11), width=7)
    d.line([cx - 14, cy + 46, cx + 14, cy + 46], fill=(11, 11, 11), width=7)
    d.text((262, 242), "VoiceBoard", font=font(110, 700), fill=SNOW)
    d.text((124, 410), "Speak. It types.", font=font(76, 600), fill=SNOW)
    d.text((124, 500), "Clean, punctuated text from your voice,", font=font(40, 400), fill=MIST)
    d.text((124, 552), "with your own AI keys or fully on-device.", font=font(40, 400), fill=MIST)

    # feature chips
    x, y = 124, 650
    for label in ["On-device Whisper", "Your own API keys", "No tracking"]:
        f = font(30, 500)
        w = d.textlength(label, font=f) + 48
        d.rounded_rectangle([x, y, x + w, y + 58], radius=29, outline=LIME, width=2)
        d.text((x + 24, y + 11), label, font=f, fill=LIME)
        x += w + 16
    d.text((124, 760), "Fork of HeliBoard  ·  GPL-3.0  ·  Android 7.0+", font=font(28, 400), fill=(110, 110, 115))

    # phones, right side
    shots = [("onboarding.png", 1090, 120), ("keyboard.png", 1390, 60), ("themes.png", 1690, 140)]
    for name, px, py in shots:
        ph = phone(ART / name, 300)
        canvas.paste(ph, (px - 20, py), ph)
    canvas.save(ART / "hero.png", optimize=True)
    print("wrote", (ART / "hero.png").relative_to(ROOT))


if __name__ == "__main__":
    main()
