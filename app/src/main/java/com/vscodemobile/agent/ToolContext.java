package com.vscodemobile.agent;

import android.content.Context;

import com.vscodemobile.ai.AiChatClient;
import com.vscodemobile.ai.AiWorkspace;
import com.vscodemobile.core.ToolchainManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 工具执行上下文：提供工作区、取消令牌、变更收集与常用能力。 */
public final class ToolContext {
    public final Context app;
    public final AiWorkspace workspace;
    public final File root;
    public final List<AiWorkspace.Change> changes;
    public final AiChatClient.CancelToken cancel;
    public final MemoryStore memory;
    public final SkillManager skills;
    public final SubAgentTools subAgents;
    public final ToolRegistry registry;
    public final CheckpointManager checkpoints;

    public ToolContext(Context app, AiWorkspace workspace, List<AiWorkspace.Change> changes,
                       AiChatClient.CancelToken cancel, MemoryStore memory, SkillManager skills,
                       SubAgentTools subAgents, ToolRegistry registry, CheckpointManager checkpoints) {
        this.app = app;
        this.workspace = workspace;
        this.root = workspace == null ? null : workspace.root();
        this.changes = changes == null ? new ArrayList<AiWorkspace.Change>() : changes;
        this.cancel = cancel;
        this.memory = memory;
        this.skills = skills;
        this.subAgents = subAgents;
        this.registry = registry;
        this.checkpoints = checkpoints;
    }

    public boolean cancelled() {
        return cancel != null && cancel.isCancelled();
    }

    /** 执行一条 bash 命令（优先使用内置 proot 工具链）。 */
    public ToolchainManager.CmdResult bash(String command, long timeoutMs) {
        return ToolchainManager.runSync(app, command, root, timeoutMs);
    }

    /** 在改动文件前生成检查点。 */
    public void checkpointBefore(String relPath) {
        if (checkpoints != null && root != null) {
            try {
                checkpoints.capture(root, relPath);
            } catch (Exception ignored) {
            }
        }
    }

    public String relative(File f) {
        if (workspace != null) return workspace.relative(f);
        return f == null ? "" : f.getName();
    }
}
