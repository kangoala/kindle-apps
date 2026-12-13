package de.bb6.trainingsbuch.proto;

import java.io.ByteArrayOutputStream;

/**
 * Ein Datenpaket des USB-Protokolls der Konsole.
 *
 * Aufbau (ermittelt zur Herstellung der Zusammenarbeit mit der Konsole):
 * <pre>
 *   F1 | Länge (2 Byte, big endian) | Befehl | Daten ... | Prüfsumme
 * </pre>
 * Länge = Anzahl der Bytes nach dem Längenfeld ohne Prüfsumme (Befehl + Daten).
 * Prüfsumme = negative Summe aller Bytes ab dem Längenfeld (nur unterste 8 Bit).
 */
public final class Packet {
    public static final int START = 0xF1;

    // Befehle Tablet -> Konsole
    public static final int HELLO = 17;          // Verbindungsaufbau
    public static final int READY = 15;          // Tablet ist bereit
    public static final int PRESET_COUNT = 2;    // Antwort: Anzahl gespeicherter Programme
    public static final int RESULT_NAME_ACK = 10;
    public static final int RESULT_DONE_ACK = 12;

    // Befehle Konsole -> Tablet
    public static final int PRESET_REQUEST = 1;
    public static final int PRESET_DETAIL_REQUEST = 3;
    public static final int PRESET_FILE_REQUEST = 5;
    public static final int RESULT_NAME = 9;
    public static final int RESULT_CHUNK = 11;
    public static final int FIRMWARE = 16;
    public static final int HELLO_REPLY = 18;
    public static final int STREAM = 19;
    public static final int PROFILE_REQUEST = 36;
    public static final int SETTINGS_REQUEST = 38;

    public final int command;
    /** Nutzdaten als Werte 0..255. Beim Empfang ist das letzte Byte die Prüfsumme. */
    public final int[] data;

    public Packet(int command, int[] data) {
        this.command = command & 0xFF;
        this.data = data == null ? new int[0] : data;
    }

    /** Baut die Bytes für den Versand (ein einzelnes Paket, ohne Teilung). */
    public static byte[] encode(int command, int... data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int len = data.length + 1;
        out.write(START);
        out.write((len >> 8) & 0xFF);
        out.write(len & 0xFF);
        out.write(command & 0xFF);
        for (int d : data) out.write(d & 0xFF);
        byte[] b = out.toByteArray();
        int sum = 0;
        for (int i = 1; i < b.length; i++) sum += b[i]; // wie die Konsole: vorzeichenbehaftete Bytes
        out.write((-sum) & 0xFF);
        return out.toByteArray();
    }

    /** Für Empfangsrichtung (Simulator): vollständiges Paket inkl. Prüfsumme. */
    public static byte[] encodeFromConsole(int command, int... data) {
        return encode(command, data);
    }

    public int u16(int index) {
        if (index + 1 >= data.length) return 0;
        return ((data[index] & 0xFF) << 8) | (data[index + 1] & 0xFF);
    }

    public int s16(int index) {
        return (short) u16(index);
    }

    public int u8(int index) {
        return index < data.length ? data[index] & 0xFF : 0;
    }

    public String hex() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Befehl %d (%d Byte):", command, data.length));
        for (int d : data) sb.append(String.format(" %02X", d & 0xFF));
        return sb.toString();
    }
}
