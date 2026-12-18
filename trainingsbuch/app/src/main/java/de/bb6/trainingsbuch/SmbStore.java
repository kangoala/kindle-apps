package de.bb6.trainingsbuch;

import org.bouncycastle.crypto.digests.MD4Digest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigestSpi;
import java.security.Provider;
import java.util.Properties;

import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbFile;

/**
 * Zugriff auf eine Windows-Freigabe (SMB 2/3) im Heimnetz, z. B. auf einer WD My Cloud.
 * Adresse wie {@code \\192.168.178.20\Training} oder {@code smb://192.168.178.20/Training/}.
 */
final class SmbStore implements Sync.Remote {
    private final String base;
    private final CIFSContext ctx;

    SmbStore(String address, String user, String pass) throws IOException {
        initMd4();
        base = toSmbUrl(address);
        Properties p = new Properties();
        p.setProperty("jcifs.smb.client.minVersion", "SMB202");
        p.setProperty("jcifs.smb.client.maxVersion", "SMB311");
        p.setProperty("jcifs.smb.client.responseTimeout", "15000");
        p.setProperty("jcifs.smb.client.connTimeout", "8000");
        p.setProperty("jcifs.smb.client.soTimeout", "20000");
        p.setProperty("jcifs.resolveOrder", "DNS,BCAST");
        p.setProperty("jcifs.smb.client.ipcSigningEnforced", "true");
        String domain = "";
        String u = user;
        int bs = user.indexOf('\\');
        if (bs > 0) {
            domain = user.substring(0, bs);
            u = user.substring(bs + 1);
        }
        try {
            ctx = new BaseContext(new PropertyConfiguration(p))
                    .withCredentials(new NtlmPasswordAuthenticator(domain, u, pass));
        } catch (Exception e) {
            throw new IOException("SMB-Einstellungen: " + e.getMessage());
        }
    }

    static boolean isSmb(String address) {
        String a = address.trim().toLowerCase(java.util.Locale.ROOT);
        return a.startsWith("smb://") || a.startsWith("\\\\") || a.startsWith("//");
    }

    static String toSmbUrl(String address) {
        String a = address.trim().replace('\\', '/');
        if (a.toLowerCase(java.util.Locale.ROOT).startsWith("smb://")) a = a.substring(6);
        while (a.startsWith("/")) a = a.substring(1);
        if (!a.endsWith("/")) a += "/";
        return "smb://" + a;
    }

    @Override
    public byte[] get(String name) throws IOException {
        SmbFile f = new SmbFile(base + name, ctx);
        try {
            if (!f.exists()) return null;
            try (InputStream in = f.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toByteArray();
            }
        } finally {
            f.close();
        }
    }

    @Override
    public void put(String name, byte[] data) throws IOException {
        // erst unter anderem Namen schreiben, dann umbenennen: ein halb geschriebenes Inhaltsverzeichnis gibt es so nicht
        SmbFile tmp = new SmbFile(base + name + ".neu", ctx);
        SmbFile f = new SmbFile(base + name, ctx);
        try {
            ensureFolder();
            try (OutputStream o = tmp.getOutputStream()) {
                o.write(data);
            }
            if (f.exists()) f.delete();
            tmp.renameTo(f);
        } finally {
            tmp.close();
            f.close();
        }
    }

    private boolean folderChecked;

    /** Legt einen Unterordner in der Freigabe (z. B. \\nas\claude\Fitness) beim ersten Schreiben selbst an. */
    private void ensureFolder() throws IOException {
        if (folderChecked) return;
        try (SmbFile dir = new SmbFile(base, ctx)) {
            if (!dir.exists()) dir.mkdirs();
        }
        folderChecked = true;
    }

    // ---------- MD4 für die Windows-Anmeldung (NTLM), ohne den großen Krypto-Anbieter zu laden ----------

    private static boolean md4Ready;

    private static synchronized void initMd4() {
        if (md4Ready) return;
        try {
            jcifs.util.Crypto.initProvider(new Md4Provider());
        } catch (Exception ignored) {
            // schon eingerichtet
        }
        md4Ready = true;
    }

    public static final class Md4Provider extends Provider {
        public Md4Provider() {
            super("TrainingsbuchMD4", 1.0, "MD4 für NTLM");
            put("MessageDigest.MD4", Md4Spi.class.getName());
            // SMB 3 unterschreibt Pakete mit AES-CMAC; die Umsetzung kommt aus Bouncy Castle
            put("Mac.AESCMAC", "org.bouncycastle.jcajce.provider.symmetric.AES$AESCMAC");
        }
    }

    public static final class Md4Spi extends MessageDigestSpi {
        private final MD4Digest d = new MD4Digest();

        @Override
        protected void engineUpdate(byte input) {
            d.update(input);
        }

        @Override
        protected void engineUpdate(byte[] input, int offset, int len) {
            d.update(input, offset, len);
        }

        @Override
        protected byte[] engineDigest() {
            byte[] out = new byte[d.getDigestSize()];
            d.doFinal(out, 0);
            return out;
        }

        @Override
        protected void engineReset() {
            d.reset();
        }

        @Override
        protected int engineGetDigestLength() {
            return d.getDigestSize();
        }
    }
}
