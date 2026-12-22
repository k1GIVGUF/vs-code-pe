package com.vscodemobile.core;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 真实 Git 集成（调用内置工具链里的 git，全程离线）。
 * 负责读取仓库状态、分支、差异与提交历史；命令均在后台线程执行。
 */
public final class GitManager {

    public static class Change {
        public String status = ""; // 如 M / A / D / ?? / R
        public String path = "";
        public String origPath = "";
        public String detail = "";
    }

    public static class Status {
        public boolean isRepo = false;
        public String branch = "";
        public String message = "";
        public final List<Change> changes = new ArrayList<>();
    }

    private GitManager() {
    }

    private static String gitPrefix(File root) {
        return "git -c safe.directory='*' -c core.quotepath=false -C " + ToolchainManager.shq(root.getAbsolutePath()) + " ";
    }

    public static ToolchainManager.CmdResult run(Context c, File root, String args, long timeoutMs) {
        String cmd = gitPrefix(root) + args;
        return ToolchainManager.runSync(c, cmd, root, timeoutMs);
    }

    public static Status status(Context c, File root) {
        Status st = new Status();
        if (root == null || !root.isDirectory()) {
            st.message = "当前不是本地工作区";
            return st;
        }
        if (!new File(root, ".git").exists()) {
            st.message = "尚未初始化 Git 仓库";
            return st;
        }
        if (!ToolchainManager.isReady(c) && !ToolchainManager.awaitReady(c, 60_000)) {
            st.message = "内置 Git 工具链尚未就绪";
            return st;
        }
        st.isRepo = true;
        ToolchainManager.CmdResult br = run(c, root, "rev-parse --abbrev-ref HEAD 2>&1", 15_000);
        st.branch = br.output == null ? "" : br.output.trim();
        if (st.branch.isEmpty() || st.branch.contains("fatal")) st.branch = "HEAD";
        if (st.branch.length() > 40) st.branch = st.branch.substring(0, 40);
        ToolchainManager.CmdResult r = run(c, root, "status --porcelain=v1 2>&1", 25_000);
        if (!r.ok() && r.output.startsWith("fatal")) {
            st.message = r.output.trim();
            return st;
        }
        for (String line : r.output.split("\n")) {
            if (line.length() < 4) continue;
            String xy = line.substring(0, 2);
            String p = line.substring(3);
            Change ch = new Change();
            String code = xy.trim();
            if (code.isEmpty()) code = "?";
            if (code.equals("??")) {
                ch.status = "U";
                ch.detail = "未跟踪";
            } else if (code.contains("D")) {
                ch.status = "D";
                ch.detail = "已删除";
            } else if (code.contains("A")) {
                ch.status = "A";
                ch.detail = "新增";
            } else if (code.contains("R")) {
                ch.status = "R";
                ch.detail = "重命名";
            } else if (code.contains("C")) {
                ch.status = "C";
                ch.detail = "复制";
            } else if (code.contains("M")) {
                ch.status = "M";
                ch.detail = xy.startsWith("M") ? "已暂存修改" : "已修改";
            } else {
                ch.status = "M";
                ch.detail = "已更改";
            }
            if (p.startsWith("\"") && p.endsWith("\"") && p.length() >= 2) {
                p = p.substring(1, p.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
            }
            int arrow = p.indexOf(" -> ");
            if (arrow >= 0) {
                ch.origPath = p.substring(0, arrow);
                p = p.substring(arrow + 4);
            }
            ch.path = p;
            st.changes.add(ch);
            if (st.changes.size() >= 300) break;
        }
        return st;
    }

    public static String diffFile(Context c, File root, String relPath, boolean untracked) {
        if (root == null || relPath == null) return "";
        ToolchainManager.CmdResult r;
        if (untracked) {
            r = run(c, root, "diff --no-index -- /dev/null " + ToolchainManager.shq(relPath) + " 2>&1", 20_000);
        } else {
            r = run(c, root, "diff -- " + ToolchainManager.shq(relPath) + " 2>&1", 20_000);
            if (r.output.trim().isEmpty()) {
                r = run(c, root, "diff --cached -- " + ToolchainManager.shq(relPath) + " 2>&1", 20_000);
            }
        }
        return r.output;
    }
}
