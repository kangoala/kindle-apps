"""Wegenetz des Wunderwalds (Koordinaten im Kartenbild 1536 x 1024).

Erzeugt daraus die Spielfelder: game/BoardData.java.
Aufruf: python3 wege.py
"""
import math
import os

W, H = 1536, 1024
SPACING = 58  # Abstand der Felder in Bildpunkten

START = (790, 862)
GOAL = (770, 108)

# Bäume: vorhandene der Karte + neue (die neuen zeichnet make_map.py ein)
TREES = [
    (238, 205), (497, 360), (118, 400), (328, 478), (130, 652), (500, 780),
    (1433, 590), (1200, 770), (1390, 255),
    (440, 100), (1265, 176), (1470, 400), (1185, 500), (545, 590), (1170, 290),
]

# Wege als Linienzüge. fixed=True: jeder Punkt ist ein Feld (keine Zwischenfelder).
PATHS = [
    # Hauptstraße Dorf -> Vordertor des Schlosses
    [(790, 862), (790, 780), (790, 690), (785, 590), (780, 500), (778, 410), (780, 370), (785, 310), (775, 260), (775, 205)],
    # Schlossring links und rechts
    [(775, 205), (735, 195), (680, 180), (630, 160), (603, 120), (603, 100), (605, 85), (640, 58), (700, 40), (765, 30)],
    [(765, 30), (830, 45), (890, 65), (930, 95), (950, 130), (940, 160)],
    [(775, 205), (830, 195), (890, 185), (940, 160)],
    # Oben am großen See entlang und rechts hinunter
    [(940, 160), (985, 175), (1040, 180), (1100, 176), (1180, 172), (1265, 176), (1320, 185), (1360, 215), (1390, 255),
     (1425, 295), (1455, 340), (1470, 400), (1460, 445), (1425, 475), (1380, 495), (1325, 505)],
    # Unten am großen See (von der Brücke in der Mitte)
    [(778, 410), (830, 393), (880, 382), (930, 377), (980, 385), (1030, 398), (1095, 415), (1120, 435), (1145, 460),
     (1175, 488), (1185, 500), (1250, 505), (1325, 505)],
    # Rechts unten zum Dorf-Weg
    [(1325, 505), (1365, 540), (1400, 572), (1433, 590), (1410, 630), (1370, 670), (1320, 710), (1260, 750), (1200, 770),
     (1130, 775), (1060, 765), (1000, 745), (950, 725), (880, 700), (790, 690)],
    # Links oben
    [(497, 360), (505, 405), (560, 435), (630, 460), (700, 480), (780, 500)],
    [(305, 145), (275, 180), (238, 205), (245, 245), (258, 272), (320, 268), (400, 282), (460, 310), (497, 360)],
    [(258, 272), (225, 310), (180, 340), (140, 370), (118, 400), (160, 440), (220, 470), (280, 488), (300, 515), (290, 545)],
    # Kleiner See links
    [(290, 545), (345, 530), (420, 528), (480, 548), (545, 590), (610, 630), (680, 660), (735, 684)],
    [(290, 545), (240, 565), (175, 592), (120, 625), (130, 652), (170, 700), (240, 728), (330, 755), (420, 772), (500, 780),
     (570, 765), (640, 725), (700, 697), (735, 684)],
    [(735, 684), (790, 690)],
    # Neu: Bergpfad, Waldweg, Insel mit Brücken
    [(305, 145), (360, 118), (440, 100), (520, 92), (603, 100)],
    [(280, 488), (328, 478), (370, 445), (410, 412), (470, 400), (505, 405)],
    [(1095, 415), (1125, 338), (1170, 290), (1252, 288), (1350, 262), (1390, 255)],
    # Abkürzungen vom Dorf
    [(500, 780), (570, 800), (640, 825), (700, 848), (790, 862)],
    [(1060, 765), (1010, 795), (965, 830), (880, 852), (790, 862)],
]
# Vom hinteren Tor zwei Wegpunkte ins Schloss zum Ziel
FIXED_PATHS = [[(765, 30), (765, 55), (766, 80), GOAL]]


def key(p):
    return (round(p[0]), round(p[1]))


def build():
    anchors = set()
    for pl in PATHS + FIXED_PATHS:
        anchors.add(key(pl[0]))
        anchors.add(key(pl[-1]))
    for t in TREES + [START, GOAL]:
        anchors.add(key(t))
    # Kreuzungen: Punkte, die in mehreren Linienzügen vorkommen
    count = {}
    for pl in PATHS:
        for p in pl:
            count[key(p)] = count.get(key(p), 0) + 1
    for k, c in count.items():
        if c > 1:
            anchors.add(k)

    nodes, index, edges = [], {}, set()

    def node(p):
        k = key(p)
        if k not in index:
            index[k] = len(nodes)
            nodes.append(k)
        return index[k]

    def link(a, b):
        if a != b:
            edges.add((min(a, b), max(a, b)))

    for pl in PATHS:
        seg = [pl[0]]
        for p in pl[1:]:
            seg.append(p)
            if key(p) in anchors:
                # Abschnitt zwischen zwei Ankern gleichmäßig unterteilen
                lens = [math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(seg, seg[1:])]
                total = sum(lens)
                n = max(1, round(total / SPACING))
                prev = node(seg[0])
                for i in range(1, n):
                    d = total * i / n
                    j = 0
                    while d > lens[j]:
                        d -= lens[j]
                        j += 1
                    a, b = seg[j], seg[j + 1]
                    t = d / lens[j]
                    cur = node((a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t))
                    link(prev, cur)
                    prev = cur
                link(prev, node(seg[-1]))
                seg = [p]
    for pl in FIXED_PATHS:
        for a, b in zip(pl, pl[1:]):
            link(node(a), node(b))
    return nodes, sorted(edges), index


def main():
    nodes, edges, index = build()
    tree_of = {index[key(t)]: i for i, t in enumerate(TREES)}
    start, goal = index[key(START)], index[key(GOAL)]
    xs = ", ".join("%.4ff" % (x / W) for x, _ in nodes)
    ys = ", ".join("%.4ff" % (y / H) for _, y in nodes)
    ea = ", ".join(str(a) for a, _ in edges)
    eb = ", ".join(str(b) for _, b in edges)
    trees = ", ".join(str(index[key(t)]) for t in TREES)
    src = f"""package de.bb6.wunderwald.game;

/** Automatisch erzeugt von tools/karte/wege.py – nicht von Hand ändern. */
final class BoardData {{
    private BoardData() {{
    }}

    static final float ASPECT = {W}f / {H}f;
    static final int START = {start};
    static final int GOAL = {goal};
    static final float[] X = {{{xs}}};
    static final float[] Y = {{{ys}}};
    static final int[] EDGE_A = {{{ea}}};
    static final int[] EDGE_B = {{{eb}}};
    static final int[] TREES = {{{trees}}};
}}
"""
    here = os.path.dirname(os.path.abspath(__file__))
    out = os.path.join(here, "..", "..", "app", "src", "main", "java", "de", "bb6", "wunderwald", "game", "BoardData.java")
    with open(out, "w", encoding="utf-8") as f:
        f.write(src)
    print(len(nodes), "Felder,", len(edges), "Verbindungen ->", out)


if __name__ == "__main__":
    main()
