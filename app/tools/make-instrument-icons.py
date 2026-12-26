#!/usr/bin/env python3
"""Generates the tuner's Guitar and Cello segmented-toggle icons as transparent RGBA PNGs.

Inspired by the "1. Segmented Outlines" tuner switch design:
- Guitar: symmetrical 3+3 headstock outline with rounded tuning pegs, 6 tuning posts, nut, and neck lines.
- Cello: symmetrical full cello outline with scroll/pegbox, pegs, neck/fingerboard, upper/C/lower bouts,
  f-holes, bridge, tailpiece, and endpin.

Three states per instrument:
- selected: dark linework drawn over the selected lavender (primaryContainer) pill fill.
- active:   bright light linework for hover/press/focus states.
- inactive: muted grey-lavender linework for the unselected resting state.

Usage: python3 tools/make-instrument-icons.py [--preview <path>]
Output: shared/ui/src/commonMain/composeResources/drawable/ic_instrument_{guitar,cello}_{selected,active,inactive}.png
"""
import math
import os
import sys
from PIL import Image, ImageDraw

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.join(SCRIPT_DIR, "..", "shared", "ui", "src", "commonMain", "composeResources", "drawable")

# Render at high resolution then downsample with Lanczos for crisp antialiased strokes.
GRID = 24.0
CANVAS_PX = 1024
OUT_PX = 192
SCALE = CANVAS_PX / GRID

# Stroke widths in 24-unit grid coordinates.
STROKE_MAIN = 0.95
STROKE_FINE = 0.72

# Tembra palette colors (RGB).
COLORS = {
    "selected": (0x1B, 0x16, 0x2B, 255),  # crisp dark linework on lavender primaryContainer
    "active": (0xE4, 0xE1, 0xE6, 255),    # onSurface: bright outline for hover/press/focus
    "inactive": (0x8F, 0x8A, 0x9E, 255),  # muted outline for unselected resting state
}


def px(pt):
    return (pt[0] * SCALE, pt[1] * SCALE)


def cubic_bezier(p0, p1, p2, p3, steps=40):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = (mt ** 3) * p0[0] + 3 * (mt ** 2) * t * p1[0] + 3 * mt * (t ** 2) * p2[0] + (t ** 3) * p3[0]
        y = (mt ** 3) * p0[1] + 3 * (mt ** 2) * t * p1[1] + 3 * mt * (t ** 2) * p2[1] + (t ** 3) * p3[1]
        pts.append((x, y))
    return pts


def quad_bezier(p0, p1, p2, steps=28):
    pts = []
    for i in range(steps + 1):
        t = i / steps
        mt = 1.0 - t
        x = (mt ** 2) * p0[0] + 2 * mt * t * p1[0] + (t ** 2) * p2[0]
        y = (mt ** 2) * p0[1] + 2 * mt * t * p1[1] + (t ** 2) * p2[1]
        pts.append((x, y))
    return pts


def mirror_x(pts, cx=12.0):
    return [(2 * cx - x, y) for (x, y) in pts]


def stroke_polyline(draw, pts, color, width_units, closed=False):
    width_px = max(1, round(width_units * SCALE))
    if len(pts) < 2:
        return
    p_px = [px(p) for p in pts]
    if closed:
        p_px.append(p_px[0])
    draw.line(p_px, fill=color, width=width_px, joint="curve")
    # Round endcaps and smooth joins.
    r = width_px / 2.0
    for (x, y) in p_px:
        draw.ellipse((x - r, y - r, x + r, y + r), fill=color)


def stroke_circle(draw, cx, cy, r_units, color, width_units):
    width_px = max(1, round(width_units * SCALE))
    x, y = px((cx, cy))
    r = r_units * SCALE
    draw.ellipse((x - r - width_px / 2, y - r - width_px / 2, x + r + width_px / 2, y + r + width_px / 2),
                 outline=color, width=width_px)


def stroke_rounded_rect(draw, x0, y0, x1, y1, radius_units, color, width_units):
    width_px = max(1, round(width_units * SCALE))
    ax, ay = px((x0, y0))
    bx, by = px((x1, y1))
    r = radius_units * SCALE
    draw.rounded_rectangle((ax, ay, bx, by), radius=r, outline=color, width=width_px)


