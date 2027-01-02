package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.ai.AiChatClient;
import com.vscodemobile.ai.AiConfig;
import com.vscodemobile.ai.AiMessage;
import com.vscodemobile.ai.AiWorkspace;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Agent 内核（对应 Operit 的任务型多步 Agent 循环）：
 * 理解任务 → 规划 → 调用工具 → 读取结果 → 修正 → 继续 → 交付。
 * 支持流式输出、停止、重试（由宿主重新调用）、轮次与 Token 预算、上下文压缩、检查点、步骤回调。
 */
public final class AgentEngine {
    public static final class Options {
        public int maxRounds = 24;
        public int maxTotalTokens = 300000;
        public boolean compact = true;
        public int compactChars = 110000;
        public AgentMode mode = AgentMode.AGENT;
        public String systemPrompt = "";
    }

    public static final class Stats {
        public int rounds;
        public int promptTokens;
        public int completionTokens;
        public long elapsedMs;
        public boolean cancelled;
        public boolean budgetReached;
        public String lastError = "";
    }

    /** 所有回调在后台线程触发，UI 实现需自行切回主线程。 */
    public interface Listener {
        void onRoundStart(int round);

        void onDelta(String content);

        void onReasoning(String reasoning);

        void onAssistantFinal(AiMessage message, int round);

        void onToolStart(String name, String args);

        void onToolResult(String callId, String name, String args, String result, AiWorkspace.Change change);

        void onSystemNote(String text);

        void onError(String message);

        void onDone(Stats stats);
    }

    private final Context app;
    private final AiWorkspace ws;
    private final ToolRegistry tools;
    private final ModelProfiles profiles;
    private final MemoryStore memory;
    private final SkillManager skills;
    private final SubAgentTools subs;
    private final CheckpointManager checkpoints;

    public AgentEngine(Context c, AiWorkspace ws, ToolRegistry tools, ModelProfiles profiles,
                       MemoryStore memory, SkillManager skills, SubAgentTools subs, CheckpointManager checkpoints) {
        this.app = c.getApplicationContext();
        this.ws = ws;
        this.tools = tools;
        this.profiles = profiles;
        this.memory = memory;
        this.skills = skills;
        this.subs = subs;
        this.checkpoints = checkpoints;
    }

