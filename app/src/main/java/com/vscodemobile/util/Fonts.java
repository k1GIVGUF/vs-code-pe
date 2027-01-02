package com.vscodemobile.util;

import android.content.Context;
import android.graphics.Typeface;

import java.io.File;

/**
 * 编辑器字体解析（v5.3.0）。
 * 默认使用 APK 内置的 JetBrains Mono（真正的等宽 TrueType 字体），避免部分 ROM 把
 * Typeface.MONOSPACE 替换成非等宽字体导致行号、光标、缩进与字符列错位。
 * 同时支持系统无衬线 / 衬线，以及用户导入的 TTF / OTF 字体文件。
 */
public final class Fonts {
    private Fonts() {}

    public static final String SPEC_MONO = "mono";
    public static final String SPEC_SYSTEM_MONO = "system_mono";
    public static final String SPEC_SANS = "sans";
    public static final String SPEC_SERIF = "serif";

    private static Typeface bundledMono;

    /** 内置等宽字体（加载失败时回退系统等宽）。 */
    public static Typeface bundledMono(Context c) {
        if (bundledMono != null) return bundledMono;
        try {
            bundledMono = Typeface.createFromAsset(c.getApplicationContext().getAssets(),
                    "fonts/JetBrainsMono-Regular.ttf");
        } catch (Throwable ignored) {
            bundledMono = null;
        }
        if (bundledMono == null) bundledMono = Typeface.MONOSPACE;
        return bundledMono;
    }

    /** 把设置中的字体标识解析为 Typeface；任何异常都回退为内置等宽字体。 */
    public static Typeface resolve(Context c, String spec) {
        String s = spec == null ? "" : spec.trim();
        if (s.isEmpty() || SPEC_MONO.equals(s)) return bundledMono(c);
        if (SPEC_SYSTEM_MONO.equals(s)) return Typeface.MONOSPACE;
        if (SPEC_SANS.equals(s)) return Typeface.SANS_SERIF;
        if (SPEC_SERIF.equals(s)) return Typeface.SERIF;
        File f = new File(s);
        if (f.isFile() && f.canRead()) {
            try {
                Typeface tf = Typeface.createFromFile(f);
                if (tf != null) return tf;
            } catch (Throwable ignored) {
            }
        }
        return bundledMono(c);
    }

    public static String displayName(String spec) {
        String s = spec == null ? "" : spec.trim();
        if (s.isEmpty() || SPEC_MONO.equals(s)) return "JetBrains Mono（内置等宽）";
        if (SPEC_SYSTEM_MONO.equals(s)) return "系统等宽字体";
        if (SPEC_SANS.equals(s)) return "系统无衬线字体";
        if (SPEC_SERIF.equals(s)) return "系统衬线字体";
        return new File(s).getName();
    }

    /** 字体文件头校验：TTF / OTF / TTC。 */
    public static boolean looksLikeFont(byte[] head) {
        if (head == null || head.length < 4) return false;
        int a = head[0] & 0xFF, b = head[1] & 0xFF, c = head[2] & 0xFF, d = head[3] & 0xFF;
        // 00 01 00 00 (TTF) · 'true' · 'OTTO' (OTF/CFF) · 'ttcf' (字体集合)
        return (a == 0x00 && b == 0x01 && c == 0x00 && d == 0x00)
                || (a == 't' && b == 'r' && c == 'u' && d == 'e')
                || (a == 'O' && b == 'T' && c == 'T' && d == 'O')
                || (a == 't' && b == 't' && c == 'c' && d == 'f');
    }
}
