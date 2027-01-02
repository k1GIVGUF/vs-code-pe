package com.vscodemobile.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.vscodemobile.agent.AgentMode;
import com.vscodemobile.agent.CheckpointManager;
import com.vscodemobile.agent.LlmClient;
import com.vscodemobile.agent.McpClient;
import com.vscodemobile.agent.McpManager;
import com.vscodemobile.agent.MemoryStore;
import com.vscodemobile.agent.ModelProfiles;
import com.vscodemobile.agent.PermissionStore;
import com.vscodemobile.agent.SessionStore;
import com.vscodemobile.agent.SkillManager;
import com.vscodemobile.agent.SubAgentTools;
import com.vscodemobile.agent.ToolPackageManager;
import com.vscodemobile.agent.ToolRegistry;
import com.vscodemobile.agent.ToolSpec;
import com.vscodemobile.agent.WorkflowEngine;
import com.vscodemobile.reverse.ReverseUi;
import com.vscodemobile.util.Theme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Agent 管理界面（保留 PE 原生 Java View 风格，全部以 AlertDialog 呈现）：
 * 模式切换、模型档案、工具权限、记忆、计划、检查点、MCP、Skills、工具包、工作流、会话、预算、子智能体。
 */
public final class AgentPanels {
    private AgentPanels() {
    }

    private static Context ctx(AiStudioView v) {
        return v.act();
    }

    private static TextView text(AiStudioView v, String s) {
        TextView tv = ReverseUi.tv(ctx(v), s, -1643021, 11.5f, false);
        tv.setLineSpacing(0f, 1.35f);
        tv.setTextIsSelectable(true);
        tv.setPadding(Theme.dp(ctx(v), 10f), Theme.dp(ctx(v), 8f), Theme.dp(ctx(v), 10f), Theme.dp(ctx(v), 8f));
        return tv;
    }

    private static ScrollView scrollWrap(AiStudioView v, TextView tv) {
        ScrollView sv = new ScrollView(ctx(v));
        sv.setFillViewport(true);
        sv.addView(tv, new ViewGroup.LayoutParams(-1, -2));
        return sv;
    }

    static void showLongText(AiStudioView v, String title, String text) {
        TextView tv = text(v, text == null ? "" : text);
        new AlertDialog.Builder(ctx(v)).setTitle(title).setView(scrollWrap(v, tv)).setPositiveButton("关闭", null).show();
    }

    private static EditText edit(AiStudioView v, String value, boolean multi) {
        EditText e = new EditText(ctx(v));
        e.setText(value == null ? "" : value);
        e.setTextSize(12.5f);
        e.setTextColor(-1643021);
        e.setHintTextColor(-9537919);
        e.setBackgroundColor(-15920873);
        e.setPadding(Theme.dp(ctx(v), 9f), Theme.dp(ctx(v), 8f), Theme.dp(ctx(v), 9f), Theme.dp(ctx(v), 8f));
        e.setInputType(multi ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        if (multi) {
            e.setSingleLine(false);
            e.setMinLines(4);
            e.setMaxLines(12);
            e.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        }
        return e;
    }

    private static TextView label(AiStudioView v, String s) {
        TextView t = ReverseUi.tv(ctx(v), s, -7629666, 11f, false);
        t.setPadding(0, Theme.dp(ctx(v), 8f), 0, Theme.dp(ctx(v), 3f));
        return t;
    }

    private static String clipboardGet(AiStudioView v) {
        ClipboardManager cm = (ClipboardManager) ctx(v).getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) return "";
        ClipData cd = cm.getPrimaryClip();
        if (cd == null || cd.getItemCount() == 0) return "";
        CharSequence cs = cd.getItemAt(0).coerceToText(ctx(v));
        return cs == null ? "" : cs.toString();
    }

