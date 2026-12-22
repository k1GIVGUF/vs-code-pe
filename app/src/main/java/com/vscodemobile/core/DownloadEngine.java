package com.vscodemobile.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 纯 Java 的分段多线程下载引擎（不依赖 Android API，可在主机上单独测试）。
 *
 * 针对 1 GB 离线工具链：
 *  - 默认 4 条连接并行 Range 下载到 files/toolchain-parts/part_0..3，每条连接独立自动重试、
 *    断点续传，并轮流尝试多个镜像；全部完成后由 SequenceInputStream 顺序拼成 gzip 流解压。
 *  - 如果并行下载持续失败（如代理拦截 Range），自动降级为单连接断点续传，
 *    继续把文件写到 toolchain_download.pak（该文件已存在部分内容时也会沿用单连接续传）。
 *  - 与服务器之间只使用 HTTP GET + Range（不依赖 HEAD，兼容只支持 GET 的签名 CDN）。
 */
public final class DownloadEngine {
    public static final int DEFAULT_THREADS = 4;
    public static final String PARTS_DIR = "toolchain-parts";

    public interface Listener {
        void onProgress(long current, long total, long speedBps, String detail);
    }

    private DownloadEngine() {
    }

    public static long segmentStart(long expected, int index, int threads) {
        long seg = (expected + threads - 1) / threads;
        return (long) index * seg;
    }

    public static long segmentLength(long expected, int index, int threads) {
        long seg = (expected + threads - 1) / threads;
        long start = (long) index * seg;
        if (start >= expected) return 0;
        return Math.min(expected, start + seg) - start;
    }

    public static File partFile(File partsDir, int index) {
        return new File(partsDir, "part_" + index);
    }

    /** 分段目录中的 4 个 part 是否已全部达到预期长度 */
    public static boolean isPartsComplete(File partsDir, long expected) {
        for (int i = 0; i < DEFAULT_THREADS; i++) {
            long len = segmentLength(expected, i, DEFAULT_THREADS);
            File f = partFile(partsDir, i);
            if (len > 0 && (!f.isFile() || f.length() != len)) return false;
        }
        return partsDir.isDirectory();
    }

    public static long partsBytes(File partsDir, long expected) {
        long sum = 0;
        for (int i = 0; i < DEFAULT_THREADS; i++) {
            long len = segmentLength(expected, i, DEFAULT_THREADS);
            File f = partFile(partsDir, i);
            if (f.isFile()) sum += Math.min(len, f.length());
        }
        return sum;
    }

    /** 按 part_0..part_3 顺序拼接成单条输入流（用于 GZIPInputStream / tar 解压） */
    public static InputStream openCombinedStream(File partsDir) throws IOException {
        Vector<InputStream> streams = new Vector<>();
        for (int i = 0; i < DEFAULT_THREADS; i++) {
            File f = partFile(partsDir, i);
            if (!f.isFile()) throw new IOException("缺少分段文件：" + f);
            streams.add(new BufferedInputStream(new FileInputStream(f), 1 << 20));
        }
        return new SequenceInputStream(streams.elements());
    }

    public static void deleteParts(File partsDir) {
        try {
            if (partsDir != null && partsDir.isDirectory()) {
                File[] list = partsDir.listFiles();
                if (list != null) for (File f : list) f.delete();
                partsDir.delete();
            }
        } catch (Exception ignored) {
        }
    }

    /** 入口：自动选择多线程分段下载或单连接续传（失败自动降级）。 */
    public static void download(File filesDir, File singleFile, String[] urls, long expected, Listener listener) throws IOException {
        if (singleFile != null && singleFile.isFile() && singleFile.length() > 0) {
            downloadSingle(singleFile, urls, expected, listener);
            return;
        }
        File partsDir = new File(filesDir, PARTS_DIR);
        IOException parallelErr = null;
        try {
            downloadParallel(partsDir, urls, expected, listener);
            return;
        } catch (IOException e) {
            parallelErr = e;
        } catch (Throwable t) {
            parallelErr = new IOException(t.getMessage() == null ? t.toString() : t.getMessage());
        }
        // 并行不可用（或重试耗尽）：清理分段，降级单连接断点续传
        deleteParts(partsDir);
        if (listener != null) {
            listener.onProgress(0, expected, 0, "多线程下载不可用，已自动切换单连接续传…");
        }
        try {
            downloadSingle(singleFile, urls, expected, listener);
        } catch (IOException singleErr) {
            if (parallelErr != null && singleErr.getMessage() != null) {
                // 保留更具体的单连接错误
            }
            throw singleErr;
        }
    }

