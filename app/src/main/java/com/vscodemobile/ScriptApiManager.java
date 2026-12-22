package com.vscodemobile;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.system.Os;
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import android.app.Notification;

import com.vscodemobile.core.ToolchainManager;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 脚本能力桥（类 Termux:API，v3.0 新增）。
 *
 * 在应用内启动一个仅监听 127.0.0.1 的 HTTP 风格行协议服务：
 *   脚本 → 资产里的静态 arm64 客户端 /data/data/com.vscodemobile/files/usr/bin/vscm-api
 *        → 本机 ServerSocket（随机端口 + 随机 token，配置位于 files/vscm-api.conf）
 *        → 主线程执行 Toast / 通知 / 震动 / 剪贴板 / 电量 / 打开链接 / 分享 / 悬浮窗。
 *
 * 工具链解压完成后会把 vscm-api 二进制和 vscm-toast、vscm-notify 等快捷命令
 * 安装到私有前缀 bin/，脚本里可以直接调用；也兼容用户自己拼命令。
 */
public final class ScriptApiManager {
    private static final String CONF_NAME = "vscm-api.conf";
    private static final String[] ALIASES = {
            "vscm-toast:toast", "vscm-notify:notify", "vscm-vibrate:vibrate",
            "vscm-clipboard:clipboard", "vscm-battery:battery", "vscm-open:open",
            "vscm-share:share", "vscm-overlay:overlay", "vscm-overlay-status:overlay-status"
    };

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicInteger NOTIFY_ID = new AtomicInteger(4100);
    private static final List<View> OVERLAYS = new ArrayList<>();
    private static final String CHANNEL_ID = "vscm_script_api";

    private static volatile boolean running = false;
    private static ServerSocket serverSocket;
    private static Context appCtx;
    private static String token = "";
    private static int port = 0;

    private ScriptApiManager() {
    }

    // ============================================================ 启动 / 停止服务

