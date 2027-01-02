package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.core.Net;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * MCP 客户端（JSON-RPC 2.0 over Streamable HTTP / SSE）。
 * 实现 initialize、tools/list、tools/call、resources/read。
 * 参考 Operit 的 MCPToolExecutor / McpRuntimeSession 协议流程。
 */
public final class McpClient {
    public static final class Server {
        public String name = "";
        public String url = "";
        public String token = "";
        public boolean enabled = true;

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("url", url);
            o.put("token", token);
            o.put("enabled", enabled);
            return o;
        }

        public static Server from(JSONObject o) {
            Server s = new Server();
            s.name = o.optString("name", "");
            s.url = o.optString("url", "");
            s.token = o.optString("token", "");
            s.enabled = o.optBoolean("enabled", true);
            return s;
        }
    }

    public static final class ToolInfo {
        public String name;
        public String description = "";
        public JSONObject schema;
        public boolean readOnly = false;
    }

    private final Context ctx;
    private final String url;
    private final String token;
    private String sessionId;
    private int seq = 1;
    private boolean initialized;

    public McpClient(Context c, String url, String token) {
        this.ctx = c;
        this.url = url;
        this.token = token == null ? "" : token.trim();
    }

    private synchronized JSONObject request(String method, JSONObject params, boolean notification) throws Exception {
        JSONObject body = new JSONObject();
        body.put("jsonrpc", "2.0");
        if (!notification) body.put("id", seq++);
        body.put("method", method);
        if (params != null) body.put("params", params);
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Accept", "application/json, text/event-stream");
        conn.setRequestProperty("User-Agent", "VSCodePE-Agent/5.0");
        if (!token.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + token);
        if (sessionId != null && !sessionId.isEmpty()) conn.setRequestProperty("Mcp-Session-Id", sessionId);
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
        String sid = conn.getHeaderField("Mcp-Session-Id");
        if (sid != null && !sid.isEmpty()) sessionId = sid;
        String ct = conn.getContentType();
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
        if (code >= 400) throw new Exception("MCP HTTP " + code + "：" + (text.length() > 300 ? text.substring(0, 300) : text));
        if (notification || text.trim().isEmpty()) return new JSONObject();
        JSONObject msg = null;
        if (ct != null && ct.contains("text/event-stream")) {
            // 解析 SSE：逐行取 data:，找到包含 result/error 的 JSON
            for (String line : text.split("\n")) {
                String l = line.trim();
                if (!l.startsWith("data:")) continue;
                String data = l.substring(5).trim();
                if (!data.startsWith("{")) continue;
                try {
                    JSONObject o = new JSONObject(data);
                    if (o.has("result") || o.has("error")) msg = o;
                } catch (Exception ignored) {
                }
            }
            if (msg == null) {
                // 有时服务端直接返回 JSON 文本
                msg = new JSONObject(text.trim());
            }
        } else {
            msg = new JSONObject(text.trim());
        }
        if (msg != null && msg.has("error")) {
            JSONObject err = msg.optJSONObject("error");
            throw new Exception("MCP 错误：" + (err == null ? msg.opt("error") : err.optString("message", err.toString())));
        }
        return msg == null ? new JSONObject() : msg;
    }

    public synchronized void initialize() throws Exception {
        if (initialized) return;
        JSONObject params = new JSONObject();
        params.put("protocolVersion", "2025-03-26");
        params.put("capabilities", new JSONObject());
        JSONObject ci = new JSONObject();
        ci.put("name", "VSCodePE");
        ci.put("version", "5.0.0");
        params.put("clientInfo", ci);
        request("initialize", params, false);
        try {
            request("notifications/initialized", null, true);
        } catch (Exception ignored) {
        }
        initialized = true;
    }

    public synchronized List<ToolInfo> listTools() throws Exception {
        initialize();
        List<ToolInfo> out = new ArrayList<ToolInfo>();
        JSONObject res = request("tools/list", new JSONObject(), false);
        JSONObject result = res.optJSONObject("result");
        if (result == null) return out;
        JSONArray arr = result.optJSONArray("tools");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.optJSONObject(i);
            if (t == null) continue;
            ToolInfo ti = new ToolInfo();
            ti.name = t.optString("name", "");
            ti.description = t.optString("description", "");
            ti.schema = t.optJSONObject("inputSchema");
            if (ti.schema == null) ti.schema = new JSONObject().put("type", "object");
            JSONObject ann = t.optJSONObject("annotations");
            if (ann != null) ti.readOnly = ann.optBoolean("readOnlyHint", false);
            if (!ti.name.isEmpty()) out.add(ti);
        }
        return out;
    }

    public synchronized String callTool(String name, JSONObject args) throws Exception {
        initialize();
        JSONObject params = new JSONObject();
        params.put("name", name);
        params.put("arguments", args == null ? new JSONObject() : args);
        JSONObject res = request("tools/call", params, false);
        return extractResult(res.optJSONObject("result"), res);
    }

    public synchronized String readResource(String uri) throws Exception {
        initialize();
        JSONObject params = new JSONObject();
        params.put("uri", uri);
        JSONObject res = request("resources/read", params, false);
        return extractResult(res.optJSONObject("result"), res);
    }

    private static String extractResult(JSONObject result, JSONObject full) {
        if (result == null) return full.toString();
        StringBuilder sb = new StringBuilder();
        if (result.has("isError") && result.optBoolean("isError", false)) sb.append("[MCP 工具返回错误]\n");
        JSONArray content = result.optJSONArray("content");
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject c = content.optJSONObject(i);
                if (c == null) continue;
                String type = c.optString("type", "");
                if ("text".equals(type)) {
                    sb.append(c.optString("text", ""));
                } else if ("resource".equals(type)) {
                    JSONObject r = c.optJSONObject("resource");
                    if (r != null) sb.append("[resource] ").append(r.optString("uri", "")).append("\n").append(r.optString("text", ""));
                } else if ("image".equals(type)) {
                    sb.append("[图片 ").append(c.optString("mimeType", "image")).append("，").append(c.optString("data", "").length()).append(" 字节 base64]");
                } else {
                    sb.append(c.toString());
                }
                sb.append('\n');
            }
        }
        if (result.has("structuredContent")) {
            sb.append(result.opt("structuredContent"));
        }
        if (result.has("contents")) {
            JSONArray arr = result.optJSONArray("contents");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) sb.append(o.optString("uri", "")).append("\n").append(o.optString("text", ""));
                }
            }
        }
        String s = sb.toString().trim();
        return s.isEmpty() ? result.toString() : s;
    }
}
