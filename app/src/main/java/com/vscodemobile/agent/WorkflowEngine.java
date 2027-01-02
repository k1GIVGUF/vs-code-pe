package com.vscodemobile.agent;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 工作流引擎（对应 Operit 的 WorkflowExecutor）：JSON 步骤编排，支持
 * tool / llm / condition / loop / confirm 五种步骤与 {{变量}} 插值，支持导入导出与一键运行。
 */
public final class WorkflowEngine {
    public static final class Workflow {
        public String name = "workflow";
        public String description = "";
        public JSONArray steps = new JSONArray();
        public File file;

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("description", description);
            o.put("steps", steps);
            return o;
        }
    }

    /** 执行环境：由宿主提供工具调用、模型调用与人工确认。 */
    public interface Runner {
        String runTool(String name, JSONObject args) throws Exception;

        String runLlm(String system, String prompt) throws Exception;

        boolean confirm(String message);

        boolean cancelled();
    }

    private final Context app;
    private final File dir;
    private final List<Workflow> cache = new ArrayList<Workflow>();

    public WorkflowEngine(Context c) {
        this.app = c.getApplicationContext();
        File agent = new File(app.getFilesDir(), "agent");
        this.dir = new File(agent, "workflows");
        if (!dir.exists()) dir.mkdirs();
        ensureBuiltins();
    }

    private void ensureBuiltins() {
        File[] fs = dir.listFiles();
        if (fs != null && fs.length > 0) return;
        String w1 = "{\n" +
                "  \"name\": \"工作区体检\",\n" +
                "  \"description\": \"扫描 TODO/FIXME 与文件结构，让模型给出项目健康建议\",\n" +
                "  \"steps\": [\n" +
                "    {\"type\":\"tool\",\"name\":\"列出文件\",\"tool\":\"list_files\",\"args\":{\"path\":\".\"}},\n" +
                "    {\"type\":\"tool\",\"name\":\"扫描 TODO\",\"tool\":\"todo_scan\",\"args\":{}},\n" +
                "    {\"type\":\"llm\",\"name\":\"生成建议\",\"system\":\"你是资深工程师，回答简洁、条理清晰。\",\"prompt\":\"以下是项目文件列表与 TODO 汇总：\\n\\n文件列表：\\n{{step1}}\\n\\nTODO：\\n{{step2}}\\n\\n请用中文给出 3-5 条最值得优先处理的改进建议。\"}\n" +
                "  ]\n" +
                "}";
        String w2 = "{\n" +
                "  \"name\": \"代码审查\",\n" +
                "  \"description\": \"对指定文件做代码审查（输入填相对路径）\",\n" +
                "  \"steps\": [\n" +
                "    {\"type\":\"tool\",\"name\":\"读取文件\",\"tool\":\"read_file\",\"args\":{\"path\":\"{{input}}\"}},\n" +
                "    {\"type\":\"llm\",\"name\":\"审查\",\"system\":\"你是严格的代码审查员，只报真实问题，用中文按严重程度列出。\",\"prompt\":\"请审查以下代码（文件：{{input}}）：\\n\\n{{prev}}\"}\n" +
                "  ]\n" +
                "}";
        try {
            installFromText(w1);
            installFromText(w2);
        } catch (Exception ignored) {
        }
    }

    public synchronized List<Workflow> list() {
        cache.clear();
        File[] fs = dir.listFiles();
        if (fs != null) {
            for (File f : fs) {
                if (!f.isFile() || !f.getName().endsWith(".json")) continue;
                try {
                    Workflow w = parse(new JSONObject(MemoryStore.readText(f)));
                    if (w.name == null || w.name.isEmpty()) w.name = f.getName().replace(".json", "");
                    w.file = f;
                    cache.add(w);
                } catch (Exception ignored) {
                }
            }
        }
        return new ArrayList<Workflow>(cache);
    }

    private static Workflow parse(JSONObject o) {
        Workflow w = new Workflow();
        w.name = o.optString("name", "workflow");
        w.description = o.optString("description", "");
        JSONArray s = o.optJSONArray("steps");
        w.steps = s == null ? new JSONArray() : s;
        return w;
    }

    public synchronized String installFromText(String json) throws Exception {
        Workflow w = parse(new JSONObject(json));
        if (w.name.trim().isEmpty()) throw new Exception("缺少 name");
        String safe = w.name.trim().replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        File f = new File(dir, safe + ".json");
        MemoryStore.writeText(f, w.toJson().toString(2));
        w.file = f;
        return "已保存工作流：" + w.name + "（" + w.steps.length() + " 步）";
    }

    public synchronized void delete(Workflow w) {
        if (w != null && w.file != null) w.file.delete();
    }

    private void ensureBuiltinLlm() {
    }

    /** 执行工作流，返回完整执行日志。 */
    public String run(Workflow wf, String input, Runner r) {
        if (wf == null) return "工作流不存在";
        Map<String, String> vars = new HashMap<String, String>();
        vars.put("input", input == null ? "" : input);
        vars.put("prev", "");
        StringBuilder log = new StringBuilder();
        try {
            execSteps(wf.steps, vars, r, log, 0);
        } catch (Exception e) {
            log.append("执行中断：").append(e.getMessage() == null ? e.toString() : e.getMessage()).append('\n');
        }
        return log.toString();
    }

    private void execSteps(JSONArray steps, Map<String, String> vars, Runner r, StringBuilder log, int depth) throws Exception {
        if (depth > 6) throw new Exception("工作流嵌套过深");
        for (int i = 0; i < steps.length(); i++) {
            if (r.cancelled()) throw new Exception("已取消");
            JSONObject s = steps.optJSONObject(i);
            if (s == null) continue;
            String type = s.optString("type", "tool").toLowerCase(Locale.ROOT);
            String name = s.optString("name", type + " " + (i + 1));
            String out;
            if ("tool".equals(type)) {
                String tool = s.optString("tool", "");
                JSONObject args = s.optJSONObject("args");
                if (args == null) args = new JSONObject();
                args = new JSONObject(subst(args.toString(), vars));
                log.append("▶ ").append(name).append(" → 工具 ").append(tool).append('\n');
                out = r.runTool(tool, args);
            } else if ("llm".equals(type)) {
                String system = subst(s.optString("system", "你是一个严谨的中文助手。"), vars);
                String prompt = subst(s.optString("prompt", ""), vars);
                log.append("▶ ").append(name).append(" → 模型\n");
                out = r.runLlm(system, prompt);
            } else if ("condition".equals(type)) {
                String expr = subst(s.optString("expr", ""), vars);
                boolean ok = evalCondition(expr, vars);
                log.append("▶ ").append(name).append(" → 条件 ").append(ok ? "成立" : "不成立").append('\n');
                JSONArray branch = ok ? s.optJSONArray("then") : s.optJSONArray("else");
                if (branch != null) execSteps(branch, vars, r, log, depth + 1);
                out = ok ? "true" : "false";
            } else if ("loop".equals(type)) {
                int count = Math.max(1, Math.min(s.optInt("count", 1), 20));
                JSONArray body = s.optJSONArray("steps");
                log.append("▶ ").append(name).append(" → 循环 ").append(count).append(" 次\n");
                out = "";
                for (int k = 0; k < count; k++) {
                    if (r.cancelled()) throw new Exception("已取消");
                    vars.put("index", String.valueOf(k + 1));
                    if (body != null) execSteps(body, vars, r, log, depth + 1);
                }
            } else if ("confirm".equals(type)) {
                String msg = subst(s.optString("message", "继续执行？"), vars);
                if (!r.confirm(msg)) throw new Exception("用户取消了工作流");
                out = "已确认";
                log.append("▶ ").append(name).append(" → 用户确认\n");
            } else {
                out = "未知步骤类型：" + type;
                log.append("▶ ").append(name).append("：").append(out).append('\n');
            }
            vars.put("prev", out == null ? "" : out);
            vars.put("step" + (i + 1), out == null ? "" : out);
            String show = out == null ? "" : out;
            if (show.length() > 1200) show = show.substring(0, 1200) + "…";
            log.append(show).append("\n\n");
        }
    }

    private static String subst(String tpl, Map<String, String> vars) {
        if (tpl == null || tpl.indexOf("{{") < 0) return tpl == null ? "" : tpl;
        String r = tpl;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            String v = e.getValue() == null ? "" : e.getValue();
            r = r.replace("{{" + e.getKey() + "}}", v);
        }
        return r;
    }

    private static boolean evalCondition(String expr, Map<String, String> vars) {
        String e = expr == null ? "" : expr.trim();
        String prev = vars.get("prev") == null ? "" : vars.get("prev");
        String low = e.toLowerCase(Locale.ROOT);
        if (low.startsWith("contains ")) return prev.contains(unquote(e.substring(9)));
        if (low.startsWith("not contains ")) return !prev.contains(unquote(e.substring(13)));
        if (e.contains(" contains ")) {
            String[] p = e.split(" contains ", 2);
            return resolve(p[0], vars).contains(unquote(p[1]));
        }
        if (e.contains(" == ")) {
            String[] p = e.split(" == ", 2);
            return resolve(p[0], vars).trim().equals(unquote(p[1]));
        }
        if (e.contains(" != ")) {
            String[] p = e.split(" != ", 2);
            return !resolve(p[0], vars).trim().equals(unquote(p[1]));
        }
        if (low.equals("empty")) return prev.trim().isEmpty();
        if (low.equals("nonempty")) return !prev.trim().isEmpty();
        if (low.endsWith(" nonempty")) return !resolve(e.substring(0, e.length() - 8), vars).trim().isEmpty();
        if (low.endsWith(" empty")) return resolve(e.substring(0, e.length() - 5), vars).trim().isEmpty();
        String v = resolve(e, vars);
        return !v.trim().isEmpty() && !v.trim().equalsIgnoreCase("false") && !v.trim().equals("0");
    }

    private static String resolve(String token, Map<String, String> vars) {
        String t = token.trim();
        if (t.startsWith("{{") && t.endsWith("}}")) {
            String k = t.substring(2, t.length() - 2).trim();
            return vars.containsKey(k) ? vars.get(k) : "";
        }
        return unquote(t);
    }

    private static String unquote(String s) {
        String t = s.trim();
        if (t.length() >= 2 && ((t.startsWith("\"") && t.endsWith("\"")) || (t.startsWith("'") && t.endsWith("'")))) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }
}
