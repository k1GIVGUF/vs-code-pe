package com.vscodemobile.core;

import android.content.Context;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URLConnection;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Collection;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * 网络辅助：为按需下载（语言包 / 插件）提供内置 Mozilla CA 根证书包（assets/cacert.pem）。
 * 部分旧版 Android 系统根证书不全，会导致 GitHub / CDN 的证书链校验失败；
 * 这里使用完整根证书包做标准证书链校验（不关闭 TLS 验证），保证下载可用。
 */
public final class Net {
    private static SSLSocketFactory factory;

    private Net() {
    }

    private static synchronized SSLSocketFactory factory(Context c) {
        if (factory != null) return factory;
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            try (InputStream in = c.getAssets().open("cacert.pem")) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            }
            String pem = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.US_ASCII);
            String[] blocks = pem.split("-----BEGIN CERTIFICATE-----");
            int i = 0;
            for (String block : blocks) {
                int end = block.indexOf("-----END CERTIFICATE-----");
                if (end < 0) continue;
                String b64 = block.substring(0, end).replaceAll("\\s+", "");
                if (b64.isEmpty()) continue;
                try {
                    byte[] der = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                    Certificate cert = cf.generateCertificate(new java.io.ByteArrayInputStream(der));
                    ks.setCertificateEntry("ca" + (i++), cert);
                } catch (Exception ignored) {
                }
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), null);
            factory = ctx.getSocketFactory();
        } catch (Exception e) {
            factory = null;
        }
        return factory;
    }

    /** 为 HTTPS 连接启用内置根证书包（仍执行标准主机名校验）。 */
    public static void apply(Context c, URLConnection conn) {
        if (c == null || conn == null) return;
        if (conn instanceof HttpsURLConnection) {
            SSLSocketFactory f = factory(c);
            if (f != null) ((HttpsURLConnection) conn).setSSLSocketFactory(f);
        }
    }
}
