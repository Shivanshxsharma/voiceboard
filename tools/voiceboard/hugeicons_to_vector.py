"""Vboard's icons: Hugeicons Stroke Rounded (free set, MIT licence, see tools/voiceboard/hugeicons/LICENSE).

1. Extract the icons listed in ICONS from the Iconify JSON of the free set (npm @iconify-json/hugeicons):
       python tools/voiceboard/hugeicons_to_vector.py --extract path/to/package/icons.json
   This stores each one as tools/voiceboard/hugeicons/<name>.svg, so the repo keeps the exact sources.
2. Convert the stored SVGs to Android vector drawables in app/src/voiceboard/res/drawable:
       python tools/voiceboard/hugeicons_to_vector.py

Drawables with a HeliBoard name (ic_settings_*, sym_keyboard_*_rounded, ...) replace HeliBoard's icon of the same
name, because flavor resources win over main. Everything is drawn white and tinted where it is used.
"""
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
SRC = ROOT / "tools" / "voiceboard" / "hugeicons"
OUT = ROOT / "app" / "src" / "voiceboard" / "res" / "drawable"

# drawable name -> Hugeicons name
ICONS = {
    # Vboard's own UI
    "vb_ic_mic": "mic-01",
    "vb_ic_close": "cancel-01",
    "vb_ic_check": "tick-02",
    "vb_ic_undo": "undo-02",
    "vb_ic_raw": "quote-down",
    "vb_ic_visibility": "view",
    "vb_ic_visibility_off": "view-off",
    "vb_ic_paste": "clipboard-paste",
    "vb_ic_open_in_new": "link-square-02",
    "vb_ic_arrow_drop_down": "arrow-down-01",
    "vb_ic_ok": "checkmark-circle-02",
    "vb_ic_error": "cancel-circle",
    "vb_ic_search": "search-01",
    "vb_ic_back": "arrow-left-02",
    "vb_ic_shield": "security-check",
    "vb_ic_theme": "paint-board",
    "vb_ic_gif": "gif-02",
    "vb_ic_grid": "dashboard-square-02",
    "vb_ic_chevron": "arrow-right-01",
    # settings (HeliBoard names)
    "ic_settings_languages": "globe-02",
    "ic_settings_preferences": "sliders-horizontal",
    "ic_settings_appearance": "paint-brush-04",
    "ic_settings_toolbar": "layout-top",
    "ic_settings_correction": "spell-check",
    "ic_settings_gesture": "swipe-up-01",
    "ic_settings_layout": "keyboard",
    "ic_dictionary": "book-02",
    "ic_settings_advanced": "wrench-01",
    "ic_settings_about": "information-circle",
    "ic_settings_about_github": "github",
    # keyboard toolbar, rounded icon style (HeliBoard names)
    "sym_keyboard_clipboard_rounded": "task-01",
    "sym_keyboard_settings_rounded": "settings-01",
    "sym_keyboard_smiley_rounded": "smile",
    "sym_keyboard_voice_rounded": "mic-01",
    "ic_undo_rounded": "arrow-turn-backward",
    "ic_redo_rounded": "arrow-turn-forward",
    "sym_keyboard_copy_rounded": "copy-01",
    "sym_keyboard_cut_rounded": "scissor",
    "sym_keyboard_paste_rounded": "clipboard-paste",
    "ic_select_rounded": "text-selection",
    "ic_select_all_rounded": "select-01",
    "sym_keyboard_start_onehanded_rounded": "smart-phone-01",
    "ic_autocorrect_rounded": "text-check",
    "sym_keyboard_clear_clipboard_rounded": "clipboard-x",
    "ic_close_rounded": "cancel-01",
    "ic_drag_indicator": "drag-drop",
}

