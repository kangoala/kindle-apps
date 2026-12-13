"""Erzeugt die Spielkarte (Städte, Strecken, Zwischenfelder) als Java-Datei.
Aufruf: python3 gen_map.py <ausgabe.java> [vorschau.png]
Städte = echte Orte (Breite/Länge). Strecken = Gabriel-Graph + Handkorrekturen."""
import math, sys

REGIONS = ["Nord", "Nordost", "West", "Mitte", "Südwest", "Süd"]
CITIES = [
 # Nord
 ("Flensburg",54.78,9.44,0),("Husum",54.48,9.05,0),("Kiel",54.32,10.13,0),("Neumünster",54.07,9.98,0),
 ("Lübeck",53.87,10.69,0),("Hamburg",53.55,10.00,0),("Cuxhaven",53.86,8.69,0),("Bremerhaven",53.54,8.58,0),
 ("Wilhelmshaven",53.52,8.13,0),("Emden",53.37,7.21,0),("Oldenburg",53.14,8.21,0),("Bremen",53.08,8.80,0),
 ("Lüneburg",53.25,10.41,0),("Celle",52.62,10.08,0),
 # Nordost
 ("Wismar",53.89,11.46,1),("Schwerin",53.63,11.41,1),("Rostock",54.09,12.13,1),("Stralsund",54.31,13.09,1),
 ("Greifswald",54.10,13.38,1),("Neubrandenburg",53.56,13.26,1),("Prenzlau",53.32,13.86,1),("Wittenberge",53.00,11.75,1),
 ("Neuruppin",52.92,12.80,1),("Stendal",52.61,11.86,1),("Magdeburg",52.13,11.63,1),("Brandenburg",52.41,12.53,1),
 ("Berlin",52.52,13.40,1),("Frankfurt/Oder",52.34,14.55,1),("Cottbus",51.76,14.33,1),
 # West
 ("Lingen",52.52,7.32,2),("Osnabrück",52.28,8.05,2),("Münster",51.96,7.63,2),("Bielefeld",52.02,8.53,2),
 ("Paderborn",51.72,8.75,2),("Dortmund",51.51,7.47,2),("Essen",51.46,7.01,2),
 ("Düsseldorf",51.23,6.78,2),("Köln",50.94,6.96,2),("Bonn",50.73,7.10,2),("Aachen",50.78,6.08,2),
 ("Siegen",50.87,8.02,2),("Winterberg",51.19,8.53,2),
 # Mitte
 ("Hannover",52.37,9.73,3),("Braunschweig",52.27,10.52,3),("Goslar",51.91,10.43,3),("Göttingen",51.54,9.93,3),
 ("Kassel",51.31,9.48,3),("Dessau",51.84,12.24,3),("Halle",51.48,11.97,3),("Leipzig",51.34,12.37,3),
 ("Erfurt",50.98,11.03,3),("Jena",50.93,11.59,3),("Zwickau",50.72,12.49,3),("Chemnitz",50.83,12.92,3),
 ("Dresden",51.05,13.74,3),("Görlitz",51.15,14.99,3),
 # Südwest
 ("Gießen",50.58,8.68,4),("Fulda",50.55,9.68,4),("Frankfurt/Main",50.11,8.68,4),("Mainz",50.00,8.27,4),
 ("Koblenz",50.36,7.59,4),("Trier",49.75,6.64,4),("Saarbrücken",49.24,6.99,4),("Kaiserslautern",49.44,7.77,4),
 ("Mannheim",49.49,8.47,4),("Heilbronn",49.14,9.22,4),("Karlsruhe",49.01,8.40,4),("Stuttgart",48.78,9.18,4),
 ("Ulm",48.40,9.99,4),("Freiburg",47.99,7.84,4),("Villingen",48.06,8.46,4),("Konstanz",47.66,9.18,4),
 # Süd
 ("Würzburg",49.79,9.93,5),("Bamberg",49.89,10.89,5),("Hof",50.31,11.92,5),("Bayreuth",49.95,11.58,5),
 ("Nürnberg",49.45,11.08,5),("Weiden",49.68,12.16,5),("Regensburg",49.01,12.10,5),("Ingolstadt",48.77,11.43,5),
 ("Passau",48.57,13.43,5),("Landshut",48.54,12.15,5),("Augsburg",48.37,10.90,5),("München",48.14,11.58,5),
 ("Kempten",47.73,10.31,5),("Garmisch-Partenkirchen",47.49,11.10,5),("Rosenheim",47.86,12.12,5),("Berchtesgaden",47.63,13.00,5),
]
AIRPORTS = ["Hamburg","Berlin","Köln","Frankfurt/Main","München","Stuttgart","Hannover","Leipzig","Nürnberg","Dresden","Bremen","Düsseldorf"]

