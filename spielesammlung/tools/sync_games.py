#!/usr/bin/env python3
"""Baut aus den einzelnen Spiele-Apps Bibliotheks-Module für die Spielesammlung.

Aufruf:  python3 tools/sync_games.py <sammlung-versionCode> <sammlung-versionName>
(im Ordner spielesammlung/, nachdem tools/fetch_games.sh den Code nach gamesrc/ geholt hat)

Für jedes Spiel aus games.txt entsteht gen/<ordner>/ mit
  - dem unveränderten Java-Code und den Assets des Spiels,
  - Ressourcen mit vorangestelltem Spielnamen (z. B. app_name -> wunderwald_app_name),
    damit sich die Spiele nicht gegenseitig überschreiben,
  - einem Manifest ohne eigenes Startsymbol (gestartet wird aus der Sammlung).
Außerdem: gen/catalog/.../GameCatalog.java (Liste + eingebaute Versionen) und gen/versions.json.
"""
import json, os, re, shutil, sys
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(HERE, "gamesrc")
GEN = os.path.join(HERE, "gen")
A = "{http://schemas.android.com/apk/res/android}"
ET.register_namespace("android", A[1:-1])
ET.register_namespace("tools", "http://schemas.android.com/tools")


def read_games():
    games = []
    for line in open(os.path.join(HERE, "games.txt"), encoding="utf-8"):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        d, branch, cat, emoji, desc = [p.strip() for p in line.split("|")]
        games.append(dict(dir=d, branch=branch, category=cat, emoji=emoji, desc=desc))
    return games


def gradle_value(text, key):
    m = re.search(r"\b" + key + r"\s*[=(]?\s*['\"]?([\w.\-]+)", text)
    return m.group(1) if m else None


def rename_resources(res_src, res_dst, prefix):
    """Kopiert res/ und setzt vor jeden Ressourcennamen das Präfix."""
    names = set()
    for root, _, files in os.walk(res_src):
        folder = os.path.basename(root)
        for f in files:
            if folder.startswith("values"):
                for m in re.finditer(r'<(?!item\b)\w[\w-]*\s+name="([^"]+)"', open(os.path.join(root, f), encoding="utf-8").read()):
                    names.add(m.group(1))
            else:
                names.add(os.path.splitext(f.split(".")[0])[0])
    # Längste Namen zuerst, damit "AppTheme.Dark" vor "AppTheme" ersetzt wird
    ordered = sorted(names, key=len, reverse=True)

    def fix(text):
        for n in ordered:
            q = re.escape(n)
            text = re.sub(r'(@\+?[a-z]+/)' + q + r'(?![\w.])', r'\g<1>' + prefix + n, text)
            text = re.sub(r'(<(?!item\b)\w[\w-]*\s+name=")' + q + '"', r'\g<1>' + prefix + n + '"', text)
            text = re.sub(r'(parent=")' + q + r'(?=[".])', r'\g<1>' + prefix + n, text)
        return text

    for root, _, files in os.walk(res_src):
        rel = os.path.relpath(root, res_src)
        os.makedirs(os.path.join(res_dst, rel), exist_ok=True)
        folder = os.path.basename(root)
        for f in files:
            src = os.path.join(root, f)
            dst_name = f if folder.startswith("values") else prefix + f
            dst = os.path.join(res_dst, rel, dst_name)
            if f.endswith(".xml"):
                open(dst, "w", encoding="utf-8").write(fix(open(src, encoding="utf-8").read()))
            else:
                shutil.copy(src, dst)
    return fix, names


def fix_java(java_dir, names, prefix):
    """R.drawable.karte -> R.drawable.<spiel>_karte (android.R bleibt unberührt)."""
    pat = re.compile(r'(?<![\w.])((?:[\w.]+\.)?R\.\w+\.)(\w+)\b')
    for root, _, files in os.walk(java_dir):
        for f in files:
            if not f.endswith(".java"):
                continue
            path = os.path.join(root, f)
            text = open(path, encoding="utf-8").read()
            new = pat.sub(lambda m: m.group(1) + (prefix + m.group(2) if m.group(2) in names
                                                  and not m.group(1).startswith("android.") else m.group(2)), text)
            if new != text:
                open(path, "w", encoding="utf-8").write(new)


