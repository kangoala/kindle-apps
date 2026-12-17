"""Erzeugt das Hintergrundbild mit Höhenstufen (Relief) für die Spielkarte.
Höhendaten: freie Terrain-Kacheln (Terrarium-Format, Mapzen/AWS Open Data), Zoom 8.
Aufruf: python3 gen_relief.py <ausgabe.jpg> [breite]
Projektion wie gen_map.py: x = (lon-MINLON)*KX, y = (MAXLAT-lat)*KY."""
import io, math, os, sys, urllib.request
import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(__file__))
MINLON, MAXLON, MINLAT, MAXLAT = 5.55, 15.6, 47.2, 55.1
LAT0 = 51.2
KX = math.cos(math.radians(LAT0)) * 111.3
KY = 111.3
W_KM, H_KM = (MAXLON - MINLON) * KX, (MAXLAT - MINLAT) * KY
Z = 8
OUT_W = int(sys.argv[2]) if len(sys.argv) > 2 else 1300
OUT_H = round(OUT_W * H_KM / W_KM)

def tx(lon): return (lon + 180) / 360 * 2 ** Z
def ty(lat):
    r = math.radians(lat)
    return (1 - math.log(math.tan(r) + 1 / math.cos(r)) / math.pi) / 2 * 2 ** Z

x0, x1 = int(tx(MINLON)), int(tx(MAXLON))
y0, y1 = int(ty(MAXLAT)), int(ty(MINLAT))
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
        h = a[..., 0] * 256 + a[..., 1] + a[..., 2] / 256 - 32768
        mosaic[(Y - y0) * 256:(Y - y0 + 1) * 256, (X - x0) * 256:(X - x0 + 1) * 256] = h

# Jedes Ausgabepixel -> Länge/Breite -> Kachelpixel (bilinear)
xs = (np.arange(OUT_W) + 0.5) / OUT_W * W_KM
ys = (np.arange(OUT_H) + 0.5) / OUT_H * H_KM
lon = MINLON + xs / KX
lat = MAXLAT - ys / KY
px = (np.array([tx(v) for v in lon]) - x0) * 256 - 0.5
py = (np.array([ty(v) for v in lat]) - y0) * 256 - 0.5
PX, PY = np.meshgrid(px, py)
ix, iy = np.floor(PX).astype(int), np.floor(PY).astype(int)
fx, fy = PX - ix, PY - iy
ix = np.clip(ix, 0, mosaic.shape[1] - 2); iy = np.clip(iy, 0, mosaic.shape[0] - 2)
elev = (mosaic[iy, ix] * (1 - fx) * (1 - fy) + mosaic[iy, ix + 1] * fx * (1 - fy)
        + mosaic[iy + 1, ix] * (1 - fx) * fy + mosaic[iy + 1, ix + 1] * fx * fy)

# Höhenstufen-Farben (eigene Farbskala)
stops = [(0, (86, 150, 78)), (60, (112, 170, 88)), (150, (150, 190, 100)), (280, (214, 212, 118)),
         (420, (236, 200, 96)), (650, (226, 160, 72)), (950, (200, 118, 58)), (1400, (160, 92, 56)),
         (2100, (128, 84, 70)), (3000, (235, 230, 225))]
hv = np.array([s[0] for s in stops], np.float32)
rgb = np.zeros((OUT_H, OUT_W, 3), np.float32)
for c in range(3):
    rgb[..., c] = np.interp(elev, hv, np.array([s[1][c] for s in stops], np.float32))

# Schummerung (Licht von Nordwesten)
km_px = W_KM / OUT_W * 1000
gy, gx = np.gradient(elev, km_px)
slope = np.arctan(np.hypot(gx, gy) * 2.2)
aspect = np.arctan2(-gx, gy)
az, alt = math.radians(315), math.radians(45)
shade = np.sin(alt) * np.cos(slope) + np.cos(alt) * np.sin(slope) * np.cos(az - aspect - math.pi / 2)
shade = np.clip(shade, 0, 1)
rgb *= (0.62 + 0.55 * shade)[..., None]

# Meer (Wasser unter 0 m; Polder hinter Deichen bleiben Land, wenn nur knapp darunter)
sea = elev < -3
depth = np.clip(-elev / 60, 0, 1)[..., None]
seac = np.array([168, 210, 232], np.float32) * (1 - depth) + np.array([110, 170, 214], np.float32) * depth
rgb = np.where(sea[..., None], seac, rgb)

# Nachbarländer etwas blasser, damit Deutschland hervorsticht
from PIL import ImageDraw
border = None
try:
    src = open(os.path.join(os.path.dirname(__file__), "gen_map.py"), encoding="utf-8").read()
    start = src.index("BORDER = ["); end = src.index("]", src.index("(8.6,54.91)]") - 1) + 1
    border = eval(src[start + len("BORDER = "):end])
except Exception as ex:
    print("Grenze nicht gefunden:", ex)
if border:
    m = Image.new("L", (OUT_W, OUT_H), 0)
    ImageDraw.Draw(m).polygon([((lo - MINLON) * KX / W_KM * OUT_W, (MAXLAT - la) * KY / H_KM * OUT_H) for lo, la in border], fill=255)
    inside = np.asarray(m, np.float32)[..., None] / 255
    pale = rgb * 0.55 + np.array([236, 232, 220], np.float32) * 0.45
    rgb = np.where(sea[..., None], rgb, rgb * inside + pale * (1 - inside))

Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8)).save(sys.argv[1], quality=86)
print("gespeichert", sys.argv[1], OUT_W, "x", OUT_H)
