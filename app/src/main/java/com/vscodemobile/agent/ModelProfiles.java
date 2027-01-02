package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.ai.AiConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 多模型档案：名称 / 协议类型 / 端点 / Key 池 / 模型 / 额外请求头。
 * 支持聊天、摘要、视觉分别指定档案（这里通过角色映射实现），以及失败回退。
 */
public final class ModelProfiles {
    public static final String TYPE_OPENAI = "openai";
    public static final String TYPE_ANTHROPIC = "anthropic";
    public static final String TYPE_GEMINI = "gemini";

    public static final class Profile {
        public String name = "默认";
        public String apiType = TYPE_OPENAI;
        public String endpoint = "https://api.openai.com/v1/chat/completions";
        public String keys = "";
        public String model = "gpt-4o-mini";
        public String extraHeaders = "";

        public String[] keyList() {
            if (keys == null) return new String[]{""};
            List<String> out = new ArrayList<String>();
            for (String s : keys.split("[\\n,;]+")) {
                if (!s.trim().isEmpty()) out.add(s.trim());
            }
            if (out.isEmpty()) out.add("");
            return out.toArray(new String[0]);
        }

        public AiConfig toConfig() {
            AiConfig c = new AiConfig();
            c.endpoint = endpoint;
            c.apiKey = keyList()[0];
            c.model = model;
            c.extraHeaders = extraHeaders;
            c.apiType = apiType == null || apiType.isEmpty() ? TYPE_OPENAI : apiType;
            return c;
        }

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("apiType", apiType);
            o.put("endpoint", endpoint);
            o.put("keys", keys);
            o.put("model", model);
            o.put("extraHeaders", extraHeaders);
            return o;
        }

        public static Profile from(JSONObject o) {
            Profile p = new Profile();
            p.name = o.optString("name", "默认");
            p.apiType = o.optString("apiType", TYPE_OPENAI);
            p.endpoint = o.optString("endpoint", p.endpoint);
            p.keys = o.optString("keys", "");
            p.model = o.optString("model", p.model);
            p.extraHeaders = o.optString("extraHeaders", "");
            return p;
        }
    }

    private final File file;
    private final List<Profile> profiles = new ArrayList<Profile>();
    private String activeName = "";
    private String summaryName = ""; // 摘要/记忆用档案（空=跟随主档案）
    private String visionName = "";  // 视觉用档案（空=跟随主档案）

    public ModelProfiles(Context c) {
        File dir = new File(c.getApplicationContext().getFilesDir(), "agent");
        if (!dir.exists()) dir.mkdirs();
        this.file = new File(dir, "models.json");
        load();
    }

    private synchronized void load() {
        profiles.clear();
        try {
            if (file.isFile()) {
                JSONObject o = new JSONObject(MemoryStore.readText(file));
                activeName = o.optString("active", "");
                summaryName = o.optString("summary", "");
                visionName = o.optString("vision", "");
                JSONArray arr = o.optJSONArray("profiles");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject po = arr.optJSONObject(i);
                        if (po != null) profiles.add(Profile.from(po));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (profiles.isEmpty()) {
            // 首次运行：从现有 AiConfig 迁移一个档案
            Profile p = new Profile();
            profiles.add(p);
            activeName = p.name;
        }
    }

    public synchronized void save() {
        try {
            JSONObject o = new JSONObject();
            o.put("active", activeName);
            o.put("summary", summaryName);
            o.put("vision", visionName);
            JSONArray arr = new JSONArray();
            for (Profile p : profiles) arr.put(p.toJson());
            o.put("profiles", arr);
            MemoryStore.writeText(file, o.toString(2));
        } catch (Exception ignored) {
        }
    }

    /** 用当前 AiConfig 初始化默认档案（首次打开时调用，保留原有配置）。 */
    public synchronized void syncFromConfig(AiConfig cfg) {
        if (cfg == null || !cfg.isConfigured()) return;
        if (profiles.size() == 1 && profiles.get(0).endpoint.equals("https://api.openai.com/v1/chat/completions")
                && (profiles.get(0).keys == null || profiles.get(0).keys.isEmpty())) {
            Profile p = profiles.get(0);
            p.endpoint = cfg.endpoint;
            p.keys = cfg.apiKey;
            p.model = cfg.model;
            p.extraHeaders = cfg.extraHeaders;
            p.apiType = cfg.apiType == null ? TYPE_OPENAI : cfg.apiType;
            activeName = p.name;
            save();
        }
    }

    public synchronized List<Profile> list() {
        return new ArrayList<Profile>(profiles);
    }

    public synchronized Profile active() {
        for (Profile p : profiles) if (p.name.equals(activeName)) return p;
        if (profiles.isEmpty()) profiles.add(new Profile());
        activeName = profiles.get(0).name;
        return profiles.get(0);
    }

    public synchronized String activeName() {
        return active().name;
    }

    public synchronized void setActive(String name) {
        activeName = name;
        save();
    }

    public synchronized Profile byName(String name) {
        if (name == null || name.isEmpty()) return null;
        for (Profile p : profiles) if (p.name.equals(name)) return p;
        return null;
    }

    public synchronized void upsert(Profile p) {
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i).name.equals(p.name)) {
                profiles.set(i, p);
                save();
                return;
            }
        }
        profiles.add(p);
        save();
    }

    public synchronized void remove(String name) {
        for (int i = profiles.size() - 1; i >= 0; i--) {
            if (profiles.get(i).name.equals(name)) profiles.remove(i);
        }
        if (name.equals(activeName) && !profiles.isEmpty()) activeName = profiles.get(0).name;
        save();
    }

    /** 回退档案：主档案之后的其他档案（用于失败重试切换）。 */
    public synchronized List<Profile> fallbacks() {
        List<Profile> out = new ArrayList<Profile>();
        Profile a = active();
        for (Profile p : profiles) if (p != a && p.endpoint != null && !p.endpoint.trim().isEmpty()) out.add(p);
        return out;
    }

    public String summaryName() {
        return summaryName == null ? "" : summaryName;
    }

    public void setSummaryName(String n) {
        summaryName = n == null ? "" : n;
        save();
    }

    public String visionName() {
        return visionName == null ? "" : visionName;
    }

    public void setVisionName(String n) {
        visionName = n == null ? "" : n;
        save();
    }
}