BORDER = [(8.6,54.91),(9.4,54.83),(9.95,54.78),(10.03,54.55),(10.25,54.42),(10.75,54.31),(11.08,54.42),(11.0,54.1),
 (10.88,53.97),(11.5,54.03),(12.1,54.18),(12.5,54.45),(13.0,54.44),(13.12,54.62),(13.4,54.68),(13.7,54.55),(13.6,54.25),
 (14.0,54.1),(14.25,53.92),(14.42,53.3),(14.15,52.85),(14.6,52.57),(14.55,52.0),(14.75,51.6),(15.03,51.25),(14.83,50.87),
 (14.3,51.05),(13.6,50.72),(13.0,50.5),(12.5,50.4),(12.1,50.3),(12.3,50.1),(12.5,49.75),(13.0,49.3),(13.6,48.95),(13.83,48.77),
 (13.45,48.57),(13.0,48.3),(12.85,48.2),(12.75,47.95),(13.0,47.8),(13.05,47.5),(12.7,47.68),(12.2,47.6),(11.6,47.58),(11.1,47.4),
 (10.5,47.55),(10.2,47.29),(9.75,47.55),(9.2,47.66),(8.6,47.65),(8.2,47.6),(7.6,47.58),(7.55,47.9),(7.6,48.3),(7.8,48.6),
 (8.2,48.97),(7.6,49.07),(7.0,49.15),(6.73,49.17),(6.36,49.46),(6.5,49.8),(6.13,50.13),(6.4,50.32),(6.0,50.75),(5.87,51.05),
 (6.2,51.35),(5.95,51.8),(6.75,51.9),(7.05,52.25),(6.7,52.5),(7.07,52.65),(7.2,53.0),(7.2,53.3),(7.0,53.45),(7.0,53.6),
 (7.6,53.72),(8.0,53.72),(8.15,53.5),(8.5,53.6),(8.6,53.85),(8.75,53.88),(9.0,53.88),(8.85,54.1),(8.85,54.3),(8.6,54.35),(8.95,54.5),(8.6,54.91)]
RIVERS = {
 "Rhein": [(7.6,47.58),(7.55,47.9),(7.6,48.3),(7.8,48.6),(8.2,48.97),(8.45,49.5),(8.4,49.9),(8.27,50.0),(7.9,50.0),(7.6,50.36),(7.1,50.73),(6.96,50.94),(6.78,51.23),(6.7,51.5),(6.2,51.85)],
 "Elbe": [(14.25,50.88),(13.74,51.05),(13.3,51.3),(12.6,51.6),(12.24,51.84),(11.63,52.13),(11.9,52.6),(11.75,53.0),(11.2,53.2),(10.41,53.4),(10.0,53.55),(9.4,53.6),(8.75,53.88)],
 "Donau": [(8.5,47.95),(9.2,48.05),(9.99,48.40),(10.8,48.7),(11.43,48.77),(12.10,49.01),(12.9,48.8),(13.43,48.57),(13.83,48.77)],
 "Main": [(11.58,49.95),(10.89,49.89),(10.2,50.0),(9.93,49.79),(9.5,49.9),(9.2,50.1),(8.68,50.11),(8.27,50.0)],
 "Weser": [(9.6,51.4),(9.4,51.8),(9.0,52.2),(9.2,52.6),(8.80,53.08),(8.5,53.5),(8.5,53.6)],
}
LAT0 = 51.2
KX = math.cos(math.radians(LAT0)) * 111.3
KY = 111.3
MINLON, MAXLON, MINLAT, MAXLAT = 5.55, 15.6, 47.2, 55.1

def km(a, b):
    return math.hypot((a[2]-b[2])*KX, (a[1]-b[1])*KY)

def inside(lon, lat):
    c = False
    n = len(BORDER)
    for i in range(n):
        x1,y1 = BORDER[i]; x2,y2 = BORDER[i-1]
        if (y1 > lat) != (y2 > lat) and lon < (x2-x1)*(lat-y1)/(y2-y1)+x1: c = not c
    return c

