"""Tippt im Emulator auf das erste Element, dessen Text den Suchbegriff enthält."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET

want = sys.argv[1]
for attempt in range(int(sys.argv[2]) if len(sys.argv) > 2 else 3):
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/data/local/tmp/u.xml"], capture_output=True)
    # „adb pull“ statt „exec-out“: klappt auch mit Android 4.4
    if os.path.exists("/tmp/u.xml"):
        os.remove("/tmp/u.xml")
    subprocess.run(["adb", "pull", "/data/local/tmp/u.xml", "/tmp/u.xml"], capture_output=True)
    try:
        xml = open("/tmp/u.xml", encoding="utf-8", errors="replace").read()
    except OSError:
        xml = ""
    try:
        root = ET.fromstring(xml[xml.index("<?xml"):] if "<?xml" in xml else xml)
    except Exception:
        time.sleep(1)
        continue
    nodes = [n for n in root.iter("node") if n.get("clickable") == "true"] + list(root.iter("node"))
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
