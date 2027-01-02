package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.ai.AiChatClient;
import com.vscodemobile.ai.AiConfig;
import com.vscodemobile.ai.AiMessage;
import com.vscodemobile.core.Net;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 多协议 LLM 客户端：OpenAI 兼容（流式，走 AiChatClient）、Anthropic Messages、Gemini generateContent（非流式适配）。
 * Ollama / LM Studio 等本地服务填写 OpenAI 兼容端点即可。
 */
public final class LlmClient {
    private LlmClient() {
    }

    public static AiChatClient.Result chat(Context ctx, AiConfig cfg, List<AiMessage> messages, JSONArray tools,
                                           AiChatClient.StreamListener listener, AiChatClient.CancelToken cancel) throws Exception {
        String type = cfg.apiType == null ? "openai" : cfg.apiType.trim().toLowerCase();
        if ("anthropic".equals(type)) return anthropic(ctx, cfg, messages, tools, listener);
        if ("gemini".equals(type) || "google".equals(type)) return gemini(ctx, cfg, messages, tools, listener);
        return new AiChatClient(ctx).chat(cfg, messages, tools, listener, cancel);
    }

    private static String post(Context ctx, String url, String headers, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(timeoutMs);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", "VSCodePE-AI/5.0 Android");
        if (headers != null) {
            for (String line : headers.split("\n")) {
                int c = line.indexOf(':');
                if (c > 0) conn.setRequestProperty(line.substring(0, c).trim(), line.substring(c + 1).trim());
            }
        }
        try {
            Net.apply(ctx, conn);
        } catch (Exception ignored) {
        }
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(payload.length);
        conn.connect();
        try (OutputStream out = conn.getOutputStream()) {
            out.write(payload);
        }
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = "";
        if (in != null) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
        conn.disconnect();
        if (code < 200 || code >= 300) throw new Exception("HTTP " + code + "：" + (text.length() > 500 ? text.substring(0, 500) : text));
        return text;
    }

    /**
     * 带重试与回退的调用：先按主配置的 Key 池轮换，其次尝试其他模型档案。
     * 取消或达到重试上限时抛出最后的异常。
     */
    public static AiChatClient.Result chatWithFailover(Context ctx, AiConfig base, ModelProfiles profiles,
                                                       List<AiMessage> messages, JSONArray tools,
                                                       AiChatClient.StreamListener listener, AiChatClient.CancelToken cancel) throws Exception {
        java.util.List<AiConfig> candidates = new java.util.ArrayList<AiConfig>();
        java.util.List<String> keyPool = new java.util.ArrayList<String>();
        if (profiles != null) {
            ModelProfiles.Profile ap = profiles.active();
            if (ap != null && ap.endpoint != null && !ap.endpoint.trim().isEmpty()) {
                for (String k : ap.keyList()) if (!k.isEmpty()) keyPool.add(k);
            }
        }
        if (base != null) {
            if (base.apiKey != null) {
                for (String k : base.apiKey.split("[\\n,;]+")) if (!k.trim().isEmpty() && !keyPool.contains(k.trim())) keyPool.add(k.trim());
            }
        }
        if (keyPool.isEmpty()) keyPool.add("");
        for (String k : keyPool) {
            AiConfig c = new AiConfig();
            c.endpoint = base.endpoint;
            c.apiKey = k;
            c.model = base.model;
            c.extraHeaders = base.extraHeaders;
            c.apiType = base.apiType;
            c.workspaceRoot = base.workspaceRoot;
            candidates.add(c);
        }
        if (profiles != null) {
            for (ModelProfiles.Profile p : profiles.fallbacks()) {
                AiConfig c = p.toConfig();
                c.workspaceRoot = base == null ? "" : base.workspaceRoot;
                candidates.add(c);
            }
        }
        Exception last = null;
        int idx = 0;
        for (AiConfig c : candidates) {
            idx++;
            for (int attempt = 0; attempt < 2; attempt++) {
                if (cancel != null && cancel.isCancelled()) throw new Exception("已取消");
                try {
                    AiChatClient.Result r = chat(ctx, c, messages, tools, listener, cancel);
                    if (idx > 1 && listener != null) {
                        try {
                            listener.onDelta("\n\n（已切换到备用配置：模型 " + c.model + "）\n");
                        } catch (Exception ignored) {
                        }
                    }
                    return r;
                } catch (Exception e) {
                    last = e;
                    String m = e.getMessage() == null ? "" : e.getMessage().toLowerCase(java.util.Locale.ROOT);
                    boolean retriable = m.contains("timeout") || m.contains("connect") || m.contains("http 5") || m.contains("http 429") || m.contains("reset") || m.contains("eof");
                    if (!retriable || cancel != null && cancel.isCancelled()) break;
                    try {
                        Thread.sleep(600L * (attempt + 1));
                    } catch (InterruptedException ignored) {
                    }
                }
            }
        }
        throw last == null ? new Exception("没有可用的模型配置") : last;
    }

    // ---------------- Anthropic Messages ----------------

