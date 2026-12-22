#!/usr/bin/env python3
"""Generates the drum sequencer's eight sound glyphs as Compose vector resources (hand-drawn artwork, not Material
Symbols; feature 014, research R23).

All eight are drawn like the navigation's glyphs (tools/make-nav-glyphs.py): on the Material Symbols 24 x 24 grid in the
weight of Material Symbols Outlined 400, 2-unit strokes with flat ends and round joins, each line its own stroked `<path>`
with a literal white stroke the Icon composable tints. Every centre line stays between 3 and 21, which leaves about
2 units of padding. The kick is seen from the front, the other drums from above their rim, and the cymbals edge-on, all
three on the same stand.

- drum_kick: the bass drum from the front, a ring with the port ring in its middle, on two spurs.
- drum_snare: a wide, shallow drum with two sticks coming down on its head.
- drum_clap: two hands, the nearer one whole with its thumb, the farther one behind it, and three rays above them.
- drum_closed_hat: two cymbals closed on each other (a thin lens) on the stand, the clutch rod above.
- drum_open_hat: the same two cymbals apart, the rod showing between them.
- drum_low_tom: a deep drum with two tension rods, on two legs (a floor tom).
- drum_high_tom: the same drum smaller and shallower, without legs.
- drum_crash: one tilted cymbal on the stand, with three rays above it.

Usage: python3 tools/make-drum-glyphs.py [--preview <dir>]
Output: shared/ui/src/commonMain/composeResources/drawable/ic_drum_{kick,snare,clap,closed_hat,open_hat,low_tom,
high_tom,crash}_24.xml (idempotent: re-running overwrites identically); with --preview, also <dir>/glyphs.svg.json (glyph
name -> a list of SVG path data, to be stroked 2 units wide), <dir>/glyphs.html (a preview sheet at 24, 32 and 96 px) and
<dir>/glyphs.svg (a contact sheet: every glyph at 96, 48, 24 and 20 px on the app's surface and on a sound pad's two
colours, with Material Symbols' grid_view beside them for the weight; a browser's screenshot of it is the PNG).
"""
import json
import math
import os
import re
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.join(SCRIPT_DIR, "..", "shared", "ui", "src", "commonMain", "composeResources", "drawable")
STROKE = 2.0
CENTRE = 12.0
GROUND = 21.0  # the lowest centre line: feet, legs and stands end here

# The contact sheet's colours, from DawColors: canvasLevel0, surfaceLevel1, winePad (a pad at rest), winePadMid (selected).
SHEET_CANVAS, SHEET_SURFACE, SHEET_PAD, SHEET_PAD_SELECTED = "#0F0F12", "#18171C", "#5B2A3D", "#78354E"


def fmt(v):
    s = ("%.2f" % v).rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def pt(p):
    return "%s,%s" % (fmt(p[0]), fmt(p[1]))


def polyline(*points):
    return "M" + "L".join(pt(p) for p in points)


def arc_to(rx, ry, sweep, end):
    """An arc of at most half a turn; `sweep` 1 turns clockwise on screen."""
    return "A%s,%s 0,0 %d,%s %s" % (fmt(rx), fmt(ry), sweep, fmt(end[0]), fmt(end[1]))


def ellipse(cx, cy, rx, ry):
    left, right = (cx - rx, cy), (cx + rx, cy)
    return "M" + pt(left) + arc_to(rx, ry, 1, right) + arc_to(rx, ry, 1, left) + "Z"


def bow_radius(half, rise):
    """The radius of the circle whose arc stands `rise` units off a straight line `half` units long to each side."""
    return (half * half + rise * rise) / (2 * rise)


def bow(start, end, rise, sweep):
    """A circular arc from `start` to `end` that stands `rise` units off the straight line between them."""
    radius = bow_radius(math.hypot(end[0] - start[0], end[1] - start[1]) / 2, rise)
    return "M" + pt(start) + arc_to(radius, radius, sweep, end)


def turned(p, centre, degrees):
    a = math.radians(degrees)
    x, y = p[0] - centre[0], p[1] - centre[1]
    return (centre[0] + x * math.cos(a) - y * math.sin(a), centre[1] + x * math.sin(a) + y * math.cos(a))