def apply_patch(d, main_dir):
    """Kleine Anpassungen für neue Android-Versionen, falls das Spiel sie noch nicht selbst hat."""
    p = os.path.join(HERE, "patches", d + ".py")
    if os.path.exists(p):
        ns = {}
        exec(compile(open(p, encoding="utf-8").read(), p, "exec"), ns)
        ns["apply"](main_dir)
        print(f"  Anpassungen aus patches/{d}.py angewendet")


def gradle_block(text, name):
    """Liefert den Inhalt von name { ... } (Klammern mitgezählt) oder ''."""
    m = re.search(r"^" + name + r"\s*\{", text, re.M)
    if not m:
        return ""
    i, depth = m.end(), 1
    while depth and i < len(text):
        depth += {"{": 1, "}": -1}.get(text[i], 0)
        i += 1
    return text[m.end():i - 1]


def make_manifest(src, dst, fix, namespace):
    text = fix(open(src, encoding="utf-8").read())
    root = ET.fromstring(text)
    app = root.find("application")
    theme, label, icon = app.get(A + "theme"), app.get(A + "label"), app.get(A + "icon")
    activities = []
    authorities = {}
    new_app = ET.Element("application")
    for child in list(app):
        n = child.get(A + "name")
        if n and n.startswith("."):
            child.set(A + "name", namespace + n)
        # Provider-Namen müssen auf dem Gerät einmalig sein – sonst lässt sich die Sammlung
        # nicht neben der Einzel-App installieren („Konflikt mit bestehendem Paket“).
        auth = child.get(A + "authorities")
        if child.tag == "provider" and auth and not auth.startswith("de.bb6.spielesammlung."):
            child.set(A + "authorities", ";".join("de.bb6.spielesammlung." + a for a in auth.split(";")))
            authorities.update({a: "de.bb6.spielesammlung." + a for a in auth.split(";")})
        if child.tag == "activity":
            for f in list(child.findall("intent-filter")):
                cats = [c.get(A + "name") for c in f.findall("category")]
                if "android.intent.category.LAUNCHER" in cats:
                    child.remove(f)
            name = child.get(A + "name")
            if name.startswith("."):
                child.set(A + "name", namespace + name)
            for key, val in ((A + "theme", theme), (A + "label", label), (A + "icon", icon)):
                if val and not child.get(key):
                    child.set(key, val)
            if not child.findall("intent-filter"):
                child.set(A + "exported", "false")
            activities.append(child.get(A + "name"))
        new_app.append(child)
    out = ET.Element("manifest")
    for el in root:
        if el.tag != "application":
            out.append(el)
    out.append(new_app)
    ET.indent(out)
    open(dst, "w", encoding="utf-8").write('<?xml version="1.0" encoding="utf-8"?>\n' + ET.tostring(out, encoding="unicode"))
    # Gleiche Namen auch im Java-Code ersetzen
    java_dir = os.path.join(os.path.dirname(dst), "java")
    for root_dir, _, files in os.walk(java_dir):
        for f in files:
            if f.endswith(".java"):
                path = os.path.join(root_dir, f)
                text = open(path, encoding="utf-8").read()
                new = text
                for a, b in authorities.items():
                    new = new.replace('"' + a + '"', '"' + b + '"')
                if new != text:
                    open(path, "w", encoding="utf-8").write(new)
    return activities


