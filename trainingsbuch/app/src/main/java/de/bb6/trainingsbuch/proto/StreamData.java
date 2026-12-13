package de.bb6.trainingsbuch.proto;

/**
 * Laufende Werte, die die Konsole während des Trainings etwa jede Sekunde schickt (Befehl 19).
 * Feldreihenfolge und Maßstäbe wurden aus der Originalsoftware ermittelt.
 */
public final class StreamData {
    public int elapsedSeconds;      // vergangene Zeit
    public int targetSeconds;       // Zielzeit (0 = keine)
    public int calories;            // verbrauchte kcal
    public int targetCalories;
    public double distance;         // km (bzw. Meilen, je nach Konsole)
    public double targetDistance;
    public int climbed;             // Höhenmeter/Stufen
    public int targetClimbed;
    public int rpm;                 // Umdrehungen bzw. Schritte pro Minute
    public double speed;            // km/h (bzw. mph)
    public double targetSpeed;
    public double incline;          // Steigung in %
    public double targetIncline;
    public int heartRate;           // Puls
    public int targetHeartRate;
    public int watts;               // Widerstand/Leistung
    public int level;               // Stufe
    public int state;               // 1 bereit, 2 läuft, 3 Pause, 4 Ende (vermutet)
    public int hrZoneSeconds;
    public int targetHrZone;
    public int first;               // erstes Byte, Bedeutung unbekannt (wird protokolliert)

    public static StreamData parse(Packet p) {
        StreamData s = new StreamData();
        s.first = p.u8(0);
        s.elapsedSeconds = p.s16(1);
        s.targetSeconds = p.s16(3);
        s.calories = p.s16(5);
        s.targetCalories = p.s16(7);
        s.distance = p.s16(9) / 100.0;
        s.targetDistance = p.s16(11) / 100.0;
        s.climbed = p.s16(13);
        s.targetClimbed = p.s16(15);
        s.rpm = p.s16(17);
        s.speed = p.s16(19) / 10.0;
        s.targetSpeed = p.s16(21) / 10.0;
        s.incline = p.u8(23) / 10.0;
        s.targetIncline = p.u8(24) / 10.0;
        s.heartRate = p.u8(25);
        s.targetHeartRate = p.u8(26);
        s.watts = p.s16(27);
        s.level = p.u8(29);
        s.state = p.u8(30);
        if (p.data.length > 34) {
            s.hrZoneSeconds = p.s16(31);
            s.targetHrZone = p.s16(33);
        }
        return s;
    }

    /** Baut ein Stream-Paket (für den eingebauten Konsolen-Simulator). */
    public int[] toBytes() {
        int[] d = new int[35];
        d[0] = first;
        put16(d, 1, elapsedSeconds);
        put16(d, 3, targetSeconds);
        put16(d, 5, calories);
        put16(d, 7, targetCalories);
        put16(d, 9, (int) Math.round(distance * 100));
        put16(d, 11, (int) Math.round(targetDistance * 100));
        put16(d, 13, climbed);
        put16(d, 15, targetClimbed);
        put16(d, 17, rpm);
        put16(d, 19, (int) Math.round(speed * 10));
        put16(d, 21, (int) Math.round(targetSpeed * 10));
        d[23] = ((int) Math.round(incline * 10)) & 0xFF;
        d[24] = ((int) Math.round(targetIncline * 10)) & 0xFF;
        d[25] = heartRate & 0xFF;
        d[26] = targetHeartRate & 0xFF;
        put16(d, 27, watts);
        d[29] = level & 0xFF;
        d[30] = state & 0xFF;
        put16(d, 31, hrZoneSeconds);
        put16(d, 33, targetHrZone);
        return d;
    }

    private static void put16(int[] d, int i, int v) {
        d[i] = (v >> 8) & 0xFF;
        d[i + 1] = v & 0xFF;
    }

    public String stateText() {
        switch (state) {
            case 1: return "bereit";
            case 2: return "Training läuft";
            case 3: return "Pause";
            case 4: return "beendet";
            default: return "Zustand " + state;
        }
    }
}
