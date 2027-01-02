package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.ai.AiChatClient;
import com.vscodemobile.ai.AiWorkspace;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 工具注册表（对应 Operit 的 AIToolHandler / ToolRegistration）。
 * 负责：注册工具、按模式与权限过滤、生成 OpenAI tools 定义、审批后执行、超时与取消。
 */
public final class ToolRegistry {
    /** 审批结果：拒绝 / 仅本次允许 / 永久允许 */
    public static final int DENY = 0;
    public static final int ALLOW_ONCE = 1;
    public static final int ALLOW_ALWAYS = 2;

    /** 审批回调（在工作线程调用，实现方可阻塞等待主线程弹窗结果）。 */
    public interface Approver {
        int approve(ToolSpec spec, String detail);
    }

    /** 工具执行监听（用于界面显示步骤）。 */
    public interface Listener {
        void onToolStart(ToolSpec spec, String args);

        void onToolEnd(ToolSpec spec, String args, String result, long ms);
    }

    public interface ModeProvider {
        AgentMode mode();
    }

    private final Context app;
    private final PermissionStore perms;
    private final Map<String, ToolSpec> specs = new LinkedHashMap<String, ToolSpec>();
    private final Map<String, ToolHandler> handlers = new LinkedHashMap<String, ToolHandler>();
    private final Map<String, Long> timeouts = new LinkedHashMap<String, Long>();
    private volatile Approver approver;
    private volatile Listener listener;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile String planJson = "";
    private volatile String lastPlanText = "";

    /** 记录 Agent 通过 update_plan 提交的任务清单。 */
    public void setPlan(String json) {
        this.planJson = json == null ? "" : json;
    }

    public String planJson() {
        return planJson;
    }

    public ToolRegistry(Context app, PermissionStore perms) {
        this.app = app.getApplicationContext();
        this.perms = perms;
    }

    public Context app() {
        return app;
    }

    public PermissionStore permissions() {
        return perms;
    }

