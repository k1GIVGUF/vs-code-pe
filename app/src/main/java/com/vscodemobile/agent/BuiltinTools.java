package com.vscodemobile.agent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.VibrationEffect;
import android.os.Vibrator;

import com.vscodemobile.ai.AiWorkspace;
import com.vscodemobile.core.GitManager;
import com.vscodemobile.core.NativeCore;
import com.vscodemobile.core.ToolchainManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 内置工具集：文件、终端/构建、Git、网络、系统、Agent（计划/子智能体/记忆/技能）。
 * 实现参考 Operit 的工具分类，但全部基于 PE 的工作区与工具链重新实现。
 */
public final class BuiltinTools {
    private BuiltinTools() {
    }

    public static void registerAll(final ToolRegistry reg, final Context app, final MemoryStore memory, final SkillManager skills) {
        final Context ctx = app.getApplicationContext();

        // ---------------- 文件 ----------------
        reg.register(ToolSpec.builder("list_files", "列出工作区文件与目录（相对路径）。新建或修改前先用它了解项目结构。")
                .category("文件").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("path", "string", "可选，相对目录路径，默认 .")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                return tc.workspace.listFilesText(a.optString("path", "."));
            }
        });

        reg.register(ToolSpec.builder("read_file", "读取工作区内的文本文件。大文件可用 start_line / end_line 分段读取。")
                .category("文件").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("path", "string", "相对路径")
                .param("start_line", "integer", "可选起始行，1 开始")
                .param("end_line", "integer", "可选结束行")
                .required("path")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String p = a.optString("path", "");
                if (p.isEmpty()) return "错误：缺少 path 参数";
                int sl = a.optInt("start_line", 0);
                int el = a.optInt("end_line", 0);
                String r = (sl > 0 || el > 0) ? tc.workspace.readTextRange(p, sl, el) : tc.workspace.readText(p);
                if (r != null && r.length() > 80000) r = r.substring(0, 80000) + "\n…（已截断，共 " + r.length() + " 字符）";
                return r;
            }
        });

        reg.register(ToolSpec.builder("search_code", "在工作区文本文件中搜索关键词（不区分大小写），返回 文件:行号: 内容。")
                .category("文件").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("query", "string", "搜索词")
                .param("path", "string", "可选，限定目录或文件，默认 .")
                .required("query")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                return tc.workspace.searchText(a.optString("query", ""), a.optString("path", "."), 80);
            }
        });

        reg.register(ToolSpec.builder("write_file", "新建或用完整内容覆盖一个文本文件。修改已有文件优先用 replace_in_file。")
                .category("文件").risk(ToolSpec.RISK_ASK)
                .param("path", "string", "相对路径")
                .param("content", "string", "完整的新文件内容")
                .required("path", "content")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String p = a.optString("path", "");
                if (p.isEmpty()) return "错误：缺少 path 参数";
                tc.checkpointBefore(p);
                AiWorkspace.Change c = tc.workspace.writeText(p, a.optString("content", ""), "write_file");
                tc.changes.add(c);
                return "已写入 " + c.path + "（" + c.after.length() + " 字符，+" + c.added + " -" + c.removed + "），改动已实时显示在界面，用户可撤销。";
            }
        });

        reg.register(ToolSpec.builder("replace_in_file", "在已有文件中把 old_string 精确替换为 new_string。old_string 必须与原文完全一致并在文件中唯一。")
                .category("文件").risk(ToolSpec.RISK_ASK)
                .param("path", "string", "相对路径")
                .param("old_string", "string", "要替换的原文（含空白与换行）")
                .param("new_string", "string", "替换后的文本")
                .param("replace_all", "boolean", "可选，是否替换所有匹配，默认 false")
                .required("path", "old_string", "new_string")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String p = a.optString("path", "");
                if (p.isEmpty()) return "错误：缺少 path 参数";
                tc.checkpointBefore(p);
                AiWorkspace.Change c = tc.workspace.replaceInFile(p, a.optString("old_string", ""), a.optString("new_string", ""), a.optBoolean("replace_all", false), "replace_in_file");
                tc.changes.add(c);
                return "已替换 " + c.path + "（+" + c.added + " -" + c.removed + "），改动已实时显示在界面，用户可撤销。";
            }
        });

        reg.register(ToolSpec.builder("delete_path", "删除工作区内的文件或目录（不可恢复，请谨慎）。")
                .category("文件").risk(ToolSpec.RISK_DANGER)
                .param("path", "string", "要删除的相对路径")
                .required("path")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String p = a.optString("path", "");
                if (p.isEmpty()) return "错误：缺少 path 参数";
                File f = tc.workspace.resolve(p);
                if (f.equals(tc.workspace.root())) return "错误：不能删除工作区根目录";
                if (!f.exists()) return "错误：路径不存在 " + p;
                tc.checkpointBefore(p);
                int n = deleteRec(f);
                return "已删除 " + p + "（" + n + " 个文件/目录项）";
            }
        });

        reg.register(ToolSpec.builder("file_info", "查看文件/目录信息：大小、修改时间、行数、SHA-256（文件）。")
                .category("文件").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("path", "string", "相对路径")
                .required("path")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                File f = tc.workspace.resolve(a.optString("path", ""));
                if (!f.exists()) return "错误：路径不存在";
                StringBuilder sb = new StringBuilder();
                sb.append("路径：").append(tc.workspace.relative(f)).append('\n');
                sb.append("类型：").append(f.isDirectory() ? "目录" : "文件").append('\n');
                sb.append("大小：").append(f.isFile() ? (f.length() + " 字节") : "-").append('\n');
                sb.append("修改时间：").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date(f.lastModified()))).append('\n');
                if (f.isFile() && f.length() < 2_000_000) {
                    byte[] data = readBytes(f);
                    String s = new String(data, "UTF-8");
                    int lines = s.isEmpty() ? 0 : s.split("\n", -1).length;
                    sb.append("行数：").append(lines).append('\n');
                    sb.append("SHA-256：").append(sha256(data)).append('\n');
                }
                return sb.toString();
            }
        });

        reg.register(ToolSpec.builder("todo_scan", "扫描工作区文本中的 TODO / FIXME / HACK / XXX 并汇总。")
                .category("文件").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("path", "string", "可选限定目录，默认 .")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                return todoScan(tc.workspace, a.optString("path", "."));
            }
        });

        reg.register(ToolSpec.builder("zip_workspace", "把当前工作区打包为 ZIP 备份（保存在工作区内，排除 .git 与构建目录）。")
                .category("文件").risk(ToolSpec.RISK_ASK)
                .param("dest", "string", "可选，输出路径（相对），默认 backup/workspace-<时间>.zip")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String dest = a.optString("dest", "");
                if (dest.isEmpty()) dest = "backup/workspace-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new java.util.Date()) + ".zip";
                File out = tc.workspace.resolve(dest);
                File parent = out.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
                int n = zipDir(tc.workspace.root(), out, 0);
                return "已打包 " + n + " 个文件到 " + dest + "（" + out.length() + " 字节）";
            }
        });

        // ---------------- 终端 / 构建 ----------------
        reg.register(ToolSpec.builder("run_terminal", "在本地工作区执行 Shell 命令（优先使用内置 proot 工具链 bash），返回退出码与输出。")
                .category("终端").risk(ToolSpec.RISK_DANGER)
                .param("command", "string", "要执行的 Shell 命令")
                .param("timeout_sec", "integer", "可选超时秒数，默认 120，最大 600")
                .required("command")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String cmd = a.optString("command", "");
                if (cmd.trim().isEmpty()) return "错误：缺少 command";
                int sec = Math.max(5, Math.min(a.optInt("timeout_sec", 120), 600));
                ToolchainManager.CmdResult r = tc.bash(cmd, sec * 1000L);
                String out = r.output == null ? "" : r.output;
                if (out.length() > 40000) out = out.substring(0, 40000) + "\n…（输出已截断）";
                return "退出码：" + r.code + (r.timedOut ? "（超时）" : "") + "\n" + out;
            }
        }, 620_000L);

        reg.register(ToolSpec.builder("compile_run", "编译并运行工作区里的源文件（C/C++/Java/Kotlin/Python/JS/TS/Go/Rust/Ruby/PHP/Lua/Shell）。优先用内置工具链，缺失时回退内置轻量运行时。")
                .category("构建").risk(ToolSpec.RISK_ASK)
                .param("path", "string", "源文件相对路径")
                .required("path")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                return compileRun(tc, a.optString("path", ""));
            }
        }, 240_000L);

        // ---------------- Git ----------------
        reg.register(ToolSpec.builder("git_status", "查看 Git 仓库状态（分支与更改列表）。")
                .category("Git").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                GitManager.Status st = GitManager.status(ctx, tc.root);
                if (!st.isRepo) return st.message;
                StringBuilder sb = new StringBuilder("分支：").append(st.branch).append('\n');
                if (st.changes.isEmpty()) sb.append("工作区干净");
                for (GitManager.Change c : st.changes) sb.append(c.status).append(' ').append(c.path).append('\n');
                return sb.toString();
            }
        });

        reg.register(ToolSpec.builder("git_diff", "查看 Git 更改的 diff（可指定单个文件）。")
                .category("Git").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("path", "string", "可选，相对路径")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String p = a.optString("path", "");
                String out;
                if (!p.isEmpty()) {
                    File f = new File(tc.root, p);
                    boolean untracked = !new File(tc.root, ".git").exists();
                    out = GitManager.diffFile(ctx, tc.root, p, untracked && f.exists());
                } else {
                    out = GitManager.run(ctx, tc.root, "diff --stat 2>&1", 30_000).output;
                    if (out == null || out.trim().isEmpty()) out = GitManager.run(ctx, tc.root, "diff 2>&1", 30_000).output;
                }
                if (out != null && out.length() > 30000) out = out.substring(0, 30000) + "\n…（已截断）";
                return out == null ? "" : out;
            }
        });

        reg.register(ToolSpec.builder("git_commit", "把工作区所有更改提交到 Git（git add -A 后 commit）。")
                .category("Git").risk(ToolSpec.RISK_DANGER)
                .param("message", "string", "提交信息")
                .required("message")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String msg = a.optString("message", "").trim();
                if (msg.isEmpty()) return "错误：缺少提交信息";
                String safe = msg.replace("'", "'\\''");
                ToolchainManager.CmdResult r1 = GitManager.run(ctx, tc.root, "add -A 2>&1", 60_000);
                ToolchainManager.CmdResult r2 = GitManager.run(ctx, tc.root, "commit -m '" + safe + "' 2>&1", 60_000);
                return "add(" + r1.code + "): " + (r1.output == null ? "" : r1.output.trim()) + "\ncommit(" + r2.code + "): " + (r2.output == null ? "" : r2.output.trim());
            }
        });

        reg.register(ToolSpec.builder("git_log", "查看最近的 Git 提交历史。")
                .category("Git").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("n", "integer", "可选条数，默认 10")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                int n = Math.max(1, Math.min(a.optInt("n", 10), 50));
                ToolchainManager.CmdResult r = GitManager.run(ctx, tc.root, "log --oneline -n " + n + " 2>&1", 30_000);
                return r.output == null ? "" : r.output;
            }
        });

        // ---------------- 网络 ----------------
        reg.register(ToolSpec.builder("web_search", "联网搜索（DuckDuckGo，失败回退 Bing），返回标题、链接与摘要。回答时请注明来源链接。")
                .category("网络").readOnly(true).risk(ToolSpec.RISK_ASK)
                .param("query", "string", "搜索关键词")
                .param("count", "integer", "可选结果数量，默认 6，最大 10")
                .required("query")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                return WebTools.search(ctx, a.optString("query", ""), a.optInt("count", 6));
            }
        }, 60_000L);

        reg.register(ToolSpec.builder("web_fetch", "抓取网页并提取正文文本（带来源 URL）。")
                .category("网络").readOnly(true).risk(ToolSpec.RISK_ASK)
                .param("url", "string", "http/https 网址")
                .param("max_chars", "integer", "可选最大字符数，默认 12000")
                .required("url")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                return WebTools.fetch(ctx, a.optString("url", ""), a.optInt("max_chars", 12000));
            }
        }, 60_000L);

        // ---------------- 系统 ----------------
        reg.register(ToolSpec.builder("device_info", "获取设备与运行环境信息（型号、系统版本、ABI、屏幕、内存、存储）。")
                .category("系统").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                android.util.DisplayMetrics dm = tc.app.getResources().getDisplayMetrics();
                StringBuilder sb = new StringBuilder();
                sb.append("设备：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
                sb.append("Android：").append(Build.VERSION.RELEASE).append("（SDK ").append(Build.VERSION.SDK_INT).append("）\n");
                sb.append("ABI：").append(android.os.Build.SUPPORTED_ABIS[0]).append('\n');
                sb.append("屏幕：").append(dm.widthPixels).append("x").append(dm.heightPixels).append(" @").append(dm.densityDpi).append("dpi\n");
                try {
                    android.app.ActivityManager am = (android.app.ActivityManager) tc.app.getSystemService(Context.ACTIVITY_SERVICE);
                    android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                    if (am != null) {
                        am.getMemoryInfo(mi);
                        sb.append("内存：可用 ").append(mb(mi.availMem)).append(" / 总计 ").append(mb(mi.totalMem)).append('\n');
                    }
                } catch (Exception ignored) {
                }
                try {
                    File data = Environment.getDataDirectory();
                    StatFs sf = new StatFs(data.getPath());
                    sb.append("存储：可用 ").append(mb(sf.getAvailableBytes())).append(" / 总计 ").append(mb(sf.getTotalBytes())).append('\n');
                } catch (Exception ignored) {
                }
                sb.append("工具链：").append(ToolchainManager.isReady(tc.app) ? "已就绪" : "未就绪").append('\n');
                return sb.toString();
            }
        });

        reg.register(ToolSpec.builder("battery_info", "读取电池电量与充电状态。")
                .category("系统").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                BatteryManager bm = (BatteryManager) tc.app.getSystemService(Context.BATTERY_SERVICE);
                int pct = bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                Intent i = tc.app.registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                int status = i == null ? -1 : i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
                return "电量：" + pct + "%\n充电状态：" + (charging ? "充电中" : "未充电");
            }
        });

        reg.register(ToolSpec.builder("notify", "发送一条系统通知。")
                .category("系统").risk(ToolSpec.RISK_ASK)
                .param("title", "string", "标题")
                .param("text", "string", "正文")
                .required("title", "text")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String title = a.optString("title", "VS Code PE");
                String text = a.optString("text", "");
                NotificationManager nm = (NotificationManager) tc.app.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) return "错误：通知服务不可用";
                String ch = "agent_channel";
                if (Build.VERSION.SDK_INT >= 26) {
                    NotificationChannel channel = new NotificationChannel(ch, "Agent 通知", NotificationManager.IMPORTANCE_DEFAULT);
                    nm.createNotificationChannel(channel);
                }
                Intent launch = tc.app.getPackageManager().getLaunchIntentForPackage(tc.app.getPackageName());
                PendingIntent pi = null;
                if (launch != null) {
                    launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    pi = PendingIntent.getActivity(tc.app, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                }
                Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(tc.app, ch) : new Notification.Builder(tc.app);
                b.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(text).setAutoCancel(true);
                if (pi != null) b.setContentIntent(pi);
                nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
                return "已发送通知：" + title;
            }
        });

        reg.register(ToolSpec.builder("clipboard", "读取或写入系统剪贴板。")
                .category("系统").risk(ToolSpec.RISK_ASK)
                .param("action", "string", "get 或 set", new JSONArray().put("get").put("set"))
                .param("text", "string", "当 action=set 时要写入的文本")
                .required("action")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                ClipboardManager cm = (ClipboardManager) tc.app.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) return "错误：剪贴板不可用";
                String action = a.optString("action", "get");
                if ("set".equals(action)) {
                    cm.setPrimaryClip(ClipData.newPlainText("vscodepe", a.optString("text", "")));
                    return "已写入剪贴板";
                }
                if (!cm.hasPrimaryClip()) return "剪贴板为空";
                ClipData cd = cm.getPrimaryClip();
                if (cd == null || cd.getItemCount() == 0) return "剪贴板为空";
                CharSequence s = cd.getItemAt(0).coerceToText(tc.app);
                return s == null ? "" : s.toString();
            }
        });

        reg.register(ToolSpec.builder("share_text", "调用系统分享面板分享一段文本。")
                .category("系统").risk(ToolSpec.RISK_ASK)
                .param("text", "string", "要分享的文本")
                .required("text")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, a.optString("text", ""));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                tc.app.startActivity(Intent.createChooser(i, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return "已打开分享面板";
            }
        });

        reg.register(ToolSpec.builder("vibrate", "让设备振动指定毫秒（1–2000）。")
                .category("系统").risk(ToolSpec.RISK_ASK)
                .param("ms", "integer", "振动时长毫秒，默认 300")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                int ms = Math.max(1, Math.min(a.optInt("ms", 300), 2000));
                Vibrator v = (Vibrator) tc.app.getSystemService(Context.VIBRATOR_SERVICE);
                if (v == null) return "错误：振动服务不可用";
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(ms);
                return "已振动 " + ms + " ms";
            }
        });

        reg.register(ToolSpec.builder("open_app", "通过包名打开已安装应用，或传入 http(s) 链接用浏览器打开。")
                .category("系统").risk(ToolSpec.RISK_ASK)
                .param("target", "string", "应用包名或网址")
                .required("target")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String t = a.optString("target", "").trim();
                if (t.isEmpty()) return "错误：缺少 target";
                Intent i;
                if (t.startsWith("http://") || t.startsWith("https://")) {
                    i = new Intent(Intent.ACTION_VIEW, Uri.parse(t));
                } else {
                    i = tc.app.getPackageManager().getLaunchIntentForPackage(t);
                    if (i == null) return "错误：未找到应用 " + t;
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                tc.app.startActivity(i);
                return "已打开 " + t;
            }
        });

        // ---------------- Agent 工具 ----------------
        reg.register(ToolSpec.builder("update_plan", "更新当前任务计划清单（步骤与状态），供用户在 AI 面板实时查看。")
                .category("Agent").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("steps", "string", "任务清单，格式：[{\"title\":\"步骤\",\"status\":\"pending|running|done\"}] 或每行一条：- [ ] 步骤 / - [x] 步骤")
                .required("steps")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String raw = a.optString("steps", "");
                JSONArray normalized = normalizePlan(raw);
                reg.setPlan(normalized.toString());
                StringBuilder sb = new StringBuilder("已更新计划：\n");
                for (int i = 0; i < normalized.length(); i++) {
                    JSONObject s = normalized.optJSONObject(i);
                    if (s == null) continue;
                    String st = s.optString("status", "pending");
                    sb.append("- ").append("[done".equals(st) ? "x" : ("running".equals(st) ? "~" : " ")).append("] ").append(s.optString("title", "")).append('\n');
                }
                return sb.toString();
            }
        });

        reg.register(ToolSpec.builder("memory_add", "向记忆库写入一条长期记忆（user=用户偏好，project=项目知识，session=本次会话）。")
                .category("记忆").risk(ToolSpec.RISK_ASK)
                .param("scope", "string", "user / project / session", new JSONArray().put("user").put("project").put("session"))
                .param("content", "string", "记忆内容")
                .param("tags", "string", "可选标签，逗号分隔")
                .required("scope", "content")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                MemoryStore.Item it = memory.add(a.optString("scope", MemoryStore.PROJECT), a.optString("content", ""), a.optString("tags", ""));
                return "已写入记忆（" + it.scope + "）：" + it.text;
            }
        });

        reg.register(ToolSpec.builder("memory_search", "按关键词检索记忆库。")
                .category("记忆").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("query", "string", "关键词")
                .param("limit", "integer", "可选条数，默认 8")
                .required("query")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                List<MemoryStore.Item> list = memory.search(a.optString("query", ""), Math.max(1, Math.min(a.optInt("limit", 8), 30)));
                if (list.isEmpty()) return "没有找到相关记忆";
                StringBuilder sb = new StringBuilder();
                for (MemoryStore.Item it : list) sb.append("[").append(it.scope).append("] ").append(it.text).append('\n');
                return sb.toString();
            }
        });

        reg.register(ToolSpec.builder("memory_list", "列出指定层级的记忆。")
                .category("记忆").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("scope", "string", "user / project / session / all", new JSONArray().put("user").put("project").put("session").put("all"))
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                String scope = a.optString("scope", "all");
                List<MemoryStore.Item> list = "all".equals(scope) ? memory.list(null) : memory.list(scope);
                if (list.isEmpty()) return "记忆库为空";
                StringBuilder sb = new StringBuilder();
                for (MemoryStore.Item it : list) sb.append("[").append(it.scope).append("] ").append(it.text).append('\n');
                return sb.toString();
            }
        });

        reg.register(ToolSpec.builder("list_skills", "列出已安装的 Skills（编码/调试/重构/测试/安全审计等）。")
                .category("技能").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                List<SkillManager.Skill> all = skills.list();
                if (all.isEmpty()) return "尚未安装技能";
                StringBuilder sb = new StringBuilder();
                for (SkillManager.Skill s : all) {
                    sb.append(s.enabled ? "[启用] " : "[停用] ").append(s.name).append("：").append(s.description).append('\n');
                }
                return sb.toString();
            }
        });

        reg.register(ToolSpec.builder("read_skill", "读取指定技能的完整说明（渐进式加载：先 list_skills，再按需读取）。")
                .category("技能").readOnly(true).risk(ToolSpec.RISK_SAFE)
                .param("name", "string", "技能名称")
                .required("name")
                .build(), new ToolHandler() {
            @Override
            public String execute(JSONObject a, ToolContext tc) throws Exception {
                SkillManager.Skill s = skills.find(a.optString("name", ""));
                if (s == null) return "错误：未找到技能，可先调用 list_skills";
                return "# " + s.name + "\n" + s.description + "\n\n" + s.body;
            }
        });
    }

    // ==================== 辅助实现 ====================

    private static JSONArray normalizePlan(String raw) {
        JSONArray out = new JSONArray();
        if (raw == null) return out;
        String t = raw.trim();
        if (t.startsWith("[")) {
            try {
                JSONArray arr = new JSONArray(t);
                for (int i = 0; i < arr.length(); i++) {
                    Object o = arr.opt(i);
                    if (o instanceof JSONObject) {
                        JSONObject s = (JSONObject) o;
                        int idx = s.optInt("index", i + 1);
                        s.put("index", idx);
                        JSONObject n = new JSONObject();
                        n.put("title", s.optString("title", s.optString("step", s.optString("name", "步骤 " + (i + 1)))));
                        n.put("status", normalizeStatus(s.optString("status", "pending")));
                        out.put(n);
                    } else {
                        JSONObject n = new JSONObject();
                        n.put("title", String.valueOf(o));
                        n.put("status", "pending");
                        out.put(n);
                    }
                }
                return out;
            } catch (Exception ignored) {
            }
        }
        for (String line : t.split("\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            String status = "pending";
            if (l.contains("[x]") || l.contains("[X]") || l.contains("✅")) status = "done";
            else if (l.contains("[~]") || l.contains("进行中")) status = "running";
            l = l.replaceAll("^[-*•]\\s*", "").replaceAll("^\\[[ xX~]?]\\s*", "").replace("\\n", " ");
            if (l.isEmpty()) continue;
            JSONObject n = new JSONObject();
            try {
                n.put("title", l);
                n.put("status", status);
            } catch (Exception ignored) {
            }
            out.put(n);
        }
        return out;
    }

    private static String normalizeStatus(String s) {
        if (s == null) return "pending";
        String l = s.toLowerCase(Locale.ROOT);
        if (l.contains("done") || l.contains("complete") || l.contains("完成")) return "done";
        if (l.contains("run") || l.contains("doing") || l.contains("进行")) return "running";
        return "pending";
    }

    private static String compileRun(ToolContext tc, String rel) {
        if (rel == null || rel.trim().isEmpty()) return "错误：缺少 path";
        try {
            File f = tc.workspace.resolve(rel);
            if (!f.isFile()) return "错误：文件不存在 " + rel;
            String name = f.getName();
            String lower = name.toLowerCase(Locale.ROOT);
            String relQuoted = ToolchainManager.shq(rel);
            String dir = new File(rel).getParent();
            String prefix = (dir != null && !dir.isEmpty() ? "cd " + ToolchainManager.shq(dir) + " && " : "");
            String base = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
            String baseQ = ToolchainManager.shq(name);
            String cmd = null;
            if (lower.endsWith(".c")) cmd = "clang -O2 -o " + baseQ + ".out " + baseQ + " && ./" + baseQ + ".out";
            else if (lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".cxx")) cmd = "clang++ -O2 -std=c++17 -o " + baseQ + ".out " + baseQ + " && ./" + baseQ + ".out";
            else if (lower.endsWith(".java")) {
                String cls = base.replaceAll("[^A-Za-z0-9_$]", "_");
                cmd = "javac " + baseQ + " && java -cp . " + ToolchainManager.shq(cls);
            } else if (lower.endsWith(".kt")) cmd = "kotlinc " + baseQ + " -include-runtime -d " + ToolchainManager.shq(base + ".jar") + " && java -jar " + ToolchainManager.shq(base + ".jar");
            else if (lower.endsWith(".py")) cmd = "python3 " + baseQ;
            else if (lower.endsWith(".js") || lower.endsWith(".mjs")) cmd = "node " + baseQ;
            else if (lower.endsWith(".ts")) cmd = "node --experimental-strip-types " + baseQ;
            else if (lower.endsWith(".go")) cmd = "go run " + baseQ;
            else if (lower.endsWith(".rs")) cmd = "rustc " + baseQ + " -o " + ToolchainManager.shq(base + ".out") + " && ./" + baseQ + ".out";
            else if (lower.endsWith(".rb")) cmd = "ruby " + baseQ;
            else if (lower.endsWith(".php")) cmd = "php " + baseQ;
            else if (lower.endsWith(".lua")) cmd = "lua " + baseQ;
            else if (lower.endsWith(".sh")) cmd = "bash " + baseQ;
            else if (lower.endsWith(".sql")) {
                ToolchainManager.CmdResult r = tc.bash("sqlite3 :memory: < " + baseQ, 60_000L);
                return "退出码：" + r.code + "\n" + safe(r.output);
            } else return "错误：不支持的源文件类型 " + name;

            boolean ready = false;
            try {
                ready = ToolchainManager.isReady(tc.app);
            } catch (Exception ignored) {
            }
            if (ready) {
                ToolchainManager.CmdResult r = tc.bash(prefix + cmd, 180_000L);
                String out = safe(r.output);
                if (out.length() > 30000) out = out.substring(0, 30000) + "\n…（输出已截断）";
                return "命令：" + cmd + "\n退出码：" + r.code + (r.timedOut ? "（超时）" : "") + "\n" + out;
            }
            // 回退：内置轻量运行时（仅支持 python / javascript / c / cpp / java）
            String lang = null;
            if (lower.endsWith(".py")) lang = "python";
            else if (lower.endsWith(".js")) lang = "javascript";
            else if (lower.endsWith(".c")) lang = "c";
            else if (lower.endsWith(".cpp") || lower.endsWith(".cc")) lang = "cpp";
            else if (lower.endsWith(".java")) lang = "java";
            if (lang == null) return "内置工具链尚未就绪，且该语言没有内置轻量运行时（" + name + "）。请先在设置中下载离线工具链。";
            String src = tc.workspace.readText(rel);
            String json = NativeCore.runSource(src, lang, "");
            try {
                JSONObject o = new JSONObject(json);
                StringBuilder sb = new StringBuilder("内置运行时（" + o.optString("engine", lang) + "）\n");
                sb.append(o.optBoolean("ok", false) ? "执行成功\n" : "执行失败\n");
                sb.append(safe(o.optString("output", "")));
                JSONArray errs = o.optJSONArray("errors");
                if (errs != null) {
                    for (int i = 0; i < errs.length(); i++) {
                        JSONObject e = errs.optJSONObject(i);
                        if (e != null) sb.append("\n第 ").append(e.optInt("line", 1)).append(" 行：").append(e.optString("msg", ""));
                    }
                }
                return sb.toString();
            } catch (Exception e) {
                return "内置运行时输出：" + safe(json);
            }
        } catch (Exception e) {
            return "错误：" + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static String todoScan(AiWorkspace ws, String path) {
        List<AiWorkspace.FileItem> items = ws.listFiles(600);
        StringBuilder sb = new StringBuilder();
        int count = 0;
        String filter = path == null ? "" : path.trim();
        if (filter.equals(".")) filter = "";
        for (AiWorkspace.FileItem it : items) {
            if (it.dir) continue;
            if (!filter.isEmpty() && !it.path.startsWith(filter)) continue;
            String lower = it.path.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".so") || lower.endsWith(".jar")) continue;
            try {
                String text = ws.readText(it.path);
                String[] lines = text.split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    String l = lines[i];
                    String u = l.toUpperCase(Locale.ROOT);
                    if (u.contains("TODO") || u.contains("FIXME") || u.contains("HACK") || u.contains("XXX")) {
                        count++;
                        String s = l.trim();
                        if (s.length() > 140) s = s.substring(0, 140) + "…";
                        sb.append(it.path).append(':').append(i + 1).append(": ").append(s).append('\n');
                        if (count >= 200) break;
                    }
                }
            } catch (Exception ignored) {
            }
            if (count >= 200) break;
        }
        return count == 0 ? "未发现 TODO / FIXME" : sb.toString();
    }

    private static int zipDir(File dir, File out, int depth) throws IOException {
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
        int[] n = new int[]{0};
        zipWalk(dir, dir, out, zos, n, 0);
        zos.close();
        return n[0];
    }

    private static void zipWalk(File root, File dir, File out, ZipOutputStream zos, int[] n, int depth) throws IOException {
        if (depth > 8 || n[0] >= 4000) return;
        File[] cs = dir.listFiles();
        if (cs == null) return;
        for (File f : cs) {
            if (n[0] >= 4000) return;
            String name = f.getName();
            if (f.isDirectory()) {
                if (name.equals(".git") || name.equals("build") || name.equals(".gradle") || name.equals("node_modules") || name.equals(".cxx")) continue;
                zipWalk(root, f, out, zos, n, depth + 1);
            } else {
                if (f.equals(out)) continue;
                if (f.length() > 8 * 1024 * 1024) continue;
                String rel = root.toURI().relativize(f.toURI()).getPath();
                if (rel.startsWith("/")) rel = rel.substring(1);
                byte[] data = readBytes(f);
                ZipEntry e = new ZipEntry(rel);
                zos.putNextEntry(e);
                zos.write(data);
                zos.closeEntry();
                n[0]++;
            }
        }
    }

    private static int deleteRec(File f) {
        int n = 0;
        if (f.isDirectory()) {
            File[] cs = f.listFiles();
            if (cs != null) for (File c : cs) n += deleteRec(c);
        }
        if (f.delete()) n++;
        return n;
    }

    private static byte[] readBytes(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int k;
            while ((k = in.read(buf)) > 0) bos.write(buf, 0, k);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String mb(long bytes) {
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }
}
