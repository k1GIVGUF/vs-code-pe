/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.content.Context
 *  org.json.JSONArray
 *  org.json.JSONObject
 */
package com.vscodemobile.ai;

import android.content.Context;
import com.vscodemobile.ai.AiConfig;
import com.vscodemobile.ai.AiMessage;
import com.vscodemobile.core.Net;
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
import org.json.JSONArray;
import org.json.JSONObject;

public final class AiChatClient {
    private final Context ctx;

    public AiChatClient(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public Result chat(AiConfig cfg, List<AiMessage> messages, JSONArray tools, StreamListener listener, CancelToken cancel) throws Exception {
        Result result;
        String model;
        if (cfg == null) {
            throw new IllegalArgumentException("\u7f3a\u5c11\u6a21\u578b\u914d\u7f6e");
        }
        if (cancel == null) {
            cancel = new CancelToken();
        }
        String endpoint = AiConfig.normalizeEndpoint(cfg.endpoint);
        String string = model = cfg.model == null ? "" : cfg.model.trim();
        if (model.isEmpty()) {
            throw new IllegalArgumentException("\u8bf7\u5148\u5728\u8bbe\u7f6e\u4e2d\u586b\u5199\u6a21\u578b\u540d\u79f0");
        }
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        cancel.bind(conn);
        try {
            String line;
            String key;
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(180000);
            conn.setDoOutput(true);
            conn.setDoInput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "text/event-stream, application/json");
            conn.setRequestProperty("User-Agent", "VSCodePE-AI/4.2 Android");
            String string2 = key = cfg.apiKey == null ? "" : cfg.apiKey.trim();
            if (!key.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + key);
            }
            AiChatClient.applyExtraHeaders(conn, cfg.extraHeaders);
            Net.apply(this.ctx, conn);
            JSONObject body = new JSONObject();
            body.put("model", (Object)model);
            body.put("stream", true);
            body.put("temperature", 0.25);
            JSONArray msgs = new JSONArray();
            for (AiMessage m : messages) {
                if ("system".equals(m.role) || "user".equals(m.role) || "assistant".equals(m.role)) {
                    msgs.put((Object)m.toJson(true));
                    continue;
                }
                if (!"tool".equals(m.role)) continue;
                msgs.put((Object)m.toJson(true));
            }
            body.put("messages", (Object)msgs);
            if (tools != null && tools.length() > 0) {
                body.put("tools", (Object)tools);
            }
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(payload.length);
            conn.connect();
            if (cancel.isCancelled()) {
                throw new IOException("\u5df2\u53d6\u6d88");
            }
            try (OutputStream out = conn.getOutputStream();){
                out.write(payload);
                out.flush();
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String err;
                String msg = err = AiChatClient.readAllText(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
                try {
                    JSONObject eo = new JSONObject(err);
                    if (eo.has("error")) {
                        Object e = eo.opt("error");
                        msg = e instanceof JSONObject ? ((JSONObject)e).optString("message", err) : String.valueOf(e);
                    } else if (eo.has("message")) {
                        msg = eo.optString("message", err);
                    }
                }
                catch (Exception eo) {
                    // empty catch block
                }
                throw new IOException("HTTP " + code + "\uff1a" + AiChatClient.shorten(msg, 800));
            }
            InputStream in = conn.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String firstLine = null;
            while ((line = br.readLine()) != null) {
                if (cancel.isCancelled()) {
                    throw new IOException("\u5df2\u53d6\u6d88");
                }
                if (line.trim().isEmpty()) continue;
                firstLine = line;
                break;
            }
            if (firstLine == null) {
                throw new IOException("\u670d\u52a1\u8fd4\u56de\u7a7a\u54cd\u5e94");
            }
            if (firstLine.startsWith("{")) {
                StringBuilder sb = new StringBuilder(firstLine);
                while ((line = br.readLine()) != null) {
                    if (cancel.isCancelled()) {
                        throw new IOException("\u5df2\u53d6\u6d88");
                    }
                    sb.append('\n').append(line);
                }
                Result result2 = this.parseNonStream(sb.toString(), listener);
                return result2;
            }
            Result result3 = new Result();
            StringBuilder content = new StringBuilder();
            StringBuilder reasoning = new StringBuilder();
            TreeMap<Integer, AiMessage.ToolCall> calls = new TreeMap<Integer, AiMessage.ToolCall>();
            String[] finish = new String[]{""};
            int[] prompt = new int[]{-1};
            int[] completion = new int[]{-1};
            int[] total = new int[]{-1};
            this.processSseLine(firstLine, content, reasoning, calls, finish, prompt, completion, total, listener);
            while ((line = br.readLine()) != null) {
                if (cancel.isCancelled()) {
                    throw new IOException("\u5df2\u53d6\u6d88");
                }
                if (line.startsWith("data:")) {
                    boolean done = this.processSseLine(line, content, reasoning, calls, finish, prompt, completion, total, listener);
                    if (!done) continue;
                    break;
                }
                if (!line.startsWith("{")) continue;
                try {
                    this.parseChunkJson(new JSONObject(line), content, reasoning, calls, finish, prompt, completion, total, listener);
                }
                catch (Exception done) {}
            }
            result3.message.role = "assistant";
            result3.message.content = content.toString();
            result3.message.reasoning = reasoning.toString();
            List<AiMessage.ToolCall> list = new ArrayList<>(calls.values());
            for (AiMessage.ToolCall tc : list) {
                if (tc.id == null || tc.id.isEmpty()) {
                    tc.id = "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                }
                if (tc.arguments == null || tc.arguments.trim().isEmpty()) {
                    tc.arguments = "{}";
                }
                if (tc.name == null || tc.name.isEmpty()) continue;
                result3.message.toolCalls.add(tc);
            }
            result3.finishReason = finish[0];
            result3.promptTokens = prompt[0];
            result3.completionTokens = completion[0];
            result3.totalTokens = total[0];
            result = result3;
        }
        catch (IOException e) {
            if (cancel.isCancelled()) {
                throw new IOException("\u5df2\u53d6\u6d88", e);
            }
            throw e;
        }
        finally {
            cancel.bind(null);
            try {
                conn.disconnect();
            }
            catch (Exception exception) {}
        }
        return result;
    }

    private boolean processSseLine(String line, StringBuilder content, StringBuilder reasoning, Map<Integer, AiMessage.ToolCall> calls, String[] finish, int[] prompt, int[] completion, int[] total, StreamListener listener) {
        String t = line.trim();
        if (!t.startsWith("data:")) {
            return false;
        }
        String data = t.substring(5).trim();
        if (data.isEmpty()) {
            return false;
        }
        if ("[DONE]".equals(data)) {
            return true;
        }
        try {
            JSONObject o = new JSONObject(data);
            if (o.has("error")) {
                Object e = o.opt("error");
                String msg = e instanceof JSONObject ? ((JSONObject)e).optString("message", String.valueOf(e)) : String.valueOf(e);
                throw new IllegalStateException("\u6a21\u578b\u670d\u52a1\u8fd4\u56de\u9519\u8bef\uff1a" + msg);
            }
            this.parseChunkJson(o, content, reasoning, calls, finish, prompt, completion, total, listener);
        }
        catch (IllegalStateException e) {
            throw e;
        }
        catch (Exception exception) {
            // empty catch block
        }
        return false;
    }

    private void parseChunkJson(JSONObject o, StringBuilder content, StringBuilder reasoning, Map<Integer, AiMessage.ToolCall> calls, String[] finish, int[] prompt, int[] completion, int[] total, StreamListener listener) {
        JSONArray tcs;
        String c;
        JSONObject d;
        JSONArray choices;
        JSONObject usage = o.optJSONObject("usage");
        if (usage != null) {
            prompt[0] = usage.optInt("prompt_tokens", prompt[0]);
            completion[0] = usage.optInt("completion_tokens", completion[0]);
            total[0] = usage.optInt("total_tokens", total[0]);
        }
        if ((choices = o.optJSONArray("choices")) == null || choices.length() == 0) {
            return;
        }
        JSONObject ch = choices.optJSONObject(0);
        if (ch == null) {
            return;
        }
        String fr = ch.optString("finish_reason", "");
        if (fr != null && !fr.isEmpty() && !"null".equals(fr)) {
            finish[0] = fr;
        }
        if ((d = ch.optJSONObject("delta")) == null) {
            d = ch.optJSONObject("message");
        }
        if (d == null) {
            return;
        }
        String rc = AiChatClient.extractContent(d, "reasoning_content");
        if (rc.isEmpty()) {
            rc = AiChatClient.extractContent(d, "reasoning");
        }
        if (!rc.isEmpty()) {
            reasoning.append(rc);
            if (listener != null) {
                listener.onReasoningDelta(rc);
            }
        }
        if (!(c = AiChatClient.extractContent(d, "content")).isEmpty()) {
            content.append(c);
            if (listener != null) {
                listener.onDelta(c);
            }
        }
        if ((tcs = d.optJSONArray("tool_calls")) != null) {
            for (int i = 0; i < tcs.length(); ++i) {
                Object argsObj;
                String name;
                JSONObject f;
                String id;
                JSONObject tc = tcs.optJSONObject(i);
                if (tc == null) continue;
                int idx = tc.optInt("index", i);
                AiMessage.ToolCall call = calls.get(idx);
                if (call == null) {
                    call = new AiMessage.ToolCall();
                    calls.put(idx, call);
                }
                if (!(id = tc.optString("id", "")).isEmpty()) {
                    call.id = id;
                }
                if ((f = tc.optJSONObject("function")) == null) {
                    f = tc;
                }
                if (!(name = f.optString("name", "")).isEmpty()) {
                    if (call.name == null || call.name.isEmpty()) {
                        call.name = name;
                        if (listener != null) {
                            listener.onToolName(call.id, call.name);
                        }
                    } else if (!call.name.equals(name) && name.startsWith(call.name)) {
                        call.name = name;
                    }
                }
                if ((argsObj = f.opt("arguments")) instanceof String) {
                    String a = (String)argsObj;
                    if (a.isEmpty()) continue;
                    if (call.arguments == null || "{}".equals(call.arguments)) {
                        call.arguments = a;
                        continue;
                    }
                    call.arguments = call.arguments + a;
                    continue;
                }
                if (!(argsObj instanceof JSONObject)) continue;
                call.arguments = argsObj.toString();
            }
        }
    }

    private Result parseNonStream(String text, StreamListener listener) throws Exception {
        JSONArray tcs;
        JSONObject m;
        JSONArray choices;
        JSONObject o = new JSONObject(text);
        if (o.has("error")) {
            Object e = o.opt("error");
            String msg = e instanceof JSONObject ? ((JSONObject)e).optString("message", String.valueOf(e)) : String.valueOf(e);
            throw new IOException("\u6a21\u578b\u670d\u52a1\u8fd4\u56de\u9519\u8bef\uff1a" + msg);
        }
        Result r = new Result();
        JSONObject usage = o.optJSONObject("usage");
        if (usage != null) {
            r.promptTokens = usage.optInt("prompt_tokens", -1);
            r.completionTokens = usage.optInt("completion_tokens", -1);
            r.totalTokens = usage.optInt("total_tokens", -1);
        }
        if ((choices = o.optJSONArray("choices")) == null || choices.length() == 0) {
            throw new IOException("\u54cd\u5e94\u4e2d\u6ca1\u6709 choices");
        }
        JSONObject ch = choices.optJSONObject(0);
        r.finishReason = ch == null ? "" : ch.optString("finish_reason", "");
        JSONObject jSONObject = m = ch == null ? null : ch.optJSONObject("message");
        if (m == null) {
            throw new IOException("\u54cd\u5e94\u4e2d\u6ca1\u6709 message");
        }
        String content = AiChatClient.extractContent(m, "content");
        String reasoning = AiChatClient.extractContent(m, "reasoning_content");
        if (reasoning.isEmpty()) {
            reasoning = AiChatClient.extractContent(m, "reasoning");
        }
        r.message.content = content;
        r.message.reasoning = reasoning;
        if (!reasoning.isEmpty() && listener != null) {
            listener.onReasoningDelta(reasoning);
        }
        if (!content.isEmpty() && listener != null) {
            listener.onDelta(content);
        }
        if ((tcs = m.optJSONArray("tool_calls")) != null) {
            for (int i = 0; i < tcs.length(); ++i) {
                String args;
                JSONObject f;
                JSONObject tc = tcs.optJSONObject(i);
                if (tc == null || (f = tc.optJSONObject("function")) == null) continue;
                String id = tc.optString("id", "");
                if (id.isEmpty()) {
                    id = "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                }
                if ((args = f.optString("arguments", "{}")).trim().isEmpty()) {
                    args = "{}";
                }
                r.message.toolCalls.add(new AiMessage.ToolCall(id, f.optString("name", ""), args));
            }
        }
        return r;
    }

    private static String extractContent(JSONObject o, String key) {
        if (o == null || !o.has(key) || o.isNull(key)) {
            return "";
        }
        Object v = o.opt(key);
        if (v instanceof String) {
            return (String)v;
        }
        if (v instanceof JSONArray) {
            StringBuilder sb = new StringBuilder();
            JSONArray arr = (JSONArray)v;
            for (int i = 0; i < arr.length(); ++i) {
                JSONObject jo;
                String t;
                Object item = arr.opt(i);
                if (item instanceof String) {
                    sb.append((String)item);
                    continue;
                }
                if (!(item instanceof JSONObject) || (t = (jo = (JSONObject)item).optString("text", jo.optString("content", ""))).isEmpty()) continue;
                sb.append(t);
            }
            return sb.toString();
        }
        return "";
    }

    private static void applyExtraHeaders(HttpURLConnection conn, String extra) {
        String[] lines;
        if (extra == null || extra.trim().isEmpty()) {
            return;
        }
        for (String line : lines = extra.split("\\r?\\n")) {
            int idx;
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("#") || (idx = l.indexOf(58)) <= 0) continue;
            String k = l.substring(0, idx).trim();
            String v = l.substring(idx + 1).trim();
            if (k.equalsIgnoreCase("Host") || k.equalsIgnoreCase("Content-Length") || k.equalsIgnoreCase("Content-Type")) continue;
            try {
                conn.setRequestProperty(k, v);
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
    }

    private static String readAllText(InputStream in) {
        if (in == null) {
            return "";
        }
        try {
            int n;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
        catch (Exception e) {
            return "";
        }
    }

    private static String shorten(String s, int max) {
        if (s == null) {
            return "";
        }
        if ((s = s.trim()).length() <= max) {
            return s;
        }
        return s.substring(0, max) + "\u2026";
    }

    public static final class CancelToken {
        private volatile boolean cancelled;
        private volatile HttpURLConnection conn;

        public void cancel() {
            this.cancelled = true;
            HttpURLConnection c = this.conn;
            if (c != null) {
                try {
                    c.disconnect();
                }
                catch (Exception exception) {
                    // empty catch block
                }
            }
        }

        public boolean isCancelled() {
            return this.cancelled;
        }

        void bind(HttpURLConnection c) {
            this.conn = c;
        }
    }

    public static interface StreamListener {
        public void onDelta(String var1);

        public void onReasoningDelta(String var1);

        public void onToolName(String var1, String var2);
    }

    public static final class Result {
        public AiMessage message = new AiMessage("assistant", "");
        public int promptTokens = -1;
        public int completionTokens = -1;
        public int totalTokens = -1;
        public String finishReason = "";
    }
}

