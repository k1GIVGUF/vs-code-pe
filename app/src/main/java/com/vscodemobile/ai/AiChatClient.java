package com.vscodemobile.ai;

import android.content.Context;

import com.vscodemobile.core.Net;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * OpenAI 兼容 Chat Completions 客户端：支持流式输出、reasoning_content、tool_calls。
 * 兼容 OpenAI / DeepSeek / 通义 / OpenRouter / Ollama / LM Studio / Operit 反代等端点。
 */
public final class AiChatClient {

    public interface StreamListener {
        void onDelta(String contentDelta);

        void onReasoningDelta(String reasoningDelta);

        void onToolName(String id, String name);
    }

    public static final class CancelToken {
        private volatile boolean cancelled;
        private volatile HttpURLConnection conn;

        public void cancel() {
            cancelled = true;
            HttpURLConnection c = conn;
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Exception ignored) {
                }
            }
        }

        public boolean isCancelled() {
            return cancelled;
        }

        void bind(HttpURLConnection c) {
            this.conn = c;
        }
    }

    public static final class Result {
        public AiMessage message = new AiMessage("assistant", "");
        public int promptTokens = -1;
        public int completionTokens = -1;
        public int totalTokens = -1;
        public String finishReason = "";
    }

    private final Context ctx;

    public AiChatClient(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public Result chat(AiConfig cfg, List<AiMessage> messages, JSONArray tools,
                       StreamListener listener, CancelToken cancel) throws Exception {
        if (cfg == null) throw new IllegalArgumentException("缺少模型配置");
        if (cancel == null) cancel = new CancelToken();
        String endpoint = AiConfig.normalizeEndpoint(cfg.endpoint);
        String model = cfg.model == null ? "" : cfg.model.trim();
        if (model.isEmpty()) throw new IllegalArgumentException("请先在设置中填写模型名称");

        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        cancel.bind(conn);
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(180000);
            conn.setDoOutput(true);
            conn.setDoInput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "text/event-stream, application/json");
            conn.setRequestProperty("User-Agent", "VSCodePE-AI/4.2 Android");
            String key = cfg.apiKey == null ? "" : cfg.apiKey.trim();
            if (!key.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + key);
            applyExtraHeaders(conn, cfg.extraHeaders);
            Net.apply(ctx, conn);

            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("stream", true);
            body.put("temperature", 0.25);
            JSONArray msgs = new JSONArray();
            for (AiMessage m : messages) {
                if ("system".equals(m.role) || "user".equals(m.role) || "assistant".equals(m.role)) {
                    msgs.put(m.toJson(true));
                } else if ("tool".equals(m.role)) {
                    msgs.put(m.toJson(true));
                }
            }
            body.put("messages", msgs);
            if (tools != null && tools.length() > 0) {
                body.put("tools", tools);
            }
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(payload.length);
            conn.connect();
            if (cancel.isCancelled()) throw new IOException("已取消");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(payload);
                out.flush();
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String err = readAllText(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
                String msg = err;
                try {
                    JSONObject eo = new JSONObject(err);
                    if (eo.has("error")) {
                        Object e = eo.opt("error");
                        if (e instanceof JSONObject) msg = ((JSONObject) e).optString("message", err);
                        else msg = String.valueOf(e);
                    } else if (eo.has("message")) {
                        msg = eo.optString("message", err);
                    }
                } catch (Exception ignored) {
                }
                throw new IOException("HTTP " + code + "：" + shorten(msg, 800));
            }

            InputStream in = conn.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String firstLine = null;
            String line;
            while ((line = br.readLine()) != null) {
                if (cancel.isCancelled()) throw new IOException("已取消");
                if (!line.trim().isEmpty()) {
                    firstLine = line;
                    break;
                }
            }
            if (firstLine == null) throw new IOException("服务返回空响应");
            if (firstLine.startsWith("{")) {
                // 非流式回退
                StringBuilder sb = new StringBuilder(firstLine);
                while ((line = br.readLine()) != null) {
                    if (cancel.isCancelled()) throw new IOException("已取消");
                    sb.append('\n').append(line);
                }
                return parseNonStream(sb.toString(), listener);
            }
            Result result = new Result();
            StringBuilder content = new StringBuilder();
            StringBuilder reasoning = new StringBuilder();
            Map<Integer, AiMessage.ToolCall> calls = new TreeMap<>();
            final String[] finish = {""};
            final int[] prompt = {-1};
            final int[] completion = {-1};
            final int[] total = {-1};

            processSseLine(firstLine, content, reasoning, calls, finish, prompt, completion, total, listener);
            while ((line = br.readLine()) != null) {
                if (cancel.isCancelled()) throw new IOException("已取消");
                if (line.startsWith("data:")) {
                    boolean done = processSseLine(line, content, reasoning, calls, finish, prompt, completion, total, listener);
                    if (done) break;
                } else if (line.startsWith("{")) {
                    // 某些代理在 SSE 之前/之后输出整段 JSON，尝试解析
                    try {
                        parseChunkJson(new JSONObject(line), content, reasoning, calls, finish, prompt, completion, total, listener);
                    } catch (Exception ignored) {
                    }
                }
            }
            result.message.role = "assistant";
            result.message.content = content.toString();
            result.message.reasoning = reasoning.toString();
            List<AiMessage.ToolCall> list = new ArrayList<>(calls.values());
            for (AiMessage.ToolCall tc : list) {
                if (tc.id == null || tc.id.isEmpty()) {
                    tc.id = "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                }
                if (tc.arguments == null || tc.arguments.trim().isEmpty()) tc.arguments = "{}";
                if (tc.name != null && !tc.name.isEmpty()) result.message.toolCalls.add(tc);
            }
            result.finishReason = finish[0];
            result.promptTokens = prompt[0];
            result.completionTokens = completion[0];
            result.totalTokens = total[0];
            return result;
        } catch (IOException e) {
            if (cancel.isCancelled()) throw new IOException("已取消", e);
            throw e;
        } finally {
            cancel.bind(null);
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private boolean processSseLine(String line, StringBuilder content, StringBuilder reasoning,
                                   Map<Integer, AiMessage.ToolCall> calls, String[] finish,
                                   int[] prompt, int[] completion, int[] total, StreamListener listener) {
        String t = line.trim();
        if (!t.startsWith("data:")) return false;
        String data = t.substring(5).trim();
        if (data.isEmpty()) return false;
        if ("[DONE]".equals(data)) return true;
        try {
            JSONObject o = new JSONObject(data);
            if (o.has("error")) {
                Object e = o.opt("error");
                String msg = e instanceof JSONObject ? ((JSONObject) e).optString("message", String.valueOf(e)) : String.valueOf(e);
                throw new IllegalStateException("模型服务返回错误：" + msg);
            }
            parseChunkJson(o, content, reasoning, calls, finish, prompt, completion, total, listener);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception ignored) {
        }
        return false;
    }

    private void parseChunkJson(JSONObject o, StringBuilder content, StringBuilder reasoning,
                                Map<Integer, AiMessage.ToolCall> calls, String[] finish,
                                int[] prompt, int[] completion, int[] total, StreamListener listener) {
        JSONObject usage = o.optJSONObject("usage");
        if (usage != null) {
            prompt[0] = usage.optInt("prompt_tokens", prompt[0]);
            completion[0] = usage.optInt("completion_tokens", completion[0]);
            total[0] = usage.optInt("total_tokens", total[0]);
        }
        JSONArray choices = o.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return;
        JSONObject ch = choices.optJSONObject(0);
        if (ch == null) return;
        String fr = ch.optString("finish_reason", "");
        if (fr != null && !fr.isEmpty() && !"null".equals(fr)) finish[0] = fr;
        JSONObject d = ch.optJSONObject("delta");
        if (d == null) d = ch.optJSONObject("message");
        if (d == null) return;

        String rc = extractContent(d, "reasoning_content");
        if (rc.isEmpty()) rc = extractContent(d, "reasoning");
        if (!rc.isEmpty()) {
            reasoning.append(rc);
            if (listener != null) listener.onReasoningDelta(rc);
        }
        String c = extractContent(d, "content");
        if (!c.isEmpty()) {
            content.append(c);
            if (listener != null) listener.onDelta(c);
        }
        JSONArray tcs = d.optJSONArray("tool_calls");
        if (tcs != null) {
            for (int i = 0; i < tcs.length(); i++) {
                JSONObject tc = tcs.optJSONObject(i);
                if (tc == null) continue;
                int idx = tc.optInt("index", i);
                AiMessage.ToolCall call = calls.get(idx);
                if (call == null) {
                    call = new AiMessage.ToolCall();
                    calls.put(idx, call);
                }
                String id = tc.optString("id", "");
                if (!id.isEmpty()) call.id = id;
                JSONObject f = tc.optJSONObject("function");
                if (f == null) f = tc;
                String name = f.optString("name", "");
                if (!name.isEmpty()) {
                    if (call.name == null || call.name.isEmpty()) {
                        call.name = name;
                        if (listener != null) listener.onToolName(call.id, call.name);
                    } else if (!call.name.equals(name) && name.startsWith(call.name)) {
                        call.name = name;
                    }
                }
                Object argsObj = f.opt("arguments");
                if (argsObj instanceof String) {
                    String a = (String) argsObj;
                    if (!a.isEmpty()) {
                        if (call.arguments == null || "{}".equals(call.arguments)) call.arguments = a;
                        else call.arguments = call.arguments + a;
                    }
                } else if (argsObj instanceof JSONObject) {
                    call.arguments = argsObj.toString();
                }
            }
        }
    }

    private Result parseNonStream(String text, StreamListener listener) throws Exception {
        JSONObject o = new JSONObject(text);
        if (o.has("error")) {
            Object e = o.opt("error");
            String msg = e instanceof JSONObject ? ((JSONObject) e).optString("message", String.valueOf(e)) : String.valueOf(e);
            throw new IOException("模型服务返回错误：" + msg);
        }
        Result r = new Result();
        JSONObject usage = o.optJSONObject("usage");
        if (usage != null) {
            r.promptTokens = usage.optInt("prompt_tokens", -1);
            r.completionTokens = usage.optInt("completion_tokens", -1);
            r.totalTokens = usage.optInt("total_tokens", -1);
        }
        JSONArray choices = o.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new IOException("响应中没有 choices");
        JSONObject ch = choices.optJSONObject(0);
        r.finishReason = ch == null ? "" : ch.optString("finish_reason", "");
        JSONObject m = ch == null ? null : ch.optJSONObject("message");
        if (m == null) throw new IOException("响应中没有 message");
        String content = extractContent(m, "content");
        String reasoning = extractContent(m, "reasoning_content");
        if (reasoning.isEmpty()) reasoning = extractContent(m, "reasoning");
        r.message.content = content;
        r.message.reasoning = reasoning;
        if (!reasoning.isEmpty() && listener != null) listener.onReasoningDelta(reasoning);
        if (!content.isEmpty() && listener != null) listener.onDelta(content);
        JSONArray tcs = m.optJSONArray("tool_calls");
        if (tcs != null) {
            for (int i = 0; i < tcs.length(); i++) {
                JSONObject tc = tcs.optJSONObject(i);
                if (tc == null) continue;
                JSONObject f = tc.optJSONObject("function");
                if (f == null) continue;
                String id = tc.optString("id", "");
                if (id.isEmpty()) id = "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                String args = f.optString("arguments", "{}");
                if (args.trim().isEmpty()) args = "{}";
                r.message.toolCalls.add(new AiMessage.ToolCall(id, f.optString("name", ""), args));
            }
        }
        return r;
    }

    private static String extractContent(JSONObject o, String key) {
        if (o == null || !o.has(key) || o.isNull(key)) return "";
        Object v = o.opt(key);
        if (v instanceof String) return (String) v;
        if (v instanceof JSONArray) {
            StringBuilder sb = new StringBuilder();
            JSONArray arr = (JSONArray) v;
            for (int i = 0; i < arr.length(); i++) {
                Object item = arr.opt(i);
                if (item instanceof String) sb.append((String) item);
                else if (item instanceof JSONObject) {
                    JSONObject jo = (JSONObject) item;
                    String t = jo.optString("text", jo.optString("content", ""));
                    if (!t.isEmpty()) sb.append(t);
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static void applyExtraHeaders(HttpURLConnection conn, String extra) {
        if (extra == null || extra.trim().isEmpty()) return;
        String[] lines = extra.split("\\r?\\n");
        for (String line : lines) {
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            int idx = l.indexOf(':');
            if (idx <= 0) continue;
            String k = l.substring(0, idx).trim();
            String v = l.substring(idx + 1).trim();
            if (k.equalsIgnoreCase("Host") || k.equalsIgnoreCase("Content-Length") || k.equalsIgnoreCase("Content-Type")) continue;
            try {
                conn.setRequestProperty(k, v);
            } catch (Exception ignored) {
            }
        }
    }

    private static String readAllText(InputStream in) {
        if (in == null) return "";
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() <= max) return s;
        return s.substring(0, max) + "…";
    }
}
