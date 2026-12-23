package com.vscodemobile.reverse;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 纯 Java 实现的 APK V1（JAR）签名器。
 * 首次使用时在项目 signing/ 目录生成项目专属 RSA 2048 自签名证书与私钥，
 * 生成 MANIFEST.MF、CERT.SF 和 PKCS#7 CERT.RSA，不依赖 apksigner / jarsigner。
 */
public final class ApkSigner {

    public interface Progress {
        void onStep(String message);
    }

    private static final String DIGEST_NAME = "SHA-256-Digest";
    private static final String ALG = "SHA-256";

    private ApkSigner() {
    }

    private static final class EntryData {
        String name;
        byte[] data;
        int method;
        long time;
    }

    private static final class Material {
        PrivateKey privateKey;
        byte[] certDer;
        byte[] issuerRaw;
        byte[] serialRaw;
        String fingerprint;
    }

    public static void signV1(File unsignedApk, File signedApk, File keyDir, Progress progress) throws Exception {
        if (progress != null) progress.onStep("读取待签名 APK…");
        List<EntryData> entries = readEntries(unsignedApk);
        Material mat = loadOrCreate(keyDir);
        if (progress != null) progress.onStep("生成 MANIFEST.MF / CERT.SF…");

        ByteArrayOutputStream manifest = new ByteArrayOutputStream();
        writeHeader(manifest, "Manifest-Version", "1.0");
        writeHeader(manifest, "Created-By", "VS Code PE Reverse Studio 4.1");
        manifest.write("\r\n".getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream sf = new ByteArrayOutputStream();
        writeHeader(sf, "Signature-Version", "1.0");
        writeHeader(sf, "Created-By", "VS Code PE Reverse Studio 4.1");

        List<byte[]> sections = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (EntryData e : entries) {
            if (e.name.endsWith("/") || isSignatureFile(e.name)) continue;
            ByteArrayOutputStream sec = new ByteArrayOutputStream();
            writeHeader(sec, "Name", e.name);
            writeHeader(sec, DIGEST_NAME, base64(sha256(e.data)));
            sec.write("\r\n".getBytes(StandardCharsets.UTF_8));
            byte[] sb = sec.toByteArray();
            manifest.write(sb);
            sections.add(sb);
            names.add(e.name);
        }
        byte[] manifestBytes = manifest.toByteArray();
        writeHeader(sf, "SHA-256-Digest-Manifest", base64(sha256(manifestBytes)));
        sf.write("\r\n".getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < names.size(); i++) {
            writeHeader(sf, "Name", names.get(i));
            writeHeader(sf, DIGEST_NAME, base64(sha256(sections.get(i))));
            sf.write("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        byte[] sfBytes = sf.toByteArray();

        if (progress != null) progress.onStep("生成 PKCS#7 签名块 CERT.RSA…");
        byte[] rsaBytes = makePkcs7Signed(sfBytes, mat);

        if (progress != null) progress.onStep("写入签名后的 APK…");
        File parent = signedApk.getParentFile();
        if (parent != null) parent.mkdirs();
        File tmp = new File(signedApk.getAbsolutePath() + ".tmp");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tmp))) {
            putStoredOrDeflated(zos, "META-INF/MANIFEST.MF", manifestBytes, ZipEntry.DEFLATED, 0);
            putStoredOrDeflated(zos, "META-INF/CERT.SF", sfBytes, ZipEntry.DEFLATED, 0);
            putStoredOrDeflated(zos, "META-INF/CERT.RSA", rsaBytes, ZipEntry.DEFLATED, 0);
            for (EntryData e : entries) {
                if (isSignatureFile(e.name)) continue;
                putStoredOrDeflated(zos, e.name, e.data, e.method, e.time);
            }
        }
        if (signedApk.exists()) signedApk.delete();
        if (!tmp.renameTo(signedApk)) {
            copyFile(tmp, signedApk);
            tmp.delete();
        }
        if (progress != null) progress.onStep("签名完成：" + signedApk.getName());
    }

