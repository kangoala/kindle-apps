"""Tippt im Emulator auf das erste Element, dessen Text den Suchbegriff enthält."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

want = sys.argv[1]
for attempt in range(6):
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/u.xml"], capture_output=True)
    xml = subprocess.run(["adb", "exec-out", "cat", "/sdcard/u.xml"], capture_output=True).stdout.decode("utf-8", "replace")
    try:
        root = ET.fromstring(xml[xml.index("<?xml"):] if "<?xml" in xml else xml)
    except Exception:
        time.sleep(1)
        continue
    nodes = sorted(root.iter("node"), key=lambda n: (n.get("clickable") != "true", want.lower() not in ((n.get("text") or "").lower(), (n.get("content-desc") or "").lower())))  # Knöpfe zuerst, genaue Treffer vorn
    for n in nodes:
        t = (n.get("text") or "") + " " + (n.get("content-desc") or "")
        if want.lower() in t.lower():
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])
            print("tapped", want, n.get("bounds"))
            sys.exit(0)
    time.sleep(1)
print("NOT FOUND:", want)
sys.exit(1)
