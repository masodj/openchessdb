#!/usr/bin/env python3
"""Turns the SVG drawings of the chess pieces into the text file the application reads.

    python3 tools/pieces/convert.py

reads tools/pieces/cburnett/Chess_<piece><colour>t45.svg and writes
openchessdb-ui/src/main/resources/cz/technecium/openchessdb/ui/pieces.txt. The application draws that file
with plain Java 2D, so it needs no SVG library. Only what these drawings use is understood:
groups, paths and circles, fill and stroke properties, and the transforms translate and matrix.

Format of the result: a line "piece <w|b><P|N|B|R|Q|K>" starts a piece; each following line is
one shape: fill, stroke, stroke width, line cap, line join, fill rule, and then the outline as
M x y / L x y / C x1 y1 x2 y2 x y / Z in the 45 x 45 units of the drawings.
"""
import math
import os
import re
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
SOURCE = os.path.join(HERE, "cburnett")
TARGET = os.path.join(HERE, "..", "..", "openchessdb-ui", "src", "main", "resources", "cz", "technecium", "openchessdb", "ui",
                      "pieces.txt")
PROPERTIES = ("fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "fill-rule")
DEFAULTS = {"fill": "#000000", "stroke": "none", "stroke-width": "1", "stroke-linecap": "butt",
            "stroke-linejoin": "miter", "fill-rule": "nonzero"}
IDENTITY = (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)


def multiply(m, n):
    """The transform that applies n first and m after it."""
    a, b, c, d, e, f = m
    g, h, i, j, k, l = n
    return (a * g + c * h, b * g + d * h, a * i + c * j, b * i + d * j, a * k + c * l + e, b * k + d * l + f)


def transform_of(text):
    m = IDENTITY
    for name, args in re.findall(r"(\w+)\s*\(([^)]*)\)", text or ""):
        v = [float(x) for x in re.split(r"[\s,]+", args.strip())]
        if name == "translate":
            m = multiply(m, (1, 0, 0, 1, v[0], v[1] if len(v) > 1 else 0))
        elif name == "matrix":
            m = multiply(m, tuple(v))
        else:
            raise ValueError("transform not understood: " + name)
    return m


def colour(value):
    value = value.strip().lower()
    if value == "none":
        return value
    if re.fullmatch(r"#[0-9a-f]{3}", value):
        value = "#" + "".join(ch * 2 for ch in value[1:])
    if not re.fullmatch(r"#[0-9a-f]{6}", value):
        raise ValueError("colour not understood: " + value)
    return value


def arc(x0, y0, rx, ry, rotation, large, sweep, x, y):
    """An elliptical arc as cubic curves: a list of (x1, y1, x2, y2, x, y)."""
    if rx == 0 or ry == 0 or (x0 == x and y0 == y):
        return [(x0, y0, x, y, x, y)]
    phi = math.radians(rotation)
    cos, sin = math.cos(phi), math.sin(phi)
    dx, dy = (x0 - x) / 2, (y0 - y) / 2
    x1, y1 = cos * dx + sin * dy, -sin * dx + cos * dy
    rx, ry = abs(rx), abs(ry)
    scale = x1 * x1 / (rx * rx) + y1 * y1 / (ry * ry)
    if scale > 1:
        rx, ry = rx * math.sqrt(scale), ry * math.sqrt(scale)
    num = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1
    den = rx * rx * y1 * y1 + ry * ry * x1 * x1
    k = math.sqrt(max(0, num / den)) * (-1 if large == sweep else 1)
    cx1, cy1 = k * rx * y1 / ry, -k * ry * x1 / rx
    cx, cy = cos * cx1 - sin * cy1 + (x0 + x) / 2, sin * cx1 + cos * cy1 + (y0 + y) / 2

    def angle(ux, uy, vx, vy):
        a = math.atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        return a

    start = angle(1, 0, (x1 - cx1) / rx, (y1 - cy1) / ry)
    delta = angle((x1 - cx1) / rx, (y1 - cy1) / ry, (-x1 - cx1) / rx, (-y1 - cy1) / ry)
    if not sweep and delta > 0:
        delta -= 2 * math.pi
    elif sweep and delta < 0:
        delta += 2 * math.pi
    pieces = max(1, math.ceil(abs(delta) / (math.pi / 2) - 1e-9))
    step = delta / pieces
    t = 4 / 3 * math.tan(step / 4)
    curves = []
    for i in range(pieces):
        a1, a2 = start + i * step, start + (i + 1) * step

        def point(a, da):
            px, py = rx * (math.cos(a) - da * math.sin(a)), ry * (math.sin(a) + da * math.cos(a))
            return cos * px - sin * py + cx, sin * px + cos * py + cy

        curves.append(point(a1, t) + point(a2, -t) + point(a2, 0))
    return curves


def outline(d):
    """A path's d attribute as absolute commands: ('M', x, y), ('L', x, y), ('C', ...six...), ('Z',)."""
    tokens = re.findall(r"[MmLlHhVvCcSsAaZz]|[-+]?(?:\d*\.\d+|\d+\.?)(?:[eE][-+]?\d+)?", d)
    out, i = [], 0
    x = y = sx = sy = 0.0
    last_control = None
    command = None

    def number():
        nonlocal i
        i += 1
        return float(tokens[i - 1])

    while i < len(tokens):
        if re.fullmatch(r"[A-Za-z]", tokens[i]):
            command = tokens[i]
            i += 1
        elif command in "Mm":  # further pairs after a move are lines
            command = "L" if command == "M" else "l"
        relative = command.islower()
        c = command.upper()
        control = None
        if c == "Z":
            out.append(("Z",))
            x, y = sx, sy
        elif c == "M":
            nx, ny = number(), number()
            x, y = (x + nx, y + ny) if relative else (nx, ny)
            sx, sy = x, y
            out.append(("M", x, y))
        elif c in "LHV":
            nx = number() if c in "LH" else None
            ny = number() if c in "LV" else None
            x = x if nx is None else (x + nx if relative else nx)
            y = y if ny is None else (y + ny if relative else ny)
            out.append(("L", x, y))
        elif c in "CS":
            if c == "C":
                x1, y1 = number(), number()
                if relative:
                    x1, y1 = x + x1, y + y1
            else:  # the first control point mirrors the previous curve's second one
                x1, y1 = (2 * x - last_control[0], 2 * y - last_control[1]) if last_control else (x, y)
            x2, y2, nx, ny = number(), number(), number(), number()
            if relative:
                x2, y2, nx, ny = x + x2, y + y2, x + nx, y + ny
            out.append(("C", x1, y1, x2, y2, nx, ny))
            control = (x2, y2)
            x, y = nx, ny
        elif c == "A":
            rx, ry, rotation, large, sweep, nx, ny = (number() for _ in range(7))
            if relative:
                nx, ny = x + nx, y + ny
            for curve in arc(x, y, rx, ry, rotation, large != 0, sweep != 0, nx, ny):
                out.append(("C",) + curve)
            x, y = nx, ny
        else:
            raise ValueError("path command not understood: " + command)
        last_control = control
    return out


def circle(cx, cy, r):
    k = 0.5522847498 * r
    return [("M", cx + r, cy),
            ("C", cx + r, cy + k, cx + k, cy + r, cx, cy + r), ("C", cx - k, cy + r, cx - r, cy + k, cx - r, cy),
            ("C", cx - r, cy - k, cx - k, cy - r, cx, cy - r), ("C", cx + k, cy - r, cx + r, cy - k, cx + r, cy), ("Z",)]


def number(v):
    text = "%.3f" % v
    return text.rstrip("0").rstrip(".") if "." in text else text


def shapes(element, style, matrix, out):
    tag = element.tag.split("}")[-1]
    style = dict(style)
    for name in PROPERTIES:
        if element.get(name) is not None:
            style[name] = element.get(name)
    for declaration in (element.get("style") or "").split(";"):
        if ":" in declaration:
            name, value = declaration.split(":", 1)
            if name.strip() in PROPERTIES:
                style[name.strip()] = value.strip()
            elif name.strip() in ("opacity", "fill-opacity", "stroke-opacity") and float(value) != 1:
                raise ValueError("opacity is not understood")
    matrix = multiply(matrix, transform_of(element.get("transform")))
    if tag in ("svg", "g"):
        for child in element:
            shapes(child, style, matrix, out)
        return
    if tag == "path":
        commands = outline(element.get("d"))
    elif tag == "circle":
        commands = circle(float(element.get("cx")), float(element.get("cy")), float(element.get("r")))
    else:
        raise ValueError("element not understood: " + tag)
    a, b, c, d, e, f = matrix
    words = [colour(style["fill"]), colour(style["stroke"]), number(float(style["stroke-width"])),
             style["stroke-linecap"], style["stroke-linejoin"], style["fill-rule"]]
    for command in commands:
        words.append(command[0])
        for k in range(1, len(command), 2):
            px, py = command[k], command[k + 1]
            words += [number(a * px + c * py + e), number(b * px + d * py + f)]
    out.append(" ".join(words))


def main():
    lines = ["# The chess pieces of Colin M.L. Burnett, generated by tools/pieces/convert.py - do not edit.",
             "# Copyright (c) Colin M.L. Burnett; used under the BSD 3-Clause License, see THIRD-PARTY.md."]
    for colour_letter, file_letter in (("w", "l"), ("b", "d")):
        for piece in "PNBRQK":
            path = os.path.join(SOURCE, "Chess_%s%st45.svg" % (piece.lower(), file_letter))
            root = ET.parse(path).getroot()
            if (root.get("width"), root.get("height")) != ("45", "45"):
                raise ValueError(path + " is not 45 x 45")
            lines.append("piece %s%s" % (colour_letter, piece))
            shapes(root, DEFAULTS, IDENTITY, lines)
    with open(TARGET, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    print("wrote %s: %d lines" % (os.path.normpath(TARGET), len(lines)))


if __name__ == "__main__":
    main()