def rays(origin, angles, near, far):
    """Short lines pointing away from `origin`, from `near` to `far` units off it; 0 degrees is right, -90 is up."""
    out = []
    for degrees in angles:
        c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
        out.append(polyline((origin[0] + near * c, origin[1] + near * s), (origin[0] + far * c, origin[1] + far * s)))
    return out


# --- drums ---------------------------------------------------------------------------------------------------------

def kick(cy=11.0, radius=8.0, port=2.5, spur=52.0):
    """The spurs leave the ring `spur` degrees below the horizontal and go on, in that direction, to the ground."""
    c, s = math.cos(math.radians(spur)), math.sin(math.radians(spur))
    reach = (GROUND - cy) / s
    out = [ellipse(CENTRE, cy, radius, radius), ellipse(CENTRE, cy, port, port)]
    for side in (-1, 1):
        out.append(polyline((CENTRE + side * radius * c, cy + radius * s), (CENTRE + side * reach * c, GROUND)))
    return out


def shell(cy, rx, ry, depth):
    """A drum seen from above its rim: the head as an ellipse, the two sides and the bottom's front edge."""
    left, right = CENTRE - rx, CENTRE + rx
    return [
        ellipse(CENTRE, cy, rx, ry),
        "M" + pt((left, cy)) + "L" + pt((left, cy + depth)) + arc_to(rx, ry, 0, (right, cy + depth)) + "L" + pt((right, cy)),
    ]


def front_drop(rx, ry, dx):
    """How far below its middle the front of a rim lies, `dx` units to the side of the drum's axis."""
    return ry * math.sqrt(1 - (dx / rx) ** 2)


def tension_rods(cy, rx, ry, depth, dx):
    drop = front_drop(rx, ry, dx)
    return [polyline((CENTRE + side * dx, cy + drop), (CENTRE + side * dx, cy + depth + drop)) for side in (-1, 1)]


def snare(cy=12.0, rx=9.0, ry=3.5, depth=5.5, tail=(4.6, 3.0), tip=(10.3, 10.0)):
    """`tail` and `tip` are the left stick's ends; the right stick mirrors it."""
    sticks = [polyline(tail, tip), polyline((2 * CENTRE - tail[0], tail[1]), (2 * CENTRE - tip[0], tip[1]))]
    return shell(cy, rx, ry, depth) + sticks


def high_tom(cy=9.25, rx=6.5, ry=2.75, depth=5.0, rod=2.75):
    return shell(cy, rx, ry, depth) + tension_rods(cy, rx, ry, depth, rod)


def low_tom(cy=5.75, rx=7.0, ry=2.75, depth=8.5, rod=3.0, leg=5.5, foot=7.5):
    """The legs leave the bottom's front edge `leg` units from the axis and stand `foot` units from it."""
    top = cy + depth + front_drop(rx, ry, leg)
    legs = [polyline((CENTRE + side * leg, top), (CENTRE + side * foot, GROUND)) for side in (-1, 1)]
    return shell(cy, rx, ry, depth) + tension_rods(cy, rx, ry, depth, rod) + legs


# --- cymbals -------------------------------------------------------------------------------------------------------

def stand(top, crown=18.0, spread=5.0):
    """A rod from `top` to the ground and two legs leaving it at `crown`."""
    return [
        polyline((CENTRE, top), (CENTRE, GROUND)),
        polyline((CENTRE - spread, GROUND), (CENTRE, crown), (CENTRE + spread, GROUND)),
    ]


def closed_hat(y=9.5, half=9.0, rise=1.75, clutch=3.0):
    """The two cymbals are one closed outline, so its two points are round joins."""
    left, right, radius = (CENTRE - half, y), (CENTRE + half, y), bow_radius(half, rise)
    lens = "M" + pt(left) + arc_to(radius, radius, 1, right) + arc_to(radius, radius, 1, left) + "Z"
    return [lens, polyline((CENTRE, clutch), (CENTRE, y - rise))] + stand(y + rise)


def open_hat(upper=7.0, lower=12.0, half=9.0, rise=1.75, clutch=3.0):
    return [
        bow((CENTRE - half, upper), (CENTRE + half, upper), rise, 1),
        bow((CENTRE - half, lower), (CENTRE + half, lower), rise, 0),
    ] + stand(clutch)


