package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.ai.AiMessage;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 会话管理：列表、重命名、置顶、归档、搜索、分支、导出 Markdown/JSON。
 * 会话保存在 files/agent/sessions/<id>.json。
 */
public final class SessionStore {
    public static final class Session {
        public String id = "";
        public String name = "新会话";
        public long created, updated;
        public boolean pinned, archived;
        public String mode = "AGENT";
        public final List<AiMessage> messages = new ArrayList<AiMessage>();

        public JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("id", id);
                o.put("name", name);
                o.put("created", created);
                o.put("updated", updated);
                o.put("pinned", pinned);
                o.put("archived", archived);
                o.put("mode", mode);
                JSONArray arr = new JSONArray();
                for (AiMessage m : messages) arr.put(m.toPersistJson());
                o.put("messages", arr);
                return o;
            } catch (Exception e) {
                return new JSONObject();
            }
        }

        public static Session from(JSONObject o) {
            Session s = new Session();
            s.id = o.optString("id", "");
            s.name = o.optString("name", "新会话");
            s.created = o.optLong("created", 0);
            s.updated = o.optLong("updated", 0);
            s.pinned = o.optBoolean("pinned", false);
            s.archived = o.optBoolean("archived", false);
            s.mode = o.optString("mode", "AGENT");
            JSONArray arr = o.optJSONArray("messages");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject mo = arr.optJSONObject(i);
                    if (mo != null) s.messages.add(AiMessage.fromJson(mo));
                }
            }
            return s;
        }
    }

    private final Context app;
    private final File dir;

    public SessionStore(Context c) {
        this.app = c.getApplicationContext();
        File agent = new File(app.getFilesDir(), "agent");
        this.dir = new File(agent, "sessions");
        if (!dir.exists()) dir.mkdirs();
    }

    public List<Session> list() {
        List<Session> out = new ArrayList<Session>();
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            if (!f.isFile() || !f.getName().endsWith(".json")) continue;
            try {
                Session s = Session.from(new JSONObject(MemoryStore.readText(f)));
                if (s.id.isEmpty()) s.id = f.getName().replace(".json", "");
                out.add(s);
            } catch (Exception ignored) {
            }
        }
        Collections.sort(out, new Comparator<Session>() {
            @Override
            public int compare(Session a, Session b) {
                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                return Long.compare(b.updated, a.updated);
            }
        });
        return out;
    }

    public Session save(Session s) {
        if (s == null) return null;
        if (s.id == null || s.id.isEmpty()) s.id = "s" + System.currentTimeMillis();
        if (s.name == null || s.name.trim().isEmpty()) s.name = "新会话";
        if (s.created <= 0) s.created = System.currentTimeMillis();
        s.updated = System.currentTimeMillis();
        try {
            MemoryStore.writeText(new File(dir, s.id.replaceAll("[^A-Za-z0-9_\\-]", "_") + ".json"), s.toJson().toString());
        } catch (Exception ignored) {
        }
        return s;
    }

    public Session load(String id) {
        if (id == null) return null;
        try {
            File f = new File(dir, id.replaceAll("[^A-Za-z0-9_\\-]", "_") + ".json");
            if (!f.isFile()) return null;
            return Session.from(new JSONObject(MemoryStore.readText(f)));
        } catch (Exception e) {
            return null;
        }
    }

    public void delete(String id) {
        if (id == null) return;
        new File(dir, id.replaceAll("[^A-Za-z0-9_\\-]", "_") + ".json").delete();
    }

    public Session branch(Session src) {
        if (src == null) return null;
        Session s = new Session();
        s.id = "s" + System.currentTimeMillis();
        s.name = src.name + "（分支）";
        s.created = System.currentTimeMillis();
        s.updated = s.created;
        s.mode = src.mode;
        s.messages.addAll(src.messages);
        return save(s);
    }

    public List<Session> search(String query) {
        List<Session> out = new ArrayList<Session>();
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT).trim();
        for (Session s : list()) {
            if (q.isEmpty() || s.name.toLowerCase(Locale.ROOT).contains(q)) {
                out.add(s);
                continue;
            }
            for (AiMessage m : s.messages) {
                if (m.content != null && m.content.toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(s);
                    break;
                }
            }
        }
        return out;
    }

    public String exportMarkdown(Session s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(s.name).append("\n\n");
        sb.append("- 创建时间：").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new java.util.Date(s.created))).append("\n");
        sb.append("- 模式：").append(s.mode).append("\n\n---\n\n");
        for (AiMessage m : s.messages) {
            if ("system".equals(m.role)) continue;
            if ("user".equals(m.role)) sb.append("## 用户\n\n").append(m.content).append("\n\n");
            else if ("assistant".equals(m.role)) {
                sb.append("## AI\n\n");
                if (m.reasoning != null && !m.reasoning.isEmpty()) sb.append("> 思考：").append(m.reasoning.replace("\n", "\n> ")).append("\n\n");
                sb.append(m.content == null ? "" : m.content).append("\n\n");
                if (m.toolCalls != null) for (AiMessage.ToolCall tc : m.toolCalls) sb.append("- 工具调用：`").append(tc.name).append("` `").append(tc.arguments).append("`\n");
            } else if ("tool".equals(m.role)) {
                String c = m.content == null ? "" : m.content;
                if (c.length() > 600) c = c.substring(0, 600) + "…";
                sb.append("## 工具结果：").append(m.name).append("\n\n```\n").append(c).append("\n```\n\n");
            }
        }
        return sb.toString();
    }

    public String exportJson(Session s) {
        if (s == null) return "{}";
        try {
            return s.toJson().toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }
}
