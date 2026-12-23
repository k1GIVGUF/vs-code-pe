package com.vscodemobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Operit AI 官方原版组件桥接。
 *
 * 单 APK 内置双包：发布包 assets/operit/ 内直接携带 Operit 官方 ARM64 原版 APK。
 * 首次点击 AI 图标时，把内置的 Operit 原版 APK 通过 PackageInstaller 安装，
 * 安装完成后自动以 Android 系统分屏打开 Operit 原版界面。
 *
 * 不使用反向代理，不使用 WebView / 浏览器，不仿制 Operit UI，不修改 Operit 功能。
 */
public final class OperitLauncher {
    public static final String PACKAGE = "com.ai.assistance.operit";
    public static final String APK_NAME = "Operit-AI-v1.12.2.apk";
    public static final String APK_ASSET = "operit/" + APK_NAME;
    public static final String RELEASE_URL = "https://github.com/AAswordman/Operit/releases/latest";

    private static final String PREFS = "operit_bridge";
    private static final String KEY_PENDING_INSTALL = "pending_install";
    private static final String KEY_PENDING_AUTO_OPEN = "pending_auto_open";
    private static final String KEY_SESSION_PENDING = "session_pending";
    private static final String ACTION_INSTALL_STATUS = "com.vscodemobile.action.OPERIT_INSTALL_STATUS";

    private static volatile boolean busy = false;
    private static ProgressDialog progressDialog;
    private static Activity progressOwner;

    private OperitLauncher() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(PACKAGE, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 点击标题栏 AI 图标 / 欢迎页 Operit 卡片时调用。 */
    public static void open(final Activity a) {
        if (a == null || a.isFinishing()) return;
        if (isInstalled(a)) {
            launchOriginal(a);
            return;
        }
        if (busy) {
            toast(a, "正在准备内置 Operit，请稍候…");
            return;
        }
        if (prefs(a).getBoolean(KEY_SESSION_PENDING, false)) {
            toast(a, "已调起安装器，请在系统界面完成 Operit 安装");
            return;
        }
        boolean canInstall = canInstallUnknown(a);
        new AlertDialog.Builder(a)
                .setTitle("Operit AI · 内置官方原版")
                .setMessage("本 APK 已内置 Operit 官方原版 v1.12.2（ARM64），无需另外下载。\n\n"
                        + "首次使用会调起系统安装器安装内置的 Operit；安装完成后自动以系统分屏打开 Operit 原版界面。"
                        + "Operit 的界面、功能与数据完全独立，本应用不代理、不改写其任何请求。\n\n"
                        + (canInstall ? "" : "提示：系统尚未允许本应用安装扩展组件，下一步会先打开授权页。"))
                .setPositiveButton("安装并分屏打开", (d, w) -> beginInstall(a, true))
                .setNeutralButton("仅安装", (d, w) -> beginInstall(a, false))
                .setNegativeButton("取消", null)
                .show();
    }

    /** 启动器 / 安装授权页返回本应用时调用。 */
    public static void onResume(Activity a) {
        if (a == null || a.isFinishing()) return;
        SharedPreferences sp = prefs(a);
        if (isInstalled(a)) {
            sp.edit().putBoolean(KEY_PENDING_INSTALL, false)
                    .putBoolean(KEY_SESSION_PENDING, false).apply();
            if (sp.getBoolean(KEY_PENDING_AUTO_OPEN, false)) {
                sp.edit().putBoolean(KEY_PENDING_AUTO_OPEN, false).apply();
                launchOriginal(a);
            }
            return;
        }
        if (busy || sp.getBoolean(KEY_SESSION_PENDING, false)) return;
        if (sp.getBoolean(KEY_PENDING_INSTALL, false) && canInstallUnknown(a)) {
            startSessionInstall(a, sp.getBoolean(KEY_PENDING_AUTO_OPEN, false));
        }
    }

    /** MainActivity 销毁时关闭可能仍挂在本 Activity 上的进度框。 */
    public static void detach(Activity a) {
        if (progressOwner == a) dismissProgress();
    }

    private static boolean canInstallUnknown(Context c) {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            return c.getPackageManager().canRequestPackageInstalls();
        } catch (Exception e) {
            return true;
        }
    }