def crash(y=12.6, half=8.8, rise=2.0, tilt=-20.0, spread=42.0, near=4.6, far=7.8):
    """The cymbal is a bow over a line `half` units to each side of the stand at `y`, turned by `tilt`; the rod begins on
    the bow, and the rays fan around the line that stands square on the bow's middle."""
    middle, radius = (CENTRE, y), bow_radius(half, rise)
    left, right = turned((CENTRE - half, y), middle, tilt), turned((CENTRE + half, y), middle, tilt)
    top, centre = turned((CENTRE, y - rise), middle, tilt), turned((CENTRE, y - rise + radius), middle, tilt)
    rod = centre[1] - math.sqrt(radius ** 2 - (CENTRE - centre[0]) ** 2)
    return [bow(left, right, rise, 1)] + stand(rod) + rays(top, [tilt - 90 + k * spread for k in (-1, 0, 1)], near, far)


# --- clap ----------------------------------------------------------------------------------------------------------

class Stadium:
    """A hand as a stadium: the outline `radius` units around the line from `top` to `bottom`, walked clockwise on
    screen from the left of `top` (round the top, down the right side, round the bottom, up the left side)."""

    def __init__(self, top, bottom, radius):
        self.top, self.bottom, self.radius = top, bottom, radius
        self.heading = math.atan2(bottom[1] - top[1], bottom[0] - top[0])
        straight = math.hypot(bottom[0] - top[0], bottom[1] - top[1])
        self.lengths = [math.pi * radius, straight, math.pi * radius, straight]
        self.total = sum(self.lengths)

    def _on(self, centre, angle):
        return (centre[0] + self.radius * math.cos(angle), centre[1] + self.radius * math.sin(angle))

    def _locate(self, u):
        u %= self.total
        for index, length in enumerate(self.lengths):
            if u <= length or index == 3:
                return index, min(1.0, u / length)
            u -= length

    def point(self, u):
        """The outline's point `u` units along it."""
        index, t = self._locate(u)
        quarter = math.pi / 2
        if index == 0:
            return self._on(self.top, self.heading + quarter + math.pi * t)
        if index == 2:
            return self._on(self.bottom, self.heading + 3 * quarter + math.pi * t)
        start, end = ((self._on(self.top, self.heading + 3 * quarter), self._on(self.bottom, self.heading + 3 * quarter))
                      if index == 1 else
                      (self._on(self.bottom, self.heading + quarter), self._on(self.top, self.heading + quarter)))
        return (start[0] + (end[0] - start[0]) * t, start[1] + (end[1] - start[1]) * t)

    def _path(self, u0, u1):
        """The outline from `u0` to `u1` units along it (less than one turn further), in lines and arcs."""
        turns = math.floor(u0 / self.total) * self.total
        u0, u1 = u0 - turns, u1 - turns
        d = "M" + pt(self.point(u0))
        edge, index = 0.0, 0
        while True:
            edge += self.lengths[index % 4]
            if edge > u0:
                end = self.point(min(edge, u1))
                d += arc_to(self.radius, self.radius, 1, end) if index % 2 == 0 else "L" + pt(end)
                if edge >= u1:
                    return d
            index += 1

    def whole(self):
        return self._path(0.0, self.total) + "Z"

    def distance(self, p):
        """From `p` to the line the stadium is drawn around."""
        ax, ay = self.top
        dx, dy = self.bottom[0] - ax, self.bottom[1] - ay
        t = max(0.0, min(1.0, ((p[0] - ax) * dx + (p[1] - ay) * dy) / (dx * dx + dy * dy)))
        return math.hypot(p[0] - ax - t * dx, p[1] - ay - t * dy)

    def clear_of(self, other, gap, samples=1440):
        """The stretches of this outline that keep `gap` units between its stroke and the stroke of `other`."""
        limit = other.radius + STROKE + gap
        step = self.total / samples

        def shown(u):
            return other.distance(self.point(u)) >= limit

        def edge(hidden, visible):
            for _ in range(48):
                mid = (hidden + visible) / 2
                if shown(mid):
                    visible = mid
                else:
                    hidden = mid
            return visible

        flags = [shown(k * step) for k in range(samples)]
        if all(flags):
            return [self.whole()]
        first = flags.index(False)
        paths, k = [], first + 1
        while k < first + samples:
            if not flags[k % samples]:
                k += 1
                continue
            last = k
            while flags[(last + 1) % samples]:
                last += 1
            paths.append(self._path(edge((k - 1) * step, k * step), edge((last + 1) * step, last * step)))
            k = last + 1
        return paths