KM_PER_STEP = 34
names = [c[0] for c in CITIES]
idx = {n:i for i,n in enumerate(names)}
N = len(CITIES)
edges = set()
for i in range(N):
    for j in range(i+1, N):
        a, b = CITIES[i], CITIES[j]
        d = km(a, b)
        if d > 135: continue
        mx, my = (a[2]+b[2])/2, (a[1]+b[1])/2
        ok = True
        for k in range(N):
            if k in (i, j): continue
            c = CITIES[k]
            # Gabriel: kein anderer Ort im Kreis über der Strecke (etwas großzügiger: Faktor 0.92)
            if math.hypot((c[2]-mx)*KX, (c[1]-my)*KY) < d/2*0.92: ok = False; break
        if not ok: continue
        for t in (0.15,0.3,0.5,0.7,0.85):
            if not inside(a[2]+(b[2]-a[2])*t, a[1]+(b[1]-a[1])*t): ok = False
        if ok: edges.add((i,j))
REMOVE = [("Husum","Cuxhaven")]
ADD = [("Kiel","Lübeck"), ("Freiburg","Karlsruhe"), ("Berchtesgaden","Passau")]
for a,b in REMOVE:
    e = tuple(sorted((idx[a], idx[b]))); edges.discard(e)
for a,b in ADD:
    edges.add(tuple(sorted((idx[a], idx[b]))))
edges = sorted(edges)
# Zusammenhang prüfen
seen = {0}; st = [0]
adj = {i:[] for i in range(N)}
for i,j in edges: adj[i].append(j); adj[j].append(i)
while st:
    v = st.pop()
    for w in adj[v]:
        if w not in seen: seen.add(w); st.append(w)
assert len(seen) == N, [names[i] for i in range(N) if i not in seen]
steps = [max(1, round(km(CITIES[i], CITIES[j]) / KM_PER_STEP)) for i,j in edges]
print(N, "Städte,", len(edges), "Strecken,", sum(s-1 for s in steps), "Zwischenfelder; Grad min", min(len(adj[i]) for i in range(N)))
for i in range(N):
    if len(adj[i]) <= 1: print("  Sackgasse:", names[i])

def proj(lon, lat):
    return ((lon-MINLON)*KX, (MAXLAT-lat)*KY)
W = (MAXLON-MINLON)*KX; H = (MAXLAT-MINLAT)*KY

# ---- Beschriftung: für jede Stadt eine von 8 Positionen wählen (Bildschirm-Maßstab: Karte 1150 px hoch)
from PIL import ImageFont
SCALE = 1150 / H
FONT_PX = 19
FONT = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", FONT_PX)
CITY_R, DOT_R = 11, 6
ptsS = [((lon-MINLON)*KX*SCALE, (MAXLAT-lat)*KY*SCALE) for _,lat,lon,_ in CITIES]
def lab_rect(i, side):
    x, y = ptsS[i]; w = FONT.getlength(names[i]); h = FONT_PX; g = CITY_R + 2
    dx = [g, -g-w, -w/2, -w/2, g*0.7, g*0.7, -g*0.7-w, -g*0.7-w][side]
    dy = [-h/2, -h/2, -g-h, g, -g*0.7-h, g*0.7, -g*0.7-h, g*0.7][side]
    return (x+dx, y+dy, x+dx+w, y+dy+h)
obst = []  # (x, y, r)
for i in range(N): obst.append((ptsS[i][0], ptsS[i][1], CITY_R+2))
for (i,j),s_ in zip(edges, steps):
    a, b = ptsS[i], ptsS[j]
    n = max(2, int(math.hypot(b[0]-a[0], b[1]-a[1]) / 8))
    for k in range(1, n):
        obst.append((a[0]+(b[0]-a[0])*k/n, a[1]+(b[1]-a[1])*k/n, 3))
def hits(r, o):
    x, y, rad = o
    cx = min(max(x, r[0]), r[2]); cy = min(max(y, r[1]), r[3])
    return (cx-x)**2 + (cy-y)**2 < rad*rad
def rover(a, b):
    w = min(a[2], b[2]) - max(a[0], b[0]); h = min(a[3], b[3]) - max(a[1], b[1])
    return max(0, w) * max(0, h)