    private static AiChatClient.Result anthropic(Context ctx, AiConfig cfg, List<AiMessage> messages, JSONArray tools,
                                                 AiChatClient.StreamListener listener) throws Exception {
        String url = cfg.endpoint == null ? "" : cfg.endpoint.trim();
        if (!url.contains("/messages")) {
            String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
            if (base.endsWith("/v1")) base = base.substring(0, base.length() - 3);
            url = base + "/v1/messages";
        }
        StringBuilder system = new StringBuilder();
        JSONArray msgs = new JSONArray();
        for (AiMessage m : messages) {
            if ("system".equals(m.role)) {
                if (system.length() > 0) system.append("\n\n");
                system.append(m.content == null ? "" : m.content);
            } else if ("tool".equals(m.role)) {
                JSONObject tr = new JSONObject();
                tr.put("type", "tool_result");
                tr.put("tool_use_id", m.toolCallId == null ? "" : m.toolCallId);
                tr.put("content", m.content == null ? "" : m.content);
                JSONArray blocks = new JSONArray();
                blocks.put(tr);
                JSONObject um = new JSONObject();
                um.put("role", "user");
                um.put("content", blocks);
                msgs.put(um);
            } else if ("assistant".equals(m.role)) {
                JSONArray blocks = new JSONArray();
                if (m.content != null && !m.content.isEmpty()) {
                    JSONObject tb = new JSONObject();
                    tb.put("type", "text");
                    tb.put("text", m.content);
                    blocks.put(tb);
                }
                if (m.toolCalls != null) {
                    for (AiMessage.ToolCall tc : m.toolCalls) {
                        JSONObject tu = new JSONObject();
                        tu.put("type", "tool_use");
                        tu.put("id", tc.id == null ? "toolu_" + System.nanoTime() : tc.id);
                        tu.put("name", tc.name);
                        tu.put("input", parseObj(tc.arguments));
                        blocks.put(tu);
                    }
                }
                if (blocks.length() == 0) {
                    JSONObject tb = new JSONObject();
                    tb.put("type", "text");
                    tb.put("text", "");
                    blocks.put(tb);
                }
                JSONObject am = new JSONObject();
                am.put("role", "assistant");
                am.put("content", blocks);
                msgs.put(am);
            } else {
                JSONObject um = new JSONObject();
                um.put("role", "user");
                JSONArray blocks = new JSONArray();
                JSONObject tb = new JSONObject();
                tb.put("type", "text");
                tb.put("text", m.content == null ? "" : m.content);
                blocks.put(tb);
                um.put("content", blocks);
                msgs.put(um);
            }
        }
        JSONObject body = new JSONObject();
        body.put("model", cfg.model);
        body.put("max_tokens", 8192);
        body.put("system", system.toString());
        body.put("messages", msgs);
        if (tools != null && tools.length() > 0) {
            JSONArray ta = new JSONArray();
            for (int i = 0; i < tools.length(); i++) {
                JSONObject t = tools.optJSONObject(i);
                JSONObject f = t == null ? null : t.optJSONObject("function");
                if (f == null) continue;
                JSONObject at = new JSONObject();
                at.put("name", f.optString("name"));
                at.put("description", f.optString("description"));
                at.put("input_schema", f.optJSONObject("parameters") == null ? new JSONObject().put("type", "object") : f.optJSONObject("parameters"));
                ta.put(at);
            }
            body.put("tools", ta);
        }
        String headers = "x-api-key: " + (cfg.apiKey == null ? "" : cfg.apiKey.trim()) + "\nanthropic-version: 2023-06-01";
        String resp = post(ctx, url, headers + (cfg.extraHeaders != null && !cfg.extraHeaders.trim().isEmpty() ? "\n" + cfg.extraHeaders.trim() : ""), body, 180000);
        JSONObject o = new JSONObject(resp);
        AiChatClient.Result r = new AiChatClient.Result();
        AiMessage am = new AiMessage("assistant", "");
        StringBuilder text = new StringBuilder();
        JSONArray content = o.optJSONArray("content");
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject b = content.optJSONObject(i);
                if (b == null) continue;
                String type = b.optString("type");
                if ("text".equals(type)) text.append(b.optString("text", ""));
                else if ("tool_use".equals(type)) {
                    JSONObject input = b.optJSONObject("input");
                    am.toolCalls.add(new AiMessage.ToolCall(b.optString("id", "toolu_" + i), b.optString("name"), input == null ? "{}" : input.toString()));
                }
            }
        }
        am.content = text.toString();
        r.message = am;
        JSONObject usage = o.optJSONObject("usage");
        if (usage != null) {
            r.promptTokens = usage.optInt("input_tokens", -1);
            r.completionTokens = usage.optInt("output_tokens", -1);
            if (r.promptTokens > 0 && r.completionTokens > 0) r.totalTokens = r.promptTokens + r.completionTokens;
        }
        r.finishReason = o.optString("stop_reason", "");
        if (listener != null) {
            for (AiMessage.ToolCall tc : am.toolCalls) listener.onToolName(tc.id, tc.name);
            if (am.content != null && !am.content.isEmpty()) listener.onDelta(am.content);
        }
        return r;
    }

    // ---------------- Gemini generateContent ----------------

    private static AiChatClient.Result gemini(Context ctx, AiConfig cfg, List<AiMessage> messages, JSONArray tools,
                                              AiChatClient.StreamListener listener) throws Exception {
        String url = cfg.endpoint == null ? "" : cfg.endpoint.trim();
        if (!url.contains(":generateContent")) {
            String base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
            if (base.endsWith("/v1beta") || base.endsWith("/v1")) {
                base = base + "/models/" + cfg.model + ":generateContent";
            } else {
                base = base + "/v1beta/models/" + cfg.model + ":generateContent";
            }
            url = base;
        }
        if (cfg.apiKey != null && !cfg.apiKey.trim().isEmpty() && !url.contains("key=")) {
            url = url + (url.contains("?") ? "&" : "?") + "key=" + cfg.apiKey.trim();
        }
        String systemText = "";
        JSONArray contents = new JSONArray();
        for (AiMessage m : messages) {
            if ("system".equals(m.role)) {
                systemText += (systemText.isEmpty() ? "" : "\n\n") + (m.content == null ? "" : m.content);
                continue;
            }
            JSONObject c = new JSONObject();
            JSONArray parts = new JSONArray();
            if ("tool".equals(m.role)) {
                c.put("role", "user");
                JSONObject fr = new JSONObject();
                JSONObject frBody = new JSONObject();
                frBody.put("output", m.content == null ? "" : m.content);
                fr.put("functionResponse", new JSONObject().put("name", m.name == null ? "" : m.name).put("response", frBody));
                parts.put(fr);
            } else if ("assistant".equals(m.role)) {
                c.put("role", "model");
                if (m.content != null && !m.content.isEmpty()) parts.put(new JSONObject().put("text", m.content));
                if (m.toolCalls != null) {
                    for (AiMessage.ToolCall tc : m.toolCalls) {
                        JSONObject fc = new JSONObject();
                        fc.put("name", tc.name);
                        fc.put("args", parseObj(tc.arguments));
                        parts.put(new JSONObject().put("functionCall", fc));
                    }
                }
            } else {
                c.put("role", "user");
                parts.put(new JSONObject().put("text", m.content == null ? "" : m.content));
            }
            c.put("parts", parts);
            contents.put(c);
        }
        JSONObject body = new JSONObject();
        if (!systemText.isEmpty()) body.put("system_instruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", systemText))));
        body.put("contents", contents);
        if (tools != null && tools.length() > 0) {
            JSONArray decls = new JSONArray();
            for (int i = 0; i < tools.length(); i++) {
                JSONObject t = tools.optJSONObject(i);
                JSONObject f = t == null ? null : t.optJSONObject("function");
                if (f == null) continue;
                JSONObject d = new JSONObject();
                d.put("name", f.optString("name"));
                d.put("description", f.optString("description"));
                d.put("parameters", f.optJSONObject("parameters") == null ? new JSONObject().put("type", "object") : f.optJSONObject("parameters"));
                decls.put(d);
            }
            body.put("tools", new JSONArray().put(new JSONObject().put("function_declarations", decls)));
        }
        String resp = post(ctx, url, cfg.extraHeaders, body, 180000);
        JSONObject o = new JSONObject(resp);
        AiChatClient.Result r = new AiChatClient.Result();
        AiMessage am = new AiMessage("assistant", "");
        StringBuilder text = new StringBuilder();
        JSONArray cands = o.optJSONArray("candidates");
        if (cands != null && cands.length() > 0) {
            JSONObject cand = cands.optJSONObject(0);
            JSONObject content = cand == null ? null : cand.optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts != null) {
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject p = parts.optJSONObject(i);
                    if (p == null) continue;
                    if (p.has("text")) text.append(p.optString("text", ""));
                    if (p.has("functionCall")) {
                        JSONObject fc = p.optJSONObject("functionCall");
                        if (fc != null) {
                            JSONObject args = fc.optJSONObject("args");
                            am.toolCalls.add(new AiMessage.ToolCall("call_" + fc.optString("name") + "_" + i, fc.optString("name"), args == null ? "{}" : args.toString()));
                        }
                    }
                }
            }
        }
        am.content = text.toString();
        r.message = am;
        JSONObject usage = o.optJSONObject("usageMetadata");
        if (usage != null) {
            r.promptTokens = usage.optInt("promptTokenCount", -1);
            r.completionTokens = usage.optInt("candidatesTokenCount", -1);
            r.totalTokens = usage.optInt("totalTokenCount", r.promptTokens + r.completionTokens);
        }
        if (listener != null) {
            for (AiMessage.ToolCall tc : am.toolCalls) listener.onToolName(tc.id, tc.name);
            if (am.content != null && !am.content.isEmpty()) listener.onDelta(am.content);
        }
        return r;
    }

    private static JSONObject parseObj(String json) {
        try {
            return new JSONObject(json == null || json.trim().isEmpty() ? "{}" : json);
        } catch (Exception e) {
            return new JSONObject();
        }
    }
}