    public static synchronized void start(Context c) {
        if (c == null || running) return;
        appCtx = c.getApplicationContext();
        try {
            ServerSocket ss = null;
            int bound = 0;
            for (int p = 38127; p <= 38147; p++) {
                try {
                    ServerSocket cand = new ServerSocket();
                    cand.setReuseAddress(true);
                    cand.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), p), 16);
                    ss = cand;
                    bound = p;
                    break;
                } catch (Exception ignored) {
                }
            }
            if (ss == null) return;
            serverSocket = ss;
            port = bound;
            byte[] rnd = new byte[16];
            new SecureRandom().nextBytes(rnd);
            StringBuilder sb = new StringBuilder();
            for (byte b : rnd) sb.append(String.format(java.util.Locale.US, "%02x", b & 0xFF));
            token = sb.toString();
            File conf = new File(appCtx.getFilesDir(), CONF_NAME);
            try (FileOutputStream fos = new FileOutputStream(conf)) {
                fos.write(("port=" + port + "\ntoken=" + token + "\n").getBytes(StandardCharsets.UTF_8));
            }
            try {
                Os.chmod(conf.getAbsolutePath(), 0600);
            } catch (Throwable ignored) {
            }
            running = true;
            final ServerSocket boundSocket = ss;
            Thread th = new Thread(() -> acceptLoop(boundSocket), "vscm-api-server");
            th.setDaemon(true);
            th.start();
            ensureClientInstalled(appCtx);
        } catch (Throwable t) {
            running = false;
        }
    }

    public static synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {
        }
        serverSocket = null;
        MAIN.post(() -> {
            for (View v : new ArrayList<>(OVERLAYS)) removeOverlay(v);
        });
    }

    public static int getPort() {
        return port;
    }

    private static void acceptLoop(ServerSocket ss) {
        while (running && !ss.isClosed()) {
            try {
                final Socket s = ss.accept();
                Thread t = new Thread(() -> handleClient(s), "vscm-api-client");
                t.setDaemon(true);
                t.start();
            } catch (Exception e) {
                if (!running || ss.isClosed()) break;
            }
        }
    }

    // ============================================================ 协议解析

    private static void handleClient(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(15000);
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter w = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
            String auth = r.readLine();
            if (auth == null || !auth.equals("AUTH " + token)) {
                writeResp(w, "ERR", "认证失败：请重新启动 VS Code PE 应用以刷新脚本 API 令牌");
                return;
            }
            String line = r.readLine();
            if (line == null) {
                writeResp(w, "ERR", "请求为空");
                return;
            }
            String[] parts = line.split("\t", -1);
            String cmd = parts.length > 0 ? parts[0] : "";
            String a1 = parts.length > 1 ? decode(parts[1]) : "";
            String a2 = parts.length > 2 ? decode(parts[2]) : "";
            final String[] result = new String[2];
            final CountDownLatch latch = new CountDownLatch(1);
            MAIN.post(() -> {
                try {
                    result[0] = "OK";
                    result[1] = execute(cmd, a1, a2);
                } catch (Throwable t) {
                    result[0] = "ERR";
                    String m = t.getMessage();
                    result[1] = (m == null || m.isEmpty()) ? t.getClass().getSimpleName() : m;
                } finally {
                    latch.countDown();
                }
            });
            if (!latch.await(8, TimeUnit.SECONDS)) {
                writeResp(w, "ERR", "执行超时（主线程未响应）");
                return;
            }
            writeResp(w, result[0], result[1] == null ? "" : result[1]);
        } catch (Exception ignored) {
        }
    }

    private static String decode(String b64) {
        try {
            return new String(Base64.decode(b64, Base64.NO_WRAP), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static void writeResp(BufferedWriter w, String status, String body) {
        try {
            String enc = Base64.encodeToString(body.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            w.write(status + "\t" + enc + "\n");
            w.flush();
        } catch (Exception ignored) {
        }
    }

    private static String execute(String cmd, String a1, String a2) throws Exception {
        final Context c = appCtx;
        if (c == null) throw new IllegalStateException("应用上下文不可用");
        switch (cmd == null ? "" : cmd) {
            case "toast": {
                if (a1.isEmpty()) throw new IllegalArgumentException("用法：vscm-toast <文本>");
                Toast.makeText(c, a1, Toast.LENGTH_LONG).show();
                return "ok";
            }
            case "notify": {
                String title = (a1 == null || a1.isEmpty()) ? "VS Code PE" : a1;
                String content = a2 == null ? "" : a2;
                if (content.isEmpty()) throw new IllegalArgumentException("用法：vscm-notify <标题> <内容>");
                if (!hasNotificationPermission(c)) {
                    throw new IllegalStateException("未授予通知权限：请打开 VS Code PE → 设置 → 脚本 API → 通知权限");
                }
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) throw new IllegalStateException("系统通知服务不可用");
                if (Build.VERSION.SDK_INT >= 26) {
                    NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "脚本通知 (vscm-api)",
                            NotificationManager.IMPORTANCE_DEFAULT);
                    ch.setDescription("由 shell 脚本通过 vscm-notify 发送的通知");
                    nm.createNotificationChannel(ch);
                }
                PendingIntent pi = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(c, CHANNEL_ID)
                        : new Notification.Builder(c);
                b.setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle(title)
                        .setContentText(content)
                        .setStyle(new Notification.BigTextStyle().bigText(content))
                        .setAutoCancel(true)
                        .setContentIntent(pi);
                if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_DEFAULT);
                nm.notify(NOTIFY_ID.incrementAndGet(), b.build());
                return "ok";
            }
            case "vibrate": {
                long ms;
                try {
                    ms = a1.isEmpty() ? 400 : Long.parseLong(a1.trim());
                } catch (Exception e) {
                    ms = 400;
                }
                ms = Math.max(50, Math.min(5000, ms));
                Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) throw new IllegalStateException("设备不支持震动");
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(ms);
                }
                return "vibrated " + ms + "ms";
            }
            case "clipboard": {
                ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) throw new IllegalStateException("剪贴板服务不可用");
                String op = a1.trim().toLowerCase();
                if (op.equals("get")) {
                    ClipData clip = cm.getPrimaryClip();
                    if (clip == null || clip.getItemCount() == 0) return "";
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        CharSequence cs = clip.getItemAt(i).coerceToText(c);
                        if (cs != null) {
                            if (i > 0) sb.append('\n');
                            sb.append(cs);
                        }
                    }
                    return sb.toString();
                } else if (op.equals("set")) {
                    if (a2 == null || a2.isEmpty()) throw new IllegalArgumentException("用法：vscm-clipboard set <文本>");
                    cm.setPrimaryClip(ClipData.newPlainText("vscm-api", a2));
                    return "ok";
                }
                throw new IllegalArgumentException("用法：vscm-clipboard get | set <文本>");
            }
            case "battery": {
                BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
                if (bm == null) throw new IllegalStateException("电池服务不可用");
                int cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                boolean charging = bm.isCharging();
                return cap + "% " + (charging ? "charging" : "discharging");
            }
            case "open": {
                if (a1.isEmpty()) throw new IllegalArgumentException("用法：vscm-open <URL>");
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(a1.trim()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                return "ok";
            }
            case "share": {
                if (a1.isEmpty()) throw new IllegalArgumentException("用法：vscm-share <文本>");
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, a1);
                Intent chooser = Intent.createChooser(send, "分享自 VS Code PE 脚本");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(chooser);
                return "ok";
            }
            case "overlay": {
                if (!hasOverlayPermission(c)) {
                    throw new IllegalStateException("未授予悬浮窗权限：请打开 VS Code PE → 设置 → 脚本 API → 悬浮窗权限");
                }
                if (a1.isEmpty()) throw new IllegalArgumentException("用法：vscm-overlay <文本> [毫秒]");
                long ms = 4000;
                try {
                    if (a2 != null && !a2.trim().isEmpty()) ms = Long.parseLong(a2.trim());
                } catch (Exception ignored) {
                }
                ms = Math.max(0, Math.min(120000, ms));
                showOverlay(c, a1, ms);
                return ms == 0 ? "overlay shown (tap to dismiss)" : ("overlay shown for " + ms + "ms");
            }
            case "overlay-status":
                return hasOverlayPermission(c) ? "granted" : "denied";
            default:
                throw new IllegalArgumentException("未知命令：" + cmd + "（运行 vscm-api help 查看用法）");
        }
    }

    // ============================================================ 悬浮窗

    private static void showOverlay(Context c, String text, long durationMs) {
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) throw new IllegalStateException("窗口服务不可用");
        final View old = null;
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextColor(0xFFE7E7E7);
        tv.setTextSize(13);
        tv.setTypeface(Typeface.MONOSPACE);
        int d = themeDp(c, 1);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0181818);
        bg.setCornerRadius(8 * d);
        bg.setStroke(Math.max(1, d), 0xFF3C3C3C);
        tv.setBackground(bg);
        tv.setPadding(12 * d, 8 * d, 12 * d, 8 * d);
        tv.setElevation(8 * d);
        tv.setSingleLine(false);
        tv.setMaxWidth(Math.min(900, (int) (c.getResources().getDisplayMetrics().widthPixels * 0.9f)));
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = 72 * d;
        // 多个悬浮窗纵向错开，避免完全重叠
        lp.y += (OVERLAYS.size() % 5) * 44 * d;
        final float[] down = new float[4];
        final boolean[] moved = {false};
        tv.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = ev.getRawX();
                    down[1] = ev.getRawY();
                    down[2] = lp.x;
                    down[3] = lp.y;
                    moved[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - down[0];
                    float dy = ev.getRawY() - down[1];
                    if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved[0] = true;
                    if (moved[0]) {
                        lp.x = (int) (down[2] + dx);
                        lp.y = (int) (down[3] + dy);
                        try {
                            wm.updateViewLayout(v, lp);
                        } catch (Exception ignored) {
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!moved[0]) removeOverlay(v);
                    return true;
            }
            return false;
        });
        try {
            wm.addView(tv, lp);
        } catch (Exception e) {
            throw new IllegalStateException("悬浮窗添加失败：" + e.getMessage());
        }
        OVERLAYS.add(tv);
        if (durationMs > 0) {
            MAIN.postDelayed(() -> removeOverlay(tv), durationMs);
        }
    }

    private static void removeOverlay(View v) {
        if (v == null) return;
        OVERLAYS.remove(v);
        try {
            WindowManager wm = (WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) wm.removeViewImmediate(v);
        } catch (Exception ignored) {
        }
    }

    private static int themeDp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    // ============================================================ 权限

    public static boolean hasOverlayPermission(Context c) {
        if (c == null) return false;
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return Settings.canDrawOverlays(c);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestOverlayPermission(Activity a) {
        if (a == null) return;
        if (hasOverlayPermission(a)) {
            Toast.makeText(a, "悬浮窗权限已授予", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.getPackageName()));
            a.startActivity(i);
            Toast.makeText(a, "请在系统页面开启「显示在其他应用上层」", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(a, "无法打开悬浮窗权限设置：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    public static boolean hasNotificationPermission(Context c) {
        if (c == null) return false;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return false;
            // 兼容 targetSdk 28 在 Android 13+ 的通知授权模型：以系统实际开关为准
            return nm.areNotificationsEnabled();
        } catch (Throwable t) {
            if (Build.VERSION.SDK_INT < 33) return true;
            return c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        }
    }

    public static void requestNotificationPermission(Activity a) {
        if (a == null) return;
        if (hasNotificationPermission(a)) {
            Toast.makeText(a, "通知权限已授予", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName());
            a.startActivity(i);
            Toast.makeText(a, "请在系统通知设置中开启「允许通知」", Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            if (Build.VERSION.SDK_INT >= 33) {
                a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9001);
            } else {
                Toast.makeText(a, "无法打开通知设置：" + t.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    // ============================================================ 安装客户端与快捷命令

    /** 把资产里的静态 vscm-api 客户端与 vscm-* 包装脚本安装到应用私有前缀（幂等）。 */
    public static void ensureClientInstalled(Context c) {
        if (c == null) return;
        try {
            File prefix = ToolchainManager.prefixDir(c);
            File bin = new File(prefix, "bin");
            if (!bin.isDirectory() || !new File(bin, "bash").exists()) return; // 工具链尚未解压
            File target = new File(bin, "vscm-api");
            File tmp = new File(bin, ".vscm-api.tmp");
            try (InputStream in = c.getAssets().open("api/vscm-api");
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
            }
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) {
                // 极少数文件系统 rename 失败：直接覆盖写
                try (InputStream in = new FileInputStream(tmp); FileOutputStream out = new FileOutputStream(target)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                tmp.delete();
            }
            chmod(target, 0755);
            for (String pair : ALIASES) {
                String[] kv = pair.split(":", 2);
                File f = new File(bin, kv[0]);
                String body = "#!/data/data/com.termux/files/usr/bin/bash\n"
                        + "# VS Code PE 脚本 API 快捷命令（自动生成，请使用 vscm-api help 查看用法）\n"
                        + "exec /data/data/com.termux/files/usr/bin/vscm-api " + kv[1] + " \"$@\"\n";
                byte[] data = body.getBytes(StandardCharsets.UTF_8);
                boolean needWrite = !f.isFile();
                if (!needWrite && f.length() != data.length) needWrite = true;
                if (needWrite) {
                    try (FileOutputStream fos = new FileOutputStream(f)) {
                        fos.write(data);
                    }
                }
                chmod(f, 0755);
            }
            File etc = new File(prefix, "etc");
            if (etc.isDirectory()) {
                File doc = new File(etc, "vscm-api.help");
                String help = "VS Code PE 脚本 API（类 Termux:API）\n"
                        + "直接调用：vscm-api <命令> [参数...]\n"
                        + "快捷命令：vscm-toast / vscm-notify / vscm-vibrate / vscm-clipboard / vscm-battery / vscm-open / vscm-share / vscm-overlay / vscm-overlay-status\n"
                        + "示例：\n"
                        + "  vscm-toast 'Hello'\n"
                        + "  vscm-notify '构建完成' 'exit code = 0'\n"
                        + "  vscm-vibrate 300\n"
                        + "  vscm-overlay '悬浮窗运行中…' 5000\n"
                        + "  vscm-clipboard set '文本'; vscm-clipboard get\n"
                        + "权限：设置 → 脚本 API → 悬浮窗权限 / 通知权限\n";
                try (FileOutputStream fos = new FileOutputStream(doc)) {
                    fos.write(help.getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void chmod(File f, int mode) {
        try {
            Os.chmod(f.getAbsolutePath(), mode);
        } catch (Throwable t) {
            //noinspection ResultOfMethodCallIgnored
            f.setExecutable(true, false);
            //noinspection ResultOfMethodCallIgnored
            f.setReadable(true, false);
        }
    }
}
