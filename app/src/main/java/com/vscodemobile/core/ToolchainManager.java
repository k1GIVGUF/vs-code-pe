package com.vscodemobile.core;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.system.ErrnoException;
import android.system.Os;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/**
 * 内置工具链管理（离线）。
 *
 * APK assets 中打包了一份面向 arm64-v8a 的完整 Termux 工具链（Clang/LLVM、Python、
 * Node.js、OpenJDK + Kotlin + Gradle + Maven、Go、Rust、Ruby、PHP、Lua、Git、CMake 等）。
 * 首次启动时在应用私有目录（files/usr）中解压，之后全程离线可用。
 *
 * Android 10+ 对 targetSdk>=29 的应用禁止执行可写目录中的程序，因此本应用把 targetSdk
 * 固定在 28（与 Termux 使用同一套机制），并借助内置 proot 把
 * /data/data/com.termux/files/usr 映射到应用私有前缀，使工具链里写死的绝对路径全部可用。
 */
public final class ToolchainManager {

    /** 工具链内部的“标准前缀”（Termux 二进制里写死的路径），通过 proot 绑定到应用私有目录。 */
    public static final String GUEST_PREFIX = "/data/data/com.termux/files/usr";
    public static final String GUEST_HOME = "/data/data/com.termux/files/home";

    private static final String ASSET_TAR = "toolchain.pak";
    private static final String DOWNLOAD_NAME = "toolchain_download.pak";
    private static final String MARKER = ".vscm_toolchain_ready";
    /** 默认工具链镜像（gzip 压缩的 GNU tar，约 1.0 GB；支持 Range 断点续传） */
    // v5.0.1：旧的 aka.doubaocdn.com 两个短链已失效（HEAD 404 / Range 403），
    // 默认源改为 GitHub Release 资产 + 国内加速镜像；用户可在 设置→工具链下载源 覆盖。
    public static final String URL_GITHUB = "https://github.com/k1GIVGUF/vs-code-pe/releases/download/toolchain-v3/toolchain.pak";
    /** v5.2.0（520 修订）：所有内置下载源统一指向 GitHub 加速地址（镜像前缀 + GitHub 官方下载链接）。 */
    public static final String URL_MIRROR = "https://ghproxy.net/" + URL_GITHUB;
    public static final String URL_PRIMARY = URL_MIRROR;
    /** 兼容旧引用 */
    public static final String URL_SECONDARY = URL_MIRROR;
    /**
     * v5.2.0：在线版内置多条 GitHub 加速源，全部由 GitHub Release 官方链接拼接加速前缀，
     * 不依赖任何第三方网盘/短链；加速源全部失败时再回退 GitHub 直连。
     * 用户自定义源优先级最高。
     */
    private static final String[] URLS_BUILTIN = new String[]{
            URL_MIRROR,
            "https://gh-proxy.com/" + URL_GITHUB,
            "https://gh-proxy.org/" + URL_GITHUB,
            "https://ghproxy.cfd/" + URL_GITHUB,
            URL_GITHUB
    };
    public static final long EXPECTED_ARCHIVE_BYTES = 1049165189L;
    private static final String HOME_MARKER = ".vscm_home_ready";

    public interface Progress {
        void onProgress(long extractedBytes, String currentPath);
    }

    public interface Callback {
        void onDone(boolean ok, String message);
    }

    /** 下载 / 解压统一进度回调（均在主线程回调） */
    public interface Transfer {
        /** phase = "download" / "extract" / "verify"；current 为字节数；speedBps 仅下载阶段有效 */
        void onUpdate(String phase, long current, long total, long speedBps, String detail);
    }

    private static final Object LOCK = new Object();
    private static boolean installing = false;
    private static volatile boolean lastFailed = false;
    private static volatile String lastError = "";
    private static long lastBytes = 0;
    private static final List<Progress> progressListeners = new ArrayList<>();
    private static final List<Transfer> transferListeners = new ArrayList<>();
    private static final List<Callback> callbacks = new ArrayList<>();
    private static volatile long downloadSpeedBps = 0;

    private ToolchainManager() {
    }

    public static File prefixDir(Context c) {
        return new File(c.getFilesDir(), "usr");
    }

    public static File homeDir(Context c) {
        return new File(c.getFilesDir(), "home");
    }

    public static File tmpDir(Context c) {
        return new File(c.getFilesDir(), "toolchain-tmp");
    }

    /** 尚未解压的压缩包缓存（位于应用私有目录，解压成功后自动删除） */
    public static File downloadFile(Context c) {
        return new File(c.getFilesDir(), DOWNLOAD_NAME);
    }

