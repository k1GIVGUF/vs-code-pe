package com.vscodemobile.ai;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/** AI 协同工作室配置：OpenAI 兼容 Chat Completions 端点 + 本地工作区根目录。 */
public final class AiConfig {
    public String endpoint;
    public String apiKey;
    public String model;
    public String extraHeaders;
    public String workspaceRoot;

    public AiConfig() {
        endpoint = "https://api.openai.com/v1/chat/completions";
        apiKey = "";
        model = "gpt-4o-mini";
        extraHeaders = "";
        workspaceRoot = "";
    }

    public static AiConfig load(Context c) {
        SharedPreferences sp = c.getSharedPreferences("vscode_mobile", Context.MODE_PRIVATE);
        AiConfig cfg = new AiConfig();
        cfg.endpoint = sp.getString("ai_endpoint", cfg.endpoint);
        cfg.apiKey = sp.getString("ai_key", "");
        cfg.model = sp.getString("ai_model", cfg.model);
        cfg.extraHeaders = sp.getString("ai_headers", "");
        cfg.workspaceRoot = sp.getString("ai_workspace_root", "");
        return cfg;
    }

    public void save(Context c) {
        c.getSharedPreferences("vscode_mobile", Context.MODE_PRIVATE).edit()
                .putString("ai_endpoint", endpoint)
                .putString("ai_key", apiKey)
                .putString("ai_model", model)
                .putString("ai_headers", extraHeaders)
                .putString("ai_workspace_root", workspaceRoot)
                .apply();
    }

    public boolean isConfigured() {
        return endpoint != null && !endpoint.trim().isEmpty()
                && model != null && !model.trim().isEmpty();
    }

    /** 容错补全常见 Base URL：/v1、/v1/、/api/v1 等自动补 /chat/completions。 */
    public static String normalizeEndpoint(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "https://api.openai.com/v1/chat/completions";
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://" + s;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        String lower = s.toLowerCase(Locale.US);
        if (lower.endsWith("/chat/completions")) return s;
        if (lower.endsWith("/v1") || lower.endsWith("/api/v1") || lower.endsWith("/v1beta")) {
            return s + "/chat/completions";
        }
        // 只填了域名或 /api 前缀时补 v1/chat/completions
        int scheme = s.indexOf("://");
        int slashAfterHost = s.indexOf('/', scheme + 3);
        if (slashAfterHost < 0) return s + "/v1/chat/completions";
        String path = s.substring(slashAfterHost);
        if (path.equals("/") || path.isEmpty()) return s + "/v1/chat/completions";
        return s;
    }

    public String effectiveWorkspaceRoot(Context c) {
        if (workspaceRoot != null && !workspaceRoot.trim().isEmpty()) {
            String p = workspaceRoot.trim();
            if (p.startsWith("/")) return p;
            return new java.io.File(c.getFilesDir(), p).getAbsolutePath();
        }
        return new java.io.File(c.getFilesDir(), "workspace").getAbsolutePath();
    }
}