    public void setApprover(Approver a) {
        this.approver = a;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void register(ToolSpec spec, ToolHandler handler) {
        register(spec, handler, 60_000L);
    }

    public void register(ToolSpec spec, ToolHandler handler, long timeoutMs) {
        if (spec == null || handler == null) return;
        specs.put(spec.name, spec);
        handlers.put(spec.name, handler);
        timeouts.put(spec.name, timeoutMs > 0 ? timeoutMs : 60_000L);
    }

    public void unregister(String name) {
        specs.remove(name);
        handlers.remove(name);
        timeouts.remove(name);
    }

    public ToolSpec spec(String name) {
        return name == null ? null : specs.get(name);
    }

    public boolean has(String name) {
        return name != null && specs.containsKey(name);
    }

    public List<ToolSpec> all() {
        return new ArrayList<ToolSpec>(specs.values());
    }

    /** 按模式与权限生成可用的 OpenAI tools JSON。 */
    public JSONArray definitions(AgentMode mode) {
        JSONArray tools = new JSONArray();
        for (ToolSpec s : specs.values()) {
            if (!s.enabled) continue;
            if (perms.level(s.name) == PermissionStore.DENY) continue;
            if (mode != null && mode.readOnlyTools() && !s.readOnly) continue;
            tools.put(s.toOpenAi());
        }
        return tools;
    }

    /** 给系统提示用的工具名字列表（按模式过滤）。 */
    public String toolNames(AgentMode mode) {
        StringBuilder sb = new StringBuilder();
        for (ToolSpec s : specs.values()) {
            if (!s.enabled) continue;
            if (mode != null && mode.readOnlyTools() && !s.readOnly) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(s.name);
        }
        return sb.toString();
    }

    /** 执行工具（含审批、超时、取消与异常包装）。返回给模型的文本结果。 */
    public String execute(String name, String argsJson, AgentMode mode,
                          AiWorkspace workspace, AiChatClient.CancelToken cancel,
                          MemoryStore memory, SkillManager skills, SubAgentTools subAgents,
                          CheckpointManager checkpoints, List<AiWorkspace.Change> changesOut) {
        ToolSpec spec = specs.get(name);
        if (spec == null) return "错误：未知工具 " + name;
        if (!spec.enabled) return "错误：工具已禁用 " + name;
        JSONObject args;
        try {
            args = new JSONObject(argsJson == null || argsJson.trim().isEmpty() ? "{}" : argsJson);
        } catch (Exception e) {
            return "错误：工具参数不是合法 JSON：" + e.getMessage();
        }
        if (mode != null && mode.readOnlyTools() && !spec.readOnly) {
            return "错误：当前为 " + mode.label + " 模式，只允许只读工具，禁止调用 " + name + "。请提示用户切换到 Agent 或 Code 模式。";
        }
        if (cancel != null && cancel.isCancelled()) return "错误：任务已取消";

        // 权限审批
        int lv = perms.level(name);
        if (lv != PermissionStore.ALLOW) {
            if (lv == PermissionStore.DENY) return "错误：用户已拒绝工具 " + name + " 的执行权限";
            Approver ap = approver;
            if (ap == null) return "错误：工具 " + name + " 需要用户确认，但当前没有审批入口";
            String detail = describe(spec, args, workspace);
            int decision = ap.approve(spec, detail);
            if (decision == DENY) return "错误：用户拒绝了本次 " + name + " 操作。请停止并询问用户，不要重复调用。";
            if (decision == ALLOW_ALWAYS) perms.set(name, PermissionStore.ALLOW);
            else perms.allowSession(name);
        }

        Listener l = listener;
        if (l != null) l.onToolStart(spec, argsJson);
        long t0 = System.currentTimeMillis();
        final ToolContext tc = new ToolContext(app, workspace, changesOut, cancel, memory, skills, subAgents, this, checkpoints);
        final ToolHandler handler = handlers.get(name);
        long timeout = timeouts.containsKey(name) ? timeouts.get(name) : 60_000L;
        String result;
        try {
            Future<String> f = pool.submit(new Callable<String>() {
                @Override
                public String call() throws Exception {
                    return handler.execute(args, tc);
                }
            });
            long deadline = t0 + timeout;
            while (true) {
                if (cancel != null && cancel.isCancelled()) {
                    f.cancel(true);
                    result = "错误：任务已取消";
                    break;
                }
                try {
                    result = f.get(150, TimeUnit.MILLISECONDS);
                    break;
                } catch (java.util.concurrent.TimeoutException te) {
                    if (System.currentTimeMillis() >= deadline) {
                        f.cancel(true);
                        result = "错误：工具 " + name + " 执行超时（>" + (timeout / 1000) + " 秒）";
                        break;
                    }
                }
            }
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            result = "错误：" + (cause.getMessage() == null ? cause.toString() : cause.getMessage());
        }
        if (result == null) result = "（无输出）";
        long ms = System.currentTimeMillis() - t0;
        if (l != null) l.onToolEnd(spec, argsJson, result, ms);
        return result;
    }

    /** 生成给用户审批的详细说明（命令、路径、diff 等）。 */
    public String describe(ToolSpec spec, JSONObject args, AiWorkspace ws) {
        StringBuilder sb = new StringBuilder();
        String n = spec.name;
        if ("run_terminal".equals(n)) {
            sb.append("将执行命令：\n").append(args.optString("command", ""));
            String cwd = args.optString("cwd", "");
            if (!cwd.isEmpty()) sb.append("\n工作目录：").append(cwd);
        } else if ("write_file".equals(n)) {
            String p = args.optString("path", "");
            String content = args.optString("content", "");
            sb.append("将写入文件：").append(p).append("（").append(content.length()).append(" 字符）");
            String old = readQuiet(ws, p);
            if (old != null && !old.equals(content)) {
                sb.append("\n").append(diffPreview(old, content, 14));
            }
        } else if ("replace_in_file".equals(n)) {
            String p = args.optString("path", "");
            String oldS = args.optString("old_string", "");
            String newS = args.optString("new_string", "");
            sb.append("将修改文件：").append(p);
            if (args.optBoolean("replace_all", false)) sb.append("（全部匹配）");
            sb.append("\n--- 原内容\n").append(clip(oldS, 700));
            sb.append("\n+++ 新内容\n").append(clip(newS, 700));
            String old = readQuiet(ws, p);
            if (old != null && !oldS.isEmpty() && old.contains(oldS)) {
                sb.append("\n").append(diffPreview(old, old.replace(oldS, newS), 16));
            }
        } else if ("delete_path".equals(n) || "zip_workspace".equals(n)) {
            sb.append("路径：").append(args.optString("path", args.optString("dest", ".")));
        } else if ("git_commit".equals(n)) {
            sb.append("Git 提交信息：").append(args.optString("message", ""));
        } else if ("spawn_agent".equals(n)) {
            sb.append("角色：").append(args.optString("role", "coder")).append("\n任务：").append(clip(args.optString("task", ""), 800));
        } else if ("compile_run".equals(n)) {
            sb.append("编译/运行：").append(args.optString("path", ""));
        } else if ("pkg_".length() > 0 && n.startsWith("pkg_")) {
            sb.append("执行工具包：").append(n).append("\n参数：").append(clip(args.toString(), 800));
        } else if (n.startsWith("mcp_")) {
            sb.append("调用 MCP 工具：").append(n).append("\n参数：").append(clip(args.toString(), 800));
        } else if ("web_fetch".equals(n)) {
            sb.append("抓取网址：").append(args.optString("url", ""));
        } else if ("memory_add".equals(n)) {
            sb.append("写入记忆（").append(args.optString("scope", "project")).append("）：\n").append(clip(args.optString("content", ""), 600));
        } else {
            sb.append(spec.name).append("\n").append(clip(args.toString(), 900));
        }
        return sb.toString();
    }

    private static String readQuiet(AiWorkspace ws, String rel) {
        if (ws == null || rel == null || rel.isEmpty()) return null;
        try {
            return ws.readText(rel);
        } catch (Exception e) {
            return null;
        }
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static String diffPreview(String before, String after, int maxRows) {
        try {
            List<AiWorkspace.DiffRow> rows = AiWorkspace.buildDiff(before, after, 1);
            StringBuilder sb = new StringBuilder("变更预览：\n");
            int shown = 0;
            for (AiWorkspace.DiffRow r : rows) {
                if (r.type == '@') continue;
                if (shown >= maxRows) {
                    sb.append("… 共 ").append(rows.size()).append(" 行\n");
                    break;
                }
                sb.append(r.type).append(' ').append(r.text == null ? "" : r.text).append('\n');
                shown++;
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
