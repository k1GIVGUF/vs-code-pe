package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.core.NativeCore;
import com.vscodemobile.core.ToolchainManager;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自定义工具包（.vcp）管理：对应 Operit 的 ToolPkg / PackageTool。
 * 每个 .vcp 是 JSON：{name, description, runtime: shell|python|js, entry 或 script, parameters: JSON Schema, enabled}
 * 注册为 Agent 工具 pkg_<name>，经内置工具链执行；工具链未就绪时 python/js 回退内置运行时。
 */
public final class ToolPackageManager {
    public static final class ToolPkg {
        public String name = "";
        public String description = "";
        public String runtime = "shell";
        public String entry = "";
        public String script = "";
        public JSONObject parameters;
        public boolean enabled = true;
        public File file;

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("description", description);
            o.put("runtime", runtime);
            o.put("entry", entry);
            if (script != null && !script.isEmpty()) o.put("script", script);
            if (parameters != null) o.put("parameters", parameters);
            o.put("enabled", enabled);
            return o;
        }
    }

    private final Context app;
    private final File dir;
    private final List<ToolPkg> packages = new ArrayList<ToolPkg>();

    public ToolPackageManager(Context c) {
        this.app = c.getApplicationContext();
        File agent = new File(app.getFilesDir(), "agent");
        this.dir = new File(agent, "toolpkg");
        if (!dir.exists()) dir.mkdirs();
        load();
        ensureSamples();
    }

    private void ensureSamples() {
        if (!packages.isEmpty()) return;
        String sample = "{\n" +
                "  \"name\": \"system_time\",\n" +
                "  \"description\": \"返回设备当前日期与时间（示例工具包）\",\n" +
                "  \"runtime\": \"shell\",\n" +
                "  \"entry\": \"date '+%Y-%m-%d %H:%M:%S %Z'\",\n" +
                "  \"parameters\": {\"type\":\"object\",\"properties\":{}},\n" +
                "  \"enabled\": true\n" +
                "}";
        try {
            installFromText(sample);
        } catch (Exception ignored) {
        }
    }

    private synchronized void load() {
        packages.clear();
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (!f.isFile() || !f.getName().endsWith(".vcp")) continue;
            try {
                ToolPkg p = parse(new JSONObject(MemoryStore.readText(f)));
                if (p.name.isEmpty()) p.name = f.getName().replace(".vcp", "");
                p.file = f;
                packages.add(p);
            } catch (Exception ignored) {
            }
        }
    }

    private static ToolPkg parse(JSONObject o) {
        ToolPkg p = new ToolPkg();
        p.name = o.optString("name", "");
        p.description = o.optString("description", "");
        p.runtime = o.optString("runtime", "shell").toLowerCase();
        p.entry = o.optString("entry", "");
        p.script = o.optString("script", "");
        p.parameters = o.optJSONObject("parameters");
        if (p.parameters == null) {
            JSONObject s = new JSONObject();
            try {
                s.put("type", "object");
                s.put("properties", new JSONObject());
            } catch (Exception ignored) {
            }
            p.parameters = s;
        }
        p.enabled = o.optBoolean("enabled", true);
        return p;
    }

    public synchronized List<ToolPkg> list() {
        return new ArrayList<ToolPkg>(packages);
    }

    public synchronized String installFromText(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        ToolPkg p = parse(o);
        if (p.name == null || p.name.trim().isEmpty()) throw new Exception("缺少 name");
        p.name = p.name.trim().replaceAll("[^A-Za-z0-9_\\-\\u4e00-\\u9fa5]", "_");
        if (p.entry.isEmpty() && p.script.isEmpty()) throw new Exception("缺少 entry 或 script");
        File f = new File(dir, p.name + ".vcp");
        p.file = f;
        MemoryStore.writeText(f, p.toJson().toString(2));
        for (int i = 0; i < packages.size(); i++) {
            if (packages.get(i).name.equals(p.name)) {
                packages.set(i, p);
                return "已更新工具包：" + p.name;
            }
        }
        packages.add(p);
        return "已安装工具包：" + p.name;
    }

    public synchronized boolean remove(String name) {
        for (int i = packages.size() - 1; i >= 0; i--) {
            if (packages.get(i).name.equals(name)) {
                File f = packages.get(i).file;
                if (f != null) f.delete();
                packages.remove(i);
                return true;
            }
        }
        return false;
    }

    public synchronized void refreshInto(ToolRegistry reg) {
        // 先移除旧的 pkg_ 工具，再按当前列表注册
        for (ToolSpec s : reg.all()) {
            if (s.name.startsWith("pkg_")) reg.unregister(s.name);
        }
        for (final ToolPkg p : packages) {
            if (!p.enabled) continue;
            String toolName = "pkg_" + p.name.replaceAll("[^A-Za-z0-9_\\-]", "_");
            ToolSpec spec = ToolSpec.builder(toolName, "[工具包] " + (p.description == null || p.description.isEmpty() ? p.name : p.description))
                    .category("工具包").risk(ToolSpec.RISK_ASK).schema(p.parameters).build();
            reg.register(spec, new ToolHandler() {
                @Override
                public String execute(JSONObject args, ToolContext tc) throws Exception {
                    return runPkg(tc, p, args);
                }
            }, 120_000L);
        }
    }

    private static String runPkg(ToolContext tc, ToolPkg p, JSONObject args) throws Exception {
        String argsJson = args == null ? "{}" : args.toString();
        // 模板变量替换：{param} 与 {{param}}
        String tpl = p.script != null && !p.script.isEmpty() ? p.script : p.entry;
        if (tpl == null) tpl = "";
        String cmd = tpl;
        if (p.script == null || p.script.isEmpty()) {
            Matcher m = Pattern.compile("\\{\\{?\\s*([A-Za-z0-9_\\-]+)\\s*\\}?\\}").matcher(tpl);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String key = m.group(1);
                String val = args.optString(key, "");
                String quoted;
                if ("shell".equals(p.runtime) || p.runtime.isEmpty()) quoted = ToolchainManager.shq(val);
                else quoted = val.replace("\\", "\\\\").replace("\"", "\\\"");
                m.appendReplacement(sb, Matcher.quoteReplacement(quoted));
            }
            m.appendTail(sb);
            cmd = sb.toString();
        }
        boolean ready = false;
        try {
            ready = ToolchainManager.isReady(tc.app);
        } catch (Exception ignored) {
        }
        String runtime = p.runtime == null ? "" : p.runtime;
        if (ready) {
            String command;
            if (p.script != null && !p.script.isEmpty()) {
                String ext = "shell".equals(runtime) || runtime.isEmpty() ? ".sh" : ("python".equals(runtime) || "python3".equals(runtime) ? ".py" : ".js");
                File sf = new File(tc.app.getCacheDir(), "toolpkg_" + p.name.replaceAll("[^A-Za-z0-9_\\-]", "_") + ext);
                MemoryStore.writeText(sf, p.script);
                String q = ToolchainManager.shq(sf.getAbsolutePath());
                if (ext.equals(".sh")) command = "bash " + q;
                else if (ext.equals(".py")) command = "python3 " + q;
                else command = "node " + q;
            } else {
                if ("python".equals(runtime) || "python3".equals(runtime)) command = "python3 -c " + ToolchainManager.shq(cmd);
                else if ("js".equals(runtime) || "javascript".equals(runtime) || "node".equals(runtime)) command = "node -e " + ToolchainManager.shq(cmd);
                else command = cmd;
            }
            ToolchainManager.CmdResult r = tc.bash("export VSCM_ARGS=" + ToolchainManager.shq(argsJson) + "; " + command, 110_000L);
            String out = r.output == null ? "" : r.output;
            if (out.length() > 30000) out = out.substring(0, 30000) + "\n…（已截断）";
            return "退出码：" + r.code + (r.timedOut ? "（超时）" : "") + "\n" + out;
        }
        // 回退内置运行时
        if (p.script != null && !p.script.isEmpty()) {
            String lang = null;
            if ("python".equals(runtime) || "python3".equals(runtime)) lang = "python";
            else if ("js".equals(runtime) || "javascript".equals(runtime) || "node".equals(runtime)) lang = "javascript";
            if (lang != null) {
                String res = NativeCore.runSource(p.script, lang, argsJson);
                try {
                    JSONObject o = new JSONObject(res);
                    return (o.optBoolean("ok", false) ? "" : "执行失败\n") + o.optString("output", "");
                } catch (Exception e) {
                    return res;
                }
            }
        }
        return "错误：内置工具链尚未就绪，无法执行工具包 " + p.name + "。请先在设置中下载离线工具链。";
    }
}
