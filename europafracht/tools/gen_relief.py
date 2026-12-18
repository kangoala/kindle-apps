"""Erzeugt das Hintergrundbild mit Höhenstufen (Relief) für die Europakarte.
Höhendaten: freie Terrain-Kacheln (Terrarium-Format, Mapzen/AWS Open Data), Zoom 6.
Aufruf: python3 gen_relief.py <ausgabe.jpg> [breite]
Projektion wie MapData.java: x = (lon-LON_MIN)*cos(48,5°), y = LAT_MAX-lat."""
import math, os, sys, urllib.request
import numpy as np
from PIL import Image

LON_MIN, LON_MAX, LAT_MIN, LAT_MAX = -10.6, 24.6, 36.2, 61.0
XS = math.cos(math.radians(48.5))
W, H = (LON_MAX - LON_MIN) * XS, LAT_MAX - LAT_MIN
Z = 6
OUT_W = int(sys.argv[2]) if len(sys.argv) > 2 else 1400
OUT_H = round(OUT_W * H / W)

def tx(lon): return (lon + 180) / 360 * 2 ** Z
def ty(lat):
    r = math.radians(lat)
    return (1 - math.log(math.tan(r) + 1 / math.cos(r)) / math.pi) / 2 * 2 ** Z

x0, x1 = int(tx(LON_MIN)), int(tx(LON_MAX))
y0, y1 = int(ty(LAT_MAX)), int(ty(LAT_MIN))
cache = "/tmp/terrarium"
os.makedirs(cache, exist_ok=True)
mosaic = np.zeros(((y1 - y0 + 1) * 256, (x1 - x0 + 1) * 256), np.float32)
for X in range(x0, x1 + 1):
    for Y in range(y0, y1 + 1):
        f = "%s/%d_%d_%d.png" % (cache, Z, X, Y)
        if not os.path.exists(f):
            data = urllib.request.urlopen("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/%d/%d/%d.png" % (Z, X, Y)).read()
            open(f, "wb").write(data)
        a = np.asarray(Image.open(f).convert("RGB"), np.float32)
        mosaic[(Y - y0) * 256:(Y - y0 + 1) * 256, (X - x0) * 256:(X - x0 + 1) * 256] = a[..., 0] * 256 + a[..., 1] + a[..., 2] / 256 - 32768

lon = LON_MIN + (np.arange(OUT_W) + 0.5) / OUT_W * W / XS
lat = LAT_MAX - (np.arange(OUT_H) + 0.5) / OUT_H * H
px = (np.array([tx(v) for v in lon]) - x0) * 256 - 0.5
py = (np.array([ty(v) for v in lat]) - y0) * 256 - 0.5
PX, PY = np.meshgrid(px, py)
ix, iy = np.floor(PX).astype(int), np.floor(PY).astype(int)
fx, fy = PX - ix, PY - iy
ix = np.clip(ix, 0, mosaic.shape[1] - 2); iy = np.clip(iy, 0, mosaic.shape[0] - 2)
elev = (mosaic[iy, ix] * (1 - fx) * (1 - fy) + mosaic[iy, ix + 1] * fx * (1 - fy)
        + mosaic[iy + 1, ix] * (1 - fx) * fy + mosaic[iy + 1, ix + 1] * fx * fy)

# Höhenstufen-Farben (eigene Farbskala, wie bei der Städtereise)
stops = [(0, (86, 150, 78)), (80, (112, 170, 88)), (200, (150, 190, 100)), (350, (214, 212, 118)),
         (550, (236, 200, 96)), (800, (226, 160, 72)), (1200, (200, 118, 58)), (1800, (160, 92, 56)),
         (2600, (128, 84, 70)), (3600, (235, 230, 225))]
hv = np.array([s[0] for s in stops], np.float32)
rgb = np.zeros((OUT_H, OUT_W, 3), np.float32)
for c in range(3):
    rgb[..., c] = np.interp(elev, hv, np.array([s[1][c] for s in stops], np.float32))

# Schummerung (Licht von Nordwesten)
m_px = H * 111300 / OUT_H
gy, gx = np.gradient(elev, m_px)
slope = np.arctan(np.hypot(gx, gy) * 4.0)
aspect = np.arctan2(-gx, gy)
az, alt = math.radians(315), math.radians(45)
shade = np.clip(np.sin(alt) * np.cos(slope) + np.cos(alt) * np.sin(slope) * np.cos(az - aspect - math.pi / 2), 0, 1)
rgb *= (0.62 + 0.55 * shade)[..., None]

# Meer
sea = elev < -2
depth = np.clip(-elev / 400, 0, 1)[..., None]
seac = np.array([168, 210, 232], np.float32) * (1 - depth) + np.array([110, 165, 210], np.float32) * depth
rgb = np.where(sea[..., None], seac, rgb)
Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8)).save(sys.argv[1], quality=85)
print("gespeichert", sys.argv[1], OUT_W, "x", OUT_H)