    /** 运行一个完整的 Agent 回合。messages 为共享会话消息（调用前应已追加本轮用户消息）。 */
    public Stats run(AiConfig cfg, Options opt, List<AiMessage> messages, Listener listener,
                     AiChatClient.CancelToken cancel) {
        Stats st = new Stats();
        long t0 = System.currentTimeMillis();
        if (opt == null) opt = new Options();
        final AgentMode mode = opt.mode == null ? AgentMode.AGENT : opt.mode;
        try {
            if (checkpoints != null && mode.allowsWrite()) checkpoints.begin("AI 任务");
            String lastUser = lastUserText(messages);
            for (int round = 0; round < Math.max(1, opt.maxRounds); round++) {
                if (cancel != null && cancel.isCancelled()) {
                    st.cancelled = true;
                    break;
                }
                st.rounds = round + 1;
                if (listener != null) listener.onRoundStart(round);
                if (opt.compact) {
                    try {
                        compactIfNeeded(cfg, messages, opt, listener, cancel);
                    } catch (Exception ignored) {
                    }
                }
                List<AiMessage> request = new ArrayList<AiMessage>();
                request.add(AiMessage.system(buildSystemPrompt(opt, mode, lastUser)));
                synchronized (messages) {
                    request.addAll(messages);
                }
                JSONArray defs = tools == null ? new JSONArray() : tools.definitions(mode);
                final Listener lf = listener;
                AiChatClient.Result res;
                try {
                    res = LlmClient.chatWithFailover(app, cfg, profiles, request, defs, new AiChatClient.StreamListener() {
                        @Override
                        public void onDelta(String contentDelta) {
                            if (lf != null) lf.onDelta(contentDelta);
                        }

                        @Override
                        public void onReasoningDelta(String reasoningDelta) {
                            if (lf != null) lf.onReasoning(reasoningDelta);
                        }

                        @Override
                        public void onToolName(String id, String name) {
                            if (lf != null) lf.onSystemNote("准备调用工具：" + name);
                        }
                    }, cancel);
                } catch (Exception e) {
                    if (cancel != null && cancel.isCancelled()) {
                        st.cancelled = true;
                        break;
                    }
                    st.lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                    if (lf != null) lf.onError(friendly(st.lastError));
                    break;
                }
                if (res == null || res.message == null) {
                    st.lastError = "模型没有返回内容";
                    if (lf != null) lf.onError(st.lastError);
                    break;
                }
                if (res.promptTokens > 0) st.promptTokens += res.promptTokens;
                if (res.completionTokens > 0) st.completionTokens += res.completionTokens;
                AiMessage assistant = res.message;
                if (assistant.role == null || assistant.role.isEmpty()) assistant.role = "assistant";
                if (assistant.content == null) assistant.content = "";
                synchronized (messages) {
                    messages.add(assistant);
                }
                if (lf != null) lf.onAssistantFinal(assistant, round);
                if (assistant.toolCalls == null || assistant.toolCalls.isEmpty()) break;

                if (opt.maxTotalTokens > 0 && (st.promptTokens + st.completionTokens) > opt.maxTotalTokens) {
                    st.budgetReached = true;
                    if (lf != null) lf.onSystemNote("已达到 Token 预算上限（" + opt.maxTotalTokens + "），已停止继续调用工具。可在「Agent」菜单调高预算。");
                    break;
                }
                for (AiMessage.ToolCall tc : assistant.toolCalls) {
                    if (cancel != null && cancel.isCancelled()) {
                        st.cancelled = true;
                        break;
                    }
                    if (lf != null) lf.onToolStart(tc.name, tc.arguments);
                    List<AiWorkspace.Change> made = new ArrayList<AiWorkspace.Change>();
                    String result = tools == null ? "错误：工具系统未初始化" :
                            tools.execute(tc.name, tc.arguments, mode, ws, cancel, memory, skills, subs, checkpoints, made);
                    AiWorkspace.Change change = made.isEmpty() ? null : made.get(made.size() - 1);
                    if (lf != null) lf.onToolResult(tc.id, tc.name, tc.arguments, result, change);
                    AiMessage tm = AiMessage.toolResult(tc.id, tc.name, result);
                    synchronized (messages) {
                        messages.add(tm);
                    }
                }
                if (st.cancelled) break;
                if (st.budgetReached) break;
                if (round + 1 >= opt.maxRounds) {
                    if (lf != null) lf.onSystemNote("已达到单轮最大工具调用次数（" + opt.maxRounds + "），已停止。可继续发送指令。");
                }
            }
        } catch (Exception e) {
            st.lastError = e.getMessage() == null ? e.toString() : e.getMessage();
            if (listener != null && !st.cancelled) listener.onError(friendly(st.lastError));
        } finally {
            st.elapsedMs = System.currentTimeMillis() - t0;
            if (listener != null) listener.onDone(st);
        }
        return st;
    }

    private String lastUserText(List<AiMessage> messages) {
        synchronized (messages) {
            for (int i = messages.size() - 1; i >= 0; i--) {
                AiMessage m = messages.get(i);
                if (m != null && "user".equals(m.role) && m.content != null) return m.content;
            }
        }
        return "";
    }

    /** 组装系统提示：基础提示 + 模式提示 + 记忆 + 项目规则 + 技能索引 + 工具清单。 */
    public String buildSystemPrompt(Options opt, AgentMode mode, String query) {
        StringBuilder sb = new StringBuilder();
        if (opt.systemPrompt != null && !opt.systemPrompt.isEmpty()) sb.append(opt.systemPrompt).append("\n");
        sb.append("\n").append(mode.promptHint()).append("\n");
        if (tools != null) {
            String names = tools.toolNames(mode);
            sb.append("当前可用工具：").append(names.isEmpty() ? "（无）" : names).append("\n");
            String plan = tools.planJson();
            if (plan != null && !plan.isEmpty()) {
                sb.append("当前任务计划（JSON）：").append(plan.length() > 2000 ? plan.substring(0, 2000) : plan).append("\n");
            }
        }
        if (memory != null) {
            try {
                String memCtx = memory.promptContext(ws == null ? null : ws.root(), query);
                if (memCtx != null && !memCtx.trim().isEmpty()) sb.append(memCtx).append("\n");
            } catch (Exception ignored) {
            }
        }
        if (skills != null) {
            try {
                String idx = skills.indexPrompt();
                if (idx != null && !idx.trim().isEmpty()) {
                    sb.append("\n【可用 Skills（需要时先调用 read_skill 读取完整说明）】\n").append(idx);
                }
            } catch (Exception ignored) {
            }
        }
        sb.append("\n工具使用规则：\n");
        sb.append("1. 先读后改：修改前先用 list_files / read_file / search_code 了解代码，不要凭空猜测。\n");
        sb.append("2. 路径使用工作区相对路径，不要访问工作区之外的路径。\n");
        sb.append("3. 工具被用户拒绝或超时返回错误时，停止该操作并向用户说明，不要反复重试同一被拒操作。\n");
        sb.append("4. 需要人工决策或存在破坏性操作时，先询问用户。\n");
        sb.append("5. 使用 web_search / web_fetch 得到的信息要在回答中附上来源链接。\n");
        sb.append("6. 完成后简要说明做了什么、改了哪些文件以及验证结果。\n");
        return sb.toString();
    }