    private static void clipboardSet(AiStudioView v, String s) {
        ClipboardManager cm = (ClipboardManager) ctx(v).getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("vscodepe", s));
    }

    // ==================== 模式 ====================

    static void showModePicker(final AiStudioView v) {
        final AgentMode[] modes = AgentMode.values();
        String[] items = new String[modes.length];
        for (int i = 0; i < modes.length; i++) items[i] = modes[i].label + " — " + modes[i].desc;
        new AlertDialog.Builder(ctx(v))
                .setTitle("选择工作模式")
                .setSingleChoiceItems(items, v.agentMode.ordinal(), (d, w) -> {
                    v.setAgentMode(modes[w]);
                    d.dismiss();
                    v.uiToast("已切换到 " + modes[w].label + " 模式");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ==================== Agent 主菜单 ====================

    static void showAgentMenu(final AiStudioView v) {
        String[] items = {
                "模型档案与协议（多模型 / Key 池 / 回退）",
                "工具权限管理（Allow / Ask / Deny）",
                "记忆库（会话 / 项目 / 用户）",
                "任务计划（update_plan）",
                "检查点与一键回滚",
                "MCP 服务器管理",
                "Skills 技能管理",
                "工具包 .vcp 管理",
                "工作流（一键运行 / 导入）",
                "会话管理（列表 / 搜索 / 分支 / 导出）",
                "Token 预算与轮次设置",
                "语音输入（系统识别）",
                "附加图片（视觉模型）",
                "朗读最近一条回复",
                "重试上一轮",
                "派生角色子智能体…",
                "查看 Agent 运行统计",
                "自定义系统提示词…",
                "提示词模板（插入输入框）",
                "自动总结当前会话到项目记忆"
        };
        new AlertDialog.Builder(ctx(v)).setTitle("Agent（Operit 融合内核）").setItems(items, (d, w) -> {
            switch (w) {
                case 0: showModelProfiles(v); break;
                case 1: showPermissions(v); break;
                case 2: showMemory(v); break;
                case 3: showPlan(v); break;
                case 4: showCheckpoints(v); break;
                case 5: showMcp(v); break;
                case 6: showSkills(v); break;
                case 7: showToolPkgs(v); break;
                case 8: showWorkflows(v); break;
                case 9: showSessions(v); break;
                case 10: showBudget(v); break;
                case 11: v.startVoiceInput(); break;
                case 12: v.pickImage(); break;
                case 13: speakLast(v); break;
                case 14: retryLast(v); break;
                case 15: showSubAgent(v); break;
                case 16: showStats(v); break;
                case 17: editSystemPrompt(v); break;
                case 18: showPromptTemplates(v); break;
                case 19: summarizeSessionToMemory(v); break;
            }
        }).setNegativeButton("关闭", null).show();
    }

    private static void speakLast(AiStudioView v) {
        List<AiMessage> msgs = v.msgs();
        for (int i = msgs.size() - 1; i >= 0; i--) {
            AiMessage m = msgs.get(i);
            if ("assistant".equals(m.role) && m.content != null && !m.content.trim().isEmpty()) {
                v.speakText(m.content);
                return;
            }
        }
        v.uiToast("还没有可朗读的回复");
    }

    private static void retryLast(AiStudioView v) {
        if (v.isBusy()) {
            v.uiToast("AI 正在执行，请先停止");
            return;
        }
        List<AiMessage> msgs = v.msgs();
        int idx = -1;
        synchronized (msgs) {
            for (int i = msgs.size() - 1; i >= 0; i--) {
                if ("user".equals(msgs.get(i).role)) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                v.uiToast("没有可重试的用户消息");
                return;
            }
            while (msgs.size() > idx + 1) msgs.remove(msgs.size() - 1);
        }
        v.uiRebuild();
        v.uiSave();
        v.uiNote("正在重试上一轮请求…");
        v.uiStartRound();
    }

    private static void showStats(AiStudioView v) {
        StringBuilder sb = new StringBuilder();
        sb.append(v.agentStatsLine()).append("\n\n");
        sb.append("已注册工具：").append(v.tools.all().size()).append(" 个\n");
        sb.append("记忆条目：").append(v.memory.list(null).size()).append(" 条\n");
        sb.append("技能：").append(v.skills.list().size()).append(" 个\n");
        sb.append("MCP 服务器：").append(v.mcp.servers().size()).append(" 个\n");
        sb.append("工具包：").append(v.toolPkgs.list().size()).append(" 个\n");
        sb.append("工作流：").append(v.workflows.list().size()).append(" 个\n");
        sb.append("检查点：").append(v.checkpoints.list().size()).append(" 个\n");
        sb.append("模型档案：").append(v.profiles.list().size()).append(" 个（当前 ").append(v.profiles.activeName()).append("）\n");
        showLongText(v, "Agent 运行统计", sb.toString());
    }

    // ==================== 模型档案 ====================

    private static void showModelProfiles(final AiStudioView v) {
        final List<ModelProfiles.Profile> ps = v.profiles.list();
        List<String> items = new ArrayList<String>();
        items.add("＋ 新建模型档案");
        items.add("摘要/记忆模型：" + (v.profiles.summaryName().isEmpty() ? "跟随主档案" : v.profiles.summaryName()));
        items.add("视觉模型：" + (v.profiles.visionName().isEmpty() ? "跟随主档案" : v.profiles.visionName()));
        for (ModelProfiles.Profile p : ps) {
            items.add((p.name.equals(v.profiles.activeName()) ? "● " : "○ ") + p.name + "\n" + p.apiType + " · " + p.model + " · " + p.endpoint);
        }
        new AlertDialog.Builder(ctx(v)).setTitle("模型档案（当前 " + v.profiles.activeName() + "）")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) {
                        editProfile(v, null);
                    } else if (w == 1) {
                        pickRoleProfile(v, "summary");
                    } else if (w == 2) {
                        pickRoleProfile(v, "vision");
                    } else {
                        final ModelProfiles.Profile p = ps.get(w - 3);
                        String[] ops = {"设为当前聊天模型", "编辑档案", "删除档案", "设为摘要/记忆模型", "设为视觉模型"};
                        new AlertDialog.Builder(ctx(v)).setTitle(p.name).setItems(ops, (dd, ww) -> {
                            if (ww == 0) {
                                v.applyProfile(p);
                                v.uiToast("已切换模型：" + p.name + "（" + p.model + "）");
                            } else if (ww == 1) {
                                editProfile(v, p);
                            } else if (ww == 2) {
                                v.profiles.remove(p.name);
                                if (p.name.equals(v.profiles.activeName()) && !v.profiles.list().isEmpty()) v.applyProfile(v.profiles.active());
                                v.uiToast("已删除档案：" + p.name);
                            } else if (ww == 3) {
                                v.profiles.setSummaryName(p.name);
                                v.uiToast("摘要模型：" + p.name);
                            } else {
                                v.profiles.setVisionName(p.name);
                                v.uiToast("视觉模型：" + p.name);
                            }
                        }).setNegativeButton("取消", null).show();
                    }
                }).setNegativeButton("关闭", null).show();
    }

    private static void pickRoleProfile(final AiStudioView v, final String role) {
        final List<ModelProfiles.Profile> ps = v.profiles.list();
        String[] items = new String[ps.size() + 1];
        items[0] = "跟随主档案";
        for (int i = 0; i < ps.size(); i++) items[i + 1] = ps.get(i).name + "（" + ps.get(i).model + "）";
        new AlertDialog.Builder(ctx(v)).setTitle("summary".equals(role) ? "选择摘要/记忆模型" : "选择视觉模型")
                .setItems(items, (d, w) -> {
                    String name = w == 0 ? "" : ps.get(w - 1).name;
                    if ("summary".equals(role)) v.profiles.setSummaryName(name);
                    else v.profiles.setVisionName(name);
                    v.uiToast("已设置：" + (name.isEmpty() ? "跟随主档案" : name));
                }).setNegativeButton("取消", null).show();
    }

    private static void editProfile(final AiStudioView v, final ModelProfiles.Profile exist) {
        LinearLayout box = ReverseUi.vertical(ctx(v));
        int pad = Theme.dp(ctx(v), 16f);
        box.setPadding(pad, Theme.dp(ctx(v), 8f), pad, Theme.dp(ctx(v), 8f));
        box.addView(label(v, "档案名称"));
        EditText name = edit(v, exist == null ? "新档案" : exist.name, false);
        box.addView(name);
        box.addView(label(v, "协议类型（openai / anthropic / gemini）"));
        EditText type = edit(v, exist == null ? "openai" : exist.apiType, false);
        box.addView(type);
        box.addView(label(v, "接口地址（OpenAI 兼容可只填 Base URL，如 https://api.deepseek.com/v1 ；Ollama: http://127.0.0.1:11434/v1）"));
        EditText ep = edit(v, exist == null ? "https://api.openai.com/v1/chat/completions" : exist.endpoint, false);
        box.addView(ep);
        box.addView(label(v, "API Key 池（每行一个，失败自动轮换，可留空）"));
        EditText keys = edit(v, exist == null ? "" : exist.keys, true);
        box.addView(keys);
        box.addView(label(v, "模型名称"));
        EditText model = edit(v, exist == null ? "gpt-4o-mini" : exist.model, false);
        box.addView(model);
        box.addView(label(v, "额外请求头（可选，每行 Key: Value）"));
        EditText headers = edit(v, exist == null ? "" : exist.extraHeaders, true);
        box.addView(headers);
        ScrollView sv = new ScrollView(ctx(v));
        sv.addView(box, new ViewGroup.LayoutParams(-1, -2));
        new AlertDialog.Builder(ctx(v)).setTitle(exist == null ? "新建模型档案" : "编辑模型档案").setView(sv)
                .setPositiveButton("保存", (d, w) -> {
                    ModelProfiles.Profile p = new ModelProfiles.Profile();
                    p.name = name.getText().toString().trim();
                    if (p.name.isEmpty()) p.name = "档案" + System.currentTimeMillis() % 10000;
                    p.apiType = type.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (p.apiType.isEmpty()) p.apiType = "openai";
                    p.endpoint = ep.getText().toString().trim();
                    p.keys = keys.getText().toString().trim();
                    p.model = model.getText().toString().trim();
                    p.extraHeaders = headers.getText().toString().trim();
                    v.profiles.upsert(p);
                    if (exist == null && v.profiles.active() == p) v.applyProfile(p);
                    v.uiToast("已保存模型档案：" + p.name);
                    showModelProfiles(v);
                }).setNegativeButton("取消", null).show();
    }

    // ==================== 工具权限 ====================

    private static String permLabel(int lv) {
        return lv == PermissionStore.ALLOW ? "允许" : (lv == PermissionStore.DENY ? "拒绝" : "询问");
    }

    private static void showPermissions(final AiStudioView v) {
        final List<ToolSpec> all = v.tools.all();
        String[] items = new String[all.size()];
        for (int i = 0; i < all.size(); i++) {
            ToolSpec s = all.get(i);
            items[i] = s.name + "  [" + permLabel(v.perms.level(s.name)) + "]" + (s.readOnly ? "（只读）" : "") + "\n" + s.category + " · " + s.description;
        }
        new AlertDialog.Builder(ctx(v)).setTitle("工具权限（" + all.size() + " 个工具，默认询问）")
                .setItems(items, (d, w) -> {
                    final ToolSpec s = all.get(w);
                    final String[] opts = {"询问（每次确认）", "允许（永久）", "拒绝（禁用）"};
                    new AlertDialog.Builder(ctx(v)).setTitle("权限 · " + s.name)
                            .setSingleChoiceItems(opts, v.perms.level(s.name) == PermissionStore.ALLOW ? 1 : (v.perms.level(s.name) == PermissionStore.DENY ? 2 : 0), (dd, ww) -> {
                                v.perms.set(s.name, ww == 1 ? PermissionStore.ALLOW : (ww == 2 ? PermissionStore.DENY : PermissionStore.ASK));
                                dd.dismiss();
                                showPermissions(v);
                            }).setNegativeButton("取消", null).show();
                })
                .setNeutralButton("全部重置为询问", (d, w) -> {
                    v.perms.resetAll();
                    v.uiToast("已重置所有工具权限为询问");
                })
                .setNegativeButton("关闭", null).show();
    }

    // ==================== 记忆 ====================

    private static void showMemory(final AiStudioView v) {
        String[] items = {
                "用户记忆（偏好）", "项目记忆", "会话记忆", "添加记忆…", "搜索记忆…",
                "导出全部到剪贴板", "从剪贴板导入", "项目规则 AGENT.md（.vscodepe/AGENT.md）", "清空全部记忆"
        };
        new AlertDialog.Builder(ctx(v)).setTitle("记忆库（共 " + v.memory.list(null).size() + " 条）").setItems(items, (d, w) -> {
            switch (w) {
                case 0: manageMemoryScope(v, MemoryStore.USER); break;
                case 1: manageMemoryScope(v, MemoryStore.PROJECT); break;
                case 2: manageMemoryScope(v, MemoryStore.SESSION); break;
                case 3: addMemory(v); break;
                case 4: searchMemory(v); break;
                case 5:
                    clipboardSet(v, v.memory.exportJson());
                    v.uiToast("已复制全部记忆 JSON 到剪贴板");
                    break;
                case 6: {
                    int n = v.memory.importJson(clipboardGet(v));
                    v.uiToast(n > 0 ? "已导入 " + n + " 条记忆" : "剪贴板中没有可导入的记忆 JSON");
                    break;
                }
                case 7: editAgentRules(v); break;
                case 8:
                    new AlertDialog.Builder(ctx(v)).setTitle("清空全部记忆？").setMessage("会话 / 项目 / 用户三层记忆都会被删除，不可恢复。")
                            .setPositiveButton("清空", (dd, ww) -> {
                                v.memory.clear(null);
                                v.uiToast("已清空全部记忆");
                            }).setNegativeButton("取消", null).show();
                    break;
            }
        }).setNegativeButton("关闭", null).show();
    }

    private static void manageMemoryScope(final AiStudioView v, final String scope) {
        final List<MemoryStore.Item> list = v.memory.list(scope);
        String title = scope.equals(MemoryStore.USER) ? "用户记忆" : (scope.equals(MemoryStore.PROJECT) ? "项目记忆" : "会话记忆");
        if (list.isEmpty()) {
            showLongText(v, title, "暂无记忆。Agent 可以通过 memory_add 工具写入，也可以点「添加记忆」手动添加。");
            return;
        }
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            MemoryStore.Item it = list.get(i);
            String t = it.text.replace("\n", " ");
            items[i] = (t.length() > 80 ? t.substring(0, 80) + "…" : t);
        }
        new AlertDialog.Builder(ctx(v)).setTitle(title + "（" + list.size() + "）").setItems(items, (d, w) -> {
            final MemoryStore.Item it = list.get(w);
            final EditText et = edit(v, it.text, true);
            new AlertDialog.Builder(ctx(v)).setTitle("编辑记忆").setView(et)
                    .setPositiveButton("保存", (dd, ww) -> {
                        v.memory.update(it.id, et.getText().toString());
                        v.uiToast("已更新记忆");
                        manageMemoryScope(v, scope);
                    })
                    .setNeutralButton("删除", (dd, ww) -> {
                        v.memory.remove(it.id);
                        v.uiToast("已删除");
                        manageMemoryScope(v, scope);
                    })
                    .setNegativeButton("取消", null).show();
        }).setNegativeButton("关闭", null).show();
    }

    private static void addMemory(final AiStudioView v) {
        final String[] scopes = {MemoryStore.USER, MemoryStore.PROJECT, MemoryStore.SESSION};
        new AlertDialog.Builder(ctx(v)).setTitle("记忆层级").setItems(new String[]{"用户偏好（user）", "项目知识（project）", "会话记忆（session）"}, (d, w) -> {
            final EditText et = edit(v, "", true);
            new AlertDialog.Builder(ctx(v)).setTitle("添加记忆 · " + scopes[w]).setView(et)
                    .setPositiveButton("保存", (dd, ww) -> {
                        String t = et.getText().toString().trim();
                        if (t.isEmpty()) return;
                        v.memory.add(scopes[w], t, "");
                        v.uiToast("已添加记忆");
                    }).setNegativeButton("取消", null).show();
        }).setNegativeButton("取消", null).show();
    }

    private static void searchMemory(final AiStudioView v) {
        final EditText et = edit(v, "", false);
        new AlertDialog.Builder(ctx(v)).setTitle("搜索记忆").setView(et)
                .setPositiveButton("搜索", (d, w) -> {
                    List<MemoryStore.Item> res = v.memory.search(et.getText().toString(), 20);
                    StringBuilder sb = new StringBuilder();
                    if (res.isEmpty()) sb.append("没有找到匹配的记忆");
                    for (MemoryStore.Item it : res) sb.append("[").append(it.scope).append("] ").append(it.text).append("\n\n");
                    showLongText(v, "搜索结果", sb.toString());
                }).setNegativeButton("取消", null).show();
    }

    private static void editAgentRules(final AiStudioView v) {
        File f = new File(new File(v.ws().root(), ".vscodepe"), "AGENT.md");
        String cur = "";
        try {
            if (f.isFile()) cur = MemoryStore.readText(f);
        } catch (Exception ignored) {
        }
        final EditText et = edit(v, cur, true);
        new AlertDialog.Builder(ctx(v)).setTitle("项目规则 AGENT.md（保存到 .vscodepe/AGENT.md）").setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    try {
                        if (f.getParentFile() != null) f.getParentFile().mkdirs();
                        MemoryStore.writeText(f, et.getText().toString());
                        v.uiToast("已保存 AGENT.md，后续对话将自动加载");
                        v.uiNotify(".vscodepe/AGENT.md");
                    } catch (Exception e) {
                        v.uiToast("保存失败：" + e.getMessage());
                    }
                }).setNegativeButton("取消", null).show();
    }

    // ==================== 计划 ====================

    private static void showPlan(final AiStudioView v) {
        String plan = v.tools.planJson();
        if (plan == null || plan.trim().isEmpty()) {
            showLongText(v, "任务计划", "当前没有计划。\n\n在 Agent 模式下，模型会通过 update_plan 工具生成任务清单，这里会实时显示。");
            return;
        }
        StringBuilder sb = new StringBuilder();
        try {
            JSONArray arr = new JSONArray(plan);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String st = o.optString("status", "pending");
                String mark = "done".equals(st) ? "[x]" : ("running".equals(st) ? "[~]" : "[ ]");
                sb.append(i + 1).append(". ").append(mark).append(" ").append(o.optString("title", "")).append('\n');
            }
        } catch (Exception e) {
            sb.append(plan);
        }
        showLongText(v, "任务计划", sb.toString());
    }

    // ==================== 检查点 ====================

    private static void showCheckpoints(final AiStudioView v) {
        final List<CheckpointManager.Checkpoint> list = v.checkpoints.list();
        if (list.isEmpty()) {
            showLongText(v, "检查点", "还没有检查点。\n\nAgent 在修改文件前会自动把原文件保存为检查点，可从这里一键回滚。");
            return;
        }
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            CheckpointManager.Checkpoint cp = list.get(i);
            items[i] = (cp.label == null || cp.label.isEmpty() ? cp.id : cp.label) + "\n" + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date(cp.time)) + " · " + cp.files.size() + " 个文件";
        }
        new AlertDialog.Builder(ctx(v)).setTitle("检查点（点击回滚）").setItems(items, (d, w) -> {
            final CheckpointManager.Checkpoint cp = list.get(w);
            new AlertDialog.Builder(ctx(v)).setTitle("回滚到检查点？")
                    .setMessage("将恢复 " + cp.files.size() + " 个文件到该时刻，并删除之后新建的文件。")
                    .setPositiveButton("回滚", (dd, ww) -> {
                        String msg = v.checkpoints.restore(v.ws().root(), cp.id);
                        for (CheckpointManager.FileEntry e : cp.files) v.uiNotify(e.path);
                        v.uiRefresh();
                        v.uiNote(msg);
                        v.uiToast(msg);
                    }).setNegativeButton("取消", null).show();
        }).setNegativeButton("关闭", null).show();
    }

    // ==================== MCP ====================

    private static void showMcp(final AiStudioView v) {
        final List<McpClient.Server> servers = v.mcp.servers();
        List<String> items = new ArrayList<String>();
        items.add("＋ 添加 MCP 服务器（Streamable HTTP / SSE）");
        for (McpClient.Server s : servers) items.add((s.enabled ? "● " : "○ ") + s.name + "\n" + s.url);
        new AlertDialog.Builder(ctx(v)).setTitle("MCP 服务器（MCP 工具遵守工具权限审批）")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) {
                        addMcpServer(v);
                        return;
                    }
                    final McpClient.Server s = servers.get(w - 1);
                    String[] ops = {"测试连接", "刷新工具并注册", "启用 / 停用", "删除服务器"};
                    new AlertDialog.Builder(ctx(v)).setTitle(s.name).setItems(ops, (dd, ww) -> {
                        if (ww == 0) {
                            v.uiNote("正在测试 MCP 服务器 " + s.name + "…");
                            v.execSvc().execute(() -> {
                                String r = v.mcp.test(s);
                                v.appendAssistantResult("【MCP 测试：" + s.name + "】\n\n" + r);
                            });
                        } else if (ww == 1) {
                            v.uiNote("正在拉取 MCP 工具：" + s.name + "…");
                            final String[] err = new String[]{""};
                            v.execSvc().execute(() -> {
                                int n = -1;
                                try {
                                    n = v.mcp.refresh(v.tools, s);
                                } catch (Exception e) {
                                    err[0] = e.getMessage() == null ? e.toString() : e.getMessage();
                                }
                                final int count = n;
                                v.uiNote(count >= 0 ? "已注册 " + count + " 个 MCP 工具（" + s.name + "）" : "刷新 MCP 工具失败：" + err[0]);
                                v.uiToast(count >= 0 ? "已注册 " + count + " 个 MCP 工具" : "MCP 连接失败");
                            });
                        } else if (ww == 2) {
                            s.enabled = !s.enabled;
                            v.mcp.add(s);
                            if (s.enabled) {
                                v.execSvc().execute(() -> {
                                    try {
                                        v.mcp.refresh(v.tools, s);
                                    } catch (Exception ignored) {
                                    }
                                });
                            }
                            v.uiToast(s.enabled ? "已启用 " + s.name : "已停用 " + s.name);
                        } else {
                            v.mcp.remove(s.name);
                            v.uiToast("已删除 MCP 服务器：" + s.name);
                        }
                    }).setNegativeButton("取消", null).show();
                }).setNegativeButton("关闭", null).show();
    }

    private static void addMcpServer(final AiStudioView v) {
        LinearLayout box = ReverseUi.vertical(ctx(v));
        int pad = Theme.dp(ctx(v), 16f);
        box.setPadding(pad, Theme.dp(ctx(v), 8f), pad, Theme.dp(ctx(v), 8f));
        box.addView(label(v, "名称（英文/数字/下划线）"));
        final EditText name = edit(v, "", false);
        box.addView(name);
        box.addView(label(v, "MCP 端点 URL（Streamable HTTP / SSE）"));
        final EditText url = edit(v, "https://", false);
        box.addView(url);
        box.addView(label(v, "Bearer Token（可选）"));
        final EditText token = edit(v, "", false);
        box.addView(token);
        new AlertDialog.Builder(ctx(v)).setTitle("添加 MCP 服务器").setView(box)
                .setPositiveButton("保存并刷新工具", (d, w) -> {
                    final McpClient.Server s = new McpClient.Server();
                    s.name = name.getText().toString().trim();
                    s.url = url.getText().toString().trim();
                    s.token = token.getText().toString().trim();
                    if (s.name.isEmpty() || s.url.isEmpty()) {
                        v.uiToast("名称和 URL 不能为空");
                        return;
                    }
                    s.enabled = true;
                    v.mcp.add(s);
                    v.uiNote("已添加 MCP 服务器 " + s.name + "，正在拉取工具…");
                    if (v.isBusy()) {
                        v.uiToast("已保存，稍后可在列表中刷新工具");
                        return;
                    }
                    v.execSvc().execute(() -> {
                        int n;
                        try {
                            n = v.mcp.refresh(v.tools, s);
                        } catch (Exception e) {
                            final String err = e.getMessage() == null ? e.toString() : e.getMessage();
                            v.uiNote("MCP 连接失败：" + err);
                            v.uiToast("MCP 连接失败：" + err);
                            return;
                        }
                        v.uiNote("MCP 已连接：" + s.name + "，注册 " + n + " 个工具");
                        v.uiToast("MCP 已连接，注册 " + n + " 个工具");
                    });
                }).setNegativeButton("取消", null).show();
    }

    // ==================== Skills ====================

    private static void showSkills(final AiStudioView v) {
        final List<SkillManager.Skill> list = v.skills.list();
        List<String> items = new ArrayList<String>();
        items.add("＋ 从 URL 安装技能（zip 或 SKILL.md）");
        items.add("＋ 从 ZIP 文件路径安装");
        items.add("＋ 粘贴 SKILL.md 内容安装");
        for (SkillManager.Skill s : list) items.add((s.enabled ? "● " : "○ ") + s.name + "\n" + s.description);
        new AlertDialog.Builder(ctx(v)).setTitle("Skills（" + list.size() + " 个）")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) {
                        final EditText et = edit(v, "https://", false);
                        new AlertDialog.Builder(ctx(v)).setTitle("从 URL 安装技能").setView(et)
                                .setPositiveButton("安装", (dd, ww) -> {
                                    final String url = et.getText().toString().trim();
                                    if (url.isEmpty()) return;
                                    v.uiToast("正在下载技能…");
                                    v.execSvc().execute(() -> {
                                        final String msg = v.skills.installFromUrl(url);
                                        v.uiToast(msg);
                                        v.uiNote(msg);
                                    });
                                }).setNegativeButton("取消", null).show();
                    } else if (w == 1) {
                        final EditText et = edit(v, "", false);
                        new AlertDialog.Builder(ctx(v)).setTitle("ZIP 文件路径").setView(et)
                                .setPositiveButton("安装", (dd, ww) -> {
                                    String msg = v.skills.installFromZip(new File(et.getText().toString().trim()));
                                    v.uiToast(msg);
                                    v.uiNote(msg);
                                    showSkills(v);
                                }).setNegativeButton("取消", null).show();
                    } else if (w == 2) {
                        final EditText et = edit(v, "---\nname: 我的技能\ndescription: 说明\ntools: read_file,write_file\n---\n\n# 我的技能\n\n这里写技能说明…", true);
                        new AlertDialog.Builder(ctx(v)).setTitle("粘贴 SKILL.md").setView(et)
                                .setPositiveButton("安装", (dd, ww) -> {
                                    String msg = v.skills.installFromText(et.getText().toString());
                                    v.uiToast(msg);
                                    showSkills(v);
                                }).setNegativeButton("取消", null).show();
                    } else {
                        final SkillManager.Skill s = list.get(w - 3);
                        String[] ops = {"查看完整说明", s.enabled ? "停用" : "启用", "删除"};
                        new AlertDialog.Builder(ctx(v)).setTitle(s.name).setItems(ops, (dd, ww) -> {
                            if (ww == 0) showLongText(v, s.name, s.body == null ? "" : s.body);
                            else if (ww == 1) {
                                v.skills.setEnabled(s.name, !s.enabled);
                                v.uiToast(s.enabled ? "已停用" : "已启用");
                                showSkills(v);
                            } else {
                                v.skills.delete(s.name);
                                v.uiToast("已删除");
                                showSkills(v);
                            }
                        }).setNegativeButton("取消", null).show();
                    }
                }).setNegativeButton("关闭", null).show();
    }

    // ==================== 工具包 ====================

    private static void showToolPkgs(final AiStudioView v) {
        final List<ToolPackageManager.ToolPkg> list = v.toolPkgs.list();
        List<String> items = new ArrayList<String>();
        items.add("＋ 粘贴 .vcp JSON 安装");
        items.add("＋ 从文件路径安装 .vcp");
        for (ToolPackageManager.ToolPkg p : list) items.add((p.enabled ? "● " : "○ ") + p.name + "\n" + p.runtime + " · " + p.description);
        new AlertDialog.Builder(ctx(v)).setTitle("自定义工具包（.vcp，注册为 pkg_<name>）")
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    if (w == 0) {
                        final String sample = "{\n  \"name\": \"word_count\",\n  \"description\": \"统计输入文本的字数\",\n  \"runtime\": \"shell\",\n  \"entry\": \"echo -n '{{text}}' | wc -m\",\n  \"parameters\": {\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\",\"description\":\"要统计的文本\"}},\"required\":[\"text\"]}\n}";
                        final EditText et = edit(v, sample, true);
                        new AlertDialog.Builder(ctx(v)).setTitle("粘贴 .vcp JSON").setView(et)
                                .setPositiveButton("安装", (dd, ww) -> {
                                    try {
                                        String msg = v.toolPkgs.installFromText(et.getText().toString());
                                        v.toolPkgs.refreshInto(v.tools);
                                        v.uiToast(msg);
                                        v.uiNote(msg + "（已注册为 Agent 工具）");
                                        showToolPkgs(v);
                                    } catch (Exception e) {
                                        v.uiToast("安装失败：" + e.getMessage());
                                    }
                                }).setNegativeButton("取消", null).show();
                    } else if (w == 1) {
                        final EditText et = edit(v, "", false);
                        new AlertDialog.Builder(ctx(v)).setTitle(".vcp 文件路径").setView(et)
                                .setPositiveButton("安装", (dd, ww) -> {
                                    try {
                                        File f = new File(et.getText().toString().trim());
                                        String msg = v.toolPkgs.installFromText(MemoryStore.readText(f));
                                        v.toolPkgs.refreshInto(v.tools);
                                        v.uiToast(msg);
                                        showToolPkgs(v);
                                    } catch (Exception e) {
                                        v.uiToast("安装失败：" + e.getMessage());
                                    }
                                }).setNegativeButton("取消", null).show();
                    } else {
                        final ToolPackageManager.ToolPkg p = list.get(w - 2);
                        String[] ops = {"查看 .vcp JSON", "删除"};
                        new AlertDialog.Builder(ctx(v)).setTitle(p.name).setItems(ops, (dd, ww) -> {
                            if (ww == 0) {
                                try {
                                    showLongText(v, p.name, p.toJson().toString(2));
                                } catch (Exception e) {
                                    showLongText(v, p.name, "无法读取");
                                }
                            } else {
                                v.toolPkgs.remove(p.name);
                                v.toolPkgs.refreshInto(v.tools);
                                v.uiToast("已删除工具包");
                                showToolPkgs(v);
                            }
                        }).setNegativeButton("取消", null).show();
                    }
                }).setNegativeButton("关闭", null).show();
    }

    // ==================== 工作流 ====================

    private static void showWorkflows(final AiStudioView v) {
        final List<WorkflowEngine.Workflow> list = v.workflows.list();
        List<String> items = new ArrayList<String>();
        items.add("＋ 导入工作流 JSON");
        for (WorkflowEngine.Workflow wf : list) items.add(wf.name + "\n" + wf.description + "（" + wf.steps.length() + " 步）");
        new AlertDialog.Builder(ctx(v)).setTitle("工作流（一键运行）").setItems(items.toArray(new String[0]), (d, w) -> {
            if (w == 0) {
                final EditText et = edit(v, "{\n  \"name\": \"自定义工作流\",\n  \"description\": \"\",\n  \"steps\": [\n    {\"type\":\"tool\",\"name\":\"列出文件\",\"tool\":\"list_files\",\"args\":{}}\n  ]\n}", true);
                new AlertDialog.Builder(ctx(v)).setTitle("导入工作流 JSON").setView(et)
                        .setPositiveButton("保存", (dd, ww) -> {
                            try {
                                String msg = v.workflows.installFromText(et.getText().toString());
                                v.uiToast(msg);
                                showWorkflows(v);
                            } catch (Exception e) {
                                v.uiToast("导入失败：" + e.getMessage());
                            }
                        }).setNegativeButton("取消", null).show();
                return;
            }
            final WorkflowEngine.Workflow wf = list.get(w - 1);
            String[] ops = {"运行…", "查看 JSON", "删除"};
            new AlertDialog.Builder(ctx(v)).setTitle(wf.name).setItems(ops, (dd, ww) -> {
                if (ww == 0) {
                    runWorkflowDialog(v, wf);
                } else if (ww == 1) {
                    try {
                        showLongText(v, wf.name, wf.toJson().toString(2));
                    } catch (Exception ignored) {
                    }
                } else {
                    v.workflows.delete(wf);
                    v.uiToast("已删除工作流");
                    showWorkflows(v);
                }
            }).setNegativeButton("取消", null).show();
        }).setNegativeButton("关闭", null).show();
    }

    private static void runWorkflowDialog(final AiStudioView v, final WorkflowEngine.Workflow wf) {
        if (v.isBusy()) {
            v.uiToast("AI 正在执行，请先停止或稍候");
            return;
        }
        final EditText et = edit(v, "", false);
        et.setHint("输入变量 {{input}}（例如文件相对路径，可留空）");
        new AlertDialog.Builder(ctx(v)).setTitle("运行工作流：" + wf.name).setView(et)
                .setPositiveButton("运行", (d, w) -> {
                    final String inputVar = et.getText().toString().trim();
                    v.uiNote("▶ 运行工作流：" + wf.name);
                    v.execSvc().execute(new Runnable() {
                        @Override
                        public void run() {
                            final AiChatClient.CancelToken token = new AiChatClient.CancelToken();
                            final String log = v.workflows.run(wf, inputVar, new WorkflowEngine.Runner() {
                                @Override
                                public String runTool(String name, JSONObject args) throws Exception {
                                    return v.tools.execute(name, args.toString(), AgentMode.AGENT, v.ws(), token,
                                            v.memory, v.skills, v.subAgents, v.checkpoints, new ArrayList<AiWorkspace.Change>());
                                }

                                @Override
                                public String runLlm(String system, String prompt) throws Exception {
                                    List<AiMessage> msgs = new ArrayList<AiMessage>();
                                    msgs.add(AiMessage.system(system));
                                    msgs.add(AiMessage.user(prompt));
                                    AiChatClient.Result r = LlmClient.chatWithFailover(v.act(), v.cfg(), v.profiles, msgs, null, null, token);
                                    return r.message == null || r.message.content == null ? "" : r.message.content;
                                }

                                @Override
                                public boolean confirm(String message) {
                                    return askConfirm(v, "工作流确认", message);
                                }

                                @Override
                                public boolean cancelled() {
                                    return token.isCancelled();
                                }
                            });
                            v.appendAssistantResult("【工作流：" + wf.name + "】\n\n" + log);
                        }
                    });
                }).setNegativeButton("取消", null).show();
    }

    private static boolean askConfirm(final AiStudioView v, final String title, final String message) {
        final boolean[] ok = new boolean[]{false};
        final CountDownLatch latch = new CountDownLatch(1);
        v.uiPost(() -> {
            try {
                new AlertDialog.Builder(ctx(v)).setTitle(title).setMessage(message)
                        .setPositiveButton("继续", (d, w) -> {
                            ok[0] = true;
                            latch.countDown();
                        })
                        .setNegativeButton("取消", (d, w) -> {
                            ok[0] = false;
                            latch.countDown();
                        })
                        .setOnCancelListener(d -> {
                            ok[0] = false;
                            latch.countDown();
                        }).show();
            } catch (Exception e) {
                latch.countDown();
            }
        });
        try {
            latch.await(180, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok[0];
    }

    // ==================== 会话 ====================

    private static void showSessions(final AiStudioView v) {
        final List<SessionStore.Session> list = v.sessions.list();
        List<String> items = new ArrayList<String>();
        items.add("＋ 新建会话");
        items.add("搜索会话…");
        items.add("导出当前会话为 Markdown 到剪贴板");
        items.add("从剪贴板导入会话 JSON");
        for (SessionStore.Session s : list) {
            String flags = "";
            if (s.pinned) flags += " [置顶]";
            if (s.archived) flags += " [归档]";
            if (s.id.equals(v.sessionId)) flags += " [当前]";
            items.add(s.name + flags + "\n" + new java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new java.util.Date(s.updated)) + " · " + s.messages.size() + " 条");
        }
        new AlertDialog.Builder(ctx(v)).setTitle("会话管理").setItems(items.toArray(new String[0]), (d, w) -> {
            if (w == 0) {
                v.startNewSession();
            } else if (w == 1) {
                final EditText et = edit(v, "", false);
                new AlertDialog.Builder(ctx(v)).setTitle("搜索会话").setView(et).setPositiveButton("搜索", (dd, ww) -> {
                    List<SessionStore.Session> res = v.sessions.search(et.getText().toString());
                    StringBuilder sb = new StringBuilder();
                    if (res.isEmpty()) sb.append("没有匹配的会话");
                    for (SessionStore.Session s : res) sb.append("- ").append(s.name).append(" · ").append(s.messages.size()).append(" 条\n");
                    showLongText(v, "搜索结果", sb.toString());
                }).setNegativeButton("取消", null).show();
            } else if (w == 2) {
                SessionStore.Session cur = v.sessions.load(v.sessionId);
                if (cur == null) {
                    cur = new SessionStore.Session();
                    cur.id = v.sessionId;
                    cur.name = "当前会话";
                    synchronized (v.msgs()) {
                        cur.messages.addAll(v.msgs());
                    }
                }
                clipboardSet(v, v.sessions.exportMarkdown(cur));
                v.uiToast("已复制 Markdown 到剪贴板");
            } else if (w == 3) {
                try {
                    SessionStore.Session imp = SessionStore.Session.from(new JSONObject(clipboardGet(v)));
                    if (imp.messages.isEmpty()) {
                        v.uiToast("剪贴板中没有有效的会话 JSON");
                    } else {
                        imp.id = "";
                        imp.name = (imp.name == null || imp.name.isEmpty() ? "导入会话" : imp.name + "（导入）");
                        v.sessions.save(imp);
                        v.uiToast("已导入会话：" + imp.name + "（" + imp.messages.size() + " 条）");
                        showSessions(v);
                    }
                } catch (Exception e) {
                    v.uiToast("导入失败：剪贴板不是合法的会话 JSON");
                }
            } else {
                final SessionStore.Session s = list.get(w - 4);
                String[] ops = {"打开", "重命名…", s.pinned ? "取消置顶" : "置顶", s.archived ? "取消归档" : "归档", "创建分支", "导出 Markdown 到剪贴板", "导出 JSON 到剪贴板", "删除会话"};
                new AlertDialog.Builder(ctx(v)).setTitle(s.name).setItems(ops, (dd, ww) -> {
                    if (ww == 0) {
                        v.openSession(s);
                    } else if (ww == 1) {
                        final EditText et = edit(v, s.name, false);
                        new AlertDialog.Builder(ctx(v)).setTitle("重命名会话").setView(et).setPositiveButton("保存", (ddd, w3) -> {
                            s.name = et.getText().toString().trim();
                            if (s.name.isEmpty()) s.name = "新会话";
                            v.sessions.save(s);
                            v.uiToast("已重命名");
                            showSessions(v);
                        }).setNegativeButton("取消", null).show();
                    } else if (ww == 2) {
                        s.pinned = !s.pinned;
                        v.sessions.save(s);
                        showSessions(v);
                    } else if (ww == 3) {
                        s.archived = !s.archived;
                        v.sessions.save(s);
                        showSessions(v);
                    } else if (ww == 4) {
                        SessionStore.Session b = v.sessions.branch(s);
                        v.uiToast("已创建分支：" + (b == null ? "" : b.name));
                        showSessions(v);
                    } else if (ww == 5) {
                        clipboardSet(v, v.sessions.exportMarkdown(s));
                        v.uiToast("已复制 Markdown 到剪贴板");
                    } else if (ww == 6) {
                        clipboardSet(v, v.sessions.exportJson(s));
                        v.uiToast("已复制 JSON 到剪贴板");
                    } else {
                        v.sessions.delete(s.id);
                        v.uiToast("已删除会话");
                        showSessions(v);
                    }
                }).setNegativeButton("取消", null).show();
            }
        }).setNegativeButton("关闭", null).show();
    }

    // ==================== 预算 ====================

    private static void showBudget(final AiStudioView v) {
        SharedPreferences sp = ctx(v).getSharedPreferences("vscodepe_agent_state", 0);
        LinearLayout box = ReverseUi.vertical(ctx(v));
        int pad = Theme.dp(ctx(v), 16f);
        box.setPadding(pad, Theme.dp(ctx(v), 8f), pad, Theme.dp(ctx(v), 8f));
        box.addView(label(v, "单轮最大工具调用轮次（2–60）"));
        final EditText rounds = edit(v, String.valueOf(sp.getInt("max_rounds", 24)), false);
        rounds.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(rounds);
        box.addView(label(v, "Token 预算上限（2000–5000000，超出后停止继续调用工具）"));
        final EditText budget = edit(v, String.valueOf(sp.getInt("budget", 300000)), false);
        budget.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(budget);
        box.addView(label(v, "长对话自动摘要压缩"));
        final android.widget.CheckBox compact = new android.widget.CheckBox(ctx(v));
        compact.setText("开启（推荐）");
        compact.setChecked(sp.getBoolean("compact", true));
        box.addView(compact);
        new AlertDialog.Builder(ctx(v)).setTitle("Token 预算与轮次").setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    int r = 24, b = 300000;
                    try {
                        r = Integer.parseInt(rounds.getText().toString().trim());
                    } catch (Exception ignored) {
                    }
                    try {
                        b = Integer.parseInt(budget.getText().toString().trim());
                    } catch (Exception ignored) {
                    }
                    sp.edit().putInt("max_rounds", Math.max(2, Math.min(r, 60)))
                            .putInt("budget", Math.max(2000, Math.min(b, 5000000)))
                            .putBoolean("compact", compact.isChecked()).apply();
                    v.uiToast("已保存：轮次 " + Math.max(2, Math.min(r, 60)) + " · 预算 " + Math.max(2000, Math.min(b, 5000000)));
                }).setNegativeButton("取消", null).show();
    }

    // ==================== 子智能体 ====================

    private static void showSubAgent(final AiStudioView v) {
        final String[] roles = SubAgentTools.ROLES;
        String[] labels = new String[roles.length];
        for (int i = 0; i < roles.length; i++) labels[i] = roles[i] + "（" + SubAgentTools.roleTitle(roles[i]) + "）";
        new AlertDialog.Builder(ctx(v)).setTitle("选择子智能体角色").setItems(labels, (d, w) -> {
            final String role = roles[w];
            final EditText et = edit(v, "", true);
            et.setHint("描述交给该子智能体的任务（可包含代码片段、需求或问题）");
            new AlertDialog.Builder(ctx(v)).setTitle("子智能体 · " + SubAgentTools.roleTitle(role)).setView(et)
                    .setPositiveButton("运行", (dd, ww) -> {
                        final String task = et.getText().toString().trim();
                        if (task.isEmpty()) return;
                        if (v.isBusy()) {
                            v.uiToast("AI 正在执行，请稍候");
                            return;
                        }
                        final List<AiMessage> ctxMsgs = new ArrayList<AiMessage>();
                        synchronized (v.msgs()) {
                            ctxMsgs.addAll(v.msgs());
                        }
                        v.execSvc().execute(() -> {
                            String out = v.subAgents.run(role, task, ctxMsgs, null);
                            v.appendAssistantResult("【子智能体 · " + SubAgentTools.roleTitle(role) + "】\n\n" + out);
                        });
                    }).setNegativeButton("取消", null).show();
        }).setNegativeButton("取消", null).show();
    }

    // ==================== 系统提示词 / 提示词模板 / 自动总结 ====================

    private static void editSystemPrompt(final AiStudioView v) {
        SharedPreferences sp = ctx(v).getSharedPreferences("vscodepe_agent_state", 0);
        final EditText et = edit(v, sp.getString("system_prompt", ""), true);
        et.setHint("例如：始终用中文回答；修改代码前先给出计划；不要改动 vendor 目录…");
        new AlertDialog.Builder(ctx(v)).setTitle("自定义系统提示词（追加到所有模式）").setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    sp.edit().putString("system_prompt", et.getText().toString().trim()).apply();
                    v.uiToast("已保存自定义系统提示词");
                }).setNeutralButton("清空", (d, w) -> {
                    sp.edit().putString("system_prompt", "").apply();
                    v.uiToast("已清空自定义系统提示词");
                }).setNegativeButton("取消", null).show();
    }

    private static void showPromptTemplates(final AiStudioView v) {
        final String[][] tpl = {
                {"通用编码", "请阅读当前工作区，理解项目结构与约定，然后实现以下需求：\n\n"},
                {"修复报错", "运行/检查当前文件时出现以下错误，请定位根因并直接修复，修复后说明改动：\n\n"},
                {"重构", "请在不改变外部行为的前提下重构以下代码/文件，拆分过长函数、消除重复，并说明重构点：\n\n"},
                {"写测试", "请为当前文件编写单元测试，覆盖正常路径、边界条件与异常路径，并实际运行验证：\n\n"},
                {"代码审查", "请审查工作区当前改动（或指定文件），按严重程度列出正确性、安全、性能与可维护性问题：\n\n"},
                {"安全审计", "请对当前工作区做安全审计：检查输入校验、路径穿越、命令注入、硬编码密钥与不安全配置，输出问题清单与修复建议。\n\n"},
                {"生成文档", "请为当前工作区生成/更新 README.md：说明用途、目录结构、运行方式、配置项与注意事项。"},
                {"解释代码", "请解释当前打开文件的整体作用、关键数据结构与执行流程，用中文分点说明。\n\n"}
        };
        String[] names = new String[tpl.length];
        for (int i = 0; i < tpl.length; i++) names[i] = tpl[i][0];
        new AlertDialog.Builder(ctx(v)).setTitle("提示词模板").setItems(names, (d, w) -> {
            v.setInputText(tpl[w][1]);
            v.uiToast("已填入模板：" + tpl[w][0]);
        }).setNegativeButton("取消", null).show();
    }

    private static void summarizeSessionToMemory(final AiStudioView v) {
        if (v.isBusy()) {
            v.uiToast("AI 正在执行，请先停止或稍候");
            return;
        }
        final List<AiMessage> copy = new ArrayList<AiMessage>();
        synchronized (v.msgs()) {
            copy.addAll(v.msgs());
        }
        boolean hasUser = false;
        for (AiMessage m : copy) if ("user".equals(m.role)) hasUser = true;
        if (!hasUser) {
            v.uiToast("当前会话还没有内容可总结");
            return;
        }
        v.uiToast("正在总结当前会话到项目记忆…");
        v.execSvc().execute(() -> {
            StringBuilder tr = new StringBuilder();
            int start = Math.max(0, copy.size() - 40);
            for (int i = start; i < copy.size(); i++) {
                AiMessage m = copy.get(i);
                if ("system".equals(m.role)) continue;
                String c = m.content == null ? "" : m.content;
                if (c.length() > 800) c = c.substring(0, 800) + "…";
                if (c.trim().isEmpty()) continue;
                tr.append("[").append(m.role).append("] ").append(c).append('\n');
            }
            List<AiMessage> req = new ArrayList<AiMessage>();
            req.add(AiMessage.system("请把以下开发对话总结为 3-6 条可复用的项目记忆（中文，每条一句话，聚焦项目结构、约定、已修改的文件与待办）。每行一条，以 - 开头，不要解释。"));
            req.add(AiMessage.user(tr.toString()));
            try {
                AiChatClient.Result r = LlmClient.chatWithFailover(v.act(), v.cfg(), v.profiles, req, null, null, null);
                String out = r.message == null || r.message.content == null ? "" : r.message.content.trim();
                if (out.isEmpty()) {
                    v.uiToast("总结结果为空");
                    return;
                }
                int n = 0;
                for (String line : out.split("\n")) {
                    String l = line.trim();
                    if (l.isEmpty()) continue;
                    l = l.replaceAll("^[-*•]\\s*", "");
                    l = l.replaceAll("^\\d+[.、)]\\s*", "");
                    if (l.length() < 4) continue;
                    v.memory.add(MemoryStore.PROJECT, l, "auto-summary");
                    n++;
                }
                v.uiNote("已自动总结 " + n + " 条项目记忆：\n" + out);
                v.uiToast("已写入 " + n + " 条项目记忆");
            } catch (Exception e) {
                v.uiToast("总结失败：" + (e.getMessage() == null ? e.toString() : e.getMessage()));
            }
        });
    }
}
