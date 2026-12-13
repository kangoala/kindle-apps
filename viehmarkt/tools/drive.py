"""Tippt im Emulator auf das erste gefundene Element aus einer Liste von Suchbegriffen (in dieser Reihenfolge).
Gibt den getippten Begriff aus, sonst "-"."""
import re, subprocess, sys, xml.etree.ElementTree as ET

subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/u.xml"], capture_output=True)
xml = subprocess.run(["adb", "exec-out", "cat", "/sdcard/u.xml"], capture_output=True).stdout.decode("utf-8", "replace")
try:
    root = ET.fromstring(xml[xml.index("<?xml"):] if "<?xml" in xml else xml)
except Exception:
    print("-"); sys.exit(0)
nodes = sorted(root.iter("node"), key=lambda n: n.get("clickable") != "true")  # Knöpfe zuerst
for want in sys.argv[1:]:
    for n in nodes:
        t = (n.get("text") or "") + " " + (n.get("content-desc") or "")
        if want.lower() in t.lower() and n.get("enabled") != "false":
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])
            print(want); sys.exit(0)
print("-")