BW, BH = W*SCALE, H*SCALE
labels = {}
order = sorted(range(N), key=lambda i: -sum(1 for o in obst[:N] if math.hypot(o[0]-ptsS[i][0], o[1]-ptsS[i][1]) < 90))
for i in order:
    best = None
    for side in range(8):
        r = lab_rect(i, side)
        cost = side * 0.3
        cost += sum(40 if k < N else 4 for k, o in enumerate(obst) if hits(r, o))
        cost += sum(rover(r, lab_rect(j, sj)) for j, sj in labels.items()) * 1.0
        if r[0] < 0 or r[2] > BW or r[1] < 0 or r[3] > BH: cost += 500
        if best is None or cost < best[0]: best = (cost, side)
    labels[i] = best[1]
    if best[0] > 30: print("  Beschriftung eng:", names[i], round(best[0]))

def jf(v): return ("%.1f" % v) + "f"
out = []
out.append("package de.bb6.staedtereise.game;\n\n/** Automatisch erzeugt von tools/gen_map.py – nicht von Hand ändern. Koordinaten in km. */")
out.append("final class MapData {\n    private MapData() {\n    }\n")
out.append("    static final float WIDTH = %s, HEIGHT = %s;" % (jf(W), jf(H)))
out.append("    static final String[] REGIONS = {%s};" % ", ".join('"%s"' % r for r in REGIONS))
out.append("    static final String[] NAMES = {%s};" % ", ".join('"%s"' % c[0] for c in CITIES))
out.append("    static final int[] REGION = {%s};" % ", ".join(str(c[3]) for c in CITIES))
pts = [proj(c[2], c[1]) for c in CITIES]
out.append("    static final float[] X = {%s};" % ", ".join(jf(p[0]) for p in pts))
out.append("    static final float[] Y = {%s};" % ", ".join(jf(p[1]) for p in pts))
out.append("    /** Beschriftung: 0 rechts, 1 links, 2 oben, 3 unten, 4 rechts oben, 5 rechts unten, 6 links oben, 7 links unten. */")
out.append("    static final int[] LABEL = {%s};" % ", ".join(str(labels[i]) for i in range(N)))
out.append("    static final String[] AIRPORTS = {%s};" % ", ".join('"%s"' % a for a in AIRPORTS))
out.append("    /** Strecken: Stadt A, Stadt B, Anzahl Schritte. */")
out.append("    static final int[][] EDGES = {%s};" % ", ".join("{%d, %d, %d}" % (i,j,s) for (i,j),s in zip(edges,steps)))
bp = [proj(*p) for p in BORDER]
out.append("    static final float[] BORDER = {%s};" % ", ".join(jf(v) for p in bp for v in p))
out.append("    static final String[] RIVER_NAMES = {%s};" % ", ".join('"%s"' % r for r in RIVERS))
out.append("    static final float[][] RIVERS = {%s};" % ", ".join("{" + ", ".join(jf(v) for p in pl for v in proj(*p)) + "}" for pl in RIVERS.values()))
out.append("}\n")
open(sys.argv[1], "w").write("\n".join(out))

if len(sys.argv) > 2:
    from PIL import Image, ImageDraw, ImageFont
    S = SCALE
    img = Image.new("RGB", (int(W*S)+40, 1190), "#9cc9e0")
    d = ImageDraw.Draw(img)
    f = FONT
    T = lambda p: (p[0]*S+20, p[1]*S+20)
    d.polygon([T(p) for p in bp], fill="#e9e2c8", outline="#777")
    for pl in RIVERS.values(): d.line([T(proj(*p)) for p in pl], fill="#5a9bd0", width=3)
    cols = ["#3a7bd5","#c8483b","#3e9b58","#e0a800","#a05cc8","#f28c28"]
    for (i,j),s in zip(edges,steps):
        a, b = T(pts[i]), T(pts[j])
        d.line([a,b], fill="#8a7a5a", width=3)
        for k in range(1,s):
            x = a[0]+(b[0]-a[0])*k/s; y = a[1]+(b[1]-a[1])*k/s
            d.ellipse([x-DOT_R,y-DOT_R,x+DOT_R,y+DOT_R], fill="#fff", outline="#555")
    for i,c in enumerate(CITIES):
        x,y = T(pts[i]); r = CITY_R
        d.ellipse([x-r,y-r,x+r,y+r], fill=cols[c[3]], outline="#222", width=2)
        lr = lab_rect(i, labels[i])
        d.text((lr[0]+20, lr[1]+20-3), c[0], fill="#111", font=f)
    img.save(sys.argv[2])