    // ============================================================ 多线程分段下载

    private static void downloadParallel(File partsDir, String[] urls, long expected, Listener listener) throws IOException {
        final int n = DEFAULT_THREADS;
        if (!partsDir.mkdirs() && !partsDir.isDirectory()) {
            throw new IOException("无法创建分段下载目录：" + partsDir);
        }
        // 保留上次已下载的分段用于断点续传；只清理长度异常的分段
        for (int i = 0; i < n; i++) {
            File pf = partFile(partsDir, i);
            long plen = segmentLength(expected, i, n);
            if (pf.isFile() && pf.length() > plen) {
                //noinspection ResultOfMethodCallIgnored
                pf.delete();
            }
        }
        final AtomicBoolean stop = new AtomicBoolean(false);
        final AtomicReference<Throwable> firstError = new AtomicReference<>();
        final int rounds = 3;
        Throwable lastRoundError = null;
        for (int round = 0; round < rounds; round++) {
            if (isPartsComplete(partsDir, expected)) return;
            stop.set(false);
            firstError.set(null);
            Thread[] threads = new Thread[n];
            for (int i = 0; i < n; i++) {
                final int idx = i;
                Thread t = new Thread(() -> worker(idx, partsDir, urls, expected, stop, firstError), "vscm-dl-" + i);
                t.setDaemon(true);
                threads[i] = t;
                t.start();
            }
            long lastBytes = -1;
            long lastTime = 0;
            long speed = 0;
            boolean anyAlive = true;
            while (anyAlive) {
                anyAlive = false;
                for (Thread t : threads) {
                    if (t.isAlive()) {
                        anyAlive = true;
                        break;
                    }
                }
                long sum = partsBytes(partsDir, expected);
                long now = System.currentTimeMillis();
                if (lastBytes >= 0 && sum > lastBytes && now > lastTime) {
                    speed = (sum - lastBytes) * 1000L / Math.max(1, now - lastTime);
                }
                if (lastBytes < 0 || sum > lastBytes || now - lastTime >= 350) {
                    if (listener != null) {
                        listener.onProgress(sum, expected, speed, "多线程加速 ×" + n + "（分段断点续传）");
                    }
                    lastBytes = sum;
                    lastTime = now;
                }
                if (anyAlive) {
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ie) {
                        stop.set(true);
                        Thread.currentThread().interrupt();
                        throw new IOException("下载被中断", ie);
                    }
                }
            }
            for (Thread t : threads) {
                try {
                    t.join(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("下载被中断", ie);
                }
            }
            if (isPartsComplete(partsDir, expected)) {
                if (listener != null) {
                    listener.onProgress(expected, expected, speed, "多线程下载完成");
                }
                return;
            }
            Throwable err = firstError.get();
            lastRoundError = err == null ? new IOException("分段下载未完成") : err;
            // 保留已下载的 part 文件，稍后从断点继续；所有线程休眠并等待下一轮
            stop.set(false);
            if (listener != null) {
                listener.onProgress(partsBytes(partsDir, expected), expected, speed,
                        "连接中断，正在续传（第 " + (round + 2) + "/" + rounds + " 轮）…");
            }
            try {
                Thread.sleep(600L * (round + 1));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("下载被中断", ie);
            }
        }
        throw new IOException("多线程下载失败：" + (lastRoundError == null ? "未知错误" : lastRoundError.getMessage()));
    }

    private static void worker(int idx, File partsDir, String[] urls, long expected,
                               AtomicBoolean stop, AtomicReference<Throwable> firstError) {
        final long start = segmentStart(expected, idx, DEFAULT_THREADS);
        final long len = segmentLength(expected, idx, DEFAULT_THREADS);
        final File part = partFile(partsDir, idx);
        if (len <= 0) return;
        int urlIdx = idx % Math.max(1, urls.length);
        int failures = 0;          // 连续无进展次数（一旦有字节进展就清零）
        int switchAfter = 2;       // 连续 2 次无进展就切换镜像
        long best = part.isFile() ? part.length() : 0;
        Throwable lastErr = null;
        while (!stop.get() && part.length() < len && failures < 6) {
            try {
                downloadPartOnce(urls[Math.floorMod(urlIdx, urls.length)], part, start, len, expected, stop);
                lastErr = null;
            } catch (Throwable e) {
                lastErr = e;
            }
            if (stop.get()) return;
            long now = part.isFile() ? part.length() : 0;
            if (now >= len) return;
            if (now > best + 4096) {
                // 有实际进展：清零失败计数，继续从断点续传
                best = now;
                failures = 0;
                switchAfter = 2;
            } else {
                failures++;
                switchAfter--;
                if (switchAfter <= 0) {
                    // 当前镜像连续无进展：切换下一个镜像
                    urlIdx++;
                    switchAfter = 2;
                }
            }
            try {
                Thread.sleep(Math.min(2500, 300L * Math.max(1, failures)));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                if (!stop.getAndSet(true)) firstError.compareAndSet(null, ie);
                return;
            }
        }
        if (part.isFile() && part.length() >= len) return;
        if (!stop.get()) {
            stop.set(true);
            IOException err = new IOException("分段 " + idx + " 下载失败（" + (part.isFile() ? part.length() : 0)
                    + "/" + len + " 字节）：" + (lastErr == null ? "重试次数耗尽" : lastErr.getMessage()));
            firstError.compareAndSet(null, err);
        }
    }

