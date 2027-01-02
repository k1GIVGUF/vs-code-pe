package com.vscodemobile.agent;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 三层记忆（会话 / 项目 / 用户），JSON 持久化，关键词检索，预留向量检索接口。
 * 对应 Operit 的 Memory / MemorySpace / 记忆检索能力。
 */
public final class MemoryStore {
    public static final String SESSION = "session";
    public static final String PROJECT = "project";
    public static final String USER = "user";

    /** 向量检索预留接口（当前版本未内置 embedding 模型）。 */
    public interface VectorIndex {
        List<Item> search(String query, int limit);
    }

    public static final class Item {
        public String id;
        public String scope;
        public String text;
        public String tags = "";
        public long time;

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("scope", scope);
            o.put("text", text == null ? "" : text);
            o.put("tags", tags == null ? "" : tags);
            o.put("time", time);
            return o;
        }

        public static Item from(JSONObject o) {
            Item it = new Item();
            it.id = o.optString("id", "");
            it.scope = o.optString("scope", PROJECT);
            it.text = o.optString("text", "");
            it.tags = o.optString("tags", "");
            it.time = o.optLong("time", 0);
            return it;
        }
    }

    private final Context app;
    private final File file;
    private final List<Item> items = new ArrayList<Item>();
    private volatile VectorIndex vectorIndex;

    public MemoryStore(Context c) {
        this.app = c.getApplicationContext();
        File dir = new File(app.getFilesDir(), "agent");
        if (!dir.exists()) dir.mkdirs();
        this.file = new File(dir, "memory.json");
        load();
    }

    public void setVectorIndex(VectorIndex idx) {
        this.vectorIndex = idx;
    }

    private synchronized void load() {
        items.clear();
        if (!file.isFile()) return;
        try {
            String s = readText(file);
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) items.add(Item.from(o));
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : items) arr.put(it.toJson());
            writeText(file, arr.toString());
        } catch (Exception ignored) {
        }
    }

    public synchronized Item add(String scope, String text, String tags) {
        if (scope == null || scope.isEmpty()) scope = PROJECT;
        Item it = new Item();
        it.id = "m" + System.currentTimeMillis() + "_" + (items.size() + 1);
        it.scope = scope;
        it.text = text == null ? "" : text.trim();
        it.tags = tags == null ? "" : tags.trim();
        it.time = System.currentTimeMillis();
        if (it.text.isEmpty()) return it;
        items.add(it);
        save();
        return it;
    }

    public synchronized List<Item> list(String scope) {
        List<Item> out = new ArrayList<Item>();
        for (Item it : items) {
            if (scope == null || scope.isEmpty() || scope.equals(it.scope)) out.add(it);
        }
        Collections.sort(out, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return Long.compare(b.time, a.time);
            }
        });
        return out;
    }

    public synchronized boolean remove(String id) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id.equals(id)) {
                items.remove(i);
                save();
                return true;
            }
        }
        return false;
    }

    public synchronized boolean update(String id, String text) {
        for (Item it : items) {
            if (it.id.equals(id)) {
                it.text = text == null ? "" : text;
                it.time = System.currentTimeMillis();
                save();
                return true;
            }
        }
        return false;
    }

    public void clear(String scope) {
        synchronized (this) {
            if (scope == null || scope.isEmpty()) items.clear();
            else {
                for (int i = items.size() - 1; i >= 0; i--) {
                    if (scope.equals(items.get(i).scope)) items.remove(i);
                }
            }
            save();
        }
    }

    /** 关键词检索：按重合词数打分，返回最相关的若干条。 */
    public List<Item> search(String query, int limit) {
        List<Item> out = new ArrayList<Item>();
        if (query == null || query.trim().isEmpty()) return out;
        if (vectorIndex != null) {
            try {
                List<Item> v = vectorIndex.search(query, limit);
                if (v != null && !v.isEmpty()) return v;
            } catch (Exception ignored) {
            }
        }
        String q = query.toLowerCase(Locale.ROOT);
        Set<String> terms = new HashSet<String>();
        for (String t : q.split("[\\s,，。.;；:：/\\\\]+")) {
            if (t.length() >= 2) terms.add(t);
        }
        final List<Object[]> scored = new ArrayList<Object[]>();
        synchronized (this) {
            for (Item it : items) {
                String hay = (it.text + " " + it.tags).toLowerCase(Locale.ROOT);
                int score = 0;
                if (hay.contains(q)) score += 10;
                for (String t : terms) if (hay.contains(t)) score += 2;
                if (score > 0) scored.add(new Object[]{it, score});
            }
        }
        Collections.sort(scored, new Comparator<Object[]>() {
            @Override
            public int compare(Object[] a, Object[] b) {
                return Integer.compare((Integer) b[1], (Integer) a[1]);
            }
        });
        for (int i = 0; i < scored.size() && out.size() < limit; i++) out.add((Item) scored.get(i)[0]);
        return out;
    }

    /** 组装记忆 + 项目规则提示词段落。 */
    public String promptContext(File workspaceRoot, String query) {
        StringBuilder sb = new StringBuilder();
        List<Item> usr = list(USER);
        List<Item> prj = list(PROJECT);
        List<Item> rel = search(query, 6);
        if (!usr.isEmpty()) {
            sb.append("\n【用户偏好记忆】\n");
            for (int i = 0; i < Math.min(usr.size(), 12); i++) sb.append("- ").append(usr.get(i).text).append('\n');
        }
        if (!prj.isEmpty()) {
            sb.append("\n【项目记忆】\n");
            for (int i = 0; i < Math.min(prj.size(), 15); i++) sb.append("- ").append(prj.get(i).text).append('\n');
        }
        if (!rel.isEmpty()) {
            sb.append("\n【与当前请求相关的记忆】\n");
            for (Item it : rel) sb.append("- [").append(it.scope).append("] ").append(it.text).append('\n');
        }
        String rules = loadAgentRules(workspaceRoot);
        if (!rules.isEmpty()) {
            sb.append("\n【项目规则 AGENT.md】\n").append(rules).append('\n');
        }
        return sb.toString();
    }

    /** 读取工作区规则文件：.vscodepe/AGENT.md 优先，其次根目录 AGENT.md。 */
    public String loadAgentRules(File root) {
        if (root == null) return "";
        File a = new File(new File(root, ".vscodepe"), "AGENT.md");
        if (!a.isFile()) a = new File(root, "AGENT.md");
        if (!a.isFile()) return "";
        try {
            String s = readText(a);
            return s.length() > 12000 ? s.substring(0, 12000) + "\n…（已截断）" : s;
        } catch (Exception e) {
            return "";
        }
    }

    public synchronized String exportJson() {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : items) arr.put(it.toJson());
            JSONObject o = new JSONObject();
            o.put("version", 1);
            o.put("items", arr);
            return o.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    public synchronized int importJson(String json) {
        int added = 0;
        try {
            JSONArray arr;
            JSONObject root = new JSONObject(json);
            arr = root.optJSONArray("items");
            if (arr == null) arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = Item.from(o);
                if (it.text == null || it.text.trim().isEmpty()) continue;
                it.id = "m" + System.currentTimeMillis() + "_" + (items.size() + 1 + i);
                items.add(it);
                added++;
            }
            if (added > 0) save();
        } catch (Exception ignored) {
        }
        return added;
    }

    public static String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    public static void writeText(File f, String s) throws Exception {
        File p = f.getParentFile();
        if (p != null && !p.exists()) p.mkdirs();
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        } finally {
            try {
                out.close();
            } catch (Exception ignored) {
            }
        }
    }
}