    private static boolean isSignatureFile(String name) {
        if (name == null || !name.startsWith("META-INF/")) return false;
        if (name.equals("META-INF/MANIFEST.MF")) return true;
        if (name.indexOf('/', 9) >= 0) return false;
        String n = name.toUpperCase(Locale.US);
        return n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".DSA") || n.endsWith(".EC");
    }

    private static void putStoredOrDeflated(ZipOutputStream zos, String name, byte[] data, int method, long time) throws IOException {
        ZipEntry ze = new ZipEntry(name);
        ze.setTime(time > 0 ? time : System.currentTimeMillis());
        if (method == ZipEntry.STORED) {
            ze.setMethod(ZipEntry.STORED);
            ze.setSize(data.length);
            ze.setCompressedSize(data.length);
            CRC32 crc = new CRC32();
            crc.update(data);
            ze.setCrc(crc.getValue());
        } else {
            ze.setMethod(ZipEntry.DEFLATED);
        }
        zos.putNextEntry(ze);
        zos.write(data);
        zos.closeEntry();
    }

    private static List<EntryData> readEntries(File apk) throws IOException {
        List<EntryData> out = new ArrayList<>();
        try (ZipFile zf = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                EntryData e = new EntryData();
                e.name = ze.getName();
                e.method = ze.getMethod();
                e.time = ze.getTime();
                if (!ze.isDirectory()) {
                    try (InputStream in = zf.getInputStream(ze);
                         ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                        byte[] buf = new byte[16384];
                        int r;
                        while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
                        e.data = bos.toByteArray();
                    }
                } else {
                    e.data = new byte[0];
                }
                out.add(e);
            }
        }
        return out;
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
    }

    private static int[] readUnsigned(byte[] data, int off) {
        int v = 0, shift = 0, p = off;
        while (p < data.length) {
            int b = data[p++] & 0xff;
            v |= (b & 0x7f) << shift;
            if ((b & 0x80) == 0) break;
            shift += 7;
        }
        return new int[]{v, p};
    }

    private static byte[] sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance(ALG);
        return md.digest(data);
    }

    private static String base64(byte[] data) {
        final char[] T = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
        StringBuilder sb = new StringBuilder((data.length + 2) / 3 * 4);
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xff;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xff : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xff : 0;
            sb.append(T[b0 >> 2]);
            sb.append(T[((b0 & 3) << 4) | (b1 >> 4)]);
            sb.append(i + 1 < data.length ? T[((b1 & 15) << 2) | (b2 >> 6)] : '=');
            sb.append(i + 2 < data.length ? T[b2 & 63] : '=');
        }
        return sb.toString();
    }

    private static void writeHeader(ByteArrayOutputStream out, String name, String value) throws IOException {
        byte[] bytes = (name + ": " + value).getBytes(StandardCharsets.UTF_8);
        int first = 1;
        int pos = 0;
        while (pos < bytes.length) {
            int max = first == 1 ? 72 : 71;
            int n = Math.min(max, bytes.length - pos);
            if (first != 1) out.write(' ');
            out.write(bytes, pos, n);
            out.write('\r');
            out.write('\n');
            pos += n;
            first++;
        }
    }

    // ================================================================ 证书与 PKCS#7

    private static Material loadOrCreate(File keyDir) throws Exception {
        keyDir.mkdirs();
        File keyFile = new File(keyDir, "signing.ppk");
        File certFile = new File(keyDir, "signing.cer");
        Material m = new Material();
        if (keyFile.isFile() && certFile.isFile()) {
            try {
                byte[] pk = readFile(keyFile);
                byte[] cert = readFile(certFile);
                KeyFactory kf = KeyFactory.getInstance("RSA");
                m.privateKey = kf.generatePrivate(new PKCS8EncodedKeySpec(pk));
                m.certDer = cert;
                parseCert(m);
                return m;
            } catch (Exception ignored) {
                // 损坏则重新生成
            }
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair kp = kpg.generateKeyPair();
        byte[] certDer = buildSelfSignedCert(kp, "VS Code PE Reverse Studio");
        m.privateKey = kp.getPrivate();
        m.certDer = certDer;
        parseCert(m);
        writeFile(keyFile, kp.getPrivate().getEncoded());
        writeFile(certFile, certDer);
        return m;
    }

    private static void parseCert(Material m) throws Exception {
        // Certificate ::= SEQUENCE { tbsCertificate, signatureAlgorithm, signatureValue }
        Der d = Der.parse(m.certDer);
        byte[][] certParts = d.children();
        Der tbs = Der.parse(certParts[0]);
        byte[][] fields = tbs.children();
        int idx = 0;
        if ((fields[0][0] & 0xff) == 0xA0) idx++; // [0] version
        // serialNumber = fields[idx], signature = fields[idx+1], issuer = fields[idx+2]
        m.serialRaw = fields[idx];
        m.issuerRaw = fields[idx + 2];
        X509Certificate x = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new java.io.ByteArrayInputStream(m.certDer));
        m.fingerprint = hex(MessageDigest.getInstance("SHA-256").digest(m.certDer));
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02X", x & 0xff));
        return sb.toString();
    }

    private static byte[] makePkcs7Signed(byte[] sfBytes, Material m) throws Exception {
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(m.privateKey);
        sig.update(sfBytes);
        byte[] signature = sig.sign();

        byte[] sha256Oid = oid("2.16.840.1.101.3.4.2.1");
        byte[] dataOid = oid("1.2.840.113549.1.7.1");
        byte[] signedDataOid = oid("1.2.840.113549.1.7.2");
        byte[] rsaOid = oid("1.2.840.113549.1.1.1");
        byte[] algSha = seq(sha256Oid, derNull());
        byte[] algRsa = seq(rsaOid, derNull());
        byte[] digestAlgs = set(algSha);
        byte[] contentInfo = seq(dataOid);
        byte[] certificates = tlv(0xA0, m.certDer);
        byte[] issuerAndSerial = seq(m.issuerRaw, m.serialRaw);
        byte[] signerInfo = seq(integer(BigInteger.ONE), issuerAndSerial, algSha, algRsa, octetString(signature));
        byte[] signerInfos = set(signerInfo);
        byte[] signedData = seq(integer(BigInteger.ONE), digestAlgs, contentInfo, certificates, signerInfos);
        return seq(signedDataOid, tlv(0xA0, signedData));
    }

    private static byte[] buildSelfSignedCert(KeyPair kp, String cn) throws Exception {
        byte[] sha256WithRsaOid = oid("1.2.840.113549.1.1.11");
        byte[] alg = seq(sha256WithRsaOid, derNull());
        byte[] cnOid = oid("2.5.4.3");
        byte[] name = seq(set(seq(cnOid, utf8(cn))));
        BigInteger serial = new BigInteger(64, new SecureRandom());
        if (serial.signum() <= 0) serial = serial.negate().add(BigInteger.ONE);
        SimpleDateFormat fmt = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        long now = System.currentTimeMillis();
        byte[] notBefore = utcTime(fmt.format(new Date(now - 24L * 3600 * 1000)));
        byte[] notAfter = utcTime(fmt.format(new Date(now + 3650L * 24 * 3600 * 1000)));
        byte[] validity = seq(notBefore, notAfter);
        byte[] tbs = seq(
                tlv(0xA0, integer(BigInteger.valueOf(2))),
                integer(serial),
                alg,
                name,
                validity,
                name,
                kp.getPublic().getEncoded()
        );
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        byte[] sign = sig.sign();
        return seq(tbs, alg, bitString(sign));
    }

    // ================================================================ 极简 DER 编码器

    private static byte[] derNull() {
        return new byte[]{0x05, 0x00};
    }

    private static byte[] utf8(String s) {
        return tlv(0x0C, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] utcTime(String s) {
        return tlv(0x17, s.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] integer(BigInteger v) {
        byte[] b = v.toByteArray();
        return tlv(0x02, b);
    }

    private static byte[] octetString(byte[] b) {
        return tlv(0x04, b);
    }

    private static byte[] bitString(byte[] b) {
        byte[] content = new byte[b.length + 1];
        System.arraycopy(b, 0, content, 1, b.length);
        return tlv(0x03, content);
    }

    private static byte[] oid(String dotted) {
        String[] parts = dotted.split("\\.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(Integer.parseInt(parts[0]) * 40 + Integer.parseInt(parts[1]));
        for (int i = 2; i < parts.length; i++) {
            long v = Long.parseLong(parts[i]);
            if (v < 128) {
                out.write((int) v);
            } else {
                byte[] tmp = new byte[10];
                int n = 0;
                while (v > 0) {
                    tmp[n++] = (byte) (v & 0x7f);
                    v >>>= 7;
                }
                for (int k = n - 1; k >= 0; k--) {
                    out.write(tmp[k] | (k > 0 ? 0x80 : 0));
                }
            }
        }
        return tlv(0x06, out.toByteArray());
    }

    private static byte[] seq(byte[]... parts) {
        return tlv(0x30, concat(parts));
    }

    private static byte[] set(byte[]... parts) {
        return tlv(0x31, concat(parts));
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            if (p != null) out.write(p, 0, p.length);
        }
        return out.toByteArray();
    }

    private static byte[] tlv(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        writeLen(out, content.length);
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static void writeLen(ByteArrayOutputStream out, int len) {
        if (len < 0x80) {
            out.write(len);
        } else if (len < 0x100) {
            out.write(0x81);
            out.write(len);
        } else if (len < 0x10000) {
            out.write(0x82);
            out.write((len >>> 8) & 0xff);
            out.write(len & 0xff);
        } else if (len < 0x1000000) {
            out.write(0x83);
            out.write((len >>> 16) & 0xff);
            out.write((len >>> 8) & 0xff);
            out.write(len & 0xff);
        } else {
            out.write(0x84);
            out.write((len >>> 24) & 0xff);
            out.write((len >>> 16) & 0xff);
            out.write((len >>> 8) & 0xff);
            out.write(len & 0xff);
        }
    }

    /** 仅解析 DER TLV 的最小工具 */
    private static final class Der {
        final byte[] raw;
        final int tag;
        final int len;
        final int contentStart;

        Der(byte[] raw, int tag, int len, int contentStart) {
            this.raw = raw;
            this.tag = tag;
            this.len = len;
            this.contentStart = contentStart;
        }

        static Der parse(byte[] data) {
            return parseAt(data, 0);
        }

        static Der parseAt(byte[] data, int off) {
            int tag = data[off] & 0xff;
            int p = off + 1;
            int len = data[p++] & 0xff;
            if (len == 0x81) len = data[p++] & 0xff;
            else if (len == 0x82) len = ((data[p++] & 0xff) << 8) | (data[p++] & 0xff);
            else if (len == 0x83) len = ((data[p++] & 0xff) << 16) | ((data[p++] & 0xff) << 8) | (data[p++] & 0xff);
            return new Der(data, tag, len, p);
        }

        int end() {
            return contentStart + len;
        }

        byte[] full() {
            byte[] out = new byte[end() - (contentStart - headerLen())];
            System.arraycopy(raw, contentStart - headerLen(), out, 0, out.length);
            return out;
        }

        int headerLen() {
            int contentStartLocal = contentStart;
            // 重新推断起点：向前扫描 1..5 字节
            int p = contentStartLocal - 2;
            return contentStartLocal - p;
        }

        byte[][] children() {
            List<byte[]> list = new ArrayList<>();
            int p = contentStart;
            int end = contentStart + len;
            while (p < end) {
                Der child = Der.parseAt(raw, p);
                int start = p;
                int totalEnd = child.contentStart + child.len;
                byte[] full = new byte[totalEnd - start];
                System.arraycopy(raw, start, full, 0, full.length);
                list.add(full);
                p = totalEnd;
            }
            return list.toArray(new byte[0][]);
        }
    }
    private static byte[] readFile(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeFile(File f, byte[] data) throws Exception {
        java.io.FileOutputStream out = new java.io.FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }

}