    /** 安装包是否内置完整工具链（离线版）。在线版不包含 assets/toolchain.pak。 */
    public static boolean hasBundledArchive(Context c) {
        if (c == null) return false;
        try {
            AssetFileDescriptor fd = c.getApplicationContext().getAssets().openFd(ASSET_TAR);
            try {
                return fd.getLength() > 500L * 1024 * 1024;
            } finally {
                try { fd.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {
        }
        try (InputStream in = c.getApplicationContext().getAssets().open(ASSET_TAR)) {
            return in.read() >= 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 当前安装的是完整离线版（内置工具链）还是精简在线版。 */
    public static boolean isOfflineEdition(Context c) {
        return hasBundledArchive(c);
    }

    public static String editionLabel(Context c) {
        return isOfflineEdition(c) ? "完整离线版（内置工具链）" : "在线版（精简包）";
    }

    /** 按优先级返回下载源：用户自定义源（如有）→ 内置直连源 → 多条内置备用镜像（去重）。 */
    public static String[] resolveUrls(Context c) {
        List<String> list = new ArrayList<>();
        try {
            String custom = new Prefs(c).toolchainUrl();
            if (custom != null && !custom.trim().isEmpty()) list.add(custom.trim());
        } catch (Throwable ignored) {
        }
        for (String u : URLS_BUILTIN) {
            if (u != null && !u.trim().isEmpty() && !list.contains(u)) list.add(u);
        }
        return list.toArray(new String[0]);
    }

    public static boolean hasPartialDownload(Context c) {
        return partialDownloadBytes(c) > 0;
    }

    /** 已缓存但尚未解压的字节数（分段目录 + 单文件缓存） */
    public static long partialDownloadBytes(Context c) {
        long sum = 0;
        File f = downloadFile(c);
        if (f.isFile()) sum += f.length();
        File parts = new File(c.getFilesDir(), DownloadEngine.PARTS_DIR);
        if (parts.isDirectory()) sum += DownloadEngine.partsBytes(parts, EXPECTED_ARCHIVE_BYTES);
        return sum;
    }

    /** 删除下载缓存（用于「重新下载」修复损坏的压缩包） */
    public static void clearDownloadCache(Context c) {
        try {
            File f = downloadFile(c);
            if (f.exists()) f.delete();
        } catch (Exception ignored) {
        }
        try {
            DownloadEngine.deleteParts(new File(c.getFilesDir(), DownloadEngine.PARTS_DIR));
        } catch (Exception ignored) {
        }
    }

    public static boolean isReady(Context c) {
        if (c == null) return false;
        File p = prefixDir(c);
        return new File(p, MARKER).isFile()
                && new File(p, "bin/proot").isFile()
                && new File(p, "bin/bash").isFile();
    }

    public static boolean isInstalling() {
        synchronized (LOCK) {
            return installing;
        }
    }

    /**
     * 首次启动调用：已就绪则立即回调；否则联网下载并解压（主线程回调）。
     * 下载支持断点续传，解压成功后自动删除压缩包，整个过程只需执行一次。
     */
    public static void ensureInstalled(Context c, Progress p, Callback cb) {
        ensureInstalled(c, null, p, cb);
    }

    public static void ensureInstalled(Context c, Transfer t, Progress p, Callback cb) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        if (isReady(app)) {
            if (cb != null) postCallback(cb, true, "内置工具链已就绪");
            return;
        }
        boolean start = false;
        synchronized (LOCK) {
            if (t != null) transferListeners.add(t);
            if (p != null) progressListeners.add(p);
            if (cb != null) callbacks.add(cb);
            if (!installing) {
                installing = true;
                lastFailed = false;
                lastError = "";
                start = true;
            }
        }
        if (start) {
            final String[] urls = resolveUrls(app);
            new Thread(() -> installInternal(app, urls), "vscm-toolchain-install").start();
        }
    }

    /** 重新下载并解压（修复损坏的工具链）；会删除旧前缀并重新走一次性流程。 */
    public static void reinstall(Context c, Transfer t, Progress p, Callback cb) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        synchronized (LOCK) {
            if (installing) {
                if (cb != null) postCallback(cb, false, "工具链正在准备中，请稍候");
                return;
            }
            installing = true;
            lastFailed = false;
            lastError = "";
            if (t != null) transferListeners.add(t);
            if (p != null) progressListeners.add(p);
            if (cb != null) callbacks.add(cb);
        }
        final String[] urls = resolveUrls(app);
        new Thread(() -> {
            try {
                deleteRecursive(prefixDir(app));
                new File(prefixDir(app), MARKER).delete();
            } catch (Exception ignored) {
            }
            clearDownloadCache(app);
            installInternal(app, urls);
        }, "vscm-toolchain-reinstall").start();
    }

    /** 兼容旧调用：不带 Transfer 的重新安装 */
    public static void reinstall(Context c, Progress p, Callback cb) {
        reinstall(c, null, p, cb);
    }

    private static void postCallback(final Callback cb, final boolean ok, final String msg) {
        new Handler(Looper.getMainLooper()).post(() -> cb.onDone(ok, msg));
    }

    private static void notifyProgress(final long bytes, final String path) {
        final List<Progress> snapshot;
        final List<Transfer> transfers;
        synchronized (LOCK) {
            snapshot = new ArrayList<>(progressListeners);
            transfers = new ArrayList<>(transferListeners);
        }
        new Handler(Looper.getMainLooper()).post(() -> {
            for (Progress p : snapshot) {
                try {
                    p.onProgress(bytes, path);
                } catch (Exception ignored) {
                }
            }
            for (Transfer t : transfers) {
                try {
                    t.onUpdate("extract", bytes, 0, 0, path);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private static void notifyTransfer(String phase, long current, long total, long speed, String detail) {
        final List<Transfer> transfers;
        synchronized (LOCK) {
            transfers = new ArrayList<>(transferListeners);
        }
        if (transfers.isEmpty()) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            for (Transfer t : transfers) {
                try {
                    t.onUpdate(phase, current, total, speed, detail);
                } catch (Exception ignored) {
                }
            }
        });
    }

    // ============================================================ 下载源探测与诊断（v5.0.1）

    /** 单个下载源的探测结果。 */
    public static final class UrlProbe {
        public String url;
        public boolean ok;
        public int code = -1;
        public long length = -1;
        public String detail = "";
    }

    /** 逐个探测下载源（HEAD，失败时退回 Range GET 0-0），返回探测列表（保持传入顺序）。 */
    public static java.util.List<UrlProbe> probeUrls(Context c, String[] urls) {
        java.util.List<UrlProbe> out = new ArrayList<>();
        if (urls == null) return out;
        for (String u : urls) {
            UrlProbe pr = new UrlProbe();
            pr.url = u;
            try {
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
                conn.setRequestMethod("HEAD");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "VSCodePE-Toolchain/5.0");
                try {
                    Net.apply(c, conn);
                } catch (Throwable ignored) {
                }
                pr.code = conn.getResponseCode();
                pr.length = conn.getContentLengthLong();
                // 有些源不支持 HEAD（405）或对 HEAD 返回 403/400，但普通 Range GET 可用：退回 Range GET 0-0
                if (pr.code == 405 || pr.code == 403 || pr.code == 400) {
                    try {
                        conn.disconnect();
                    } catch (Throwable ignored) {
                    }
                    java.net.HttpURLConnection c2 = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
                    c2.setRequestMethod("GET");
                    c2.setConnectTimeout(8000);
                    c2.setReadTimeout(8000);
                    c2.setInstanceFollowRedirects(true);
                    c2.setRequestProperty("User-Agent", "VSCodePE-Toolchain/5.0");
                    c2.setRequestProperty("Range", "bytes=0-0");
                    try {
                        Net.apply(c, c2);
                    } catch (Throwable ignored) {
                    }
                    pr.code = c2.getResponseCode();
                    pr.length = c2.getContentLengthLong();
                    String cr = c2.getHeaderField("Content-Range");
                    if (cr != null) {
                        int slash = cr.lastIndexOf('/');
                        if (slash > 0) {
                            try {
                                long total = Long.parseLong(cr.substring(slash + 1).trim());
                                if (total > 0) pr.length = total;
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                    try {
                        c2.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
                if (pr.code >= 200 && pr.code < 300) {
                    pr.ok = true;
                    pr.detail = "HTTP " + pr.code + (pr.length > 0 ? " · 大小 " + (pr.length / 1048576) + " MB" : "");
                } else {
                    pr.detail = "HTTP " + pr.code + describeHttpStatus(pr.code);
                }
            } catch (java.net.UnknownHostException e) {
                pr.detail = "域名解析失败（DNS），检查网络或地址拼写";
            } catch (javax.net.ssl.SSLException e) {
                pr.detail = "TLS/证书错误：" + (e.getMessage() == null ? e.toString() : e.getMessage());
            } catch (java.net.SocketTimeoutException e) {
                pr.detail = "连接超时（8 秒无响应）";
            } catch (java.net.ConnectException e) {
                pr.detail = "无法建立连接（可能被墙或网络不可用）";
            } catch (Throwable e) {
                pr.detail = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            out.add(pr);
        }
        return out;
    }

    private static String describeHttpStatus(int code) {
        switch (code) {
            case 403: return "（服务器拒绝访问：地址失效或无权限）";
            case 404: return "（文件不存在：地址已失效）";
            case 410: return "（资源已永久删除）";
            case 416: return "（Range 请求不被支持）";
            case 429: return "（请求过于频繁）";
            default:
                if (code >= 500) return "（服务器错误）";
                return "";
        }
    }

    /** 把探测结果汇总成多行诊断文本。 */
    private static String probeReport(java.util.List<UrlProbe> probes) {
        StringBuilder sb = new StringBuilder();
        int i = 1;
        for (UrlProbe p : probes) {
            sb.append("源").append(i).append(" ").append(p.url).append("\n    → ")
              .append(p.ok ? "可用" : "不可用").append("：").append(p.detail).append('\n');
            i++;
        }
        return sb.toString();
    }

    private static String fixGuidance() {
        return "解决办法（任选其一）：\n"
                + "1) 在 设置 → 离线工具链 → 「工具链下载源」填写一个有效的直连地址（.pak / .tar.gz）；\n"
                + "2) 到 GitHub 仓库 k1GIVGUF/vs-code-pe 的 Releases 页面下载 toolchain.pak；\n"
                + "3) 把下载好的压缩包手动放入应用 files 目录并命名为 toolchain_download.pak，然后点「继续下载」。";
    }

    private static void requireFreeSpace(File dir, long needBytes, String prefixMessage) throws IOException {
        try {
            android.os.StatFs sf = new android.os.StatFs(dir.getAbsolutePath());
            long avail = sf.getAvailableBytes();
            if (avail < needBytes) {
                throw new IOException(prefixMessage + (avail / 1024 / 1024) + " MB，至少需要 "
                        + ((needBytes + 1024 * 1024 - 1) / 1024 / 1024) + " MB。");
            }
        } catch (IOException e) {
            throw e;
        } catch (Throwable ignored) {
            // StatFs 不可用时交给解压阶段的实际 IOException 处理
        }
    }

    private static InputStream openArchiveStream(Context app, boolean bundled, boolean usingParts,
                                                 File dl, File partsDir) throws IOException {
        if (bundled) return app.getAssets().open(ASSET_TAR, AssetManager.ACCESS_STREAMING);
        if (usingParts) return DownloadEngine.openCombinedStream(partsDir);
        return new BufferedInputStream(new FileInputStream(dl), 1 << 20);
    }

    private static void installInternal(Context app, String[] urls) {
        boolean ok = false;
        String msg = "";
        final boolean bundled = hasBundledArchive(app);
        File dl = downloadFile(app);
        File partsDir = new File(app.getFilesDir(), DownloadEngine.PARTS_DIR);
        boolean usingParts = false;
        try {
            File files = app.getFilesDir();
            File prefix = prefixDir(app);

            if (bundled) {
                // 离线版：APK 已内置 toolchain.pak，无需联网；只检查解压所需空间并校验内置包
                requireFreeSpace(files, 2950L * 1024 * 1024,
                        "存储空间不足：解压内置离线工具链需要约 2.9 GB 可用空间，当前仅剩 ");
                long assetLen = -1;
                try (AssetFileDescriptor afd = app.getAssets().openFd(ASSET_TAR)) {
                    assetLen = afd.getLength();
                } catch (Throwable ignored) {
                }
                if (assetLen > 0 && Math.abs(assetLen - EXPECTED_ARCHIVE_BYTES) > 1024) {
                    throw new IOException("内置工具链与当前版本不匹配（安装包内 " + assetLen
                            + " 字节，预期 " + EXPECTED_ARCHIVE_BYTES + " 字节）。请重新下载完整离线版 APK。");
                }
                try (InputStream check = app.getAssets().open(ASSET_TAR)) {
                    int b1 = check.read();
                    int b2 = check.read();
                    if (b1 != 0x1f || b2 != 0x8b) {
                        throw new IOException("内置工具链校验失败（安装包内不是有效的 gzip 压缩包），请重新下载离线版 APK");
                    }
                }
                notifyTransfer("verify", EXPECTED_ARCHIVE_BYTES, EXPECTED_ARCHIVE_BYTES, 0,
                        "内置工具链校验通过，准备解压（无需联网）");
            } else {
                long existingDl = Math.max(dl.isFile() ? dl.length() : 0,
                        DownloadEngine.partsBytes(partsDir, EXPECTED_ARCHIVE_BYTES));
                // 在线版：压缩包 + 解压峰值约 3.9 GB
                requireFreeSpace(files, Math.max(0, 3950L * 1024 * 1024 - existingDl),
                        "存储空间不足：首次安装工具链需要约 4.0 GB 可用空间（1 GB 压缩包 + 2.9 GB 解压内容），当前仅剩 ");

                // 下载源健康检查：先探测，全部不可用就直接给出可操作的诊断，不让用户盲目重试
                java.util.List<UrlProbe> probes = probeUrls(app, urls);
                java.util.List<String> usable = new ArrayList<>();
                StringBuilder rep = new StringBuilder();
                for (UrlProbe p : probes) {
                    if (p.ok) usable.add(p.url);
                }
                rep.append(probeReport(probes));
                if (usable.isEmpty()) {
                    throw new IOException("所有下载源均不可用：\n" + rep + "\n" + fixGuidance());
                }
                String[] activeUrls = usable.toArray(new String[0]);

                // 动态期望大小：新源的文件大小若与旧包不同，自动清掉旧缓存（分段/单文件），按新大小分段
                long expected = EXPECTED_ARCHIVE_BYTES;
                for (UrlProbe p : probes) {
                    // 只接受合理大小（> 500 MB）避免把 206 分片长度或错误页长度当成总大小
                    if (p.ok && p.length > 500L * 1024 * 1024) {
                        if (p.length != EXPECTED_ARCHIVE_BYTES) {
                            expected = p.length;
                            clearDownloadCache(app);
                            dl = downloadFile(app);
                        }
                        break;
                    }
                }

                // 第一步：下载。优先 4 线程分段 Range 加速（自动续传/换镜像），不可用时自动降级单连接续传。
                if (dl.isFile() && dl.length() < 256L * 1024) {
                    // 极小的异常缓存直接丢弃
                    dl.delete();
                }
                boolean completeParts = DownloadEngine.isPartsComplete(partsDir, expected);
                boolean completeSingle = dl.isFile() && dl.length() >= expected;
                if (completeParts || completeSingle) {
                    notifyTransfer("download", expected, expected, 0, "已存在完整压缩包，跳过下载");
                } else {
                    try {
                        DownloadEngine.download(files, dl, activeUrls, expected,
                                (current, total, speed, detail) -> notifyTransfer("download", current, total, speed, detail));
                    } catch (IOException de) {
                        throw new IOException("下载失败：" + de.getMessage() + "\n\n各下载源探测结果：\n" + rep + "\n" + fixGuidance());
                    }
                }

                // 校验 gzip 头，避免把错误页面当成压缩包解压
                usingParts = DownloadEngine.isPartsComplete(partsDir, expected);
                long dlLen;
                if (usingParts) {
                    dlLen = DownloadEngine.partsBytes(partsDir, expected);
                    try (FileInputStream vf = new FileInputStream(DownloadEngine.partFile(partsDir, 0))) {
                        int b1 = vf.read();
                        int b2 = vf.read();
                        if (b1 != 0x1f || b2 != 0x8b) {
                            DownloadEngine.deleteParts(partsDir);
                            throw new IOException("下载文件校验失败（不是有效的 gzip 压缩包），请重试");
                        }
                    }
                } else {
                    if (!dl.isFile()) throw new IOException("下载未完成：找不到压缩包缓存");
                    try (FileInputStream vf = new FileInputStream(dl)) {
                        int b1 = vf.read();
                        int b2 = vf.read();
                        if (b1 != 0x1f || b2 != 0x8b) {
                            dl.delete();
                            throw new IOException("下载文件校验失败（不是有效的 gzip 压缩包），可能下载源返回了错误页面");
                        }
                    }
                    dlLen = dl.length();
                }
                if (dlLen < 500L * 1024 * 1024) {
                    throw new IOException("下载不完整（仅 " + (dlLen / 1024 / 1024) + " MB），请重试续传");
                }
                notifyTransfer("verify", dlLen, dlLen, 0, "压缩包校验通过，准备解压");
            }

            // 第二步：解压前再次检查剩余空间（需约 2.9 GB 解压空间）
            requireFreeSpace(files, 2950L * 1024 * 1024,
                    "解压空间不足：还需约 2.9 GB 空间解压，当前仅剩 ");

            if (prefix.exists()) deleteRecursive(prefix);
            if (!prefix.mkdirs() && !prefix.isDirectory()) {
                throw new IOException("无法创建工具链目录：" + prefix);
            }
            long[] bytes = new long[]{0};
            long[] lastReport = new long[]{0};
            // 内置版直接读 assets；在线版按分段流或单文件流解压
            try (InputStream combined = openArchiveStream(app, bundled, usingParts, dl, partsDir);
                 InputStream raw = new BufferedInputStream(combined, 1 << 20);
                 InputStream in = new BufferedInputStream(new GZIPInputStream(raw, 1 << 20), 1 << 20)) {
                bytes[0] = 0;
                extractTar(in, files, bytes, lastReport);
            }
            // 创建 HOME 与临时目录
            File home = homeDir(app);
            if (!home.exists()) home.mkdirs();
            File tmp = tmpDir(app);
            if (!tmp.exists()) tmp.mkdirs();
            new File(prefix, "tmp").mkdirs();
            // 写入完成标记
            try (FileOutputStream fos = new FileOutputStream(new File(prefix, MARKER))) {
                fos.write(("vscm-toolchain-3.0\n" + System.currentTimeMillis() + "\n").getBytes(StandardCharsets.UTF_8));
            }
            ok = true;
            msg = bundled
                    ? "内置离线工具链已就绪（已从安装包解压 " + (bytes[0] / 1024 / 1024) + " MB）"
                    : "在线工具链已就绪（已解压 " + (bytes[0] / 1024 / 1024) + " MB）";
            if (!bundled) {
                // 释放 1 GB 压缩包缓存（失败时保留用于续传）
                try {
                    dl.delete();
                } catch (Exception ignored) {
                }
                DownloadEngine.deleteParts(partsDir);
            }
        } catch (Throwable t) {
            lastFailed = true;
            lastError = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            msg = (bundled ? "内置离线工具链解压失败：" : "内置工具链准备失败：") + lastError;
            if (!bundled && (lastError.contains("下载") || lastError.contains("下载源") || lastError.contains("HTTP"))) {
                msg = msg + "\n\n" + fixGuidance();
            }
            try {
                deleteRecursive(prefixDir(app));
            } catch (Exception ignored) {
            }
        }
        final boolean fOk = ok;
        final String fMsg = msg;
        List<Callback> cbs;
        synchronized (LOCK) {
            installing = false;
            cbs = new ArrayList<>(callbacks);
            callbacks.clear();
            progressListeners.clear();
            transferListeners.clear();
            downloadSpeedBps = 0;
        }
        new Handler(Looper.getMainLooper()).post(() -> {
            for (Callback cb : cbs) {
                try {
                    cb.onDone(fOk, fMsg);
                } catch (Exception ignored) {
                }
            }
        });
    }

    /** 在后台线程等待工具链就绪；若尚未开始则自动触发解压。 */
    public static boolean awaitReady(Context c, long timeoutMs) {
        if (c == null) return false;
        if (isReady(c)) return true;
        ensureInstalled(c, null, null);
        long deadline = System.currentTimeMillis() + Math.max(1000, timeoutMs);
        while (System.currentTimeMillis() < deadline) {
            if (isReady(c)) return true;
            synchronized (LOCK) {
                if (lastFailed && !installing) return false;
            }
            try {
                Thread.sleep(120);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return isReady(c);
    }

    public static String getLastError() {
        return lastError;
    }

    // ============================================================ tar 解压（GNU tar：普通文件 / 目录 / 符号链接）

    private static void extractTar(InputStream in, File base, long[] bytes, long[] lastReport) throws IOException {
        byte[] header = new byte[512];
        String pendingName = null;
        String pendingLink = null;
        final List<String[]> symlinks = new ArrayList<>();
        final List<String[]> hardlinks = new ArrayList<>();
        java.util.HashMap<String, Integer> modes = new java.util.HashMap<>();
        byte[] buf = new byte[1 << 16];
        long totalEntries = 0;

        while (true) {
            if (!readFully(in, header, 0, 512)) break;
            boolean zero = true;
            for (int i = 0; i < 512; i++) {
                if (header[i] != 0) { zero = false; break; }
            }
            if (zero) break;

            String name = cstr(header, 0, 100);
            String prefix = cstr(header, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            int mode = (int) parseOctal(header, 100, 8);
            long size = parseOctal(header, 124, 12);
            char type = (char) (header[156] & 0xFF);
            String link = cstr(header, 157, 100);

            if (type == 'L') { // GNU 长文件名
                pendingName = readTarString(in, size);
                continue;
            }
            if (type == 'K') { // GNU 长链接目标
                pendingLink = readTarString(in, size);
                continue;
            }
            if (type == 'x' || type == 'g') { // PAX 扩展头
                String pax = readTarString(in, size);
                for (String line : pax.split("\n")) {
                    int sp = line.indexOf(' ');
                    if (sp > 0 && sp + 1 < line.length()) {
                        String kv = line.substring(sp + 1);
                        if (kv.startsWith("path=")) pendingName = kv.substring(5);
                        else if (kv.startsWith("linkpath=")) pendingLink = kv.substring(9);
                    }
                }
                continue;
            }
            if (pendingName != null) {
                name = pendingName;
                pendingName = null;
            }
            if (pendingLink != null) {
                link = pendingLink;
                pendingLink = null;
            }

            String norm = sanitize(name);
            if (norm.isEmpty()) {
                skipFully(in, size + pad512(size));
                continue;
            }
            File target = new File(base, norm);
            String basePath = base.getCanonicalPath();
            if (!target.getCanonicalPath().startsWith(basePath + File.separator) && !target.getCanonicalPath().equals(basePath)) {
                skipFully(in, size + pad512(size));
                continue;
            }

            if (type == '5') { // 目录
                target.mkdirs();
                modes.put(target.getAbsolutePath(), mode & 0777);
                skipFully(in, pad512(0));
                totalEntries++;
            } else if (type == '2') { // 符号链接
                symlinks.add(new String[]{target.getAbsolutePath(), link});
                skipFully(in, pad512(0));
                totalEntries++;
            } else if (type == '1') { // 硬链接
                hardlinks.add(new String[]{target.getAbsolutePath(), sanitize(link)});
                skipFully(in, pad512(0));
                totalEntries++;
            } else if (type == '0' || type == '\0' || type == '7') { // 普通文件
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(target)) {
                    long left = size;
                    while (left > 0) {
                        int want = (int) Math.min(buf.length, left);
                        int r = in.read(buf, 0, want);
                        if (r < 0) throw new IOException("tar 数据意外结束");
                        fos.write(buf, 0, r);
                        left -= r;
                        bytes[0] += r;
                        if (bytes[0] - lastReport[0] > 2L * 1024 * 1024) {
                            lastReport[0] = bytes[0];
                            notifyProgress(bytes[0], norm);
                        }
                    }
                }
                modes.put(target.getAbsolutePath(), mode & 0777);
                skipFully(in, pad512(size));
                totalEntries++;
            } else {
                skipFully(in, size + pad512(size));
            }
        }

        // 硬链接（tarfile 偶尔会把相同内容存成硬链接）
        for (String[] hl : hardlinks) {
            File dst = new File(hl[0]);
            File src = new File(base, hl[1]);
            if (src.isFile()) {
                File parent = dst.getParentFile();
                if (parent != null) parent.mkdirs();
                if (dst.exists()) dst.delete();
                try {
                    Os.link(src.getAbsolutePath(), dst.getAbsolutePath());
                } catch (Throwable t) {
                    try {
                        copyFile(src, dst);
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        // 符号链接：等所有目录/文件就绪后统一创建
        for (String[] sl : symlinks) {
            String path = sl[0];
            String linkTarget = sl[1];
            File dst = new File(path);
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            if (isSymlink(dst)) {
                try { dst.delete(); } catch (Exception ignored) {}
            } else if (dst.exists() && !dst.isDirectory()) {
                dst.delete();
            } else if (dst.isDirectory()) {
                // 极少见：链接路径与已存在目录冲突，跳过
                continue;
            }
            try {
                Os.symlink(linkTarget, path);
            } catch (Throwable t) {
                // 退化为相对路径拷贝不可行；记录但继续，尽量保留其它工具
                notifyProgress(bytes[0], "symlink 失败: " + path + " -> " + linkTarget);
            }
        }
        // 应用权限（可执行位）
        for (java.util.Map.Entry<String, Integer> e : modes.entrySet()) {
            try {
                Os.chmod(e.getKey(), e.getValue() == 0 ? 0644 : e.getValue());
            } catch (Throwable ignored) {
            }
        }
        notifyProgress(bytes[0], "完成（" + totalEntries + " 个条目）");
    }

    private static boolean isSymlink(File f) {
        try {
            Os.readlink(f.getAbsolutePath());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static String sanitize(String name) {
        if (name == null) return "";
        String s = name.replace('\\', '/');
        while (s.startsWith("./")) s = s.substring(2);
        s = s.replaceAll("^/+", "");
        if (s.equals(".") || s.isEmpty()) return "";
        String[] parts = s.split("/");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty() || p.equals(".")) continue;
            if (p.equals("..")) return ""; // 拒绝路径穿越
            if (sb.length() > 0) sb.append('/');
            sb.append(p);
        }
        return sb.toString();
    }

    private static String cstr(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off, StandardCharsets.UTF_8);
    }

    private static long parseOctal(byte[] b, int off, int len) {
        String s = cstr(b, off, len).trim();
        if (s.isEmpty()) return 0;
        try {
            return Long.parseLong(s, 8);
        } catch (Exception e) {
            return 0;
        }
    }

    private static long pad512(long size) {
        long r = size % 512;
        return r == 0 ? 0 : 512 - r;
    }

    private static String readTarString(InputStream in, long size) throws IOException {
        if (size > 16L * 1024 * 1024) throw new IOException("tar 扩展头过大");
        byte[] data = new byte[(int) size];
        if (!readFully(in, data, 0, data.length)) throw new IOException("tar 扩展头损坏");
        skipFully(in, pad512(size));
        int end = data.length;
        while (end > 0 && data[end - 1] == 0) end--;
        return new String(data, 0, end, StandardCharsets.UTF_8);
    }

    private static boolean readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        int got = 0;
        while (got < len) {
            int r = in.read(b, off + got, len - got);
            if (r < 0) return got > 0 ? false : false;
            got += r;
        }
        return true;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        long left = n;
        byte[] tmp = new byte[8192];
        while (left > 0) {
            int want = (int) Math.min(tmp.length, left);
            int r = in.read(tmp, 0, want);
            if (r < 0) return;
            left -= r;
        }
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (isSymlink(f)) {
            f.delete();
            return;
        }
        if (f.isDirectory()) {
            File[] arr = f.listFiles();
            if (arr != null) {
                for (File x : arr) deleteRecursive(x);
            }
        }
        f.delete();
    }

    // ============================================================ 执行工具链命令

    /** 构造通过 proot 进入内置工具链前缀的 ProcessBuilder（调用前应确保 isReady）。 */
    public static ProcessBuilder process(Context c, String bashCommand, File cwd) {
        File prefix = prefixDir(c);
        File home = homeDir(c);
        File tmp = tmpDir(c);
        if (!home.exists()) home.mkdirs();
        if (!tmp.exists()) tmp.mkdirs();
        File work = (cwd != null && cwd.isDirectory()) ? cwd : home;
        List<String> cmd = new ArrayList<>();
        cmd.add(new File(prefix, "bin/proot").getAbsolutePath());
        cmd.add("-r");
        cmd.add("/");
        cmd.add("-b");
        cmd.add(prefix.getAbsolutePath() + ":" + GUEST_PREFIX);
        cmd.add("-b");
        cmd.add(home.getAbsolutePath() + ":" + GUEST_HOME);
        cmd.add("-w");
        cmd.add(work.getAbsolutePath());
        cmd.add(GUEST_PREFIX + "/bin/bash");
        cmd.add("-c");
        cmd.add(bashCommand);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(work);
        pb.redirectErrorStream(true);
        java.util.Map<String, String> env = pb.environment();
        env.put("PROOT_TMP_DIR", tmp.getAbsolutePath());
        env.put("HOME", GUEST_HOME);
        env.put("PREFIX", GUEST_PREFIX);
        env.put("TMPDIR", GUEST_PREFIX + "/tmp");
        env.put("PATH", GUEST_PREFIX + "/bin:/system/bin:/system/xbin");
        env.put("LD_LIBRARY_PATH", prefix.getAbsolutePath() + "/lib");
        env.put("JAVA_HOME", GUEST_PREFIX + "/lib/jvm/java-21-openjdk");
        env.put("ANDROID_HOME", GUEST_HOME + "/android-sdk");
        env.put("GOPATH", GUEST_HOME + "/go");
        env.put("GOCACHE", GUEST_HOME + "/.cache/go-build");
        env.put("RUSTUP_HOME", GUEST_HOME + "/.rustup");
        env.put("CARGO_HOME", GUEST_HOME + "/.cargo");
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.put("LANG", "C.UTF-8");
        env.put("LC_ALL", "C.UTF-8");
        env.put("ANDROID_ROOT", "/system");
        env.put("ANDROID_DATA", "/data");
        env.put("EXTERNAL_STORAGE", "/sdcard");
        return pb;
    }

    public static final class CmdResult {
        public int code = -1;
        public String output = "";
        public boolean timedOut = false;
        public boolean ok() { return code == 0 && !timedOut; }
    }

    /** 同步执行一条工具链命令（后台线程调用），带超时与输出上限。 */
    public static CmdResult runSync(Context c, String bashCommand, File cwd, long timeoutMs) {
        CmdResult res = new CmdResult();
        if (c == null) return res;
        if (!awaitReady(c, 180_000)) {
            res.output = "内置工具链尚未就绪" + (lastError.isEmpty() ? "" : "：" + lastError);
            return res;
        }
        try {
            ProcessBuilder pb = process(c, bashCommand, cwd);
            final Process p = pb.start();
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (InputStream in = p.getInputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        synchronized (sb) {
                            if (sb.length() < 200_000) {
                                sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }, "vscm-cmd-reader");
            reader.start();
            long deadline = System.currentTimeMillis() + Math.max(500, timeoutMs);
            while (true) {
                try {
                    res.code = p.exitValue();
                    break;
                } catch (IllegalThreadStateException e) {
                    if (System.currentTimeMillis() > deadline) {
                        res.timedOut = true;
                        p.destroy();
                        try { p.waitFor(800, TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
                        res.code = 124;
                        break;
                    }
                    Thread.sleep(40);
                }
            }
            reader.join(800);
            synchronized (sb) {
                res.output = sb.toString();
            }
        } catch (Throwable t) {
            res.output = "执行失败：" + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
        }
        return res;
    }

    /** 单引号 shell 转义。 */
    public static String shq(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** 运行内置工具链自检，返回各编译器/运行时版本摘要。 */
    public static CmdResult selfCheck(Context c) {
        String script =
                "export PATH=$PREFIX/bin:/system/bin; " +
                "echo \"PREFIX=$PREFIX\"; echo \"KERNEL=$(uname -a 2>/dev/null)\"; echo; " +
                "for x in clang clang++ lld ld.lld python3 pip3 node npm javac java go rustc cargo rust-analyzer ruby php lua54 sqlite3 git cmake make ninja gradle mvn kotlinc; do " +
                "  if command -v $x >/dev/null 2>&1; then " +
                "    out=$(timeout 8 $x --version 2>&1 | head -n 1); " +
                "    [ -z \"$out\" ] && out=$(timeout 8 $x -version 2>&1 | head -n 1); " +
                "    printf '%-14s %s\\n' \"$x\" \"${out:-已安装}\"; " +
                "  else printf '%-14s %s\\n' \"$x\" \"（未安装）\"; fi; " +
                "done";
        return runSync(c, script, homeDir(c), 90_000);
    }

    public static String selfCheckScript() {
        return "for x in clang clang++ python3 node npm javac java go rustc cargo rust-analyzer ruby php lua54 sqlite3 git cmake make ninja gradle mvn kotlinc; do " +
                "command -v $x >/dev/null 2>&1 && printf '%-14s ' \"$x\" && ($x --version 2>&1 | head -n 1); done";
    }
}