def draw_guitar_headstock(draw, color):
    cx = 12.0
    # Outer symmetrical headstock contour (classic 3+3 silhouette)
    # Right side from top center to neck bottom:
    top_right = cubic_bezier((cx, 2.75), (13.6, 2.55), (15.1, 2.55), (16.15, 3.0), 32)
    flare_right = cubic_bezier((16.15, 3.0), (16.75, 3.3), (16.8, 4.15), (16.45, 5.15), 24)
    side_right = cubic_bezier((16.45, 5.15), (15.85, 7.6), (15.6, 10.6), (15.35, 13.7), 28)
    shoulder_right = cubic_bezier((15.35, 13.7), (15.2, 14.95), (14.55, 15.65), (14.05, 16.55), 24)
    neck_right = [(14.05, 16.55), (14.05, 21.3)]

    right_half = top_right + flare_right[1:] + side_right[1:] + shoulder_right[1:] + neck_right[1:]
    left_half = list(reversed(mirror_x(right_half, cx)))
    stroke_polyline(draw, left_half + right_half[1:], color, STROKE_MAIN, closed=False)

    # Nut line across top of neck + subtle vertical neck edge detail (clean at small sizes)
    stroke_polyline(draw, [(9.95, 16.75), (14.05, 16.75)], color, STROKE_FINE)
    stroke_polyline(draw, [(9.95, 18.25), (14.05, 18.25)], color, STROKE_FINE * 0.85)

    # 3+3 tuning pegs (left and right) and circular tuning posts
    peg_rows = [
        (5.55, 16.20, 14.05),   # top row: (y, edge_x_right, post_x_right)
        (9.10, 15.80, 13.88),   # middle row
        (12.65, 15.42, 13.70),  # bottom row
    ]
    for y, edge_r, post_r in peg_rows:
        for side in (-1, 1):
            ex = cx + side * (edge_r - cx)
            px_post = cx + side * (post_r - cx)
            # Peg post circle on face of headstock
            stroke_circle(draw, px_post, y, 0.48, color, STROKE_FINE)
            # Short stem connecting headstock edge to tuning paddle
            stem_end = ex + side * 1.1
            stroke_polyline(draw, [(ex, y), (stem_end, y)], color, STROKE_FINE)
            # Tuning key paddle (rounded button)
            btn_x0 = stem_end if side == 1 else stem_end - 1.75
            btn_x1 = stem_end + 1.75 if side == 1 else stem_end
            stroke_rounded_rect(draw, btn_x0, y - 0.96, btn_x1, y + 0.96, 0.48, color, STROKE_FINE)


def draw_cello(draw, color):
    cx = 12.0

    # Scroll & pegbox at top
    stroke_rounded_rect(draw, 11.05, 1.9, 12.95, 3.25, 0.6, color, STROKE_FINE)
    stroke_polyline(draw, [(11.2, 3.25), (11.2, 5.25)], color, STROKE_FINE)
    stroke_polyline(draw, [(12.8, 3.25), (12.8, 5.25)], color, STROKE_FINE)

    # Four tuning pegs (2 left, 2 right)
    for y, dx in [(3.75, 1.35), (4.65, 1.25)]:
        stroke_polyline(draw, [(11.2, y), (cx - dx - 0.55, y)], color, STROKE_FINE)
        stroke_circle(draw, cx - dx - 0.78, y, 0.25, color, STROKE_FINE * 0.9)
        stroke_polyline(draw, [(12.8, y), (cx + dx + 0.55, y)], color, STROKE_FINE)
        stroke_circle(draw, cx + dx + 0.78, y, 0.25, color, STROKE_FINE * 0.9)

    # Neck and fingerboard descending down center
    stroke_polyline(draw, [(11.35, 5.25), (11.05, 13.75), (12.95, 13.75), (12.65, 5.25)], color, STROKE_FINE)

    # Right half of classic cello body outline:
    upper_bout = cubic_bezier((12.7, 9.0), (14.55, 8.95), (16.0, 9.75), (15.9, 11.45), 32)
    upper_to_c = cubic_bezier((15.9, 11.45), (15.85, 12.4), (15.45, 13.0), (14.75, 13.2), 24)
    c_bout = cubic_bezier((14.75, 13.2), (13.85, 13.55), (13.85, 15.15), (15.0, 15.6), 28)
    lower_bout = cubic_bezier((15.0, 15.6), (16.6, 16.1), (16.95, 18.05), (16.3, 19.7), 32)
    bottom_curve = cubic_bezier((16.3, 19.7), (15.6, 21.15), (13.8, 21.55), (cx, 21.55), 32)

    right_body = upper_bout + upper_to_c[1:] + c_bout[1:] + lower_bout[1:] + bottom_curve[1:]
    left_body = list(reversed(mirror_x(right_body, cx)))
    stroke_polyline(draw, left_body + right_body[1:], color, STROKE_MAIN, closed=False)

    # Bridge (horizontal slightly arched line between C-bouts)
    bridge = quad_bezier((10.85, 16.15), (cx, 15.75), (13.15, 16.15), 16)
    stroke_polyline(draw, bridge, color, STROKE_FINE)

    # Tailpiece (tapered shape below bridge)
    tail = [(11.2, 17.5), (12.8, 17.5), (12.4, 20.45), (11.6, 20.45)]
    stroke_polyline(draw, tail, color, STROKE_FINE, closed=True)
    # Tailgut + short endpin
    stroke_polyline(draw, [(cx, 20.45), (cx, 22.45)], color, STROKE_FINE)

    # Symmetrical f-holes flanking the bridge
    for side in (-1, 1):
        fh = cubic_bezier(
            (cx + side * 2.35, 14.35),
            (cx + side * 1.75, 15.15),
            (cx + side * 2.85, 16.7),
            (cx + side * 2.15, 17.55),
            24,
        )
        stroke_polyline(draw, fh, color, 0.55)


