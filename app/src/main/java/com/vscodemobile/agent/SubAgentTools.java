package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.ai.AiChatClient;
import com.vscodemobile.ai.AiConfig;
import com.vscodemobile.ai.AiMessage;
import com.vscodemobile.ai.AiWorkspace;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 多智能体：内置 Architect / Coder / Reviewer / Tester / Researcher 角色，
 * 主 Agent 通过 spawn_agent 工具派生（同步执行）并取回结果。
 */
public final class SubAgentTools {
    public static final String[] ROLES = {"architect", "coder", "reviewer", "tester", "researcher"};

    private final Context app;
    private final ModelProfiles profiles;

    public SubAgentTools(Context c, ModelProfiles profiles) {
        this.app = c.getApplicationContext();
        this.profiles = profiles;
    }

    public static String roleTitle(String role) {
        String r = role == null ? "" : role.toLowerCase(Locale.ROOT);
        if (r.equals("architect")) return "架构师";
        if (r.equals("coder")) return "编码工程师";
        if (r.equals("reviewer")) return "代码审查员";
        if (r.equals("tester")) return "测试工程师";
        if (r.equals("researcher")) return "调研员";
        return role;
    }

    public static String rolePrompt(String role) {
        String r = role == null ? "" : role.toLowerCase(Locale.ROOT);
        if (r.equals("architect")) {
            return "你是架构师（Architect）。分析需求与现有代码结构，给出模块划分、数据流、接口设计与技术选型建议；输出简洁、可执行的设计方案，指出风险与取舍。只使用中文。";
        }
        if (r.equals("reviewer")) {
            return "你是代码审查员（Reviewer）。从正确性、边界条件、并发、安全、性能、可维护性角度审查给定内容，按严重程度列出问题（位置、原因、修复建议）；不要吹毛求疵，只报真实问题。只使用中文。";
        }
        if (r.equals("tester")) {
            return "你是测试工程师（Tester）。根据给定代码或需求设计测试用例（正常、边界、异常路径），给出输入、预期输出与断言要点，并可给出可直接运行的测试代码。只使用中文。";
        }
        if (r.equals("researcher")) {
            return "你是调研员（Researcher）。根据给定问题整理关键事实、可行方案与权衡，标明不确定项，给出建议。不要编造不存在的事实或链接。只使用中文。";
        }
        return "你是编码工程师（Coder）。根据任务给出具体、可落地的代码实现或修改方案，代码完整、可直接运行或替换，说明改动的文件与原因。只使用中文。";
    }

    /** 同步运行一个子智能体并返回文本结果。 */
    public String run(String role, String task, List<AiMessage> context, AiChatClient.CancelToken cancel) {
        if (task == null || task.trim().isEmpty()) return "错误：缺少 task";
        String rp = rolePrompt(role);
        List<AiMessage> msgs = new ArrayList<AiMessage>();
        StringBuilder sys = new StringBuilder(rp);
        if (context != null && !context.isEmpty()) {
            // 最多附带上文最后若干条，避免过长
            sys.append("\n\n【上下文摘要】\n");
            int start = Math.max(0, context.size() - 8);
            for (int i = start; i < context.size(); i++) {
                AiMessage m = context.get(i);
                if (m == null || m.content == null) continue;
                String c = m.content;
                if (c.length() > 2000) c = c.substring(0, 2000) + "…";
                sys.append(m.role).append(": ").append(c).append('\n');
            }
        }
        msgs.add(AiMessage.system(sys.toString()));
        msgs.add(AiMessage.user(task));
        AiConfig cfg = currentConfig();
        if (cfg == null) return "错误：尚未配置模型";
        try {
            AiChatClient.Result res = LlmClient.chat(app, cfg, msgs, null, null, cancel);
            String out = res.message == null ? "" : res.message.content;
            return out == null || out.trim().isEmpty() ? "（子智能体没有返回内容）" : out;
        } catch (Exception e) {
            return "错误：子智能体调用失败 " + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private AiConfig currentConfig() {
        AiConfig cfg = AiConfig.load(app);
        if (profiles != null) {
            ModelProfiles.Profile p = profiles.active();
            if (p != null && p.endpoint != null && !p.endpoint.trim().isEmpty()) {
                AiConfig c = p.toConfig();
                c.workspaceRoot = cfg.workspaceRoot;
                return c;
            }
        }
        return cfg.isConfigured() ? cfg : null;
    }

    /** 注册 spawn_agent 工具。 */
    public void register(ToolRegistry reg) {
        JSONArray roleEnum = new JSONArray();
        for (String r : ROLES) roleEnum.put(r);
        reg.register(ToolSpec.builder("spawn_agent", "派生一个子智能体（Architect/Coder/Reviewer/Tester/Researcher）独立完成子任务并返回结果。适合调研、设计、审查、测试设计等可独立完成的工作。")
                        .category("Agent")
                        .readOnly(true)
                        .param("role", "string", "角色", roleEnum)
                        .param("task", "string", "交给子智能体的完整任务描述（包含必要上下文）")
                        .required("role", "task")
                        .build(),
                new ToolHandler() {
                    @Override
                    public String execute(JSONObject args, ToolContext tc) throws Exception {
                        String role = args.optString("role", "coder");
                        String task = args.optString("task", "");
                        return run(role, task, null, tc.cancel);
                    }
                }, 180_000L);
    }
}
