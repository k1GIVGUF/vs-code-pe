/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.content.Context
 *  android.content.SharedPreferences
 */
package com.vscodemobile.ai;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.Locale;

public final class AiConfig {
    public String endpoint = "https://api.openai.com/v1/chat/completions";
    public String apiKey = "";
    public String model = "gpt-4o-mini";
    public String extraHeaders = "";
    /** 接口协议类型：openai（默认，OpenAI 兼容）/ anthropic / gemini */
    public String apiType = "openai";
    public String workspaceRoot = "";

    public static AiConfig load(Context c) {
        SharedPreferences sp = c.getSharedPreferences("vscode_mobile", 0);
        AiConfig cfg = new AiConfig();
        cfg.endpoint = sp.getString("ai_endpoint", cfg.endpoint);
        cfg.apiKey = sp.getString("ai_key", "");
        cfg.model = sp.getString("ai_model", cfg.model);
        cfg.extraHeaders = sp.getString("ai_headers", "");
        cfg.apiType = sp.getString("ai_api_type", "openai");
        cfg.workspaceRoot = sp.getString("ai_workspace_root", "");
        return cfg;
    }

    public void save(Context c) {
        c.getSharedPreferences("vscode_mobile", 0).edit().putString("ai_endpoint", this.endpoint).putString("ai_key", this.apiKey).putString("ai_model", this.model).putString("ai_headers", this.extraHeaders).putString("ai_api_type", this.apiType).putString("ai_workspace_root", this.workspaceRoot).apply();
    }

    public boolean isConfigured() {
        return this.endpoint != null && !this.endpoint.trim().isEmpty() && this.model != null && !this.model.trim().isEmpty();
    }

    public static String normalizeEndpoint(String raw) {
        String s;
        String string = s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            return "https://api.openai.com/v1/chat/completions";
        }
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "https://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        String lower = s.toLowerCase(Locale.US);
        if (lower.endsWith("/chat/completions")) {
            return s;
        }
        if (lower.endsWith("/v1") || lower.endsWith("/api/v1") || lower.endsWith("/v1beta")) {
            return s + "/chat/completions";
        }
        int scheme = s.indexOf("://");
        int slashAfterHost = s.indexOf(47, scheme + 3);
        if (slashAfterHost < 0) {
            return s + "/v1/chat/completions";
        }
        String path = s.substring(slashAfterHost);
        if (path.equals("/") || path.isEmpty()) {
            return s + "/v1/chat/completions";
        }
        return s;
    }

    public String effectiveWorkspaceRoot(Context c) {
        if (this.workspaceRoot != null && !this.workspaceRoot.trim().isEmpty()) {
            String p = this.workspaceRoot.trim();
            if (p.startsWith("/")) {
                return p;
            }
            return new File(c.getFilesDir(), p).getAbsolutePath();
        }
        return new File(c.getFilesDir(), "workspace").getAbsolutePath();
    }
}

