/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.json.JSONArray
 *  org.json.JSONObject
 */
package com.vscodemobile.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AiMessage {
    public String role;
    public String content;
    public String reasoning;
    public String toolCallId;
    public String name;
    /** 可选：用户消息附带的图片（data URL，仅视觉模型使用） */
    public String imageDataUrl;
    public List<ToolCall> toolCalls = new ArrayList<ToolCall>();

    public AiMessage() {
    }

    public AiMessage(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public static AiMessage system(String content) {
        return new AiMessage("system", content);
    }

    public static AiMessage user(String content) {
        return new AiMessage("user", content);
    }

    public static AiMessage toolResult(String toolCallId, String name, String content) {
        AiMessage m = new AiMessage("tool", content);
        m.toolCallId = toolCallId;
        m.name = name;
        return m;
    }

    public JSONObject toJson(boolean forRequest) {
        JSONObject o = new JSONObject();
        try {
            o.put("role", (Object)this.role);
            if ("assistant".equals(this.role)) {
                if (this.content == null || this.content.isEmpty()) {
                    if (this.toolCalls == null || this.toolCalls.isEmpty()) {
                        o.put("content", (Object)"");
                    } else {
                        o.put("content", (Object)"");
                    }
                } else {
                    o.put("content", (Object)this.content);
                }
                if (this.toolCalls != null && !this.toolCalls.isEmpty()) {
                    JSONArray arr = new JSONArray();
                    for (ToolCall tc : this.toolCalls) {
                        JSONObject f = new JSONObject();
                        f.put("name", (Object)(tc.name == null ? "" : tc.name));
                        f.put("arguments", (Object)(tc.arguments == null || tc.arguments.trim().isEmpty() ? "{}" : tc.arguments));
                        JSONObject t = new JSONObject();
                        t.put("id", (Object)(tc.id == null || tc.id.isEmpty() ? "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) : tc.id));
                        t.put("type", (Object)"function");
                        t.put("function", (Object)f);
                        arr.put((Object)t);
                    }
                    o.put("tool_calls", (Object)arr);
                }
            } else if ("tool".equals(this.role)) {
                o.put("tool_call_id", (Object)(this.toolCallId == null ? "" : this.toolCallId));
                if (this.name != null && !this.name.isEmpty()) {
                    o.put("name", (Object)this.name);
                }
                o.put("content", (Object)(this.content == null ? "" : this.content));
            } else {
                if ("user".equals(this.role) && this.imageDataUrl != null && !this.imageDataUrl.isEmpty()) {
                    JSONArray parts = new JSONArray();
                    JSONObject tp = new JSONObject();
                    tp.put("type", "text");
                    tp.put("text", this.content == null ? "" : this.content);
                    parts.put(tp);
                    JSONObject ip = new JSONObject();
                    ip.put("type", "image_url");
                    JSONObject iu = new JSONObject();
                    iu.put("url", this.imageDataUrl);
                    ip.put("image_url", iu);
                    parts.put(ip);
                    o.put("content", parts);
                } else {
                    o.put("content", (Object)(this.content == null ? "" : this.content));
                }
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        return o;
    }

    public static AiMessage fromJson(JSONObject o) {
        AiMessage m = new AiMessage();
        m.role = o.optString("role", "assistant");
        m.content = o.isNull("content") ? "" : o.optString("content", "");
        m.reasoning = o.optString("reasoning", o.optString("reasoning_content", ""));
        m.toolCallId = o.optString("toolCallId", "");
        m.name = o.optString("name", "");
        JSONArray tc = o.optJSONArray("toolCalls");
        if (tc != null) {
            for (int i = 0; i < tc.length(); ++i) {
                JSONObject t = tc.optJSONObject(i);
                if (t == null) continue;
                m.toolCalls.add(new ToolCall(t.optString("id"), t.optString("name"), t.optString("arguments", "{}")));
            }
        }
        return m;
    }

    public JSONObject toPersistJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("role", (Object)this.role);
            o.put("content", (Object)(this.content == null ? "" : this.content));
            o.put("reasoning", (Object)(this.reasoning == null ? "" : this.reasoning));
            o.put("toolCallId", (Object)(this.toolCallId == null ? "" : this.toolCallId));
            o.put("name", (Object)(this.name == null ? "" : this.name));
            if (this.toolCalls != null && !this.toolCalls.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (ToolCall tc : this.toolCalls) {
                    JSONObject t = new JSONObject();
                    t.put("id", (Object)(tc.id == null ? "" : tc.id));
                    t.put("name", (Object)(tc.name == null ? "" : tc.name));
                    t.put("arguments", (Object)(tc.arguments == null ? "{}" : tc.arguments));
                    arr.put((Object)t);
                }
                o.put("toolCalls", (Object)arr);
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        return o;
    }

    public static final class ToolCall {
        public String id;
        public String name;
        public String arguments = "{}";

        public ToolCall() {
        }

        public ToolCall(String id, String name, String arguments) {
            this.id = id;
            this.name = name;
            this.arguments = arguments == null ? "{}" : arguments;
        }
    }
}

