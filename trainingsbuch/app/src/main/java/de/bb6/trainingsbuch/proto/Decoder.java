package de.bb6.trainingsbuch.proto;

import java.util.ArrayList;
import java.util.List;

/** Setzt aus einem Bytestrom einzelne Pakete zusammen. Findet nach Störungen selbst wieder Anschluss. */
public final class Decoder {
    private static final int MAX = 20000;
    private final byte[] buf = new byte[MAX];
    private int fill = 0;
    private int skipped = 0;

    /** Anzahl der Bytes, die übersprungen wurden, weil sie nicht zu einem Paket passten. */
    public int takeSkipped() {
        int s = skipped;
        skipped = 0;
        return s;
    }

    public List<Packet> feed(byte[] in, int off, int len) {
        List<Packet> out = new ArrayList<>();
        for (int i = 0; i < len; i++) {
            byte b = in[off + i];
            if (fill == 0 && (b & 0xFF) != Packet.START) {
                skipped++;
                continue;
            }
            buf[fill++] = b;
            drain(out);
        }
        return out;
    }

    private void drain(List<Packet> out) {
        while (fill >= 3) {
            int body = (short) (((buf[1] & 0xFF) << 8) | (buf[2] & 0xFF));
            int full = body + 4; // Start + 2 Längenbytes + Befehl/Daten + Prüfsumme
            if (body < 1 || full > MAX) {
                skipped++;
                resync();
                continue;
            }
            if (fill < full) return;
            int cmd = buf[3] & 0xFF;
            int[] data = new int[full - 4];
            for (int k = 0; k < data.length; k++) data[k] = buf[4 + k] & 0xFF;
            out.add(new Packet(cmd, data));
            System.arraycopy(buf, full, buf, 0, fill - full);
            fill -= full;
            if (fill > 0 && (buf[0] & 0xFF) != Packet.START) resync();
        }
    }

    private void resync() {
        // Suche das nächste Startbyte im Puffer (ab Index 1)
        int start = -1;
        for (int k = 1; k < fill; k++) {
            if ((buf[k] & 0xFF) == Packet.START) {
                start = k;
                break;
            }
        }
        if (start < 0) {
            skipped += fill - 1;
            fill = 0;
            return;
        }
        skipped += start - 1;
        System.arraycopy(buf, start, buf, 0, fill - start);
        fill -= start;
    }
}
