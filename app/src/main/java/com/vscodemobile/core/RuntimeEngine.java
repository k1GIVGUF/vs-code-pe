package com.vscodemobile.core;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 内置运行时（PocketPy / QuickJS / 自研 C·C++·Java 解释器）的 Java 封装。 */
public class RuntimeEngine {

    public static class Diag {
        public int line = 1, col = 1;
        public String msg = "", severity = "error", rule = "";
    }

    public static class Result {
        public boolean ok = false;
        public String output = "";
        public String engine = "";
        public long ms = 0;
        public final List<Diag> errors = new ArrayList<>();
    }

    public interface Callback {
        void onDone(Result r);
    }

    public static boolean isBuiltIn(String lang) {
        return "python".equals(lang) || "javascript".equals(lang) || "java".equals(lang)
                || "cpp".equals(lang) || "c".equals(lang);
    }

    public static String runtimeName(String lang) {
        if ("python".equals(lang)) return "PocketPy";
        if ("javascript".equals(lang)) return "QuickJS";
        if ("java".equals(lang)) return "内置 Java 解释器";
        if ("cpp".equals(lang)) return "内置 C++ 解释器";
        if ("c".equals(lang)) return "内置 C 解释器";
        if ("shell".equals(lang)) return "系统 Shell";
        return "未内置";
    }

    public static List<Diag> parseDiags(String json) {
        List<Diag> out = new ArrayList<>();
        if (json == null) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Diag d = new Diag();
                d.line = Math.max(1, o.optInt("line", 1));
                d.col = Math.max(1, o.optInt("col", 1));
                d.msg = o.optString("msg", "");
                d.severity = o.optString("severity", "error");
                d.rule = o.optString("rule", "");
                out.add(d);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static Result parseResult(String json) {
        Result r = new Result();
        if (json == null) {
            Diag d = new Diag();
            d.msg = "运行时未返回结果";
            r.errors.add(d);
            return r;
        }
        try {
            JSONObject o = new JSONObject(json);
            r.ok = o.optBoolean("ok", false);
            r.output = o.optString("output", "");
            r.engine = o.optString("engine", "");
            r.ms = o.optLong("ms", 0);
            JSONArray arr = o.optJSONArray("errors");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.getJSONObject(i);
                    Diag d = new Diag();
                    d.line = Math.max(1, e.optInt("line", 1));
                    d.col = Math.max(1, e.optInt("col", 1));
                    d.msg = e.optString("msg", "");
                    d.severity = e.optString("severity", "error");
                    d.rule = e.optString("rule", "");
                    r.errors.add(d);
                }
            }
        } catch (Exception ex) {
            Diag d = new Diag();
            d.msg = "解析运行结果失败：" + ex.getMessage();
            r.errors.add(d);
        }
        return r;
    }

    public static void runAsync(final String src, final String lang, final String stdinText, final Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String json = NativeCore.runSource(src, lang, stdinText == null ? "" : stdinText);
            final Result r = parseResult(json);
            main.post(() -> cb.onDone(r));
        }, "vscm-runtime").start();
    }
}
