package com.vscodemobile.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** OpenAI Chat Completions 兼容的消息模型，支持 tool_calls 与 reasoning_content。 */
public final class AiMessage {
    public String role; // system / user / assistant / tool
    public String content;
    public String reasoning;
    public String toolCallId;
    public String name;
    public List<ToolCall> toolCalls = new ArrayList<>();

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
            o.put("role", role);
            if ("assistant".equals(role)) {
                if (content == null || content.isEmpty()) {
                    if (toolCalls == null || toolCalls.isEmpty()) o.put("content", "");
                    else o.put("content", "");
                } else {
                    o.put("content", content);
                }
                if (toolCalls != null && !toolCalls.isEmpty()) {
                    JSONArray arr = new JSONArray();
                    for (ToolCall tc : toolCalls) {
                        JSONObject f = new JSONObject();
                        f.put("name", tc.name == null ? "" : tc.name);
                        f.put("arguments", tc.arguments == null || tc.arguments.trim().isEmpty() ? "{}" : tc.arguments);
                        JSONObject t = new JSONObject();
                        t.put("id", tc.id == null || tc.id.isEmpty() ? "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) : tc.id);
                        t.put("type", "function");
                        t.put("function", f);
                        arr.put(t);
                    }
                    o.put("tool_calls", arr);
                }
            } else if ("tool".equals(role)) {
                o.put("tool_call_id", toolCallId == null ? "" : toolCallId);
                if (name != null && !name.isEmpty()) o.put("name", name);
                o.put("content", content == null ? "" : content);
            } else {
                o.put("content", content == null ? "" : content);
            }
        } catch (Exception ignored) {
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
            for (int i = 0; i < tc.length(); i++) {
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
            o.put("role", role);
            o.put("content", content == null ? "" : content);
            o.put("reasoning", reasoning == null ? "" : reasoning);
            o.put("toolCallId", toolCallId == null ? "" : toolCallId);
            o.put("name", name == null ? "" : name);
            if (toolCalls != null && !toolCalls.isEmpty()) {
                JSONArray arr = new JSONArray();
                for (ToolCall tc : toolCalls) {
                    JSONObject t = new JSONObject();
                    t.put("id", tc.id == null ? "" : tc.id);
                    t.put("name", tc.name == null ? "" : tc.name);
                    t.put("arguments", tc.arguments == null ? "{}" : tc.arguments);
                    arr.put(t);
                }
                o.put("toolCalls", arr);
            }
        } catch (Exception ignored) {
        }
        return o;
    }
}
