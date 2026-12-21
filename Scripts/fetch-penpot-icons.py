#!/usr/bin/env python3
"""Fetch the Penpot UI icons the app uses and write them as tintable vector drawables
(app/src/main/res/drawable/ic_<name>.xml).

The same set as the iOS app (penpot-ios/Scripts/fetch-penpot-icons.sh). Penpot's icons are
stroke-outline SVGs (mostly on a 16x16 grid) that rely on external CSS (`fill:none;
stroke:currentColor`); rendered as-is they'd fill solid black, and several are inconsistent
(missing stroke, hardcoded colors, odd grids). Each one is normalized like on iOS: baked
strokes and fills stripped, then a solid black 1.33 stroke with round caps and joins, which
Compose's `Icon(tint = …)` recolors. The icons Penpot lacks are drawn in its style in
Scripts/penpot-icons-extra/ and are used as they are.

Only the Python standard library. Usage: ./Scripts/fetch-penpot-icons.py (idempotent).
"""
import os
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET

REPO_RAW = "https://raw.githubusercontent.com/penpot/penpot/develop/frontend/resources/images/icons"
HERE = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.join(HERE, "..", "app", "src", "main", "res", "drawable")
EXTRA_DIR = os.path.join(HERE, "penpot-icons-extra")
STROKE_WIDTH = "1.33"
SVG_NS = "{http://www.w3.org/2000/svg}"

# drawable name : penpot source name (the drawable becomes ic_<name>)
ICONS = [
    "add", "delete", "folder", "user", "lock", "document", "clipboard", "text", "library",
    "comments", "tick", "msg-warning", "expand", "open-link", "help", "img", "pin", "board",
    "arrow-left", "menu", "view-as-icons", "view-as-list", "history", "clock", "curve",
    "search", "code", "download", "filter", "at", "play", "share", "exit", "arrow-down",
    "arrow-right", "close", "files", "reload", "boards-thumbnail", "component", "swatches",
    "text-palette", "tokens",
    "shown", "hide",  # a password field's eye: show what was typed, hide it again
    "remove",  # remove a row (Inspect's exports)
    # The Inspect mode's layer list: Penpot's shape icons (`util/shape_icon.cljs`).
    "flex-horizontal", "flex-vertical", "flex-grid", "variant", "component-copy", "rectangle",
    "ellipse", "path", "mask", "group", "boolean-difference", "boolean-exclude",
    "boolean-intersection", "boolean-union",
    "grid",  # board layout grids and guides ("Show guides")
]

# Drawn for the app in Penpot's style (16x16, 1.33 stroke, round caps), already final.
EXTRA_ICONS = [
    "bell", "key", "contrast", "camera", "users", "send", "pin-off", "comment-add",
    "layout-template", "library-off", "filter-active",
    "download-circle", "cloud-off",  # "Available Offline" and no connection
    "keyboard",  # Settings: the keyboard shortcuts
    "star",  # Favorites
    "printer",  # Print
    "info-i",  # Penpot's own `info` is an exclamation mark, which reads as a warning
]

STYLE_ATTRS = ("fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin")


def number(value):
    return float(value) if value not in (None, "") else 0.0


def fmt(value):
    text = f"{value:.4f}".rstrip("0").rstrip(".")
    return text if text not in ("-0", "") else "0"


def path_data(element):
    tag = element.tag.replace(SVG_NS, "")
    if tag == "path":
        return element.get("d")
    if tag == "circle" or tag == "ellipse":
        cx, cy = number(element.get("cx")), number(element.get("cy"))
        rx = number(element.get("r") or element.get("rx"))
        ry = number(element.get("r") or element.get("ry"))
        return (f"M{fmt(cx - rx)},{fmt(cy)}a{fmt(rx)},{fmt(ry)} 0 1,0 {fmt(2 * rx)},0"
                f"a{fmt(rx)},{fmt(ry)} 0 1,0 {fmt(-2 * rx)},0Z")
    if tag == "rect":
        x, y = number(element.get("x")), number(element.get("y"))
        w, h = number(element.get("width")), number(element.get("height"))
        rx = number(element.get("rx") or element.get("ry"))
        ry = number(element.get("ry") or element.get("rx"))
        if rx <= 0:
            return f"M{fmt(x)},{fmt(y)}h{fmt(w)}v{fmt(h)}h{fmt(-w)}Z"
        return (f"M{fmt(x + rx)},{fmt(y)}h{fmt(w - 2 * rx)}a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(rx)},{fmt(ry)}"
                f"v{fmt(h - 2 * ry)}a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(-rx)},{fmt(ry)}"
                f"h{fmt(-(w - 2 * rx))}a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(-rx)},{fmt(-ry)}"
                f"v{fmt(-(h - 2 * ry))}a{fmt(rx)},{fmt(ry)} 0 0,1 {fmt(rx)},{fmt(-ry)}Z")
    if tag in ("line", "polyline", "polygon"):
        if tag == "line":
            points = [(element.get("x1"), element.get("y1")), (element.get("x2"), element.get("y2"))]
        else:
            values = re.split(r"[\s,]+", element.get("points", "").strip())
            points = list(zip(values[0::2], values[1::2]))
        d = "M" + " L".join(f"{fmt(number(px))},{fmt(number(py))}" for px, py in points)
        return d + ("Z" if tag == "polygon" else "")
    return None


NUMBER = re.compile(r"[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?")
ARGUMENTS = {"m": 2, "l": 2, "h": 1, "v": 1, "c": 6, "s": 4, "q": 4, "t": 2, "a": 7, "z": 0}


