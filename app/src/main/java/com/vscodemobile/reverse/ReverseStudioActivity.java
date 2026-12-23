package com.vscodemobile.reverse;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.Prefs;
import com.vscodemobile.util.Theme;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** APK 逆向工作室：APK 反编译管理器 + APK 编辑器入口 */
public class ReverseStudioActivity extends Activity {
    private static final int REQ_IMPORT = 1001;
    private static final int REQ_COMPARE = 1002;
    private static final int REQ_EXPORT = 1003;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService exec;
    private File projectsRoot;
    private ApkProject project;
    private boolean busy;

    private TextView projectTitle;
    private TextView projectMeta;
    private TextView statusView;
    private TextView logView;
    private File exportSource;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Theme.setUiScale(new Prefs(this).uiScale());
        } catch (Throwable ignored) {
        }
        exec = Executors.newSingleThreadExecutor();
        projectsRoot = new File(getFilesDir(), "reverse/projects");
        projectsRoot.mkdirs();
        setContentView(buildUi());
        loadLatestProject();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (project != null) updateProjectCard();
    }

    @Override
    protected void onDestroy() {
        if (exec != null) exec.shutdownNow();
        super.onDestroy();
    }

    // ================================================================ 界面构建

    private View buildUi() {
        LinearLayout root = ReverseUi.vertical(this);
        root.setBackgroundColor(Theme.BG_EDITOR);
        root.addView(ReverseUi.topBar(this, "APK 逆向工作室",
                "纯 Java 引擎 · 离线项目 · 仅用于自有/授权应用", this::finish, "帮助", this::showHelp),
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Theme.dp(this, 52)));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Theme.BG_EDITOR);
        sv.setFillViewport(true);
        LinearLayout content = ReverseUi.vertical(this);
        content.setPadding(Theme.dp(this, 12), Theme.dp(this, 10), Theme.dp(this, 12), Theme.dp(this, 28));

        // 顶部说明与导入
        LinearLayout hero = ReverseUi.card(this);
        TextView hTitle = ReverseUi.tv(this, "APK 反编译管理器 + APK 编辑器", Theme.FG_BRIGHT, 14.5f, false);
        hTitle.setTypeface(Typeface.DEFAULT_BOLD);
        hero.addView(hTitle);
        TextView hSub = ReverseUi.tv(this,
                "AXML 精准回编 · Dex/Smali 解析 · 资源表 · 逆向雷达 · 双包对比 · 条目覆盖 · V1 重签名",
                Theme.FG_DIM, 10.5f, false);
        hSub.setPadding(0, Theme.dp(this, 4), 0, Theme.dp(this, 10));
        hero.addView(hSub);

        LinearLayout importRow = ReverseUi.horizontal(this);
        Button imp = ReverseUi.btn(this, "导入 APK 文件", true);
        Button apps = ReverseUi.btn(this, "已安装应用", false);
        Button refresh = ReverseUi.btn(this, "刷新项目", false);
        imp.setOnClickListener(v -> pickApk(REQ_IMPORT));
        apps.setOnClickListener(v -> showInstalledApps());
        refresh.setOnClickListener(v -> loadLatestProject());
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, Theme.dp(this, 42), 1f);
        ilp.rightMargin = Theme.dp(this, 4);
        importRow.addView(imp, ilp);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, Theme.dp(this, 42), 1f);
        alp.rightMargin = Theme.dp(this, 4);
        importRow.addView(apps, alp);
        importRow.addView(refresh, new LinearLayout.LayoutParams(0, Theme.dp(this, 42), 1f));
        hero.addView(importRow);

        TextView disclaimer = ReverseUi.tv(this,
                "免责声明：本工作室仅用于学习研究、自有应用调试与已获授权的安全审计。请勿用于未授权逆向、破解、篡改或分发他人应用；使用本工具产生的一切责任由使用者自行承担。",
                0xFFCCA700, 9.8f, false);
        disclaimer.setPadding(0, Theme.dp(this, 8), 0, 0);
        hero.addView(disclaimer);
        content.addView(hero);

        content.addView(ReverseUi.spacer(this, 10));

        // 当前项目卡片
        LinearLayout pc = ReverseUi.card(this);
        pc.setClickable(true);
        pc.setOnClickListener(v -> showProjectPicker());
        projectTitle = ReverseUi.tv(this, "尚未选择项目", Theme.FG_BRIGHT, 13f, false);
        projectTitle.setTypeface(Typeface.DEFAULT_BOLD);
        projectTitle.setSingleLine(true);
        projectTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        pc.addView(projectTitle);
        projectMeta = ReverseUi.tv(this, "点击导入 APK，或从已安装应用中选择一个 APK 开始", Theme.FG_DIM, 10.5f, false);
        projectMeta.setPadding(0, Theme.dp(this, 4), 0, 0);
        pc.addView(projectMeta);
        TextView tip = ReverseUi.tv(this, "点击卡片切换历史项目", Theme.ACCENT_LIGHT, 10f, false);
        tip.setPadding(0, Theme.dp(this, 6), 0, 0);
        pc.addView(tip);
        content.addView(pc);

        content.addView(ReverseUi.spacer(this, 12));

        TextView toolTitle = ReverseUi.tv(this, "工具", Theme.FG_DIM, 11.5f, false);
        toolTitle.setTypeface(Typeface.DEFAULT_BOLD);
        toolTitle.setLetterSpacing(0.06f);
        content.addView(toolTitle);

        LinearLayout grid = ReverseUi.vertical(this);
        addGridRow(grid,
                new String[]{"解剖报告", "逆向雷达"},
                new Runnable[]{this::actionReport, this::actionRadar}, false);
        addGridRow(grid,
                new String[]{"Manifest 编辑器", "Smali 反编译"},
                new Runnable[]{this::actionManifest, this::actionDecompile}, false);
        addGridRow(grid,
                new String[]{"全量解包", "资源表解析"},
                new Runnable[]{this::actionExtract, this::actionResources}, false);
        addGridRow(grid,
                new String[]{"API 搜索", "APK 条目编辑"},
                new Runnable[]{this::actionSearch, this::actionEntries}, false);
        addGridRow(grid,
                new String[]{"双包对比", "覆盖状态"},
                new Runnable[]{this::actionCompare, this::actionOverrides}, false);
        addGridRow(grid,
                new String[]{"重打包并签名", "导出上次签名包"},
                new Runnable[]{this::actionResign, this::exportLastBuilt}, true);
        content.addView(grid);

        content.addView(ReverseUi.spacer(this, 12));

        // 运行日志
        LinearLayout logCard = ReverseUi.card(this);
        LinearLayout logHead = ReverseUi.horizontal(this);
        TextView lt = ReverseUi.tv(this, "运行日志", Theme.FG_BRIGHT, 12f, false);
        lt.setTypeface(Typeface.DEFAULT_BOLD);
        logHead.addView(lt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView clearLog = ReverseUi.tv(this, "清空", Theme.ACCENT_LIGHT, 11f, false);
        clearLog.setPadding(Theme.dp(this, 8), Theme.dp(this, 4), Theme.dp(this, 4), Theme.dp(this, 4));
        clearLog.setClickable(true);
        clearLog.setOnClickListener(v -> logView.setText(""));
        logHead.addView(clearLog);
        logCard.addView(logHead);

        logView = ReverseUi.tv(this,
                "就绪。导入 APK 或选择已安装应用开始。\n" +
                        "说明：所有解析、反编译、编辑与签名均在应用私有目录离线完成，不上传任何数据。\n" +
                        "声明：仅用于学习研究与自有/授权应用安全审计，禁止未授权破解或篡改。",
                0xFFB5CEA8, 10.5f, true);
        logView.setBackgroundColor(0xFF181818);
        logView.setPadding(Theme.dp(this, 9), Theme.dp(this, 8), Theme.dp(this, 9), Theme.dp(this, 10));
        logView.setTextIsSelectable(true);
        logView.setMinHeight(Theme.dp(this, 130));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Theme.dp(this, 8);
        logCard.addView(logView, llp);
        content.addView(logCard);

        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        statusView = ReverseUi.tv(this, "就绪", 0xFFFFFFFF, 10.5f, false);
        statusView.setBackgroundColor(Theme.BG_STATUS);
        statusView.setPadding(Theme.dp(this, 12), Theme.dp(this, 6), Theme.dp(this, 12), Theme.dp(this, 6));
        root.addView(statusView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    private void addGridRow(LinearLayout parent, String[] labels, Runnable[] actions, boolean primaryLast) {
        LinearLayout row = ReverseUi.horizontal(this);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Theme.dp(this, 6);
        for (int i = 0; i < labels.length; i++) {
            Button b = ReverseUi.btn(this, labels[i], primaryLast && i == 0);
            final Runnable action = actions[i];
            b.setOnClickListener(v -> action.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Theme.dp(this, 46), 1f);
            lp.leftMargin = Theme.dp(this, 3);
            lp.rightMargin = Theme.dp(this, 3);
            row.addView(b, lp);
        }
        parent.addView(row, rlp);
    }

    // ================================================================ 项目加载与导入

    private void loadLatestProject() {
        statusView.setText("正在读取历史项目…");
        exec.execute(() -> {
            ApkProject latest = null;
            try {
                File[] dirs = projectsRoot.listFiles();
                if (dirs != null) {
                    java.util.Arrays.sort(dirs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    for (File d : dirs) {
                        if (d.isDirectory() && new File(d, "original.apk").isFile()) {
                            latest = ApkProject.load(d);
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            final ApkProject fp = latest;
            ui.post(() -> {
                if (fp != null) setProject(fp, false);
                else {
                    project = null;
                    updateProjectCard();
                    statusView.setText("就绪 · 尚未选择项目");
                }
            });
        });
    }

    private void setProject(ApkProject p, boolean announce) {
        project = p;
        updateProjectCard();
        if (announce && p != null) {
            appendLog("\n已导入项目：" + p.info().appLabel + " " + p.info().versionName
                    + "  (" + p.info().packageName + ")");
            statusView.setText("项目就绪：" + p.info().fileName);
        } else if (p != null) {
            statusView.setText("项目就绪：" + p.info().fileName);
        }
    }

    private void updateProjectCard() {
        if (projectTitle == null) return;
        if (project == null) {
            projectTitle.setText("尚未选择项目");
            projectMeta.setText("点击导入 APK，或从已安装应用中选择一个 APK 开始");
            return;
        }
        ApkProject.Info inf = project.info();
        int ovCount = project.listOverrides().size()
                + (new File(project.workDir(), "AndroidManifest.xml.bin").isFile() ? 1 : 0);
        projectTitle.setText(inf.appLabel + "  " + inf.versionName);
        projectMeta.setText(inf.fileName + "  ·  " + inf.packageName + "  ·  "
                + ApkProject.formatBytes(inf.size) + "\n" + inf.classCount + " 个类 / " + inf.methodCount
                + " 个方法 / " + inf.stringCount + " 条字符串  ·  覆盖 " + ovCount + " 项");
    }

    private void pickApk(int requestCode) {
        try {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/vnd.android.package-archive", "application/octet-stream", "application/zip"});
            startActivityForResult(it, requestCode);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开文件选择器：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showInstalledApps() {
        statusView.setText("正在读取已安装应用…");
        new Thread(() -> {
            try {
                PackageManager pm = getPackageManager();
                List<ApplicationInfo> list = new ArrayList<>(pm.getInstalledApplications(0));
                Collections.sort(list, new Comparator<ApplicationInfo>() {
                    @Override
                    public int compare(ApplicationInfo a, ApplicationInfo b) {
                        return String.valueOf(pm.getApplicationLabel(a)).compareToIgnoreCase(
                                String.valueOf(pm.getApplicationLabel(b)));
                    }
                });
                final List<ApplicationInfo> apps = list;
                final String[] labels = new String[apps.size()];
                for (int i = 0; i < apps.size(); i++) {
                    ApplicationInfo ai = apps.get(i);
                    labels[i] = pm.getApplicationLabel(ai) + "\n" + ai.packageName;
                }
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    statusView.setText("就绪");
                    new AlertDialog.Builder(this)
                            .setTitle("选择已安装应用（" + apps.size() + "）")
                            .setItems(labels, (d, which) -> {
                                ApplicationInfo ai = apps.get(which);
                                String label = String.valueOf(pm.getApplicationLabel(ai));
                                importFromFile(new File(ai.sourceDir), label + ".apk", false);
                            })
                            .setNegativeButton("取消", null)
                            .show();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    statusView.setText("就绪");
                    Toast.makeText(this, "读取应用列表失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "installed-apps").start();
    }

    private void importFromFile(File src, String displayName, boolean forCompare) {
        new Thread(() -> {
            try (InputStream in = new FileInputStream(src)) {
                ui.post(() -> {
                    statusView.setText("正在导入 " + displayName + "…");
                    appendLog("\n> 导入 " + displayName);
                });
                ApkProject p = ApkProject.importStream(projectsRoot, in, displayName,
                        msg -> ui.post(() -> appendLog("  " + msg)));
                ui.post(() -> {
                    setProject(p, true);
                    statusView.setText("导入完成：" + p.info().appLabel + " " + p.info().versionName);
                    if (forCompare) compareWith(p);
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    statusView.setText("导入失败");
                    showError("导入失败", t);
                });
            }
        }, "import-file").start();
    }

    private void importFromUri(Uri uri, String displayName, boolean forCompare) {
        ui.post(() -> {
            statusView.setText("正在导入 " + displayName + "…");
            appendLog("\n> 导入 " + displayName);
        });
        exec.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalArgumentException("无法读取所选文件");
                ApkProject p = ApkProject.importStream(projectsRoot, in, displayName,
                        msg -> ui.post(() -> appendLog("  " + msg)));
                ui.post(() -> {
                    setProject(p, true);
                    statusView.setText("导入完成：" + p.info().appLabel + " " + p.info().versionName);
                    if (forCompare) compareWith(p);
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    statusView.setText("导入失败");
                    showError("导入失败", t);
                });
            }
        });
    }

    private String queryDisplayName(Uri uri) {
        String name = null;
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Throwable ignored) {
        }
        if (name == null || name.trim().isEmpty()) name = "imported.apk";
        return name;
    }

    private void showProjectPicker() {
        if (project == null && projectsRoot.listFiles() == null) {
            pickApk(REQ_IMPORT);
            return;
        }
        exec.execute(() -> {
            final List<ApkProject> list = ApkProject.listProjects(projectsRoot);
            ui.post(() -> {
                if (list.isEmpty()) {
                    new AlertDialog.Builder(this)
                            .setTitle("暂无历史项目")
                            .setMessage("请先导入 APK 文件，或选择一个已安装应用。")
                            .setPositiveButton("导入 APK", (d, w) -> pickApk(REQ_IMPORT))
                            .setNegativeButton("取消", null)
                            .show();
                    return;
                }
                final String[] items = new String[list.size()];
                int current = -1;
                for (int i = 0; i < list.size(); i++) {
                    ApkProject.Info inf = list.get(i).info();
                    items[i] = (i == 0 ? "[最新] " : "") + inf.appLabel + " " + inf.versionName + "\n"
                            + inf.fileName + " · " + ApkProject.formatBytes(inf.size);
                    if (project != null && list.get(i).dir().getAbsolutePath().equals(project.dir().getAbsolutePath())) current = i;
                }
                AlertDialog.Builder b = new AlertDialog.Builder(this)
                        .setTitle("切换项目")
                        .setItems(items, (d, which) -> setProject(list.get(which), true))
                        .setNegativeButton("关闭", null)
                        .setNeutralButton("导入新 APK", (d, w) -> pickApk(REQ_IMPORT));
                if (current >= 0) b.setSingleChoiceItems(items, current, (d, which) -> {
                    setProject(list.get(which), true);
                    d.dismiss();
                });
                b.show();
            });
        });
    }

    // ================================================================ 工具动作

    private boolean ensureProject() {
        if (project == null) {
            Toast.makeText(this, "请先导入 APK 或选择一个已安装应用", Toast.LENGTH_SHORT).show();
            return false;
        }
        if (busy) {
            Toast.makeText(this, "当前有任务正在执行，请稍候", Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    private void actionReport() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        runTask("解剖报告", "生成 APK 解剖报告", () -> {
            StringBuilder sb = new StringBuilder(p.summaryText());
            sb.append("\n覆盖条目：").append(p.listOverrides().size()).append(" 个\n");
            sb.append("Manifest 覆盖：").append(new File(p.workDir(), "AndroidManifest.xml.bin").isFile() ? "存在" : "无").append("\n\n");
            sb.append("工作目录：\n").append(p.commandSummary()).append("\n");
            return sb.toString();
        }, true);
    }

    private void actionRadar() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        runTask("逆向雷达", "扫描 Manifest / DEX 特征", p::buildRadar, true);
    }

    private void actionManifest() {
        if (!ensureProject()) return;
        Intent it = new Intent(this, ManifestEditorActivity.class);
        it.putExtra(ManifestEditorActivity.EXTRA_DIR, project.dir().getAbsolutePath());
        startActivity(it);
    }

    private void actionDecompile() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        runTask("Smali 反编译", "反编译全部 DEX 到 .smali", () ->
                p.decompileDex(msg -> ui.post(() -> appendLog("  " + msg))), false);
    }

    private void actionExtract() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        runTask("全量解包", "解包 APK 内全部条目", () ->
                p.extractAll(msg -> ui.post(() -> appendLog("  " + msg))), false);
    }

    private void actionResources() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        runTask("资源表解析", "解析 resources.arsc", p::dumpResources, true);
    }

    private void actionSearch() {
        if (!ensureProject()) return;
        EditText input = new EditText(this);
        input.setHint("类名 / 方法名 / 字段 / 字符串");
        input.setTextColor(Theme.FG);
        input.setHintTextColor(Theme.FG_DIM);
        input.setBackgroundColor(Theme.BG_INPUT);
        input.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));
        new AlertDialog.Builder(this)
                .setTitle("搜索 DEX")
                .setView(input)
                .setPositiveButton("搜索", (d, w) -> {
                    String q = input.getText().toString().trim();
                    if (q.isEmpty()) return;
                    final ApkProject p = project;
                    runTask("搜索结果", "搜索 " + q, () -> {
                        List<String> r = p.search(q, 300);
                        StringBuilder sb = new StringBuilder();
                        sb.append("搜索关键词：").append(q).append('\n');
                        sb.append("命中：").append(r.size()).append(" 条（最多显示 300 条）\n\n");
                        for (String line : r) sb.append(line.replace("\t", "  ")).append('\n');
                        return sb.toString();
                    }, true);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void actionEntries() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        statusView.setText("读取 APK 条目列表…");
        exec.execute(() -> {
            try {
                final List<ApkProject.EntryInfo> entries = p.listEntries();
                ui.post(() -> {
                    statusView.setText("就绪");
                    final String[] items = new String[entries.size()];
                    for (int i = 0; i < entries.size(); i++) {
                        ApkProject.EntryInfo e = entries.get(i);
                        items[i] = e.name + (e.dir ? "/" : "") + "\n"
                                + ApkProject.formatBytes(e.size) + (e.method == 0 ? " · STORED" : " · DEFLATED");
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("APK 条目（" + entries.size() + "）")
                            .setItems(items, (d, which) -> openEntry(entries.get(which).name))
                            .setNeutralButton("新增条目", (d, w) -> promptNewEntry())
                            .setNegativeButton("关闭", null)
                            .show();
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    statusView.setText("就绪");
                    showError("读取条目失败", t);
                });
            }
        });
    }

    private void openEntry(String name) {
        Intent it = new Intent(this, ApkEntryEditorActivity.class);
        it.putExtra(ApkEntryEditorActivity.EXTRA_DIR, project.dir().getAbsolutePath());
        it.putExtra(ApkEntryEditorActivity.EXTRA_ENTRY, name);
        startActivity(it);
    }

    private void promptNewEntry() {
        EditText input = new EditText(this);
        input.setHint("例如 assets/note.txt 或 res/raw/patch.json");
        input.setTextColor(Theme.FG);
        input.setHintTextColor(Theme.FG_DIM);
        input.setBackgroundColor(Theme.BG_INPUT);
        input.setPadding(Theme.dp(this, 10), Theme.dp(this, 8), Theme.dp(this, 10), Theme.dp(this, 8));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new AlertDialog.Builder(this)
                .setTitle("新增或覆盖条目")
                .setMessage("输入 ZIP 内条目名；保存时写入 UTF-8 文本覆盖，重打包时加入 APK。")
                .setView(input)
                .setPositiveButton("下一步", (d, w) -> {
                    String name = input.getText().toString().trim().replace('\\', '/');
                    if (name.isEmpty()) return;
                    if (name.startsWith("/") || name.contains("..")) {
                        Toast.makeText(this, "非法条目名", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    openEntry(name);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void actionOverrides() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        StringBuilder sb = new StringBuilder();
        File mbin = new File(p.workDir(), "AndroidManifest.xml.bin");
        sb.append("项目：").append(p.info().appLabel).append(" ").append(p.info().versionName).append('\n');
        sb.append("Manifest 二进制覆盖：").append(mbin.isFile() ? "存在（" + mbin.length() + " 字节）" : "无").append('\n');
        List<String> ovs = p.listOverrides();
        sb.append("条目覆盖：").append(ovs.size()).append(" 个\n\n");
        for (String s : ovs) {
            File f = new File(p.dir(), "overrides/" + s);
            sb.append("  · ").append(s).append("  (").append(f.length()).append(" 字节)\n");
        }
        if (ovs.isEmpty() && !mbin.isFile()) sb.append("  暂无覆盖内容。可在「Manifest 编辑器」或「APK 条目编辑」中修改。\n");
        startReport("覆盖状态", sb.toString());
        appendLog("\n> 查看覆盖状态\n" + sb);
    }

    private void actionCompare() {
        if (!ensureProject()) return;
        String[] opts = {"选择历史项目对比", "导入另一个 APK 对比"};
        new AlertDialog.Builder(this)
                .setTitle("双包对比")
                .setItems(opts, (d, which) -> {
                    if (which == 1) {
                        pickApk(REQ_COMPARE);
                    } else {
                        exec.execute(() -> {
                            List<ApkProject> all = ApkProject.listProjects(projectsRoot);
                            final List<ApkProject> list = new ArrayList<>();
                            for (ApkProject q : all) {
                                if (!q.dir().getAbsolutePath().equals(project.dir().getAbsolutePath())) list.add(q);
                            }
                            ui.post(() -> {
                                if (list.isEmpty()) {
                                    Toast.makeText(this, "暂无其他历史项目，可导入另一个 APK 对比", Toast.LENGTH_LONG).show();
                                    return;
                                }
                                String[] items = new String[list.size()];
                                for (int i = 0; i < list.size(); i++) {
                                    ApkProject.Info inf = list.get(i).info();
                                    items[i] = inf.appLabel + " " + inf.versionName + "\n" + inf.fileName;
                                }
                                new AlertDialog.Builder(this)
                                        .setTitle("选择对比项目")
                                        .setItems(items, (d2, w) -> compareWith(list.get(w)))
                                        .setNegativeButton("取消", null)
                                        .show();
                            });
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void compareWith(final ApkProject other) {
        final ApkProject base = project;
        runTask("双包对比", "对比 " + base.info().fileName + " 与 " + other.info().fileName,
                () -> base.compareWith(other), true);
    }

    private void actionResign() {
        if (!ensureProject()) return;
        final ApkProject p = project;
        busy = true;
        statusView.setText("正在重打包并签名…");
        appendLog("\n> 重打包并签名（V1）");
        exec.execute(() -> {
            try {
                String msg = p.buildSignedApk(s -> ui.post(() -> appendLog("  " + s)));
                ui.post(() -> {
                    busy = false;
                    statusView.setText("重打包完成");
                    appendLog(msg);
                    updateProjectCard();
                    showBuildResult(msg);
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    busy = false;
                    statusView.setText("重打包失败");
                    appendLog("\n重打包失败：" + t.getMessage());
                    showError("重打包失败", t);
                });
            }
        });
    }

    private void showBuildResult(String msg) {
        exportSource = project == null ? null : project.lastBuiltApk();
        String body = msg;
        if (body != null && body.startsWith("重打包并签名完成\n")) {
            body = body.substring("重打包并签名完成\n".length());
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("重打包并签名完成")
                .setMessage(body)
                .setNegativeButton("关闭", null);
        if (exportSource != null && exportSource.isFile()) {
            b.setPositiveButton("导出签名包", (d, w) -> exportLastBuilt());
            b.setNeutralButton("复制路径", (d, w) -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("APK 路径", exportSource.getAbsolutePath()));
                Toast.makeText(this, "已复制 APK 路径", Toast.LENGTH_SHORT).show();
            });
        }
        b.show();
    }

    private void exportLastBuilt() {
        if (project != null && project.lastBuiltApk() != null && project.lastBuiltApk().isFile()) {
            exportSource = project.lastBuiltApk();
        } else if (exportSource == null || !exportSource.isFile()) {
            // 尝试从历史项目 dist 中寻找最近的签名包
            if (project != null) {
                File[] fs = project.distDir().listFiles();
                if (fs != null) {
                    File latest = null;
                    for (File f : fs) {
                        if (f.isFile() && f.getName().endsWith(".apk") && (latest == null || f.lastModified() > latest.lastModified())) latest = f;
                    }
                    exportSource = latest;
                }
            }
        }
        if (exportSource == null || !exportSource.isFile()) {
            Toast.makeText(this, "还没有可导出的签名包，请先点击「重打包并签名」", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("application/vnd.android.package-archive");
            it.putExtra(Intent.EXTRA_TITLE, exportSource.getName());
            startActivityForResult(it, REQ_EXPORT);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开保存位置选择器：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ================================================================ 通用任务 / 报告

    private void runTask(String title, String label, java.util.concurrent.Callable<String> task, boolean showReport) {
        if (busy) {
            Toast.makeText(this, "当前有任务正在执行，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        statusView.setText("执行中：" + label + "…");
        appendLog("\n> " + label);
        exec.execute(() -> {
            try {
                String result = task.call();
                ui.post(() -> {
                    busy = false;
                    statusView.setText("完成：" + label);
                    appendLog(result);
                    updateProjectCard();
                    if (showReport) startReport(title, result);
                    else showResultDialog(label, result);
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    busy = false;
                    statusView.setText("失败：" + label);
                    appendLog("\n失败：" + t.getMessage());
                    showError(label + "失败", t);
                });
            }
        });
    }

    private void startReport(String title, String text) {
        String safe = text;
        if (safe != null && safe.length() > 300000) {
            safe = safe.substring(0, 300000) + "\n\n... 内容过长，报告页已截断，完整内容见应用工作目录";
        }
        Intent it = new Intent(this, ReportActivity.class);
        it.putExtra(ReportActivity.EXTRA_TITLE, title);
        it.putExtra(ReportActivity.EXTRA_SUBTITLE, "只读报告 · 可复制");
        it.putExtra(ReportActivity.EXTRA_TEXT, safe == null ? "" : safe);
        startActivity(it);
    }

    private void showResultDialog(String label, String result) {
        String msg = result;
        if (msg != null && msg.length() > 3500) {
            msg = msg.substring(0, 3500) + "\n\n... 完整内容已写入运行日志";
        }
        new AlertDialog.Builder(this)
                .setTitle(label)
                .setMessage(msg == null ? "" : msg)
                .setPositiveButton("查看完整报告", (d, w) -> startReport(label, result))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void appendLog(String msg) {
        if (logView == null || msg == null) return;
        CharSequence old = logView.getText();
        String text = old.toString() + msg + "\n";
        if (text.length() > 24000) text = text.substring(text.length() - 24000);
        logView.setText(text);
    }

    private void showError(String title, Throwable t) {
        String m = t == null ? "未知错误" : (t.getClass().getSimpleName() + ": " + t.getMessage());
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(m + "\n\n请确认所选文件是标准 APK，并检查应用私有存储空间是否充足。")
                .setPositiveButton("好", null)
                .show();
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("APK 逆向工作室 · 使用说明与免责声明")
                .setMessage("【能力】\n"
                        + "• APK 解剖报告：包名/版本/ABI/签名/组件/权限/Dex 统计\n"
                        + "• 逆向雷达：Manifest 风险面、危险权限、导出组件、敏感 API/URL/IP 特征聚类\n"
                        + "• Manifest 编辑器：AXML 解码为文本，编辑后回编二进制并重打包\n"
                        + "• Smali 反编译：解析 DEX 类/字段/方法，输出 .smali 指令级文本（便于阅读分析，不保证直接重汇编）\n"
                        + "• 全量解包、资源表解析（resources.arsc）、API 搜索、APK 条目覆盖编辑\n"
                        + "• 双包对比：权限/导出组件/ABI/ZIP 条目/类集合差异\n"
                        + "• 重打包签名：合并覆盖条目后生成 V1 自签包，并可另存导出\n\n"
                        + "【限制】\n"
                        + "• 不依赖 apktool/jadx，纯 Java 引擎内置运行；复杂资源、混淆代码与打包校验可能限制解析\n"
                        + "• 仅生成 V1（JAR）签名；Android 11+ 部分设备要求 V2/V3，安装前请自行评估\n"
                        + "• Smali 输出为静态指令级可读文本，不提供资源反编译为 Java 源码或直接重汇编保证\n\n"
                        + "【免责声明】\n"
                        + "本工具仅用于学习研究、自有应用调试与已获授权的安全审计。禁止用于未授权逆向、破解、篡改、盗版或分发他人应用。使用者应自行确保拥有合法授权，并独立承担因使用本工具产生的一切法律责任与风险。")
                .setPositiveButton("我已了解", null)
                .show();
    }

    // ================================================================ 文件选择回调

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_IMPORT) {
            importFromUri(uri, queryDisplayName(uri), false);
        } else if (requestCode == REQ_COMPARE) {
            if (project == null) {
                Toast.makeText(this, "请先选择主项目", Toast.LENGTH_SHORT).show();
                return;
            }
            importFromUri(uri, "cmp_" + queryDisplayName(uri), true);
        } else if (requestCode == REQ_EXPORT) {
            if (exportSource == null || !exportSource.isFile()) return;
            final File src = exportSource;
            new Thread(() -> {
                try (InputStream in = new FileInputStream(src);
                     OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IllegalArgumentException("无法写入所选位置");
                    byte[] buf = new byte[65536];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                    runOnUiThread(() -> {
                        Toast.makeText(this, "签名 APK 已导出", Toast.LENGTH_LONG).show();
                        appendLog("\n已导出签名包：" + src.getName());
                        statusView.setText("导出完成");
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> showError("导出失败", t));
                }
            }, "export-apk").start();
        }
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}