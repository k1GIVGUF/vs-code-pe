package com.vscodemobile.agent;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MCP 服务器管理与工具注册（对应 Operit 的 MCPRepository / MCPToolExecutor 管理部分）。
 * 配置保存在 files/agent/mcp.json，工具列表缓存于 files/agent/mcp_cache.json。
 */
public final class McpManager {
    private final Context app;
    private final File file;
    private final File cacheFile;
    private final List<McpClient.Server> servers = new ArrayList<McpClient.Server>();
    private final Map<String, List<McpClient.ToolInfo>> cache = new LinkedHashMap<String, List<McpClient.ToolInfo>>();
    private final Map<String, List<String>> registered = new LinkedHashMap<String, List<String>>();

    public McpManager(Context c) {
        this.app = c.getApplicationContext();
        File dir = new File(app.getFilesDir(), "agent");
        if (!dir.exists()) dir.mkdirs();
        this.file = new File(dir, "mcp.json");
        this.cacheFile = new File(dir, "mcp_cache.json");
        load();
        loadCache();
    }

    private synchronized void load() {
        servers.clear();
        if (!file.isFile()) return;
        try {
            JSONObject o = new JSONObject(MemoryStore.readText(file));
            JSONArray arr = o.optJSONArray("servers");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject so = arr.optJSONObject(i);
                    if (so != null) servers.add(McpClient.Server.from(so));
                }
            }
        } catch (Exception ignored) {
        }
    }

    public synchronized void save() {
        try {
            JSONObject o = new JSONObject();
            JSONArray arr = new JSONArray();
            for (McpClient.Server s : servers) arr.put(s.toJson());
            o.put("servers", arr);
            MemoryStore.writeText(file, o.toString(2));
        } catch (Exception ignored) {
        }
    }

    private synchronized void loadCache() {
        cache.clear();
        if (!cacheFile.isFile()) return;
        try {
            JSONObject root = new JSONObject(MemoryStore.readText(cacheFile));
            JSONArray names = root.names();
            if (names == null) return;
            for (int i = 0; i < names.length(); i++) {
                String srv = names.optString(i);
                JSONArray arr = root.optJSONArray(srv);
                List<McpClient.ToolInfo> list = new ArrayList<McpClient.ToolInfo>();
                if (arr != null) {
                    for (int j = 0; j < arr.length(); j++) {
                        JSONObject o = arr.optJSONObject(j);
                        if (o == null) continue;
                        McpClient.ToolInfo ti = new McpClient.ToolInfo();
                        ti.name = o.optString("name", "");
                        ti.description = o.optString("description", "");
                        ti.schema = o.optJSONObject("schema");
                        if (ti.schema == null) ti.schema = new JSONObject().put("type", "object");
                        ti.readOnly = o.optBoolean("readOnly", false);
                        if (!ti.name.isEmpty()) list.add(ti);
                    }
                }
                cache.put(srv, list);
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void saveCache() {
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, List<McpClient.ToolInfo>> e : cache.entrySet()) {
                JSONArray arr = new JSONArray();
                for (McpClient.ToolInfo ti : e.getValue()) {
                    JSONObject o = new JSONObject();
                    o.put("name", ti.name);
                    o.put("description", ti.description);
                    o.put("schema", ti.schema);
                    o.put("readOnly", ti.readOnly);
                    arr.put(o);
                }
                root.put(e.getKey(), arr);
            }
            MemoryStore.writeText(cacheFile, root.toString());
        } catch (Exception ignored) {
        }
    }

    public synchronized List<McpClient.Server> servers() {
        return new ArrayList<McpClient.Server>(servers);
    }

    public synchronized void add(McpClient.Server s) {
        if (s == null || s.name == null || s.name.trim().isEmpty() || s.url == null || s.url.trim().isEmpty()) return;
        s.name = s.name.trim();
        s.url = s.url.trim();
        for (int i = 0; i < servers.size(); i++) {
            if (servers.get(i).name.equals(s.name)) {
                servers.set(i, s);
                save();
                return;
            }
        }
        servers.add(s);
        save();
    }

    public synchronized void remove(String name) {
        for (int i = servers.size() - 1; i >= 0; i--) {
            if (servers.get(i).name.equals(name)) servers.remove(i);
        }
        save();
    }

    public synchronized List<McpClient.ToolInfo> tools(String serverName) {
        List<McpClient.ToolInfo> l = cache.get(serverName);
        return l == null ? new ArrayList<McpClient.ToolInfo>() : l;
    }

    /** 测试连接并拉取工具列表。 */
    public String test(McpClient.Server s) {
        try {
            McpClient c = new McpClient(app, s.url, s.token);
            List<McpClient.ToolInfo> list = c.listTools();
            StringBuilder sb = new StringBuilder("连接成功，发现 " + list.size() + " 个工具：\n");
            for (int i = 0; i < Math.min(list.size(), 12); i++) sb.append("- ").append(list.get(i).name).append('\n');
            return sb.toString();
        } catch (Exception e) {
            return "连接失败：" + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    /** 刷新某服务器的工具并注册到工具注册表。 */
    public synchronized int refresh(ToolRegistry reg, McpClient.Server s) throws Exception {
        McpClient c = new McpClient(app, s.url, s.token);
        List<McpClient.ToolInfo> list = c.listTools();
        cache.put(s.name, list);
        saveCache();
        registerFor(reg, s, list);
        return list.size();
    }

    /** 按缓存为全部启用的服务器注册工具（离线可用工具定义，调用时联网）。 */
    public synchronized void registerCached(ToolRegistry reg) {
        for (McpClient.Server s : servers) {
            if (!s.enabled) continue;
            List<McpClient.ToolInfo> list = cache.get(s.name);
            if (list != null) registerFor(reg, s, list);
        }
    }

    private void registerFor(final ToolRegistry reg, final McpClient.Server s, List<McpClient.ToolInfo> list) {
        List<String> old = registered.remove(s.name);
        if (old != null) for (String n : old) reg.unregister(n);
        List<String> names = new ArrayList<String>();
        String prefix = "mcp_" + sanitize(s.name) + "_";
        for (final McpClient.ToolInfo ti : list) {
            final String toolName = prefix + sanitize(ti.name);
            ToolSpec spec = ToolSpec.builder(toolName, "[MCP " + s.name + "] " + ti.description)
                    .category("MCP").risk(ToolSpec.RISK_ASK).readOnly(ti.readOnly).schema(ti.schema).build();
            reg.register(spec, new ToolHandler() {
                @Override
                public String execute(JSONObject args, ToolContext tc) throws Exception {
                    McpClient c = new McpClient(app, s.url, s.token);
                    return c.callTool(ti.name, args);
                }
            }, 120_000L);
            names.add(toolName);
        }
        // 资源读取工具
        final String resName = prefix + "read_resource";
        reg.register(ToolSpec.builder(resName, "[MCP " + s.name + "] 读取 MCP 资源（resources/read）。")
                        .category("MCP").risk(ToolSpec.RISK_ASK).readOnly(true)
                        .param("uri", "string", "资源 URI").required("uri").build(),
                new ToolHandler() {
                    @Override
                    public String execute(JSONObject args, ToolContext tc) throws Exception {
                        McpClient c = new McpClient(app, s.url, s.token);
                        return c.readResource(args.optString("uri", ""));
                    }
                }, 60_000L);
        names.add(resName);
        registered.put(s.name, names);
    }

    private static String sanitize(String s) {
        return s == null ? "x" : s.replaceAll("[^A-Za-z0-9_\\-]+", "_");
    }
}