def clap(wrist=(15.35, 17.0), lean=20.0, length=5.5, radius=3.0, aside=5.6, ahead=1.0, gap=1.0,
         thumb=(0.35, -50.0, 3.4), burst=(10.65, 11.0), spread=39.3, outer=(5.85, 8.7), middle=(5.2, 8.0)):
    """The nearer hand runs `length` units from `wrist` towards its fingers, leaning `lean` degrees to the left; the
    farther hand is the same shape, `aside` units to its left and `ahead` units further along the fingers, and shows only
    where it keeps `gap` units from the nearer one. The thumb leaves the nearer hand's right side at the fraction
    `thumb[0]` of the way down, at `thumb[1]` degrees, `thumb[2]` units long. The rays point away from `burst`: one
    straight up over `middle` (from, to), one `spread` degrees to each side of it over `outer`."""
    s, c = math.sin(math.radians(lean)), math.cos(math.radians(lean))
    along, left = (-s, -c), (-c, s)

    def moved(p, a, b):
        return (p[0] + a * along[0] + b * left[0], p[1] + a * along[1] + b * left[1])

    near = Stadium(moved(wrist, length, 0), wrist, radius)
    far = Stadium(moved(wrist, length + ahead, aside), moved(wrist, ahead, aside), radius)
    fraction, degrees, reach = thumb
    root = moved(wrist, length * (1 - fraction), -radius)
    tip = (root[0] + reach * math.cos(math.radians(degrees)), root[1] + reach * math.sin(math.radians(degrees)))
    sparks = rays(burst, (-90 - spread, -90 + spread), *outer) + rays(burst, (-90,), *middle)
    return [near.whole()] + far.clear_of(near, gap) + [polyline(root, tip)] + sparks


GLYPHS = [
    ("drum_kick", "kick", kick()),
    ("drum_snare", "snare", snare()),
    ("drum_clap", "clap", clap()),
    ("drum_closed_hat", "closed hat", closed_hat()),
    ("drum_open_hat", "open hat", open_hat()),
    ("drum_low_tom", "low tom", low_tom()),
    ("drum_high_tom", "high tom", high_tom()),
    ("drum_crash", "crash", crash()),
]


def vector_xml(label, paths):
    body = "".join(
        '  <path\n      android:strokeColor="#FFFFFFFF"\n      android:strokeWidth="%s"\n'
        '      android:strokeLineJoin="round"\n      android:pathData="%s"/>\n' % (fmt(STROKE), d)
        for d in paths
    )
    return (
        '<!-- Tembra drum glyph "%s"; generated by tools/make-drum-glyphs.py, do not edit -->\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="24dp"\n'
        '    android:height="24dp"\n'
        '    android:viewportWidth="24"\n'
        '    android:viewportHeight="24">\n'
        "%s</vector>\n" % (label, body)
    )


def svg_paths(paths):
    """Path data in SVG syntax (the vector's commas become spaces) for HTML previews and the design screens."""
    return [d.replace(",", " ") for d in paths]


def material_glyph(name):
    """A fetched Material Symbols glyph as (viewport size, SVG path data), or None when it is not bundled."""
    try:
        with open(os.path.join(OUT_DIR, "ic_%s_24.xml" % name)) as f:
            text = f.read()
    except OSError:
        return None
    viewport = re.search(r'android:viewportWidth="([0-9.]+)"', text)
    paths = re.findall(r'android:pathData="([^"]+)"', text)
    return (float(viewport.group(1)), svg_paths(paths)) if viewport and paths else None