    /** 长对话自动摘要压缩：把较早消息压缩为一条系统摘要，保留最近若干条。 */
    private void compactIfNeeded(AiConfig cfg, List<AiMessage> messages, Options opt, Listener l, AiChatClient.CancelToken cancel) throws Exception {
        int chars = 0;
        synchronized (messages) {
            for (AiMessage m : messages) {
                chars += (m.content == null ? 0 : m.content.length());
                if (m.toolCalls != null) for (AiMessage.ToolCall tc : m.toolCalls) chars += (tc.arguments == null ? 0 : tc.arguments.length());
            }
        }
        if (chars < Math.max(20000, opt.compactChars)) return;
        List<AiMessage> snapshot;
        synchronized (messages) {
            snapshot = new ArrayList<AiMessage>(messages);
        }
        if (snapshot.size() <= 8) return;
        int keepFrom = snapshot.size() - 6;
        StringBuilder transcript = new StringBuilder();
        for (int i = 0; i < keepFrom; i++) {
            AiMessage m = snapshot.get(i);
            String c = m.content == null ? "" : m.content;
            if (c.length() > 1500) c = c.substring(0, 1500) + "…";
            if (c.trim().isEmpty() && (m.toolCalls == null || m.toolCalls.isEmpty())) continue;
            transcript.append("[").append(m.role).append("] ").append(c);
            if (m.toolCalls != null && !m.toolCalls.isEmpty()) {
                transcript.append(" (tools: ");
                for (AiMessage.ToolCall tc : m.toolCalls) transcript.append(tc.name).append(' ');
                transcript.append(")");
            }
            transcript.append("\n");
        }
        if (transcript.length() < 2000) return; // 内容太少不值得压缩
        String toSummarize = transcript.length() > 40000 ? transcript.substring(transcript.length() - 40000) : transcript.toString();
        AiConfig sumCfg = summaryConfig(cfg);
        List<AiMessage> req = new ArrayList<AiMessage>();
        req.add(AiMessage.system("你是对话摘要助手。请把下面的历史对话压缩为结构化中文摘要，保留：用户目标、关键决策、已修改的文件与路径、重要工具结果、未完成事项。不要遗漏关键文件路径与错误信息。"));
        req.add(AiMessage.user(toSummarize));
        AiChatClient.Result r = LlmClient.chat(app, sumCfg, req, null, null, cancel);
        String summary = r.message == null ? "" : r.message.content;
        if (summary == null || summary.trim().isEmpty()) return;
        synchronized (messages) {
            if (messages.size() != snapshot.size()) return;
            List<AiMessage> tail = new ArrayList<AiMessage>(messages.subList(keepFrom, messages.size()));
            messages.clear();
            messages.add(AiMessage.system("【历史对话摘要（自动压缩）】\n" + summary));
            messages.addAll(tail);
        }
        if (l != null) l.onSystemNote("上下文过长，已自动压缩历史对话为摘要（保留最近 " + (snapshot.size() - keepFrom) + " 条）。");
    }

    private AiConfig summaryConfig(AiConfig base) {
        if (profiles != null) {
            String sn = profiles.summaryName();
            if (sn != null && !sn.isEmpty()) {
                ModelProfiles.Profile p = profiles.byName(sn);
                if (p != null && p.endpoint != null && !p.endpoint.trim().isEmpty()) {
                    AiConfig c = p.toConfig();
                    if (base != null) c.workspaceRoot = base.workspaceRoot;
                    return c;
                }
            }
        }
        return base;
    }

    public static String friendly(String msg) {
        String m = msg == null ? "" : msg;
        String low = m.toLowerCase();
        StringBuilder sb = new StringBuilder(m);
        if (low.contains("http 401") || low.contains("unauthorized") || low.contains("invalid api key")) {
            sb.append("\n\n建议：检查「Agent → 模型档案」里的 API Key 与协议类型是否正确。");
        } else if (low.contains("http 404")) {
            sb.append("\n\n建议：检查接口地址与模型名是否存在；OpenAI 兼容端点通常以 /v1/chat/completions 结尾。");
        } else if (low.contains("http 429")) {
            sb.append("\n\n建议：触发限流或额度限制，可稍后重试、轮换 Key 或添加备用模型档案。");
        } else if (low.contains("timeout") || low.contains("connect")) {
            sb.append("\n\n建议：检查网络与端点地址；Ollama / LM Studio 本地端点需确认服务已启动。");
        }
        return sb.toString();
    }
}