NUM = re.compile(r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")
PARAMS = {"m": 2, "l": 2, "h": 1, "v": 1, "c": 6, "s": 4, "q": 4, "t": 2, "a": 7, "z": 0}
STYLE = ("fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "fill-rule", "opacity")


def normalise_path(d: str) -> str:
    """Re-tokenise an SVG path with explicit separators (Android's parser mis-reads compact arc flags)."""
    out, i, cmd = [], 0, None
    while i < len(d):
        ch = d[i]
        if ch.isspace() or ch == ",":
            i += 1
            continue
        if ch.isalpha():
            cmd = ch
            out.append(ch)
            i += 1
            continue
        n = PARAMS[cmd.lower()]
        values = []
        while len(values) < n:
            while i < len(d) and (d[i].isspace() or d[i] == ","):
                i += 1
            if cmd.lower() == "a" and len(values) in (3, 4):  # arc flags: a single 0 or 1
                values.append(d[i])
                i += 1
                continue
            m = NUM.match(d, i)
            if not m:
                raise ValueError(f"bad path near {d[i:i + 12]!r}")
            values.append(m.group(0))
            i = m.end()
        out.append(" ".join(values))
        if cmd in "mM":
            cmd = "l" if cmd == "m" else "L"  # further pairs after a moveto are linetos
    return " ".join(out)


def shape_to_path(tag: str, a: dict) -> str:
    f = lambda k, default=0.0: float(a.get(k, default))
    if tag == "path":
        return normalise_path(a["d"])
    if tag in ("circle", "ellipse"):
        cx, cy = f("cx"), f("cy")
        rx = f("r") if tag == "circle" else f("rx")
        ry = f("r") if tag == "circle" else f("ry")
        return f"M {cx - rx:g} {cy:g} a {rx:g} {ry:g} 0 1 0 {2 * rx:g} 0 a {rx:g} {ry:g} 0 1 0 {-2 * rx:g} 0"
    if tag == "rect":
        x, y, w, h = f("x"), f("y"), f("width"), f("height")
        rx = f("rx", a.get("ry", 0))
        if rx == 0:
            return f"M {x:g} {y:g} h {w:g} v {h:g} h {-w:g} Z"
        return (f"M {x + rx:g} {y:g} h {w - 2 * rx:g} a {rx:g} {rx:g} 0 0 1 {rx:g} {rx:g} v {h - 2 * rx:g} "
                f"a {rx:g} {rx:g} 0 0 1 {-rx:g} {rx:g} h {-(w - 2 * rx):g} a {rx:g} {rx:g} 0 0 1 {-rx:g} {-rx:g} "
                f"v {-(h - 2 * rx):g} a {rx:g} {rx:g} 0 0 1 {rx:g} {-rx:g} Z")
    if tag == "line":
        return f"M {a['x1']} {a['y1']} L {a['x2']} {a['y2']}"
    if tag in ("polyline", "polygon"):
        pts = NUM.findall(a["points"])
        pairs = [f"{pts[k]} {pts[k + 1]}" for k in range(0, len(pts), 2)]
        return "M " + " L ".join(pairs) + (" Z" if tag == "polygon" else "")
    raise ValueError(f"unsupported element {tag}")


def walk(el, inherited: dict, out: list) -> None:
    style = dict(inherited)
    style.update({k: v for k, v in el.attrib.items() if k in STYLE})
    tag = el.tag.split("}")[-1]
    if tag in ("g", "svg"):
        for child in el:
            walk(child, style, out)
        return
    path = shape_to_path(tag, el.attrib)
    attrs = [f'android:pathData="{path}"']
    if style.get("fill", "black") not in ("none", "transparent"):
        attrs.append('android:fillColor="#FFFFFFFF"')
        if style.get("fill-rule") == "evenodd":
            attrs.append('android:fillType="evenOdd"')
    if style.get("stroke", "none") != "none":
        attrs += ['android:strokeColor="#FFFFFFFF"',
                  f'android:strokeWidth="{style.get("stroke-width", "1")}"']
        cap, join = style.get("stroke-linecap"), style.get("stroke-linejoin")
        if cap in ("round", "square"):
            attrs.append(f'android:strokeLineCap="{cap}"')
        if join in ("round", "bevel"):
            attrs.append(f'android:strokeLineJoin="{join}"')
    if "opacity" in style:
        attrs.append(f'android:fillAlpha="{style["opacity"]}"')
        attrs.append(f'android:strokeAlpha="{style["opacity"]}"')
    out.append("    <path\n        " + "\n        ".join(attrs) + " />")


def convert(drawable: str, name: str) -> None:
    root = ET.parse(SRC / f"{name}.svg").getroot()
    paths: list = []
    walk(root, {}, paths)
    xml = ('<?xml version="1.0" encoding="utf-8"?>\n'
           f'<!-- Hugeicons "{name}" (MIT licence, tools/voiceboard/hugeicons/LICENSE). '
           'Generated by tools/voiceboard/hugeicons_to_vector.py -->\n'
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
           '    android:width="24dp"\n    android:height="24dp"\n'
           '    android:viewportWidth="24"\n    android:viewportHeight="24">\n'
           + "\n".join(paths) + "\n</vector>\n")
    (OUT / f"{drawable}.xml").write_text(xml, encoding="utf-8", newline="\n")


def extract(icons_json: pathlib.Path) -> None:
    data = json.loads(icons_json.read_text(encoding="utf-8"))
    w, h = data.get("width", 24), data.get("height", 24)
    SRC.mkdir(exist_ok=True)
    for name in sorted(set(ICONS.values())):
        body = data["icons"][name]["body"]
        svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}">{body}</svg>\n'
        (SRC / f"{name}.svg").write_text(svg, encoding="utf-8", newline="\n")
    print(f"extracted {len(set(ICONS.values()))} icons to {SRC.relative_to(ROOT)}")


def main() -> None:
    if len(sys.argv) == 3 and sys.argv[1] == "--extract":
        extract(pathlib.Path(sys.argv[2]))
    for drawable, name in ICONS.items():
        convert(drawable, name)
    print(f"wrote {len(ICONS)} drawables to {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
