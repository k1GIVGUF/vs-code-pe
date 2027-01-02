package com.vscodemobile.agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 工具权限存储：每个工具独立 Allow / Ask / Deny，默认 Ask。
 * 支持「本次允许」（进程内有效）与「永久允许」（持久化）。
 */
public final class PermissionStore {
    public static final int ASK = 0;
    public static final int ALLOW = 1;
    public static final int DENY = -1;

    private static final String PREF = "vscodepe_agent_perms";
    private final SharedPreferences sp;
    private final Set<String> sessionAllowed = Collections.synchronizedSet(new HashSet<String>());

    public PermissionStore(Context c) {
        this.sp = c.getApplicationContext().getSharedPreferences(PREF, 0);
    }

    /** 返回 ASK / ALLOW / DENY；会话级允许优先。 */
    public int level(String tool) {
        if (tool == null) return ASK;
        if (sessionAllowed.contains(tool)) return ALLOW;
        String v = sp.getString("tool_" + tool, "ask");
        if ("allow".equals(v)) return ALLOW;
        if ("deny".equals(v)) return DENY;
        return ASK;
    }

    public void set(String tool, int level) {
        if (tool == null) return;
        String v = level == ALLOW ? "allow" : (level == DENY ? "deny" : "ask");
        sp.edit().putString("tool_" + tool, v).apply();
        if (level == ASK) sessionAllowed.remove(tool);
    }

    public void allowSession(String tool) {
        if (tool != null) sessionAllowed.add(tool);
    }

    public void clearSession() {
        sessionAllowed.clear();
    }

    public void resetAll() {
        sessionAllowed.clear();
        sp.edit().clear().apply();
    }

    /** 读取所有工具的已保存等级（不含会话级），用于管理界面展示。 */
    public Map<String, Integer> savedLevels() {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            String k = e.getKey();
            if (!k.startsWith("tool_")) continue;
            String v = String.valueOf(e.getValue());
            int lv = "allow".equals(v) ? ALLOW : ("deny".equals(v) ? DENY : ASK);
            out.put(k.substring(5), lv);
        }
        return out;
    }
}
