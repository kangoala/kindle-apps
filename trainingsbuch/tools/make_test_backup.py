"""Baut eine Test-Sicherung (wie „adb backup“ von LFconnect) mit erfundenen Trainings."""
import io, sqlite3, sys, tarfile, time, zlib, os, random

out = sys.argv[1]
db = out + ".db"
if os.path.exists(db):
    os.remove(db)
con = sqlite3.connect(db)
con.execute("CREATE TABLE 'userResults' ('id' INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, 'type' INTEGER NOT NULL, "
            "'calories' INTEGER, 'distance_meters' DOUBLE, 'duration_seconds' DOUBLE, 'workout_date' DATETIME NOT NULL, "
            "'sent' BOOL, 'sets' VARCHAR, 'request_content' TEXT, 'equipment_id' INTEGER, 'workouteq_name' VARCHAR, "
            "'weigth_lifted_kg' DOUBLE, 'server_id' INTEGER, 'deleted' BOOL, 'last_update' DATETIME, 'lfcode' VARCHAR, "
            "'ready_to_sync' BOOL DEFAULT 1, gps_points varchar, 'gps_type' INTEGER, 'changed_fields' VARCHAR, 'steps' INTEGER, "
            "'split_time' DOUBLE, 'level' INTEGER, 'spm' DOUBLE, 'retries' INTEGER, 'last_try' DATETIME, 'workout_id' INTEGER, "
            "'guid' text, distance_climbed DOUBLE, heart_rate DOUBLE, intensity INTEGER, noteId INTEGER, speed_kph DOUBLE, source TEXT)")
random.seed(4)
now = int(time.time() * 1000)
day = 24 * 3600 * 1000
rows = 0
for k in range(40):
    when = now - (12 + k * 9 + random.randint(0, 4)) * day - random.randint(0, 10) * 3600 * 1000
    bike = k % 3 == 0
    dur = random.randint(20, 55) * 60
    spd = random.uniform(18, 26) if bike else random.uniform(6, 9)
    dist = spd * dur / 3.6
    con.execute("INSERT INTO userResults (type, calories, distance_meters, duration_seconds, workout_date, deleted, "
                "equipment_id, workouteq_name, level, heart_rate, speed_kph) VALUES (1,?,?,?,?,?,?,?,?,?,?)",
                (int(dur / 6.5), dist, dur, when, 1 if k == 7 else 0, 4 if bike else 1,
                 "Upright Bike" if bike else "Treadmill", random.randint(3, 9), random.randint(110, 145), spd))
    rows += 1
con.commit()
con.close()

tar_buf = io.BytesIO()
with tarfile.open(fileobj=tar_buf, mode="w", format=tarfile.USTAR_FORMAT) as t:
    info = tarfile.TarInfo("apps/com.lf.lfconnect.basic/_manifest")
    data = b"1\ncom.lf.lfconnect.basic\n2331016\n"
    info.size = len(data)
    t.addfile(info, io.BytesIO(data))
    t.add(db, arcname="apps/com.lf.lfconnect.basic/db/lifefitness.db")
with open(out, "wb") as f:
    f.write(b"ANDROID BACKUP\n5\n1\nnone\n")
    f.write(zlib.compress(tar_buf.getvalue()))
os.remove(db)
print("Test-Sicherung", out, rows, "Zeilen (1 davon gelöscht)")
