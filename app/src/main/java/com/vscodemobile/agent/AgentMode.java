package com.vscodemobile.agent;

/**
 * Agent 工作模式（对应 Operit 的聊天/规划/执行模式划分）。
 * Ask：只读问答，不允许改文件；Plan：只输出计划，不改文件；Agent：自动规划并执行；Code：直接读写代码。
 */
public enum AgentMode {
    ASK("Ask", "只回答，不修改文件"),
    PLAN("Plan", "只输出计划，不修改文件"),
    AGENT("Agent", "自动规划并执行"),
    CODE("Code", "直接读写代码");

    public final String label;
    public final String desc;

    AgentMode(String label, String desc) {
        this.label = label;
        this.desc = desc;
    }

    /** 是否允许写文件/执行命令等有副作用的操作 */
    public boolean allowsWrite() {
        return this == AGENT || this == CODE;
    }

    /** 是否只允许只读工具 */
    public boolean readOnlyTools() {
        return this == ASK || this == PLAN;
    }

    /** 是否可以用工具（Plan 允许只读探索，便于制定计划；Ask 允许只读查询） */
    public boolean allowsTools() {
        return true;
    }

    /** 系统提示里追加的模式说明 */
    public String promptHint() {
        switch (this) {
            case ASK:
                return "当前工作模式：Ask（只读问答）。只使用只读工具了解信息，禁止修改任何文件或执行有副作用的命令；如果用户要求修改代码，说明需要切换到 Agent 或 Code 模式。";
            case PLAN:
                return "当前工作模式：Plan（规划）。你可以用只读工具调研项目，但禁止修改文件或执行有副作用的命令；最终输出一份编号的分步计划，等待用户确认后再执行。";
            case AGENT:
                return "当前工作模式：Agent（自动规划并执行）。先给出简短计划并用 update_plan 记录任务清单，然后循环调用工具完成修改，遇到错误自行修正，完成后总结改动了哪些文件与原因。";
            case CODE:
            default:
                return "当前工作模式：Code（直接读写代码）。直接使用工具读写、替换、编译、测试代码，少说多做，完成后简要说明改动。";
        }
    }

    public AgentMode next() {
        AgentMode[] v = values();
        return v[(ordinal() + 1) % v.length];
    }

    public static AgentMode fromName(String s) {
        if (s == null) return AGENT;
        for (AgentMode m : values()) if (m.name().equalsIgnoreCase(s.trim())) return m;
        return AGENT;
    }
}