def render_icon(kind, state):
    img = Image.new("RGBA", (CANVAS_PX, CANVAS_PX), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    color = COLORS[state]
    if kind == "guitar":
        draw_guitar_headstock(draw, color)
    elif kind == "cello":
        draw_cello(draw, color)
    else:
        raise ValueError(kind)
    return img.resize((OUT_PX, OUT_PX), Image.Resampling.LANCZOS)


def save_preview(images, path):
    """Creates a dark-themed preview sheet matching the top section of the reference image."""
    w, h = 960, 320
    sheet = Image.new("RGBA", (w, h), (0x1B, 0x1F, 0x2B, 255))
    draw = ImageDraw.Draw(sheet)

    # Draw outer pill matching "1. Segmented Outlines"
    pill_box = (60, 70, 900, 250)
    draw.rounded_rectangle(pill_box, radius=90, fill=(0x15, 0x18, 0x22, 255), outline=(0x5E, 0x62, 0x73, 255), width=3)
    # Active left-half border highlight
    draw.rounded_rectangle((60, 70, 480, 250), radius=90, outline=(0xA7, 0x8B, 0xFA, 255), width=3)
    # Mask interior overlap of left border
    draw.rectangle((150, 73, 484, 247), fill=(0x15, 0x18, 0x22, 255))
    draw.line((150, 70, 480, 70), fill=(0xA7, 0x8B, 0xFA, 255), width=3)
    draw.line((150, 250, 480, 250), fill=(0xA7, 0x8B, 0xFA, 255), width=3)

    # Center vertical divider
    draw.line((480, 108, 480, 212), fill=(0x49, 0x45, 0x52, 255), width=2)

    slots = [
        ("guitar", "selected", 76, 86, 254, 234, (0xA7, 0x8B, 0xFA, 255)),
        ("guitar", "inactive", 286, 86, 464, 234, None),
        ("cello", "inactive", 496, 86, 674, 234, None),
        ("cello", "active", 706, 86, 884, 234, (0x3D, 0x44, 0x54, 255)),
    ]
    icon_sz = 122
    for kind, state, x0, y0, x1, y1, bg in slots:
        if bg is not None:
            draw.rounded_rectangle((x0, y0, x1, y1), radius=74, fill=bg)
        icon = images[(kind, state)].resize((icon_sz, icon_sz), Image.Resampling.LANCZOS)
        ix = (x0 + x1 - icon_sz) // 2
        iy = (y0 + y1 - icon_sz) // 2
        sheet.alpha_composite(icon, (ix, iy))

    os.makedirs(os.path.dirname(path), exist_ok=True)
    sheet.save(path)


def main(argv):
    preview_path = None
    if len(argv) == 2 and argv[0] == "--preview":
        preview_path = argv[1]
    elif argv:
        raise SystemExit("usage: make-instrument-icons.py [--preview <path>]")

    os.makedirs(OUT_DIR, exist_ok=True)
    images = {}
    for kind in ("guitar", "cello"):
        for state in ("selected", "active", "inactive"):
            img = render_icon(kind, state)
            images[(kind, state)] = img
            out_path = os.path.join(OUT_DIR, f"ic_instrument_{kind}_{state}.png")
            img.save(out_path, optimize=True)
            print("wrote " + os.path.relpath(out_path, os.path.join(SCRIPT_DIR, "..")))

    if preview_path:
        save_preview(images, preview_path)
        print("wrote preview " + preview_path)


if __name__ == "__main__":
    main(sys.argv[1:])
