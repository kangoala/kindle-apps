"""Test: legt auf dem Test-Netzwerkspeicher ein Training an, als käme es von einem anderen Tablet."""
import json, sys, os, glob
d = sys.argv[1]
idx = json.load(open(os.path.join(d, "trainingsbuch-index.json")))
src = sorted(glob.glob(os.path.join(d, "tb-*.json")))[0]
w = json.load(open(src))
w["id"] = w["start"] = 1765000000000  # 06.12.2025
w["modified"] = 1765000000000
w["device"] = "Fahrrad"
w["source"] = "anderes Tablet"
w["profile"] = 1
json.dump(w, open(os.path.join(d, "tb-1765000000000.json"), "w"))
idx["trainings"]["1765000000000"] = 1765000000000
json.dump(idx, open(os.path.join(d, "trainingsbuch-index.json"), "w"))
print("Training vom anderen Tablet angelegt;", len(idx["trainings"]), "Trainings im Index")
