package com.vscodemobile.reverse;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * APK 逆向工程管理：项目化导入、静态解剖、反编译、资源提取、逆向雷达、双包对比、
 * 条目/Manifest 覆盖编辑与重打包 V1 签名。
 */
public final class ApkProject {

    public interface Progress {
        void onStep(String message);
    }

    public static final class EntryInfo {
        public String name;
        public long size;
        public long compressed;
        public int method;
        public boolean dir;
    }

    public static final class ComponentInfo {
        public String type;
        public String name;
        public boolean exported;
        public int filters;
        public boolean launcher;
    }

    public static final class Info {
        public String fileName = "";
        public String packageName = "";
        public String versionName = "";
        public long versionCode = 0;
        public String appLabel = "";
        public int minSdk = 0;
        public int targetSdk = 0;
        public int compileSdk = 0;
        public long size = 0;
        public String sha256 = "";
        public String md5 = "";
        public int entryCount = 0;
        public int dexCount = 0;
        public int classCount = 0;
        public int methodCount = 0;
        public int fieldCount = 0;
        public int stringCount = 0;
        public int resourceCount = 0;
        public int assetCount = 0;
        public int signatureVersion = 0;
        public boolean signingBlock = false;
        public String certSha256 = "";
        public String certSubject = "";
        public String certIssuer = "";
        public String certNotAfter = "";
        public boolean debuggable = false;
        public boolean allowBackup = false;
        public boolean cleartext = false;
        public List<String> permissions = new ArrayList<>();
        public List<String> dangerousPermissions = new ArrayList<>();
        public List<ComponentInfo> components = new ArrayList<>();
        public List<String> exportedComponents = new ArrayList<>();
        public List<String> nativeAbis = new ArrayList<>();
        public List<String> dexNames = new ArrayList<>();
    }

    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(
            "android.permission.CAMERA", "android.permission.RECORD_AUDIO",
            "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS",
            "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION", "android.permission.READ_SMS",
            "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS", "android.permission.CALL_PHONE",
            "android.permission.READ_PHONE_STATE", "android.permission.READ_CALL_LOG",
            "android.permission.WRITE_CALL_LOG", "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO", "android.permission.POST_NOTIFICATIONS",
            "android.permission.BODY_SENSORS", "android.permission.GET_ACCOUNTS",
            "android.permission.SYSTEM_ALERT_WINDOW", "android.permission.QUERY_ALL_PACKAGES"
    ));

    private final File dir;
    private final File apkFile;
    private final File workDir;
    private final File overridesDir;
    private final File signingDir;
    private final File distDir;

    private Info info;
    private ResourceTable resourceTable;
    private final List<DexFile> dexFiles = new ArrayList<>();
    private final List<String> dexNames = new ArrayList<>();
    private File lastBuiltApk;

    private ApkProject(File dir) {
        this.dir = dir;
        this.apkFile = new File(dir, "original.apk");
        this.workDir = new File(dir, "work");
        this.overridesDir = new File(dir, "overrides");
        this.signingDir = new File(dir, "signing");
        this.distDir = new File(dir, "dist");
        workDir.mkdirs();
        overridesDir.mkdirs();
        signingDir.mkdirs();
        distDir.mkdirs();
    }

    public static ApkProject importStream(File projectsRoot, InputStream in, String displayName, Progress p) throws Exception {
        projectsRoot.mkdirs();
        String base = displayName == null ? "app" : displayName.replaceAll("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]", "_");
        if (base.toLowerCase(Locale.US).endsWith(".apk")) base = base.substring(0, base.length() - 4);
        if (base.isEmpty()) base = "app";
        File d = new File(projectsRoot, base + "_" + (System.currentTimeMillis() / 1000));
        int n = 1;
        while (d.exists()) d = new File(projectsRoot, base + "_" + (System.currentTimeMillis() / 1000) + "_" + (n++));
        d.mkdirs();
        File outApk = new File(d, "original.apk");
        if (p != null) p.onStep("导入 APK 到项目…");
        try (FileOutputStream fos = new FileOutputStream(outApk)) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) fos.write(buf, 0, r);
        }
        ApkProject project = new ApkProject(d);
        project.info = project.analyzeInternal();
        if (p != null) p.onStep("项目已建立：" + d.getName());
        return project;
    }

    public static ApkProject load(File dir) throws Exception {
        ApkProject p = new ApkProject(dir);
        if (!p.apkFile.isFile()) throw new IllegalArgumentException("项目缺少 original.apk");
        p.info = p.analyzeInternal();
        return p;
    }

    public File dir() {
        return dir;
    }

    public File apkFile() {
        return apkFile;
    }

    public File workDir() {
        return workDir;
    }

    public File distDir() {
        return distDir;
    }

    public File lastBuiltApk() {
        return lastBuiltApk;
    }

    public Info info() {
        return info;
    }

    public ResourceTable resourceTable() {
        return resourceTable;
    }

    public List<DexFile> dexFiles() {
        return dexFiles;
    }

    // ================================================================ 解析分析

    private Info analyzeInternal() throws Exception {
        Info in = new Info();
        in.fileName = apkFile.getName();
        in.size = apkFile.length();
        in.sha256 = digestFile("SHA-256");
        in.md5 = digestFile("MD5");
        in.signingBlock = hasSigningBlock(apkFile);
        dexFiles.clear();
        dexNames.clear();
        Set<String> abis = new LinkedHashSet<>();
        String labelRef = null;

        try (ZipFile zf = new ZipFile(apkFile)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                in.entryCount++;
                String n = ze.getName();
                if (n.startsWith("assets/") && !ze.isDirectory()) in.assetCount++;
                if ((n.startsWith("classes") && n.endsWith(".dex"))) dexNames.add(n);
                if (n.startsWith("lib/")) {
                    String[] parts = n.split("/");
                    if (parts.length >= 3) abis.add(parts[1]);
                }
            }
            in.dexNames.addAll(dexNames);
            in.nativeAbis.addAll(abis);
            byte[] manifestBytes = readZip(zf, "AndroidManifest.xml");
            if (manifestBytes == null) throw new IllegalArgumentException("APK 中缺少 AndroidManifest.xml");
            BinaryXml.Doc doc = BinaryXml.parseBinaryDoc(manifestBytes);
            BinaryXml.Element root = doc.root;
            if (root == null) throw new IllegalArgumentException("Manifest 为空");
            in.packageName = safe(root.attr("package"));
            in.versionName = safe(attr(root, "android", "versionName"));
            in.versionCode = parseLong(attr(root, "android", "versionCode"));
            in.compileSdk = (int) parseLong(attr(root, "android", "compileSdkVersion"));
            String manifestXml = BinaryXml.decode(manifestBytes, true);
            File manifestTxt = new File(workDir, "AndroidManifest.xml");
            if (!manifestTxt.exists()) writeText(manifestTxt, manifestXml);

            byte[] arsc = readZip(zf, "resources.arsc");
            if (arsc != null) {
                resourceTable = ResourceTable.parse(arsc);
                in.resourceCount = resourceTable.entries().size();
            }

            for (BinaryXml.Element e : root.children) {
                String tag = e.local;
                if ("uses-sdk".equals(tag)) {
                    in.minSdk = (int) parseLong(attr(e, "android", "minSdkVersion"));
                    in.targetSdk = (int) parseLong(attr(e, "android", "targetSdkVersion"));
                } else if ("uses-permission".equals(tag) || "uses-permission-sdk-23".equals(tag)) {
                    String perm = attr(e, "android", "name");
                    if (perm != null && !perm.isEmpty()) {
                        in.permissions.add(perm);
                        if (DANGEROUS.contains(perm)) in.dangerousPermissions.add(perm);
                    }
                } else if ("application".equals(tag)) {
                    labelRef = attr(e, "android", "label");
                    String dbg = attr(e, "android", "debuggable");
                    in.debuggable = "true".equalsIgnoreCase(dbg) || "1".equals(dbg);
                    String ab = attr(e, "android", "allowBackup");
                    in.allowBackup = ab == null || "true".equalsIgnoreCase(ab) || "1".equals(ab);
                    String ct = attr(e, "android", "usesCleartextTraffic");
                    if (ct == null) in.cleartext = in.targetSdk < 28;
                    else in.cleartext = "true".equalsIgnoreCase(ct) || "1".equals(ct);
                    for (BinaryXml.Element c : e.children) {
                        String t = c.local;
                        if ("activity".equals(t) || "activity-alias".equals(t) || "service".equals(t)
                                || "receiver".equals(t) || "provider".equals(t)) {
                            ComponentInfo ci = new ComponentInfo();
                            ci.type = t;
                            ci.name = safe(attr(c, "android", "name"));
                            int filters = 0;
                            boolean launcher = false;
                            for (BinaryXml.Element sub : c.children) {
                                if (!"intent-filter".equals(sub.local)) continue;
                                filters++;
                                for (BinaryXml.Element act : sub.children) {
                                    if ("category".equals(act.local)
                                            && "android.intent.category.LAUNCHER".equals(attr(act, "android", "name"))) {
                                        launcher = true;
                                    }
                                }
                            }
                            ci.filters = filters;
                            ci.launcher = launcher;
                            String ex = attr(c, "android", "exported");
                            if (ex != null) ci.exported = "true".equalsIgnoreCase(ex) || "1".equals(ex);
                            else ci.exported = filters > 0 && in.targetSdk < 31;
                            in.components.add(ci);
                            if (ci.exported) in.exportedComponents.add(ci.type + " " + ci.name);
                        }
                    }
                }
            }

            // 证书解析（V1）
            ZipEntry certEntry = null;
            Enumeration<? extends ZipEntry> en2 = zf.entries();
            while (en2.hasMoreElements()) {
                ZipEntry ze = en2.nextElement();
                String n = ze.getName().toUpperCase(Locale.US);
                if (n.startsWith("META-INF/") && n.indexOf('/', 9) < 0
                        && (n.endsWith(".RSA") || n.endsWith(".DSA") || n.endsWith(".EC"))) {
                    certEntry = ze;
                    break;
                }
            }
            if (certEntry != null) {
                try {
                    byte[] certBytes = toBytes(zf.getInputStream(certEntry));
                    X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                            .generateCertificate(new java.io.ByteArrayInputStream(certBytes));
                    in.signatureVersion = 1;
                    in.certSubject = cert.getSubjectDN().getName();
                    in.certIssuer = cert.getIssuerDN().getName();
                    in.certNotAfter = cert.getNotAfter().toString();
                    in.certSha256 = hex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
                } catch (Exception ignored) {
                }
            }
        }

        for (String dn : dexNames) {
            try (ZipFile zf = new ZipFile(apkFile)) {
                byte[] dexBytes = readZip(zf, dn);
                if (dexBytes == null) continue;
                DexFile dex = new DexFile(dexBytes);
                dexFiles.add(dex);
                in.dexCount++;
                in.classCount += dex.classCount();
                in.methodCount += dex.methodCount();
                in.fieldCount += dex.fieldCount();
                in.stringCount += dex.stringCount();
            } catch (Exception ignored) {
            }
        }
        in.appLabel = resolveString(labelRef);
        if (in.appLabel == null || in.appLabel.isEmpty()) in.appLabel = in.packageName;
        return in;
    }

    private String resolveString(String value) {
        if (value == null) return "";
        if (value.startsWith("@0x") && resourceTable != null) {
            try {
                int id = (int) Long.parseLong(value.substring(3), 16);
                ResourceTable.Entry e = resourceTable.resolve(id);
                if (e != null) return e.value != null ? e.value : "";
            } catch (Exception ignored) {
            }
        }
        return value;
    }

    private static String attr(BinaryXml.Element e, String prefix, String local) {
        String v = e.attr(prefix, local);
        if (v == null) v = e.attr(local);
        return v;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static long parseLong(String s) {
        if (s == null) return 0;
        try {
            s = s.trim();
            if (s.startsWith("0x") || s.startsWith("0X")) return Long.parseLong(s.substring(2), 16);
            return Long.parseLong(s);
        } catch (Exception e) {
            return 0;
        }
    }

    // ================================================================ 摘要与报告

    public String summaryText() {
        Info i = info;
        StringBuilder sb = new StringBuilder();
        sb.append(i.fileName).append("  ·  ").append(formatBytes(i.size)).append('\n');
        sb.append("包名：").append(i.packageName).append('\n');
        sb.append("版本：").append(i.versionName).append("（").append(i.versionCode).append("）\n");
        sb.append("应用名：").append(i.appLabel).append('\n');
        sb.append("SDK：min ").append(i.minSdk).append(" / target ").append(i.targetSdk).append(" / compile ").append(i.compileSdk).append('\n');
        sb.append("SHA-256：").append(i.sha256).append('\n');
        sb.append("签名：").append(i.certSubject.isEmpty()
                ? (i.signingBlock ? "仅检测到 APK Signature Scheme v2/v3 签名块（证书未解析）" : "未检测到 V1 证书")
                : i.certSubject).append('\n');
        if (!i.certSha256.isEmpty()) sb.append("证书指纹：").append(i.certSha256).append('\n');
        sb.append("ZIP 条目：").append(i.entryCount).append("  ·  DEX：").append(i.dexCount)
                .append("  ·  类：").append(i.classCount).append("  ·  方法：").append(i.methodCount).append('\n');
        sb.append("字符串：").append(i.stringCount).append("  ·  资源项：").append(i.resourceCount).append('\n');
        sb.append("Native ABI：").append(i.nativeAbis.isEmpty() ? "-" : join(i.nativeAbis)).append('\n');
        sb.append("权限：").append(i.permissions.size()).append(" 个，其中危险权限 ").append(i.dangerousPermissions.size()).append(" 个\n");
        sb.append("组件：").append(i.components.size()).append(" 个，其中导出 ").append(i.exportedComponents.size()).append(" 个\n");
        return sb.toString();
    }

    public String manifestText() throws Exception {
        File f = new File(workDir, "AndroidManifest.xml");
        if (f.isFile()) return readText(f);
        try (ZipFile zf = new ZipFile(apkFile)) {
            byte[] b = readZip(zf, "AndroidManifest.xml");
            String xml = BinaryXml.decode(b, true);
            writeText(f, xml);
            return xml;
        }
    }

    public int setManifestText(String xml) throws Exception {
        byte[] bin = BinaryXml.encode(xml);
        writeBytes(new File(workDir, "AndroidManifest.xml.bin"), bin);
        writeText(new File(workDir, "AndroidManifest.xml"), xml);
        return bin.length;
    }

    public void clearManifestOverride() {
        new File(workDir, "AndroidManifest.xml.bin").delete();
    }

    public String resetManifestText() throws Exception {
        clearManifestOverride();
        File f = new File(workDir, "AndroidManifest.xml");
        if (f.exists()) f.delete();
        return manifestText();
    }

    public String commandSummary() {
        return "project=" + dir.getAbsolutePath()
                + "\n  original=" + apkFile.getAbsolutePath()
                + "\n  manifest=" + new File(workDir, "AndroidManifest.xml").getAbsolutePath()
                + "\n  smali=" + new File(workDir, "smali").getAbsolutePath()
                + "\n  unpacked=" + new File(workDir, "unpacked").getAbsolutePath()
                + "\n  dist=" + distDir.getAbsolutePath();
    }

    // ================================================================ 解包 / 反编译 / 资源 / 雷达

    public String decompileDex(Progress p) throws Exception {
        File smaliRoot = new File(workDir, "smali");
        int totalClasses = 0, totalMethods = 0;
        for (int i = 0; i < dexNames.size(); i++) {
            String dn = dexNames.get(i);
            try (ZipFile zf = new ZipFile(apkFile)) {
                byte[] dexBytes = readZip(zf, dn);
                if (dexBytes == null) continue;
                DexFile dex = new DexFile(dexBytes);
                String base = dn.substring(0, dn.length() - 4);
                File out = new File(smaliRoot, base);
                if (p != null) p.onStep("反编译 " + dn + "（" + dex.classCount() + " 个类）…");
                final int fi = i + 1;
                dex.decompileTo(out, msg -> {
                    if (p != null) p.onStep("[" + fi + "/" + dexNames.size() + "] " + msg);
                });
                totalClasses += dex.classCount();
                totalMethods += dex.methodCount();
            }
        }
        return "Smali 反编译完成\nDEX：" + dexNames.size() + " 个\n类：" + totalClasses + "\n方法：" + totalMethods
                + "\n输出目录：" + smaliRoot.getAbsolutePath();
    }

    public String extractAll(Progress p) throws Exception {
        File outRoot = new File(workDir, "unpacked");
        outRoot.mkdirs();
        String canonRoot = outRoot.getCanonicalPath();
        int files = 0;
        long bytes = 0;
        try (ZipFile zf = new ZipFile(apkFile)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                String name = ze.getName().replace('\\', '/');
                if (name.startsWith("/") || name.contains("..")) continue;
                File out = new File(outRoot, name);
                String canon = out.getCanonicalPath();
                if (!canon.startsWith(canonRoot + File.separator) && !canon.equals(canonRoot)) continue;
                if (ze.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = zf.getInputStream(ze); FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        fos.write(buf, 0, r);
                        bytes += r;
                    }
                }
                files++;
                if (p != null && files % 50 == 0) p.onStep("解包 " + files + " 个文件…");
            }
        }
        return "全量解包完成\n文件：" + files + " 个\n解压大小：" + formatBytes(bytes)
                + "\n输出目录：" + outRoot.getAbsolutePath();
    }

    public String dumpResources() throws Exception {
        if (resourceTable == null) {
            try (ZipFile zf = new ZipFile(apkFile)) {
                byte[] arsc = readZip(zf, "resources.arsc");
                if (arsc != null) resourceTable = ResourceTable.parse(arsc);
            }
        }
        String text = resourceTable == null ? "该 APK 没有 resources.arsc 资源表" : resourceTable.dumpText(4000);
        File out = new File(workDir, "resources.txt");
        writeText(out, text);
        return text + "\n\n已写入：" + out.getAbsolutePath();
    }

    public String buildRadar() throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("APK 逆向雷达\n");
        sb.append("文件：").append(info.fileName).append("  ·  ").append(formatBytes(info.size)).append('\n');
        sb.append("包名：").append(info.packageName).append("  ·  版本：").append(info.versionName).append('\n');
        sb.append("========================================\n\n");
        sb.append("[Manifest 风险面]\n");
        sb.append("可调试 debuggable：").append(info.debuggable ? "是" : "否").append('\n');
        sb.append("允许备份 allowBackup：").append(info.allowBackup ? "是" : "否").append('\n');
        sb.append("明文流量 cleartext：").append(info.cleartext ? "是（targetSdk < 28 默认允许）" : "否").append('\n');
        sb.append("导出组件：").append(info.exportedComponents.size()).append(" 个\n");
        for (String c : info.exportedComponents) sb.append("  · ").append(c).append('\n');
        sb.append("危险权限：").append(info.dangerousPermissions.size()).append(" 个\n");
        for (String c : info.dangerousPermissions) sb.append("  · ").append(c).append('\n');
        sb.append("签名主体：").append(info.certSubject.isEmpty() ? "未检测到 V1 证书" : info.certSubject).append('\n');
        sb.append("证书 SHA-256：").append(info.certSha256.isEmpty() ? "-" : info.certSha256).append("\n\n");

        sb.append("[DEX 情报扫描]\n");
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        LinkedHashSet<String> ips = new LinkedHashSet<>();
        LinkedHashMap<String, Integer> apiHits = new LinkedHashMap<>();
        // 关键词在运行时拼接，避免扫描本工具自身 APK 时把扫描表的字面量误判为目标特征
        String[][] keys = {
                {"动态加载", k("Dex","ClassLoader")}, {"内存加载", k("InMemory", k("Dex","ClassLoader"))},
                {"类加载器", k("Path", k("Class","Loader"))},
                {"反射调用", k("Class","forName")}, {"反射调用", k("getDeclared","Method")},
                {"命令执行", k("Runtime;->","exec")},
                {"进程构建", k("Process","Builder")}, {"Root 探测", k("Mag","isk")},
                {"Hook 框架", k("fri","da")}, {"注入框架", k("xpo","sed")}, {"无障碍", k("Accessibility","Service")},
                {"短信", k("Sms","Manager")}, {"设备标识", k("getDevice","Id")}, {"IMEI", k("getIme","i")},
                {"WebView", k("Web","View")}, {"JS 桥", k("addJavascript","Interface")},
                {"AES", k("javax/crypto/","Cipher")}, {"证书", k("X509","Certificate")},
                {"网络", k("HttpURL","Connection")}, {"OkHttp", k("ok","http")}, {"Socket", k("java/net/","Socket")},
                {"数据库", k("SQLite","Database")}, {"Native 加载", k("System;->load","Library")}
        };
        for (String[] kk : keys) apiHits.put(kk[0] + " · " + kk[1], 0);
        Pattern p2 = Pattern.compile("(?i)\\b(?:https?|ftp)://[^\\s\"'<>]+");
        Pattern p3 = Pattern.compile("(?<![0-9])(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d+)?");
        Pattern suPat = Pattern.compile("(?i)(^|[\\s/\"'=:(])su([\\s/\"'):;-]|$)");
        for (DexFile dex : dexFiles) {
            for (String s : dex.strings()) {
                if (s == null || s.isEmpty()) continue;
                String low = s.toLowerCase(Locale.US);
                for (String[] kk : keys) {
                    boolean hit = low.contains(kk[1].toLowerCase(Locale.US));
                    if (hit) apiHits.put(kk[0] + " · " + kk[1], apiHits.get(kk[0] + " · " + kk[1]) + 1);
                }
                if (suPat.matcher(s).find()) {
                    String label = "Root 探测 · su";
                    Integer prev = apiHits.get(label);
                    apiHits.put(label, prev == null ? 1 : prev + 1);
                }
                Matcher m2 = p2.matcher(s);
                while (m2.find() && urls.size() < 200) urls.add(m2.group());
                if (s.indexOf('.') >= 0) {
                    Matcher m3 = p3.matcher(s);
                    while (m3.find() && ips.size() < 100) ips.add(m3.group());
                }
            }
        }
        sb.append("扫描字符串：").append(info.stringCount).append(" 条\n");
        sb.append("敏感特征字符串命中（按 DEX 字符串池聚类，不等于实际调用次数）：\n");
        for (Map.Entry<String, Integer> en : apiHits.entrySet()) {
            if (en.getValue() > 0) sb.append("  · ").append(en.getKey()).append("：").append(en.getValue()).append(" 处\n");
        }
        sb.append("网络 URL：").append(urls.size()).append(" 个\n");
        for (String u : urls) sb.append("  · ").append(u).append('\n');
        sb.append("IP 地址：").append(ips.size()).append(" 个\n");
        for (String u : ips) sb.append("  · ").append(u).append('\n');
        sb.append("\n提示：以上为静态特征聚类，不代表 APK 存在恶意行为；请结合业务场景人工核验。\n");

        String text = sb.toString();
        File out = new File(workDir, "radar.txt");
        writeText(out, text);
        return text + "\n已写入：" + out.getAbsolutePath();
    }

    public List<String> search(String query, int limit) {
        List<String> out = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return out;
        for (int i = 0; i < dexFiles.size(); i++) {
            List<String> r = dexFiles.get(i).search(query, limit);
            for (String s : r) {
                out.add("DEX" + (i + 1) + "  " + s);
                if (out.size() >= limit) return out;
            }
        }
        return out;
    }

    // ================================================================ 条目覆盖编辑与重打包

    public List<EntryInfo> listEntries() throws Exception {
        List<EntryInfo> out = new ArrayList<>();
        try (ZipFile zf = new ZipFile(apkFile)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                EntryInfo ei = new EntryInfo();
                ei.name = ze.getName();
                ei.size = ze.getSize();
                ei.compressed = ze.getCompressedSize();
                ei.method = ze.getMethod();
                ei.dir = ze.isDirectory();
                out.add(ei);
            }
        }
        return out;
    }

    public byte[] readEntry(String name) throws Exception {
        try (ZipFile zf = new ZipFile(apkFile)) {
            return readZip(zf, name);
        }
    }

    public String readEntryText(String name) throws Exception {
        byte[] b = readEntry(name);
        if (b == null) return null;
        return toText(b);
    }

    public void putOverride(String entryName, byte[] data) throws Exception {
        File f = overrideFile(entryName);
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        writeBytes(f, data);
    }

    public void putTextEntry(String entryName, String text) throws Exception {
        putOverride(entryName, text.getBytes(StandardCharsets.UTF_8));
    }

    public void removeOverride(String entryName) throws Exception {
        File f = overrideFile(entryName);
        if (f.isFile()) f.delete();
    }

    public List<String> listOverrides() {
        List<String> out = new ArrayList<>();
        scanOverrides(overridesDir, "", out);
        Collections.sort(out);
        return out;
    }

    private void scanOverrides(File base, String prefix, List<String> out) {
        File[] files = base.listFiles();
        if (files == null) return;
        for (File f : files) {
            String rel = prefix.isEmpty() ? f.getName() : prefix + "/" + f.getName();
            if (f.isDirectory()) scanOverrides(f, rel, out);
            else out.add(rel);
        }
    }

    private File overrideFile(String entryName) throws Exception {
        if (entryName == null || entryName.isEmpty()) throw new IllegalArgumentException("条目名为空");
        String clean = entryName.replace('\\', '/');
        if (clean.startsWith("/") || clean.contains("..")) throw new IllegalArgumentException("非法条目名");
        File f = new File(overridesDir, clean);
        String root = overridesDir.getCanonicalPath();
        String canon = f.getCanonicalPath();
        if (!canon.startsWith(root + File.separator)) throw new IllegalArgumentException("条目路径越界");
        return f;
    }

    public String buildSignedApk(Progress p) throws Exception {
        if (p != null) p.onStep("重新打包 APK（应用条目与 Manifest 覆盖）…");
        File unsigned = new File(workDir, "unsigned.apk");
        File manifestOverride = new File(workDir, "AndroidManifest.xml.bin");
        try (ZipFile zin = new ZipFile(apkFile);
             ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(unsigned))) {
            Set<String> written = new HashSet<>();
            // 先写 AndroidManifest.xml，保持入口在前
            ZipEntry manifestEntry = zin.getEntry("AndroidManifest.xml");
            byte[] manifestData;
            if (manifestOverride.isFile()) manifestData = readFile(manifestOverride);
            else manifestData = manifestEntry == null ? null : readZip(zin, "AndroidManifest.xml");
            if (manifestData != null) {
                copyEntry(zos, "AndroidManifest.xml", manifestData,
                        manifestEntry == null ? ZipEntry.DEFLATED : manifestEntry.getMethod(),
                        manifestEntry == null ? 0 : manifestEntry.getTime());
                written.add("AndroidManifest.xml");
            }
            Enumeration<? extends ZipEntry> en = zin.entries();
            while (en.hasMoreElements()) {
                ZipEntry ze = en.nextElement();
                String name = ze.getName();
                if ("AndroidManifest.xml".equals(name)) continue;
                if (isSignatureFile(name)) continue;
                byte[] over = readOverrideIfExists(name);
                if (over != null) {
                    copyEntry(zos, name, over, ze.getMethod(), ze.getTime());
                } else if (ze.isDirectory()) {
                    copyEntry(zos, name, new byte[0], ZipEntry.STORED, ze.getTime());
                } else {
                    byte[] data = readZip(zin, name);
                    copyEntry(zos, name, data, ze.getMethod(), ze.getTime());
                }
                written.add(name);
            }
            // 处理新增覆盖条目
            for (String name : listOverrides()) {
                if (written.contains(name)) continue;
                byte[] data = readFile(overrideFile(name));
                copyEntry(zos, name, data, ZipEntry.DEFLATED, System.currentTimeMillis());
            }
        }
        File out = new File(distDir, baseName() + "-resigned.apk");
        ApkSigner.signV1(unsigned, out, signingDir, msg -> { if (p != null) p.onStep(msg); });
        lastBuiltApk = out;
        String sha = digestFileOf(out, "SHA-256");
        String msg = "重打包并签名完成\n输出：" + out.getAbsolutePath() + "\n大小：" + formatBytes(out.length())
                + "\nSHA-256：" + sha + "\n签名：V1（JAR 签名，项目专属 RSA 2048 自签名证书）\n"
                + "提示：本工具生成 V1 签名；部分 Android 11+ 设备对仅 V1 签名的包可能要求 V2/V3，请按设备策略测试。";
        writeText(new File(workDir, "last_build.txt"), msg);
        return msg;
    }

    private String baseName() {
        String n = info.fileName;
        if (n.toLowerCase(Locale.US).endsWith(".apk")) n = n.substring(0, n.length() - 4);
        return n.replaceAll("[^A-Za-z0-9._\\-]", "_");
    }

    private byte[] readOverrideIfExists(String name) throws Exception {
        File f = overrideFile(name);
        if (!f.isFile()) return null;
        return readFile(f);
    }

    private static void copyEntry(ZipOutputStream zos, String name, byte[] data, int method, long time) throws IOException {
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

    private static boolean isSignatureFile(String name) {
        if (name == null || !name.startsWith("META-INF/")) return false;
        if (name.equals("META-INF/MANIFEST.MF")) return true;
        if (name.indexOf('/', 9) >= 0) return false;
        String n = name.toUpperCase(Locale.US);
        return n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".DSA") || n.endsWith(".EC");
    }

    // ================================================================ 双包对比

    public String compareWith(ApkProject b) throws Exception {
        ApkProject a = this;
        StringBuilder sb = new StringBuilder();
        sb.append("APK 双包对比\nA：").append(a.info.fileName).append("  ").append(a.info.packageName).append(" ").append(a.info.versionName).append('\n');
        sb.append("B：").append(b.info.fileName).append("  ").append(b.info.packageName).append(" ").append(b.info.versionName).append("\n\n");
        if (!a.info.sha256.equals(b.info.sha256)) sb.append("SHA-256：不同\n");
        else sb.append("SHA-256：完全相同\n");
        sb.append("大小：").append(formatBytes(a.info.size)).append(" → ").append(formatBytes(b.info.size)).append('\n');
        sb.append("版本码：").append(a.info.versionCode).append(" → ").append(b.info.versionCode).append('\n');
        sb.append("类 / 方法：").append(a.info.classCount).append(" / ").append(a.info.methodCount)
                .append(" → ").append(b.info.classCount).append(" / ").append(b.info.methodCount).append("\n\n");

        compareSet(sb, "权限", new LinkedHashSet<>(a.info.permissions), new LinkedHashSet<>(b.info.permissions));
        compareSet(sb, "导出组件", new LinkedHashSet<>(a.info.exportedComponents), new LinkedHashSet<>(b.info.exportedComponents));
        compareSet(sb, "Native ABI", new LinkedHashSet<>(a.info.nativeAbis), new LinkedHashSet<>(b.info.nativeAbis));

        Map<String, String> ma = new LinkedHashMap<>();
        Map<String, String> mb = new LinkedHashMap<>();
        try (ZipFile za = new ZipFile(a.apkFile); ZipFile zb = new ZipFile(b.apkFile)) {
            for (ZipEntry ze : Collections.list(za.entries())) {
                if (!ze.isDirectory()) ma.put(ze.getName(), ze.getSize() + ":" + ze.getCrc());
            }
            for (ZipEntry ze : Collections.list(zb.entries())) {
                if (!ze.isDirectory()) mb.put(ze.getName(), ze.getSize() + ":" + ze.getCrc());
            }
        }
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (String k : mb.keySet()) {
            if (!ma.containsKey(k)) added.add(k);
            else if (!ma.get(k).equals(mb.get(k))) changed.add(k);
        }
        for (String k : ma.keySet()) if (!mb.containsKey(k)) removed.add(k);
        sb.append("[ZIP 条目变化] 新增 ").append(added.size()).append(" · 删除 ").append(removed.size())
                .append(" · 修改 ").append(changed.size()).append('\n');
        appendList(sb, "新增", added, 60);
        appendList(sb, "删除", removed, 60);
        appendList(sb, "修改", changed, 80);

        // 类集合对比
        Set<String> ca = new LinkedHashSet<>();
        Set<String> cb = new LinkedHashSet<>();
        for (DexFile d : a.dexFiles) for (DexFile.ClassInfo c : d.classes()) if (c.descriptor != null) ca.add(c.descriptor);
        for (DexFile d : b.dexFiles) for (DexFile.ClassInfo c : d.classes()) if (c.descriptor != null) cb.add(c.descriptor);
        compareSet(sb, "DEX 类", ca, cb);
        return sb.toString();
    }

    private static void compareSet(StringBuilder sb, String title, Set<String> a, Set<String> b) {
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        for (String s : b) if (!a.contains(s)) added.add(s);
        for (String s : a) if (!b.contains(s)) removed.add(s);
        sb.append('[').append(title).append("] 新增 ").append(added.size()).append(" · 删除 ").append(removed.size()).append('\n');
        appendList(sb, "新增", added, 80);
        appendList(sb, "删除", removed, 80);
        sb.append('\n');
    }

    private static void appendList(StringBuilder sb, String label, List<String> list, int max) {
        if (list.isEmpty()) return;
        for (int i = 0; i < list.size() && i < max; i++) sb.append("  + ").append(label).append("  ").append(list.get(i)).append('\n');
        if (list.size() > max) sb.append("  ... 其余 ").append(list.size() - max).append(" 项省略\n");
    }

    // ================================================================ 工具方法

    private static String k(String a, String b) {
        return new StringBuilder(a).append(b).toString();
    }

    public static String formatBytes(long n) {
        if (n < 1024) return n + " B";
        double v = n;
        String[] units = {"KB", "MB", "GB"};
        int u = -1;
        do {
            v /= 1024.0;
            u++;
        } while (v >= 1024 && u < units.length - 1);
        return String.format(Locale.US, "%.1f %s", v, units[u]);
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    private static boolean hasSigningBlock(File f) throws IOException {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r")) {
            long len = raf.length();
            int tail = (int) Math.min(len, 65557);
            byte[] buf = new byte[tail];
            raf.seek(len - tail);
            raf.readFully(buf);
            int eocd = -1;
            for (int i = tail - 22; i >= 0; i--) {
                if ((buf[i] & 0xff) == 0x50 && (buf[i + 1] & 0xff) == 0x4b
                        && (buf[i + 2] & 0xff) == 0x05 && (buf[i + 3] & 0xff) == 0x06) {
                    eocd = i;
                    break;
                }
            }
            if (eocd < 0) return false;
            long cdOff = ((long) (buf[eocd + 16] & 0xff))
                    | ((long) (buf[eocd + 17] & 0xff) << 8)
                    | ((long) (buf[eocd + 18] & 0xff) << 16)
                    | ((long) (buf[eocd + 19] & 0xff) << 24);
            if (cdOff < 32 || cdOff + 24 > len) return false;
            raf.seek(cdOff - 16);
            byte[] magic = new byte[16];
            raf.readFully(magic);
            return "APK Sig Block 42".equals(new String(magic, StandardCharsets.US_ASCII));
        }
    }

    private String digestFile(String alg) throws Exception {
        return digestFileOf(apkFile, alg);
    }

    private static String digestFileOf(File f, String alg) throws Exception {
        MessageDigest md = MessageDigest.getInstance(alg);
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
        }
        return hex(md.digest());
    }

    private static byte[] readZip(ZipFile zf, String name) throws IOException {
        ZipEntry ze = zf.getEntry(name);
        if (ze == null || ze.isDirectory()) return null;
        return toBytes(zf.getInputStream(ze));
    }

    private static byte[] toBytes(InputStream in) throws IOException {
        try (InputStream is = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = is.read(buf)) > 0) bos.write(buf, 0, r);
            return bos.toByteArray();
        }
    }

    private static byte[] readFile(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            return toBytes(in);
        }
    }

    private static String readText(File f) throws IOException {
        return new String(readFile(f), StandardCharsets.UTF_8);
    }

    private static void writeBytes(File f, byte[] data) throws IOException {
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
    }

    private static void writeText(File f, String text) throws IOException {
        writeBytes(f, text.getBytes(StandardCharsets.UTF_8));
    }

    public static String toText(byte[] data) {
        if (data == null) return null;
        int check = Math.min(data.length, 2048);
        int suspicious = 0;
        for (int i = 0; i < check; i++) {
            int b = data[i] & 0xff;
            if (b == 0) return null;
            if (b < 9 || (b > 13 && b < 32)) suspicious++;
        }
        if (check > 0 && suspicious * 20 > check) return null;
        return new String(data, StandardCharsets.UTF_8);
    }

    private static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    public static List<ApkProject> listProjects(File projectsRoot) {
        List<ApkProject> out = new ArrayList<>();
        File[] dirs = projectsRoot.listFiles();
        if (dirs == null) return out;
        Arrays.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            if (new File(d, "original.apk").isFile()) {
                try {
                    out.add(load(d));
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }
}