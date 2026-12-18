"""Tippt im Emulator auf das erste Element, dessen Text den Suchbegriff enthält."""
import re, subprocess, sys, time, xml.etree.ElementTree as ET

want = sys.argv[1]


def run(args, t):
    try:
        return subprocess.run(args, capture_output=True, timeout=t).stdout
    except subprocess.TimeoutExpired:
        print("TIMEOUT:", " ".join(args))
        return b""


for attempt in range(6):
    run(["adb", "shell", "uiautomator", "dump", "/sdcard/u.xml"], 25)
    xml = run(["adb", "exec-out", "cat", "/sdcard/u.xml"], 15).decode("utf-8", "replace")
    try:
        root = ET.fromstring(xml[xml.index("<?xml"):] if "<?xml" in xml else xml)
    except Exception:
        time.sleep(1)
        continue
    for n in root.iter("node"):
        t = (n.get("text") or "") + " " + (n.get("content-desc") or "")
        if want.lower() in t.lower():
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)], 15)
            print("tapped", want, n.get("bounds"))
            sys.exit(0)
    time.sleep(1)
print("NOT FOUND:", want)
