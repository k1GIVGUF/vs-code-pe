package com.vscodemobile.core;

/**
 * C++ 核心引擎（libvscmcore.so）的 JNI 入口。
 * 编辑器所有重计算都在 C++17 里完成：词法高亮、行索引、查找、括号匹配、
 * 自动缩进、补全、大纲、统计、文件树扫描、原子读写。
 */
public final class NativeCore {
    private NativeCore() {}

    static {
        System.loadLibrary("vscmcore");
    }

    public static native String nativeVersion();

    /** 返回 [start, len, type, ...] */
    public static native int[] nativeHighlight(String src, String lang);

    public static native int[] nativeLineStarts(String src);

    /** 返回 [pos, len, ...] */
    public static native int[] nativeSearch(String src, String query, boolean caseSensitive, boolean wholeWord);

    public static native int nativeMatchBracket(String src, int pos);

    /** 返回 [start, len] */
    public static native int[] nativeWordAt(String src, int pos);

    public static native String nativeAutoIndent(String src, int pos, int tabSize, boolean insertSpaces);

    public static native String[] nativeCompletions(String src, int pos, String lang, int limit);

    public static native String nativeOutline(String src, String lang);

    public static native String nativeStats(String src);

    public static native String nativeDiagnose(String src);

    /** 语言级静态分析（含括号检查），返回 JSON 数组 */
    public static native String nativeAnalyze(String src, String lang);

    /** 内置运行时执行源码，返回 JSON {ok, output, engine, ms, errors:[]} */
    public static native String nativeRunSource(String src, String lang, String stdinText);

    /** 折叠范围 [startLine, endLine, ...]（0 基） */
    public static native int[] nativeFoldingRanges(String src, String lang);

    public static native String nativeScanTree(String root, int maxDepth);

    public static native String nativeReadFile(String path);

    public static native boolean nativeWriteFile(String path, String content);

    public static native String nativeDetectLang(String filename);

    // ---- 安全包装：任何 native 异常都不应让 UI 崩溃 ----

    public static int[] highlight(String src, String lang) {
        try {
            return nativeHighlight(src, lang);
        } catch (Throwable t) {
            return new int[0];
        }
    }

    public static int[] lineStarts(String src) {
        try {
            return nativeLineStarts(src);
        } catch (Throwable t) {
            return new int[]{0, src.length()};
        }
    }

    public static int[] search(String src, String q, boolean cs, boolean ww) {
        try {
            return nativeSearch(src, q, cs, ww);
        } catch (Throwable t) {
            return new int[0];
        }
    }

    public static int matchBracket(String src, int pos) {
        try {
            return nativeMatchBracket(src, pos);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static int[] wordAt(String src, int pos) {
        try {
            return nativeWordAt(src, pos);
        } catch (Throwable t) {
            return new int[]{pos, 0};
        }
    }

    public static String autoIndent(String src, int pos, int tabSize, boolean spaces) {
        try {
            String s = nativeAutoIndent(src, pos, tabSize, spaces);
            return s == null ? "\n" : s;
        } catch (Throwable t) {
            return "\n";
        }
    }

    public static String[] completions(String src, int pos, String lang, int limit) {
        try {
            String[] r = nativeCompletions(src, pos, lang, limit);
            return r == null ? new String[0] : r;
        } catch (Throwable t) {
            return new String[0];
        }
    }

    public static String outline(String src, String lang) {
        try {
            String s = nativeOutline(src, lang);
            return s == null ? "[]" : s;
        } catch (Throwable t) {
            return "[]";
        }
    }

    public static String stats(String src) {
        try {
            String s = nativeStats(src);
            return s == null ? "{}" : s;
        } catch (Throwable t) {
            return "{}";
        }
    }

    public static String diagnose(String src) {
        try {
            String s = nativeDiagnose(src);
            return s == null ? "[]" : s;
        } catch (Throwable t) {
            return "[]";
        }
    }

    public static String analyze(String src, String lang) {
        try {
            String s = nativeAnalyze(src, lang);
            return s != null ? s : "[]";
        } catch (Throwable t) {
            return "[]";
        }
    }

    public static String runSource(String src, String lang, String stdinText) {
        try {
            String s = nativeRunSource(src, lang, stdinText == null ? "" : stdinText);
            return s != null ? s : "{\"ok\":false,\"errors\":[{\"line\":1,\"col\":1,\"msg\":\"运行时不可用\",\"severity\":\"error\",\"rule\":\"runtime\"}],\"output\":\"\"}";
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? "运行时不可用" : t.getMessage();
            msg = msg.replace("\\", "\\\\").replace("\"", "\\\"");
            return "{\"ok\":false,\"errors\":[{\"line\":1,\"col\":1,\"msg\":\"" + msg + "\",\"severity\":\"error\",\"rule\":\"runtime\"}],\"output\":\"\"}";
        }
    }

    public static int[] foldingRanges(String src, String lang) {
        try {
            int[] r = nativeFoldingRanges(src, lang);
            return r == null ? new int[0] : r;
        } catch (Throwable t) {
            return new int[0];
        }
    }

    public static String scanTree(String root, int depth) {
        try {
            String s = nativeScanTree(root, depth);
            return s == null ? "[]" : s;
        } catch (Throwable t) {
            return "[]";
        }
    }

    public static String readFile(String path) {
        try {
            return nativeReadFile(path);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean writeFile(String path, String content) {
        try {
            return nativeWriteFile(path, content);
        } catch (Throwable t) {
            return false;
        }
    }

    public static String detectLang(String filename) {
        try {
            String s = nativeDetectLang(filename);
            return s == null ? "plaintext" : s;
        } catch (Throwable t) {
            return "plaintext";
        }
    }

    public static String version() {
        try {
            return nativeVersion();
        } catch (Throwable t) {
            return "engine unavailable";
        }
    }
}