    private static void beginInstall(final Activity a, boolean autoOpen) {
        SharedPreferences sp = prefs(a);
        sp.edit().putBoolean(KEY_PENDING_INSTALL, true)
                .putBoolean(KEY_PENDING_AUTO_OPEN, autoOpen)
                .apply();
        if (!canInstallUnknown(a)) {
            toast(a, "请先允许 VS Code PE 安装扩展组件，返回后自动继续");
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName()));
                a.startActivity(i);
            } catch (Exception e) {
                sp.edit().putBoolean(KEY_PENDING_INSTALL, false).apply();
                toast(a, "无法打开安装授权页：" + e.getMessage());
            }
            return;
        }
        startSessionInstall(a, autoOpen);
    }

    private static void startSessionInstall(final Activity a, final boolean autoOpen) {
        if (busy) return;
        busy = true;
        final Context app = a.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        final SharedPreferences sp = prefs(app);
        sp.edit().putBoolean(KEY_PENDING_INSTALL, true).apply();

        showProgress(a, "正在准备内置 Operit", "正在读取内置的 Operit 原版组件…", 0);

        new Thread(() -> {
            AssetFileDescriptor afd = null;
            InputStream in = null;
            PackageInstaller.Session session = null;
            int sessionId = -1;
            try {
                afd = app.getAssets().openFd(APK_ASSET);
                long total = afd.getLength();
                if (total <= 0) total = 386L * 1024L * 1024L;

                PackageInstaller installer = app.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setSize(total);
                if (Build.VERSION.SDK_INT >= 26) {
                    try {
                        params.setInstallReason(PackageManager.INSTALL_REASON_USER);
                    } catch (Throwable ignored) {
                    }
                }
                sessionId = installer.createSession(params);
                session = installer.openSession(sessionId);
                in = afd.createInputStream();
                try (OutputStream out = session.openWrite("base.apk", 0, total)) {
                    byte[] buf = new byte[256 * 1024];
                    long done = 0;
                    int lastPct = -1;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        int pct = (int) Math.min(99, Math.round(done * 100.0 / total));
                        if (pct != lastPct) {
                            lastPct = pct;
                            final int fp = pct;
                            final long fdone = done;
                            final long ftotal = total;
                            main.post(() -> updateProgress(fp,
                                    String.format(Locale.US, "正在释放内置 Operit  %d%%  ·  %.0f / %.0f MB",
                                            fp, fdone / 1048576.0, ftotal / 1048576.0)));
                        }
                    }
                    session.fsync(out);
                }
                sp.edit().putBoolean(KEY_SESSION_PENDING, true).apply();
                Intent status = new Intent(app, OperitInstallReceiver.class);
                status.setAction(ACTION_INSTALL_STATUS);
                status.putExtra(OperitInstallReceiver.EXTRA_AUTO_OPEN, autoOpen);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pi = PendingIntent.getBroadcast(app, 1107, status, flags);
                session.commit(pi.getIntentSender());
                try {
                    session.close();
                } catch (Throwable ignored) {
                }
                session = null;
                main.post(() -> {
                    dismissProgress();
                    busy = false;
                    toast(app, "内置 Operit 已释放，请在系统界面确认安装…");
                });
            } catch (Throwable t) {
                sp.edit().putBoolean(KEY_SESSION_PENDING, false).apply();
                if (session != null && sessionId >= 0) {
                    try {
                        session.abandon();
                    } catch (Throwable ignored) {
                    }
                }
                final String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                main.post(() -> {
                    dismissProgress();
                    busy = false;
                    toast(app, "释放内置 Operit 失败：" + msg);
                });
            } finally {
                try {
                    if (in != null) in.close();
                } catch (Throwable ignored) {
                }
                try {
                    if (afd != null) afd.close();
                } catch (Throwable ignored) {
                }
                try {
                    if (session != null) session.close();
                } catch (Throwable ignored) {
                }
            }
        }, "operit-bundle-install").start();
    }

    private static void showProgress(Activity a, String title, String msg, int pct) {
        dismissProgress();
        try {
            ProgressDialog d = new ProgressDialog(a);
            d.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
            d.setTitle(title);
            d.setMessage(msg);
            d.setMax(100);
            d.setProgress(pct);
            d.setCancelable(false);
            d.show();
            progressDialog = d;
            progressOwner = a;
        } catch (Throwable ignored) {
        }
    }

    private static void updateProgress(int pct, String msg) {
        try {
            if (progressDialog != null && progressDialog.isShowing()) {
                progressDialog.setProgress(pct);
                progressDialog.setMessage(msg);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void dismissProgress() {
        try {
            if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
        } catch (Throwable ignored) {
        }
        progressDialog = null;
        progressOwner = null;
    }

    /** 安装结果回调（由 OperitInstallReceiver 调用）。 */
    static void onInstallStatus(Context context, int status, int sessionId, int autoOpen) {
        Context app = context.getApplicationContext();
        SharedPreferences sp = prefs(app);
        sp.edit().putBoolean(KEY_SESSION_PENDING, false).apply();
        if (status == PackageInstaller.STATUS_SUCCESS) {
            boolean auto = sp.getBoolean(KEY_PENDING_AUTO_OPEN, false);
            sp.edit().putBoolean(KEY_PENDING_INSTALL, false)
                    .putBoolean(KEY_PENDING_AUTO_OPEN, auto)
                    .apply();
            toast(app, "Operit 安装完成，正在打开原版界面…");
            try {
                Intent i = new Intent(app, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                app.startActivity(i);
            } catch (Throwable ignored) {
            }
        } else {
            sp.edit().putBoolean(KEY_PENDING_INSTALL, false)
                    .putBoolean(KEY_PENDING_AUTO_OPEN, false)
                    .apply();
            if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                toast(app, "已取消安装 Operit");
            } else if (status == PackageInstaller.STATUS_FAILURE_CONFLICT) {
                toast(app, "安装冲突：设备上已有不同签名的 Operit，请先卸载旧版后重试");
            } else if (status == PackageInstaller.STATUS_FAILURE_STORAGE) {
                toast(app, "存储空间不足，无法安装内置 Operit");
            } else {
                toast(app, "Operit 安装失败（状态码 " + status + "）");
            }
        }
    }

    private static void launchOriginal(Activity a) {
        try {
            Intent launch = a.getPackageManager().getLaunchIntentForPackage(PACKAGE);
            if (launch == null) {
                toast(a, "未找到 Operit 启动入口，请重新安装内置组件");
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            a.startActivity(launch);
        } catch (Exception e) {
            toast(a, "无法打开 Operit：" + e.getMessage());
        }
    }

    private static void toast(Context a, String msg) {
        try {
            Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }
}