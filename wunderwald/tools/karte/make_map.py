"""Baut aus der Karte des Users das Spielbrett-Bild für die App.

Zeichnet die neuen Wegstücke (Bergpfad, Waldweg, Insel mit zwei Brücken) und die
neuen Bäumchen ein. Die Koordinaten passen zu game/Board.java (Bildgröße 1536 x 1024).
Aufruf: python3 make_map.py  (braucht Pillow)
"""
import math
import os
import random

from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "karte_original.png")
OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "res", "drawable-nodpi", "wald_karte.jpg")

# Neue Wegstücke über Land
NEW_PATHS = [
    [(305, 145), (360, 118), (440, 100), (520, 92), (603, 100)],          # Bergpfad
    [(280, 488), (328, 478), (370, 445), (410, 412), (470, 400), (505, 405)],  # durchs Waldstück
    [(1125, 338), (1170, 290), (1252, 288)],                               # über die Insel
    [(1350, 262), (1390, 255)],                                            # Ufer zum Bäumchen
]
BRIDGES = [[(1102, 400), (1125, 338)], [(1252, 288), (1350, 262)]]
NEW_TREES = [(440, 100), (1265, 176), (1470, 400), (1185, 500), (545, 590), (1170, 290)]
SPRITE_CENTER = (1390, 250)  # vorhandenes Bäumchen mit Lichtung als Vorlage
# Vorhandene Bäume, die nach dem Einzeichnen wieder vor den Weg gelegt werden (Mitte, Halbachsen)
FOREGROUND = [((330, 486), 34, 37), ((1390, 260), 33, 38), ((497, 364), 33, 38)]


def sand_path(img, pts, width):
    """Sandweg mit dunklerem Rand und etwas Körnung."""
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.line(pts, fill=(176, 128, 66, 255), width=width + 8, joint="curve")
    for p in pts:
        r = (width + 8) / 2
        d.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=(176, 128, 66, 255))
    d.line(pts, fill=(244, 196, 110, 255), width=width, joint="curve")
    for p in pts:
        r = width / 2
        d.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=(244, 196, 110, 255))
    rnd = random.Random(4)
    for a, b in zip(pts, pts[1:]):
        L = math.hypot(b[0] - a[0], b[1] - a[1])
        for _ in range(int(L * 1.2)):
            t = rnd.random()
            x = a[0] + (b[0] - a[0]) * t + rnd.uniform(-width / 2.6, width / 2.6)
            y = a[1] + (b[1] - a[1]) * t + rnd.uniform(-width / 2.6, width / 2.6)
            c = rnd.choice([(226, 176, 96, 255), (252, 214, 140, 255), (214, 164, 88, 255)])
            d.ellipse([x - 1.5, y - 1.5, x + 1.5, y + 1.5], fill=c)
    img.alpha_composite(layer)


def bridge(img, a, b):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    dx, dy = b[0] - a[0], b[1] - a[1]
    L = math.hypot(dx, dy)
    nx, ny = -dy / L, dx / L
    half = 17
    # Schatten aufs Wasser
    sh = [(a[0] + nx * half + 4, a[1] + ny * half + 6), (b[0] + nx * half + 4, b[1] + ny * half + 6),
          (b[0] - nx * half + 4, b[1] - ny * half + 6), (a[0] - nx * half + 4, a[1] - ny * half + 6)]
    d.polygon(sh, fill=(10, 30, 50, 110))
    # Bohlen
    k = 0
    step = 8
    while k * step < L:
        t0, t1 = k * step / L, min(1, (k * step + step - 2) / L)
        p0 = (a[0] + dx * t0, a[1] + dy * t0)
        p1 = (a[0] + dx * t1, a[1] + dy * t1)
        col = (150, 98, 52, 255) if k % 2 else (172, 116, 64, 255)
        d.polygon([(p0[0] + nx * half, p0[1] + ny * half), (p1[0] + nx * half, p1[1] + ny * half),
                   (p1[0] - nx * half, p1[1] - ny * half), (p0[0] - nx * half, p0[1] - ny * half)],
                  fill=col, outline=(90, 55, 25, 255))
        k += 1
    # Geländer
    for s in (1, -1):
        d.line([(a[0] + nx * half * s, a[1] + ny * half * s), (b[0] + nx * half * s, b[1] + ny * half * s)],
               fill=(95, 58, 28, 255), width=4)
        for t in (0.0, 0.33, 0.66, 1.0):
            px, py = a[0] + dx * t + nx * half * s, a[1] + dy * t + ny * half * s
            d.ellipse([px - 4, py - 4, px + 4, py + 4], fill=(80, 48, 22, 255))
    img.alpha_composite(layer)


def tree_sprite(src):
    cx, cy = SPRITE_CENTER
    rx, ry = 60, 56
    box = (cx - rx, cy - ry, cx + rx, cy + ry)
    sprite = src.crop(box).convert("RGBA")
    mask = Image.new("L", sprite.size, 0)
    ImageDraw.Draw(mask).ellipse([4, 4, sprite.size[0] - 4, sprite.size[1] - 4], fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(4))
    sprite.putalpha(mask)
    return sprite, (cx - box[0], cy - box[1])


def main():
    src = Image.open(SRC).convert("RGB")
    img = src.convert("RGBA")
    for p in NEW_PATHS:
        sand_path(img, p, 26)
    for a, b in BRIDGES:
        bridge(img, a, b)
    for (cx, cy), rx, ry in FOREGROUND:
        box = (cx - rx - 4, cy - ry - 4, cx + rx + 4, cy + ry + 4)
        piece = src.crop(box).convert("RGBA")
        mask = Image.new("L", piece.size, 0)
        ImageDraw.Draw(mask).ellipse([4, 4, piece.size[0] - 4, piece.size[1] - 4], fill=255)
        piece.putalpha(mask.filter(ImageFilter.GaussianBlur(2)))
        img.alpha_composite(piece, (box[0], box[1]))
    sprite, (ox, oy) = tree_sprite(src)
    for x, y in NEW_TREES:
        img.alpha_composite(sprite, (int(x - ox), int(y - oy - 4)))
    img.convert("RGB").save(OUT, quality=86, optimize=True)
    print("gespeichert:", OUT, os.path.getsize(OUT), "Bytes")


if __name__ == "__main__":
    main()