def contact_sheet(data):
    """One SVG with a column per glyph: 96 and 48 px on the surface, then 24 px on the surface, 24 px on a pad at rest and
    20 px on a selected pad, each glyph in its 24-unit box (the dashed square of the largest is the 2-unit padding)."""
    stroked = 'fill="none" stroke="#fff" stroke-width="%s" stroke-linejoin="round"' % fmt(STROKE)
    tiles = [(label, 24.0, stroked, data[name]) for name, label, _ in GLYPHS]
    grid_view = material_glyph("grid_view")
    if grid_view:
        tiles.append(("grid_view (Material)", grid_view[0], 'fill="#fff"', grid_view[1]))
    column, margin = 148, 20
    width, height = margin * 2 + column * len(tiles), 292
    out = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d">' % (width, height, width, height),
        '<rect width="%d" height="%d" fill="%s"/>' % (width, height, SHEET_CANVAS),
    ]

    def glyph(x, y, size, viewport, paint, paths):
        return '<g transform="translate(%s %s) scale(%s)" %s>%s</g>' % (
            fmt(x), fmt(y), fmt(size / viewport), paint, "".join('<path d="%s"/>' % d for d in paths))

    def tile(x, y, w, h, fill):
        return '<rect x="%s" y="%s" width="%s" height="%s" rx="8" fill="%s"/>' % (fmt(x), fmt(y), fmt(w), fmt(h), fill)

    for index, (label, viewport, paint, paths) in enumerate(tiles):
        x = margin + index * column
        out.append(tile(x, 20, 136, 196, SHEET_SURFACE))
        out.append('<rect x="%d" y="48" width="80" height="80" fill="none" stroke="#3A3944" stroke-width="0.5" '
                   'stroke-dasharray="2 2"/>' % (x + 28))
        out.append(glyph(x + 20, 40, 96, viewport, paint, paths))
        out.append(glyph(x + 12, 156, 48, viewport, paint, paths))
        out.append(glyph(x + 96, 168, 24, viewport, paint, paths))
        out.append(tile(x, 224, 64, 40, SHEET_PAD))
        out.append(glyph(x + 20, 232, 24, viewport, paint, paths))
        out.append(tile(x + 72, 224, 64, 40, SHEET_PAD_SELECTED))
        out.append(glyph(x + 94, 234, 20, viewport, paint, paths))
        out.append('<text x="%d" y="282" font-family="Helvetica, Arial, sans-serif" font-size="11" fill="#B9B8C4">%s</text>'
                   % (x, label))
    out.append("</svg>")
    return "\n".join(out) + "\n"


def write_preview(directory):
    os.makedirs(directory, exist_ok=True)
    data = {name: svg_paths(paths) for name, _, paths in GLYPHS}
    with open(os.path.join(directory, "glyphs.svg.json"), "w") as f:
        json.dump(data, f, indent=2)
        f.write("\n")
    tiles = []
    for name, label, _ in GLYPHS:
        inner = "".join('<path d="%s"/>' % d for d in data[name])
        svg = ('<svg viewBox="0 0 24 24" width="%d" height="%d" fill="none" stroke="#fff" stroke-width="2" '
               'stroke-linejoin="round">%s</svg>')
        tiles.append("<figure>%s%s%s<figcaption>%s<br>ic_%s_24</figcaption></figure>"
                     % (svg % (96, 96, inner), svg % (24, 24, inner), svg % (32, 32, inner), label, name))
    html = (
        "<!doctype html><meta charset=utf-8><style>body{margin:16px;background:#222;font:11px sans-serif;color:#ccc;"
        "display:grid;grid-template-columns:repeat(4,200px);gap:12px}figure{margin:0;background:#111114;padding:8px;"
        "display:flex;flex-wrap:wrap;align-items:flex-end;gap:8px}svg{outline:1px dashed #333}figcaption{width:100%%}"
        "</style>%s" % "".join(tiles)
    )
    with open(os.path.join(directory, "glyphs.html"), "w") as f:
        f.write(html)
    with open(os.path.join(directory, "glyphs.svg"), "w") as f:
        f.write(contact_sheet(data))


def main(argv):
    if argv and not (len(argv) == 2 and argv[0] == "--preview"):
        raise SystemExit("usage: make-drum-glyphs.py [--preview <dir>]")
    for name, label, paths in GLYPHS:
        out = os.path.join(OUT_DIR, "ic_%s_24.xml" % name)
        with open(out, "w") as f:
            f.write(vector_xml(label, paths))
        print("wrote " + os.path.relpath(out, os.path.join(SCRIPT_DIR, "..")))
    if argv:
        write_preview(argv[1])


if __name__ == "__main__":
    main(sys.argv[1:])
