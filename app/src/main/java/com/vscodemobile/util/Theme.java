package com.vscodemobile.util;

import android.content.Context;

/** VS Code Dark+ 配色表 + 尺寸工具 */
public final class Theme {
    private Theme() {}

    public static final int BG_EDITOR = 0xFF1E1E1E;
    public static final int BG_SIDEBAR = 0xFF252526;
    public static final int BG_TITLEBAR = 0xFF323233;
    public static final int BG_STATUS = 0xFF007ACC;
    public static final int BG_TAB_ACTIVE = 0xFF1E1E1E;
    public static final int BG_TAB_INACTIVE = 0xFF2D2D2D;
    public static final int BG_INPUT = 0xFF3C3C3C;
    public static final int FG = 0xFFCCCCCC;
    public static final int FG_BRIGHT = 0xFFE7E7E7;
    public static final int FG_DIM = 0xFF858585;
    public static final int ACCENT = 0xFF007ACC;
    public static final int ACCENT_LIGHT = 0xFF1F9CF0;
    public static final int BORDER = 0xFF1B1B1B;
    public static final int BORDER_LIGHT = 0xFF3C3C3C;
    public static final int SELECTION = 0xFF264F78;
    public static final int LINE_HIGHLIGHT = 0xFF282828;
    public static final int GUTTER_FG = 0xFF858585;
    public static final int GUTTER_FG_ACTIVE = 0xFFC6C6C6;
    public static final int CURSOR = 0xFFAEAFAD;
    public static final int FIND_MATCH = 0x55EA5C00;
    public static final int FIND_CURRENT = 0xFFF3A33C;
    public static final int BRACKET = 0xFF888888;

    /** 下标与 C++ core::TokenType 一一对应 */
    public static final int[] TOKEN = {
            0xFFD4D4D4, // DEFAULT
            0xFF569CD6, // KEYWORD
            0xFFC586C0, // CONTROL
            0xFF4EC9B0, // TYPE
            0xFFCE9178, // STRING
            0xFF6A9955, // COMMENT
            0xFFB5CEA8, // NUMBER
            0xFFDCDCAA, // FUNCTION
            0xFF9CDCFE, // VAR
            0xFFC586C0, // PREPROC
            0xFFD4D4D4, // OPERATOR
            0xFFD4D4D4, // PUNCT
            0xFFDCDCAA, // ANNOTATION
            0xFF569CD6, // TAG
            0xFF9CDCFE, // PROPERTY
            0xFF4FC1FF, // CONSTANT
            0xFF4FC1FF, // LINK
    };

    /** 文件图标配色（按扩展名） */
    public static int fileColor(String name) {
        String n = name.toLowerCase();
        int dot = n.lastIndexOf('.');
        String ext = dot < 0 ? "" : n.substring(dot + 1);
        switch (ext) {
            case "java": return 0xFFCC7832;
            case "kt": return 0xFFA97BFF;
            case "c": case "h": case "cpp": case "hpp": case "cc": case "cxx": return 0xFF6495ED;
            case "py": return 0xFFFFD43B;
            case "js": case "mjs": case "cjs": return 0xFFF1E05A;
            case "ts": case "tsx": return 0xFF3178C6;
            case "json": return 0xFFCBCB41;
            case "html": case "htm": case "xml": return 0xFFE44D26;
            case "css": case "scss": return 0xFF42A5F5;
            case "md": return 0xFF519ABA;
            case "sh": case "bash": return 0xFF89E051;
            case "gradle": return 0xFF0A84FF;
            default: return 0xFF9DA5B4;
        }
    }

    /** 全局界面缩放系数（由 MainActivity 在 buildUi 前根据 Prefs.uiScale() 注入） */
    private static volatile float uiScale = 0.88f;

    public static void setUiScale(float scale) {
        uiScale = Math.max(0.70f, Math.min(1.20f, scale));
    }

    public static float getUiScale() {
        return uiScale;
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density * uiScale);
    }

    public static float dpf(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density * uiScale;
    }

    public static float sp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().scaledDensity * uiScale;
    }
}
