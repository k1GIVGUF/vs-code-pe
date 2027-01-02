package com.vscodemobile.core;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 语言包管理：当打开/运行未内置的语言时，询问用户是否从网上下载官方语言配置
 * （microsoft/vscode 的 language-configuration.json），下载后启用该语言的
 * 语法高亮、注释与括号配置。
 */
public class LanguagePackManager {

    public static class Pack {
        public final String id, name, ext, url, mirror, note;
        Pack(String id, String name, String ext, String url, String note) {
            this.id = id; this.name = name; this.ext = ext; this.url = url;
            this.mirror = MIRROR + url.substring(BASE.length());
            this.note = note;
        }
    }

    private static final String BASE = "https://raw.githubusercontent.com/microsoft/vscode/main/extensions/";
    /** v5.2.0：不再使用 jsDelivr 等外部 CDN，统一改为 GitHub 原始地址 + 加速前缀。 */
    private static final String MIRROR = "https://ghproxy.net/" + BASE;

    public static final Pack[] PACKS = {
            new Pack("go", "Go", "go", BASE + "go/language-configuration.json", "Go 语言语法高亮与注释配置"),
            new Pack("rust", "Rust", "rs", BASE + "rust/language-configuration.json", "Rust 语言语法高亮与注释配置"),
            new Pack("ruby", "Ruby", "rb", BASE + "ruby/language-configuration.json", "Ruby 语言语法高亮与注释配置"),
            new Pack("php", "PHP", "php", BASE + "php/language-configuration.json", "PHP 语言语法高亮与注释配置"),
            new Pack("csharp", "C#", "cs", BASE + "csharp/language-configuration.json", "C# 语言语法高亮与注释配置"),
            new Pack("kotlin", "Kotlin", "kt", BASE + "java/language-configuration.json", "Kotlin 语言语法高亮与注释配置"),
            new Pack("swift", "Swift", "swift", BASE + "swift/language-configuration.json", "Swift 语言语法高亮与注释配置"),
            new Pack("lua", "Lua", "lua", BASE + "lua/language-configuration.json", "Lua 语言语法高亮与注释配置"),
            new Pack("dart", "Dart", "dart", BASE + "dart/language-configuration.json", "Dart 语言语法高亮与注释配置"),
            new Pack("r", "R", "r", BASE + "r/language-configuration.json", "R 语言语法高亮与注释配置"),
    };

    public static Pack byId(String id) {
        if (id == null) return null;
        for (Pack p : PACKS) if (p.id.equals(id)) return p;
        return null;
    }

    public static Pack byFilename(String filename) {
        if (filename == null) return null;
        int dot = filename.lastIndexOf('.');
        if (dot < 0) return null;
        String ext = filename.substring(dot + 1).toLowerCase();
        for (Pack p : PACKS) if (p.ext.equals(ext)) return p;
        return null;
    }

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "langpacks");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File fileFor(Context c, String id) {
        return new File(dir(c), id + ".json");
    }

    public static boolean isInstalled(Context c, String id) {
        File f = fileFor(c, id);
        return f.exists() && f.length() > 0;
    }

    public static List<String> installedIds(Context c) {
        List<String> out = new ArrayList<>();
        for (Pack p : PACKS) if (isInstalled(c, p.id)) out.add(p.id);
        return out;
    }

    /** 弹出“是否下载”询问；已安装则直接回调。 */
    public static void promptInstall(final Activity a, final Pack p, final Runnable onDone) {
        if (p == null) {
            if (onDone != null) onDone.run();
            return;
        }
        if (isInstalled(a, p.id)) {
            if (onDone != null) onDone.run();
            return;
        }
        new AlertDialog.Builder(a)
                .setTitle("需要下载语言包")
                .setMessage("“" + p.name + "” 语言包尚未安装。\n\n"
                        + p.note + "。\n"
                        + "将联网从 GitHub（microsoft/vscode 官方仓库，失败时自动切换 GitHub 加速镜像（ghproxy / gh-proxy））下载 language-configuration.json（约 1–3 KB）。\n\n"
                        + "是否立即下载？")
                .setPositiveButton("下载", (d, w) -> downloadAsync(a, p, onDone))
                .setNegativeButton("取消", null)
                .show();
    }

    private static void downloadAsync(final Activity a, final Pack p, final Runnable onDone) {
        Toast.makeText(a, "正在下载 " + p.name + " 语言包…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String err = download(a, p);
            a.runOnUiThread(() -> {
                if (err == null) {
                    Toast.makeText(a, "已安装 " + p.name + " 语言包", Toast.LENGTH_SHORT).show();
                    if (onDone != null) onDone.run();
                } else {
                    new AlertDialog.Builder(a)
                            .setTitle("下载失败")
                            .setMessage("无法下载 " + p.name + " 语言包：\n" + err
                                    + "\n\n请检查网络连接后重试；内置的 C/C++、Java、Python、JavaScript 无需下载即可运行。")
                            .setPositiveButton("好的", null)
                            .show();
                }
            });
        }, "vscm-langpack").start();
    }

    /** v5.2.0：依次尝试多条 GitHub 加速镜像，最后回退 GitHub 原始地址，下载并校验 JSON。 */
    private static String download(Context c, Pack p) {
        String[] candidates = new String[]{
                "https://ghproxy.net/" + p.url,
                "https://gh-proxy.com/" + p.url,
                "https://gh-proxy.org/" + p.url,
                p.url
        };
        StringBuilder errs = new StringBuilder();
        for (int i = 0; i < candidates.length; i++) {
            String e = downloadOnce(c, p, candidates[i]);
            if (e == null) return null;
            if (errs.length() > 0) errs.append("；");
            errs.append(i == candidates.length - 1 ? "GitHub直连: " : "加速源" + (i + 1) + ": ").append(e);
        }
        return errs.toString();
    }

    private static String downloadOnce(Context c, Pack p, String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            Net.apply(c, conn);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "VSCodeMobile/2.0");
            int code = conn.getResponseCode();
            if (code != 200) return "HTTP " + code;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                int total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 256 * 1024) return "语言包文件过大";
                    bos.write(buf, 0, n);
                }
                String text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                // 简单校验：必须是 JSON 对象
                if (!text.trim().startsWith("{")) return "返回内容不是有效的 JSON";
                try {
                    new org.json.JSONObject(text);
                } catch (Exception e) {
                    return "JSON 校验失败";
                }
                File dir = dir(c);
                if (!dir.exists()) dir.mkdirs();
                File tmp = new File(dir, p.id + ".json.tmp");
                File dst = fileFor(c, p.id);
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(bos.toByteArray());
                    fos.flush();
                }
                if (dst.exists()) dst.delete();
                if (!tmp.renameTo(dst)) {
                    tmp.delete();
                    return "无法写入语言包目录";
                }
                return null;
            }
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