def main():
    coll_code, coll_name = int(sys.argv[1]), sys.argv[2]
    sources = {}
    qf = os.path.join(SRC, "quellen.txt")
    if os.path.exists(qf):
        for line in open(qf):
            d, b, c = line.strip().split("|")
            sources[d] = (b, c)
    shutil.rmtree(GEN, ignore_errors=True)
    games, entries = read_games(), []
    for g in games:
        d = g["dir"]
        app = os.path.join(SRC, d, "app")
        bg = open(os.path.join(app, "build.gradle"), encoding="utf-8").read()
        namespace = gradle_value(bg, "namespace")
        info = dict(g, namespace=namespace,
                    versionName=gradle_value(bg, "versionName"),
                    versionCode=int(gradle_value(bg, "versionCode")),
                    minSdk=int(gradle_value(bg, "minSdk")),
                    usedBranch=sources.get(d, (g["branch"], ""))[0],
                    commit=sources.get(d, ("", "?"))[1])
        strings = open(os.path.join(app, "src/main/res/values/strings.xml"), encoding="utf-8").read()
        name = re.search(r'name="app_name">([^<]*)<', strings).group(1)
        info["name"] = name.replace("&amp;", "&")
        out = os.path.join(GEN, d)
        main_dir = os.path.join(out, "src/main")
        shutil.copytree(os.path.join(app, "src/main/java"), os.path.join(main_dir, "java"))
        if os.path.isdir(os.path.join(app, "src/main/assets")):
            shutil.copytree(os.path.join(app, "src/main/assets"), os.path.join(main_dir, "assets"))
        fix, names = rename_resources(os.path.join(app, "src/main/res"), os.path.join(main_dir, "res"), d + "_")
        fix_java(os.path.join(main_dir, "java"), names, d + "_")
        acts = make_manifest(os.path.join(app, "src/main/AndroidManifest.xml"),
                             os.path.join(main_dir, "AndroidManifest.xml"), fix, namespace)
        apply_patch(d, main_dir)
        info["activity"] = next((a for a in acts if a.endswith(".MainActivity")), acts[0])
        deps = gradle_block(bg, "dependencies").strip("\n")
        rules = os.path.join(app, "proguard-rules.pro")
        consumer = ""
        if os.path.exists(rules):
            shutil.copy(rules, os.path.join(out, "proguard-rules.pro"))
            consumer = "\n        consumerProguardFiles 'proguard-rules.pro'"
        open(os.path.join(out, "build.gradle"), "w").write(f"""plugins {{
    id 'com.android.library'
}}
// Automatisch erzeugt aus {d}/ – nicht von Hand ändern.
android {{
    namespace '{namespace}'
    compileSdk 34
    defaultConfig {{
        // Original: minSdk {info['minSdk']}. Die Sammlung prüft das beim Starten selbst.
        minSdk 19
        buildConfigField 'int', 'VERSION_CODE', '{info['versionCode']}'
        buildConfigField 'String', 'VERSION_NAME', '"{info['versionName']}"'{consumer}
    }}
    buildFeatures {{
        buildConfig true
    }}
    compileOptions {{
        sourceCompatibility JavaVersion.VERSION_1_8
        targetCompatibility JavaVersion.VERSION_1_8
    }}
    lint {{
        abortOnError false
        checkReleaseBuilds false
    }}
}}

dependencies {{
{deps}
}}
""")
        entries.append(info)
        print(f"{d}: {info['name']} {info['versionName']} (Code {info['versionCode']}) aus {info['usedBranch']}")

    js = lambda s: json.dumps(s)
    rows = ",\n".join(
        f"        new GameInfo({js(e['dir'])}, {js(e['name'])}, {js(e['activity'])}, {js(e['versionName'])}, "
        f"{e['versionCode']}, {e['minSdk']}, {js(e['category'])}, {js(e['emoji'])}, {js(e['desc'])}, "
        f"{js(e['usedBranch'])}, {js(e['commit'])})" for e in entries)
    cat_dir = os.path.join(GEN, "catalog/de/bb6/spielesammlung")
    os.makedirs(cat_dir)
    open(os.path.join(cat_dir, "GameCatalog.java"), "w", encoding="utf-8").write(
        "package de.bb6.spielesammlung;\n\n/** Automatisch erzeugt von tools/sync_games.py. */\n"
        "public final class GameCatalog {\n    private GameCatalog() {}\n\n"
        "    public static final GameInfo[] GAMES = {\n" + rows + "\n    };\n}\n")
    versions = {"sammlung": {"versionCode": coll_code, "versionName": coll_name},
                "spiele": {e["dir"]: {"name": e["name"], "versionName": e["versionName"], "versionCode": e["versionCode"],
                                      "branch": e["usedBranch"], "commit": e["commit"]} for e in entries}}
    open(os.path.join(GEN, "versions.json"), "w", encoding="utf-8").write(json.dumps(versions, ensure_ascii=False, indent=1))
    open(os.path.join(GEN, "modules.txt"), "w").write("\n".join(e["dir"] for e in entries) + "\n")


if __name__ == "__main__":
    main()