    /** 下载单个分段一次（可续传）；返回时可能已完整，也可能因 EOF/网络中断抛出异常。 */
    private static void downloadPartOnce(String startUrl, File part, long startOffset, long len, long expected,
                                         AtomicBoolean stop) throws IOException {
        long existing = part.isFile() ? part.length() : 0;
        if (existing >= len) return;
        if (existing < 0) existing = 0;
        long rangeStart = startOffset + existing;
        long rangeEnd = startOffset + len - 1;
        String current = startUrl;
        HttpURLConnection conn = null;
        for (int hops = 0; hops < 8; hops++) {
            URL u = new URL(current);
            conn = (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(20000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "C0DE-VOID/3.0 (Android; arm64-v8a; multi)");
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Range", "bytes=" + rangeStart + "-" + rangeEnd);
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("重定向缺少 Location");
                current = new URL(u, loc).toString();
                continue;
            }
            if (code == 416) {
                conn.disconnect();
                if (part.length() >= len) return;
                if (existing > 0) {
                    // 本地部分文件范围异常：删除该分段后从头重试
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    throw new IOException("HTTP 416，已重置分段 " + part.getName());
                }
                throw new IOException("服务器返回 HTTP 416");
            }
            if (code != 206 && code != 200) {
                conn.disconnect();
                throw new IOException("服务器返回 HTTP " + code);
            }
            // 校验远端总大小（若响应给出）
            String cr = conn.getHeaderField("Content-Range");
            if (cr != null) {
                int slash = cr.lastIndexOf('/');
                if (slash > 0) {
                    try {
                        long total = Long.parseLong(cr.substring(slash + 1).trim());
                        if (total > 0 && total != expected) {
                            conn.disconnect();
                            throw new IOException("远端文件大小与预期不一致：" + total + " != " + expected);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            // 本地已有分段内容时始终追加：206 直接续传；200 先跳过已下载前缀再追加
            boolean append = existing > 0;
            long skip = (code == 200) ? (startOffset + existing) : 0;
            FileOutputStream fos = null;
            InputStream in = null;
            try {
                in = new BufferedInputStream(conn.getInputStream(), 1 << 16);
                if (skip > 0) {
                    byte[] skipBuf = new byte[1 << 16];
                    while (skip > 0) {
                        if (stop.get()) throw new IOException("已取消");
                        int n = in.read(skipBuf, 0, (int) Math.min(skipBuf.length, skip));
                        if (n < 0) throw new IOException("跳过分段前缀时连接提前结束");
                        skip -= n;
                    }
                }
                fos = new FileOutputStream(part, append);
                long written = existing;
                byte[] buf = new byte[1 << 16];
                while (written < len) {
                    if (stop.get()) throw new IOException("已取消");
                    int want = (int) Math.min(buf.length, len - written);
                    int n = in.read(buf, 0, want);
                    if (n < 0) break;
                    if (n == 0) continue;
                    fos.write(buf, 0, n);
                    written += n;
                }
                fos.flush();
                if (written >= len) {
                    // 分段完整：不继续读取，直接返回
                    return;
                }
                throw new IOException("连接提前关闭（分段已保存 " + written + "/" + len + " 字节）");
            } finally {
                if (fos != null) {
                    try {
                        fos.flush();
                    } catch (Exception ignored) {
                    }
                    try {
                        fos.close();
                    } catch (Exception ignored) {
                    }
                }
                if (in != null) {
                    try {
                        in.close();
                    } catch (Exception ignored) {
                    }
                }
                conn.disconnect();
            }
        }
        throw new IOException("重定向次数过多");
    }

    // ============================================================ 单连接断点续传（降级 / 旧缓存续传）

    private static void downloadSingle(File dl, String[] urls, long expected, Listener listener) throws IOException {
        Exception last = null;
        int failures = 0;       // 连续无进展次数
        int urlIdx = 0;
        int switchAfter = 2;
        int totalAttempts = 0;
        while (failures < 6 && totalAttempts < 300) {
            totalAttempts++;
            long before = dl.isFile() ? dl.length() : 0;
            try {
                boolean done = downloadSingleOnce(urls[Math.floorMod(urlIdx, urls.length)], dl, expected, listener);
                if (done) return;
            } catch (Exception e) {
                last = e;
                long after = dl.isFile() ? dl.length() : 0;
                if (after >= expected) return;
                if (after > before + 256 * 1024) {
                    failures = 0;
                    switchAfter = 2;
                } else {
                    failures++;
                    switchAfter--;
                    if (switchAfter <= 0) {
                        urlIdx++;
                        switchAfter = 2;
                    }
                }
                try {
                    Thread.sleep(Math.min(3000, 500L * Math.max(1, failures)));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IOException("下载被中断", ie);
                }
            }
        }
        throw new IOException("工具链下载失败（已保存 " + (dl.isFile() ? dl.length() / 1024 / 1024 : 0)
                + " MB，可重试自动续传）：" + (last == null ? "未知网络错误" : last.getMessage()));
    }

    private static boolean downloadSingleOnce(String startUrl, File dl, long expected, Listener listener) throws IOException {
        long existing = dl.isFile() ? dl.length() : 0;
        String current = startUrl;
        HttpURLConnection conn = null;
        for (int hops = 0; hops < 8; hops++) {
            URL u = new URL(current);
            conn = (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "C0DE-VOID/3.0 (Android; arm64-v8a)");
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Range", "bytes=" + existing + "-");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("重定向缺少 Location");
                current = new URL(u, loc).toString();
                continue;
            }
            if (code == 416) {
                conn.disconnect();
                if (existing >= expected - 1024) return true;
                // 范围无效：删掉缓存从 0 重来
                //noinspection ResultOfMethodCallIgnored
                dl.delete();
                throw new IOException("HTTP 416，已重置下载缓存");
            }
            if (code != 200 && code != 206) {
                conn.disconnect();
                throw new IOException("服务器返回 HTTP " + code);
            }
            long total = expected;
            String cr = conn.getHeaderField("Content-Range");
            if (cr != null) {
                int slash = cr.lastIndexOf('/');
                if (slash > 0) {
                    try {
                        long t = Long.parseLong(cr.substring(slash + 1).trim());
                        if (t > 0) total = t;
                    } catch (Exception ignored) {
                    }
                }
            } else {
                long cl = conn.getContentLength();
                if (cl > 0) total = (code == 206 ? existing : 0) + cl;
            }
            boolean append = (code == 206 && existing > 0);
            long startOffset = append ? existing : 0;
            long written = startOffset;
            long lastReportTime = System.currentTimeMillis();
            long lastReportBytes = written;
            long speed = 0;
            FileOutputStream fos;
            try {
                fos = new FileOutputStream(dl, append);
            } catch (Exception e) {
                conn.disconnect();
                throw new IOException("无法写入下载缓存文件：" + e.getMessage());
            }
            IOException readErr = null;
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[1 << 16];
                while (true) {
                    int n = in.read(buf);
                    if (n < 0) break;
                    fos.write(buf, 0, n);
                    written += n;
                    long now = System.currentTimeMillis();
                    if (now - lastReportTime >= 350) {
                        speed = (written - lastReportBytes) * 1000L / Math.max(1, now - lastReportTime);
                        if (listener != null) {
                            listener.onProgress(written, total, speed, "单连接断点续传");
                        }
                        lastReportTime = now;
                        lastReportBytes = written;
                    }
                }
            } catch (IOException e) {
                readErr = e;
            } finally {
                try {
                    fos.flush();
                    fos.getFD().sync();
                } catch (Exception ignored) {
                }
                try {
                    fos.close();
                } catch (Exception ignored) {
                }
                conn.disconnect();
            }
            if (readErr == null) {
                if (written < total - 1024) {
                    throw new IOException("连接提前关闭（已下载 " + (written / 1024 / 1024) + " / " + (total / 1024 / 1024) + " MB）");
                }
                if (listener != null) {
                    listener.onProgress(written, total, speed, "下载完成");
                }
                return true;
            }
            throw new IOException("读取中断（已下载 " + (written / 1024 / 1024) + " MB）：" + readErr.getMessage());
        }
        if (conn != null) conn.disconnect();
        throw new IOException("重定向次数过多");
    }
}