def normalize_path(d):
    """Path data with every number apart. SVG lets an arc's two flags run together with
    what follows (`a5 5 0 01-.6 2.5`: the flags 0 and 1, then -.6); Android's path parser
    reads `01` as one number, and the arc and all after it come out wrong."""
    out, command, index, i = [], None, 0, 0
    while i < len(d):
        c = d[i]
        if c.isalpha() and c not in "eE":
            command, index = c, 0
            out.append(c)
            i += 1
        elif c in " ,\t\r\n":
            i += 1
        elif command in ("a", "A") and index % 7 in (3, 4):
            out.append(c)  # a flag: always a single 0 or 1
            index += 1
            i += 1
        else:
            match = NUMBER.match(d, i)
            if not match:
                raise ValueError(f"unreadable path data at {i}: {d[i:i + 20]!r}")
            out.append(match.group())
            index += 1
            i = match.end()
    text = ""
    for token in out:
        if token.isalpha():
            text += token
        else:
            text += ("" if not text or text[-1].isalpha() else " ") + token
    return text


def style_of(element, inherited):
    style = dict(inherited)
    for attr in STYLE_ATTRS:
        if element.get(attr) is not None:
            style[attr] = element.get(attr)
    for declaration in (element.get("style") or "").split(";"):
        if ":" in declaration:
            key, value = (part.strip() for part in declaration.split(":", 1))
            if key in STYLE_ATTRS:
                style[key] = value
    return style


def color(value):
    if value in (None, "none", "transparent"):
        return None
    if value == "currentColor":
        return "#FF000000"
    match = re.fullmatch(r"#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})", value)
    if not match:
        return "#FF000000"
    hex_value = match.group(1)
    if len(hex_value) == 3:
        hex_value = "".join(c * 2 for c in hex_value)
    return "#FF" + hex_value.upper()


def collect(element, inherited, out):
    style = style_of(element, inherited)
    d = path_data(element)
    if d:
        out.append((d, style))
    for child in element:
        collect(child, style, out)


def vector_drawable(svg_text, normalize):
    if normalize:
        # Drop baked presentation attributes anywhere (and in inline styles), then stroke
        # everything solid black, as the iOS script does.
        for attr in STYLE_ATTRS:
            svg_text = re.sub(rf'\s{attr}="[^"]*"', "", svg_text)
        svg_text = re.sub(r'\sstyle="[^"]*"', "", svg_text)
    root = ET.fromstring(svg_text)
    base = {"fill": "#000000", "stroke": "none", "stroke-width": "1",
            "stroke-linecap": "butt", "stroke-linejoin": "miter"}
    if normalize:
        base = {"fill": "none", "stroke": "#000000", "stroke-width": STROKE_WIDTH,
                "stroke-linecap": "round", "stroke-linejoin": "round"}
    vx, vy, vw, vh = (float(v) for v in re.split(r"[\s,]+", root.get("viewBox", "0 0 16 16").strip()))
    paths = []
    style = style_of(root, base) if not normalize else base
    for child in root:
        collect(child, style, paths)

    lines = [
        '<?xml version="1.0" encoding="utf-8"?>',
        "<!-- Generated by Scripts/fetch-penpot-icons.py. Do not edit. -->",
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        f'    android:width="{fmt(vw)}dp"',
        f'    android:height="{fmt(vh)}dp"',
        f'    android:viewportWidth="{fmt(vw)}"',
        f'    android:viewportHeight="{fmt(vh)}">',
    ]
    indent = "    "
    if vx or vy:
        lines.append(f'    <group android:translateX="{fmt(-vx)}" android:translateY="{fmt(-vy)}">')
        indent = "        "
    for d, s in paths:
        attrs = [f'android:pathData="{normalize_path(d)}"']
        fill = color(s.get("fill"))
        stroke = color(s.get("stroke"))
        attrs.append(f'android:fillColor="{fill or "#00000000"}"')
        if stroke:
            attrs += [
                f'android:strokeColor="{stroke}"',
                f'android:strokeWidth="{s.get("stroke-width", "1")}"',
                f'android:strokeLineCap="{s.get("stroke-linecap", "butt")}"',
                f'android:strokeLineJoin="{s.get("stroke-linejoin", "miter")}"',
            ]
        lines.append(f"{indent}<path\n{indent}    " + f"\n{indent}    ".join(attrs) + " />")
    if vx or vy:
        lines.append("    </group>")
    lines.append("</vector>")
    return "\n".join(lines) + "\n"


def write(name, xml):
    path = os.path.join(OUT_DIR, f"ic_{name.replace('-', '_')}.xml")
    with open(path, "w") as f:
        f.write(xml)


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    for old in os.listdir(OUT_DIR):
        if old.startswith("ic_") and old.endswith(".xml"):
            with open(os.path.join(OUT_DIR, old)) as f:
                if "Generated by Scripts/fetch-penpot-icons.py" in f.read():
                    os.remove(os.path.join(OUT_DIR, old))
    for name in ICONS:
        with urllib.request.urlopen(f"{REPO_RAW}/{name}.svg", timeout=30) as response:
            svg = response.read().decode("utf-8")
        write(name, vector_drawable(svg, normalize=True))
        print(f"  ✓ ic_{name.replace('-', '_')}  (from {name}.svg)")
    for name in EXTRA_ICONS:
        with open(os.path.join(EXTRA_DIR, f"{name}.svg")) as f:
            write(name, vector_drawable(f.read(), normalize=False))
        print(f"  ✓ ic_{name.replace('-', '_')}  (drawn, penpot-icons-extra/{name}.svg)")
    print(f"Done → {os.path.normpath(OUT_DIR)}")


if __name__ == "__main__":
    sys.exit(main())
