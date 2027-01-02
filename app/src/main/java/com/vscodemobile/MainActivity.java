package com.vscodemobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.GitManager;
import com.vscodemobile.core.HistoryStore;
import com.vscodemobile.core.InternalPluginEngine;
import com.vscodemobile.core.LanguagePackManager;
import com.vscodemobile.core.NativeCore;
import com.vscodemobile.core.PluginManager;
import com.vscodemobile.core.Prefs;
import com.vscodemobile.core.RuntimeEngine;
import com.vscodemobile.core.ToolchainManager;
import com.vscodemobile.fullstack.FullStackPanelView;
import com.vscodemobile.fs.Entry;
import com.vscodemobile.fs.Fs;
import com.vscodemobile.fs.LocalFs;
import com.vscodemobile.fs.SafFs;
import com.vscodemobile.fs.UriFileFs;
import com.vscodemobile.ui.ActivityBarView;
import com.vscodemobile.ui.CodeEditorView;
import com.vscodemobile.ui.FileDockView;
import com.vscodemobile.ui.SymbolBarView;
import com.vscodemobile.ui.SidebarView;
import com.vscodemobile.ui.TabStripView;
import com.vscodemobile.ui.TerminalPanelView;
import com.vscodemobile.ui.WelcomeView;
import com.vscodemobile.reverse.ReverseStudioActivity;
import com.vscodemobile.ai.AiStudioView;
import com.vscodemobile.util.Fonts;
import com.vscodemobile.util.Theme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * VS Code 手机版主界面。
 * Java 负责全部 UI 与 Android 交互；编辑器的词法高亮 / 查找 / 大纲 / 补全 / 缩进 /
 * 括号匹配 / 文件扫描 / 原子读写全部由 C++17 引擎（libvscmcore.so，arm64-v8a）完成。
 */
public class MainActivity extends Activity {
    /** 全栈工作台跳转动作：open_terminal / open_ai / open_ai_config / open_git_status / open_git_commit / open_sample / open_toolchain */
    public static final String EXTRA_FULLSTACK_ACTION = "fullstack_action";

    private static final int REQ_OPEN_FILE = 1001;
    private static final int REQ_TREE = 1002;
    private static final int REQ_SAVE_AS = 1003;
    private static final int REQ_PLUGIN_FILE = 1004;
    private static final int REQ_FONT_FILE = 1005;
    private static final int REQ_BG_IMAGE = 1006;

    private static final String[] LANG_IDS = {
            "plaintext", "cpp", "java", "python", "javascript", "json", "html", "css", "markdown", "shell", "properties",
            "go", "rust", "ruby", "php", "csharp", "kotlin", "swift", "lua", "dart", "r", "sql", "yaml", "toml"
    };
    private static final String[] LANG_NAMES = {
            "纯文本", "C/C++", "Java", "Python", "JavaScript / TypeScript", "JSON", "HTML / XML", "CSS", "Markdown", "Shell 脚本", "属性文件",
            "Go", "Rust", "Ruby", "PHP", "C#", "Kotlin", "Swift", "Lua", "Dart", "R", "SQL", "YAML", "TOML"
    };

    private Prefs prefs;
    private Handler ui;
    private HistoryStore history;
    private String outlineCacheJson = "[]";
    private final List<PluginManager.Plugin> plugins = new ArrayList<>();
    private int analyzeGen = 0;
    private LanguagePackManager.Pack pendingPackForOpen = null;

    private FrameLayout root;
    private TextView titleView;
    private LinearLayout statusBarView;
    private TextView statusBranchView;
    private InternalPluginEngine.Overlay pluginOverlay = new InternalPluginEngine.Overlay();
    private ActivityBarView activityBar;
    private SidebarView sidebar;
    private View scrim;
    private TabStripView tabStrip;
    private TextView breadcrumb;
    private LinearLayout findBar, replaceRow;
    private EditText findInput, replaceInput;
    private TextView findCount, findCase, findWord;
    private FrameLayout editorFrame;
    private CodeEditorView editor;
    private WelcomeView welcome;
    private TerminalPanelView panel;
    private TextView statusPos, statusLang, statusSpaces, statusTerminal, statusProblems;
    private TextView statusEncoding, statusEol;
    private FullStackPanelView fullStackPanel;
    private ImageView fullStackGridBtn;
    // v5.3.1：自定义背景图 + 模块尺寸/配色（内部插件）
    private LinearLayout columnView, editorColumnView, titleBarView;
    private ImageView customBgView;
    private Bitmap customBgBitmap;
    private String customBgKey = "";

    private Fs fs;
    private final List<Tab> tabs = new ArrayList<>();
    private int activeTab = -1;
    private boolean sidebarOpen = false;
    private int sidebarMode = SidebarView.MODE_EXPLORER;
    private boolean panelVisible = false;
    private boolean findCaseSensitive = false;
    private boolean findWholeWord = false;
    private boolean findRegex = false;
    private TextView findRegexToggle;
    private boolean toolchainDialogShowing = false;
    private boolean toolchainFlowRunning = false;
    private boolean toolchainPromptShowing = false;
    private AlertDialog toolchainFlowDialog;
    private String pendingScriptPath = null;
    private static final String ACTION_RUN_SCRIPT = "com.vscodemobile.action.RUN_SCRIPT";
    private static final String EXTRA_SCRIPT_PATH = "script_path";
    private boolean gitRefreshing = false;
    // 编辑器主体 + 内置 AI 分屏工作区
    private LinearLayout editorBody;
    private LinearLayout splitHost;
    private FrameLayout aiPanelContainer;
    private View aiDivider;
    private View aiDividerPill;
    private AiStudioView aiView;
    private boolean aiSplitOpen = false;
    private float aiTopWeight = 500f;
    private float aiBottomWeight = 500f;
    private ImageView aiTitleBtn;
    private boolean aiSafNoticeShown = false;

    private static final int SAMPLE_VERSION = 5;
    private FileDockView fileDock;
    private SymbolBarView symbolBar;
    private boolean dockImeHidden = false;
    private boolean imeVisible = false;
    private int lastRootHeight = 0;
    private final Runnable autoSaveRunnable = new Runnable() {
        @Override
        public void run() {
            if (prefs.autoSave() && activeTab >= 0 && activeTab < tabs.size()) {
                Tab t = tabs.get(activeTab);
                if (t.state != null && t.state.dirty) saveActive(true);
            }
        }
    };

    private static class Tab {
        Fs fs;
        Entry entry;
        String name;
        String lang;
        String histKey;
        CodeEditorView.State state;
    }

    private static class CmdDef {
        String name;
        String shortcut;
        Runnable action;
        CmdDef(String name, String shortcut, Runnable action) {
            this.name = name;
            this.shortcut = shortcut;
            this.action = action;
        }
    }

    private static class QuickItem {
        String title;
        String detail;
        Runnable action;
    }

    // ================================================================ 生命周期

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        // 在构建任何视图之前注入全局界面缩放（设置中的「界面缩放」滑块）
        Theme.setUiScale(prefs.uiScale());
        history = new HistoryStore(this);
        ui = new Handler(Looper.getMainLooper());
        buildUi();
        wireEvents();
        initWorkspace();
        ensureToolchainOnLaunch();
        refreshPlugins();
        showWelcome();
        updateTitle();
        updateStatus();
        handleViewIntent(getIntent());
        handleFullStackIntent(getIntent());
        // 脚本 API 服务（类 Termux:API 的本机能力桥）与桌面快捷方式启动的脚本
        ScriptApiManager.start(this);
        if (ToolchainManager.isReady(this)) ScriptApiManager.ensureClientInstalled(this);
        handleScriptShortcutIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleViewIntent(intent);
        handleFullStackIntent(intent);
        handleScriptShortcutIntent(intent);
        updateAiTitleIcon();
    }

    @Override
    protected void onDestroy() {
        try {
            if (aiView != null) aiView.onDestroy();
        } catch (Throwable ignored) {
        }
        if (fullStackPanel != null) {
            try {
                fullStackPanel.dispose();
            } catch (Throwable ignored) {
            }
        }
        if (isFinishing()) {
            try {
                ScriptApiManager.stop();
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    /** 全栈工作台 → 主界面动作路由 */
    private void handleFullStackIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getStringExtra(EXTRA_FULLSTACK_ACTION);
        if (action == null) return;
        intent.removeExtra(EXTRA_FULLSTACK_ACTION);
        handleFullStackAction(action);
    }

    /** 内嵌全栈面板 → 主界面动作路由 */
    public void handleFullStackAction(String action) {
        if (action == null) return;
        setFullStackPanelVisible(false);
        switch (action) {
            case "open_terminal":
                openTerminal();
                break;
            case "open_ai":
                openAiSplit();
                break;
            case "open_ai_config":
                openAiSplit();
                ui.post(() -> { if (aiView != null) aiView.showSettings(); });
                break;
            case "open_git_status":
                gitShowStatus();
                break;
            case "open_git_commit":
                gitCommitAll();
                break;
            case "open_sample":
                openSample();
                break;
            case "open_toolchain":
                showToolchainInfo();
                break;
            default:
                break;
        }
    }

    /** 处理「用本应用打开」：file:// 或 content:// 均可 */
    private void handleViewIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return;
        Uri uri = intent.getData();
        if (uri == null) return;
        try {
            String name = queryDisplayName(uri);
            UriFileFs ufs = new UriFileFs(getContentResolver(), uri, name);
            openEntry(ufs, new Entry(ufs.rootId(), name, false, 0), -1);
        } catch (Exception e) {
            toast("无法打开该文件");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        autoSaveActive();
    }

    @Override
    public void onBackPressed() {
        if (fullStackPanel != null && fullStackPanel.getVisibility() == View.VISIBLE) {
            setFullStackPanelVisible(false);
        } else if (aiSplitOpen) {
            closeAiSplit();
        } else if (sidebarOpen) {
            closeSidebar();
        } else if (findBar.getVisibility() == View.VISIBLE) {
            closeFind();
        } else if (panelVisible) {
            setPanelVisible(false);
        } else {
            super.onBackPressed();
        }
    }

    // ================================================================ 构建界面

    private int dp(float v) {
        return Theme.dp(this, v);
    }

    private TextView tv(String text, float size, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private ImageView iconBtn(int res, Runnable action) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(0xFFC5C5C5);
        int sz = dp(34);
        iv.setPadding(dp(7), dp(7), dp(7), dp(7));
        iv.setOnClickListener(v -> action.run());
        iv.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return iv;
    }

    private void updateAiTitleIcon() {
        if (aiTitleBtn != null) {
            aiTitleBtn.setColorFilter(aiSplitOpen ? 0xFF3798FF : 0xFFC5C5C5);
        }
    }

    private void toggleAiSplit() {
        if (aiSplitOpen) closeAiSplit(); else openAiSplit();
    }

    private void openAiSplit() {
        ensureAiView();
        if (aiSplitOpen) return;
        aiSplitOpen = true;
        if (aiDivider != null) aiDivider.setVisibility(View.VISIBLE);
        if (aiPanelContainer != null) aiPanelContainer.setVisibility(View.VISIBLE);
        float saved = getSharedPreferences("vscode_mobile", MODE_PRIVATE).getFloat("ai_split_ratio", 0.5f);
        saved = Math.max(0.25f, Math.min(0.75f, saved));
        aiTopWeight = saved * 1000f;
        aiBottomWeight = (1f - saved) * 1000f;
        applyAiSplitWeights();
        updateAiTitleIcon();
        syncAiWorkspace();
    }

    private void closeAiSplit() {
        if (!aiSplitOpen) return;
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
        } catch (Throwable ignored) {
        }
        aiSplitOpen = false;
        if (aiPanelContainer != null) aiPanelContainer.setVisibility(View.GONE);
        if (aiDivider != null) aiDivider.setVisibility(View.GONE);
        if (editorBody != null && editorBody.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) editorBody.getLayoutParams();
            p.width = ViewGroup.LayoutParams.MATCH_PARENT;
            p.height = 0;
            p.weight = 1f;
            editorBody.setLayoutParams(p);
        }
        updateAiTitleIcon();
        if (splitHost != null) splitHost.requestLayout();
    }

    private void applyAiSplitWeights() {
        if (editorBody == null || aiPanelContainer == null) return;
        ViewGroup.LayoutParams lp1 = editorBody.getLayoutParams();
        if (lp1 instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) lp1;
            p.width = ViewGroup.LayoutParams.MATCH_PARENT;
            p.height = 0;
            p.weight = aiTopWeight;
            editorBody.setLayoutParams(p);
        }
        ViewGroup.LayoutParams lp2 = aiPanelContainer.getLayoutParams();
        if (lp2 instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) lp2;
            p.width = ViewGroup.LayoutParams.MATCH_PARENT;
            p.height = 0;
            p.weight = aiBottomWeight;
            aiPanelContainer.setLayoutParams(p);
        }
        if (splitHost != null) splitHost.requestLayout();
    }

    private View buildAiDivider() {
        LinearLayout d = new LinearLayout(this);
        d.setOrientation(LinearLayout.HORIZONTAL);
        d.setGravity(Gravity.CENTER);
        d.setBackgroundColor(Theme.BG_TITLEBAR);
        d.setClickable(true);
        d.setFocusable(true);
        aiDividerPill = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF55606E);
        g.setCornerRadius(dp(2));
        aiDividerPill.setBackground(g);
        d.addView(aiDividerPill, new LinearLayout.LayoutParams(dp(52), dp(4)));
        d.setOnTouchListener(new View.OnTouchListener() {
            float downRawY;
            int startTop;
            float startTopW;
            float startBottomW;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawY = e.getRawY();
                        moved = false;
                        startTopW = aiTopWeight;
                        startBottomW = aiBottomWeight;
                        startTop = editorBody.getHeight();
                        if (aiDividerPill != null) {
                            GradientDrawable gg = new GradientDrawable();
                            gg.setColor(0xFF3794FF);
                            gg.setCornerRadius(dp(2));
                            aiDividerPill.setBackground(gg);
                        }
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = e.getRawY() - downRawY;
                        if (Math.abs(dy) > dp(2)) moved = true;
                        int total = editorBody.getHeight() + aiPanelContainer.getHeight();
                        if (total <= 0) return true;
                        int newTop = (int) (startTop + dy);
                        int minTop = dp(100);
                        int minBottom = dp(140);
                        newTop = Math.max(minTop, Math.min(newTop, Math.max(minTop, total - minBottom)));
                        aiTopWeight = newTop;
                        aiBottomWeight = Math.max(1, total - newTop);
                        applyAiSplitWeights();
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (aiDividerPill != null) {
                            GradientDrawable gg = new GradientDrawable();
                            gg.setColor(0xFF55606E);
                            gg.setCornerRadius(dp(2));
                            aiDividerPill.setBackground(gg);
                        }
                        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                            if (!moved) {
                                aiTopWeight = 500f;
                                aiBottomWeight = 500f;
                                applyAiSplitWeights();
                            }
                            float totalW = aiTopWeight + aiBottomWeight;
                            if (totalW > 0) getSharedPreferences("vscode_mobile", MODE_PRIVATE).edit()
                                    .putFloat("ai_split_ratio", aiTopWeight / totalW).apply();
                        } else {
                            aiTopWeight = startTopW;
                            aiBottomWeight = startBottomW;
                            applyAiSplitWeights();
                        }
                        return true;
                }
                return false;
            }
        });
        return d;
    }

    private File resolveAiWorkspaceRoot() {
        try {
            if (fs != null && fs.isLocal()) {
                File f = new File(fs.rootId());
                if (f.isDirectory() && f.canWrite()) return f;
                if (f.isDirectory()) {
                    File probe = new File(f, ".vscm_ai_write_test");
                    try {
                        if (probe.createNewFile() || probe.exists()) {
                            probe.delete();
                            return f;
                        }
                    } catch (Exception ignored) {
                    }
                }
            } else if (fs != null && !fs.isLocal() && !aiSafNoticeShown) {
                aiSafNoticeShown = true;
                toast("当前是 SAF 文件夹，AI 将使用默认本地工作区");
            }
        } catch (Exception ignored) {
        }
        File def = new File(getFilesDir(), "workspace");
        if (!def.exists()) def.mkdirs();
        return def;
    }

    private String currentFileRelTo(String rootPath) {
        try {
            if (rootPath == null || rootPath.isEmpty()) return "";
            if (activeTab < 0 || activeTab >= tabs.size()) return "";
            Tab cur = tabs.get(activeTab);
            if (cur == null || cur.fs == null || !cur.fs.isLocal() || cur.entry == null || cur.entry.dir) return "";
            File root = new File(rootPath).getCanonicalFile();
            File f = new File(cur.fs.pathOf(cur.entry.id)).getCanonicalFile();
            String rp = root.getAbsolutePath();
            String fp = f.getAbsolutePath();
            String prefix = rp.endsWith(File.separator) ? rp : rp + File.separator;
            if (fp.startsWith(prefix)) return fp.substring(prefix.length()).replace(File.separatorChar, '/');
        } catch (Exception ignored) {
        }
        return "";
    }

    private void syncAiWorkspace() {
        if (aiView == null) return;
        File root = resolveAiWorkspaceRoot();
        aiView.bindWorkspace(root);
        aiView.setProjectWorkspace(root.getName(), root.getAbsolutePath());
        aiView.setCurrentFileRel(currentFileRelTo(root.getAbsolutePath()));
    }

    private void ensureAiView() {
        if (aiView != null) {
            if (aiPanelContainer != null && aiView.getParent() == null) {
                aiPanelContainer.addView(aiView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            syncAiWorkspace();
            return;
        }
        File root = resolveAiWorkspaceRoot();
        aiView = new AiStudioView(this, currentFileRelTo(root.getAbsolutePath()));
        aiView.setFileChangeListener(this::onAiWorkspaceFileChanged);
        aiView.bindWorkspace(root);
        aiView.setProjectWorkspace(root.getName(), root.getAbsolutePath());
        if (aiPanelContainer != null) {
            aiPanelContainer.addView(aiView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    private void runAiQuickAction(String prompt) {
        openAiSplit();
        ui.post(() -> {
            if (aiView != null) aiView.sendQuickPrompt(prompt);
        });
    }

    /** AI 修改文件后：无未保存编辑则自动刷新编辑器，并刷新文件树。 */
    private void onAiWorkspaceFileChanged(String relPath) {
        runOnUiThread(() -> {
            try {
                if (aiView == null || relPath == null || relPath.isEmpty()) return;
                File root = new File(aiView.currentWorkspacePath()).getCanonicalFile();
                File changed = new File(root, relPath).getCanonicalFile();
                if (activeTab >= 0 && activeTab < tabs.size()) {
                    Tab t = tabs.get(activeTab);
                    if (t != null && t.fs != null && t.fs.isLocal() && t.entry != null && !t.entry.dir && t.state != null) {
                        File cur = new File(t.fs.pathOf(t.entry.id)).getCanonicalFile();
                        if (cur.equals(changed) && cur.isFile()) {
                            String disk = t.fs.read(t.entry.id);
                            String shown = editor.getText();
                            if (disk != null && !disk.equals(shown)) {
                                if (!t.state.dirty) {
                                    editor.applyDiskContent(disk);
                                    toast("AI 已更新当前文件：" + t.name);
                                } else {
                                    toast("AI 修改了当前文件，已保留你的未保存编辑");
                                }
                            }
                        }
                    }
                }
                if (fs != null && fs.isLocal() && sidebar != null) sidebar.refreshTree();
            } catch (Exception ignored) {
            }
        });
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Theme.BG_EDITOR);

        // v5.3.1：最底层背景图（内部插件 backgroundImage 启用时显示，位于所有 UI 之下）
        customBgView = new ImageView(this);
        customBgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        customBgView.setVisibility(View.GONE);
        root.addView(customBgView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = new LinearLayout(this);
        columnView = column;
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(Theme.BG_EDITOR);

        // ---------- 顶部标题栏 ----------
        LinearLayout titleBar = new LinearLayout(this);
        titleBarView = titleBar;
        titleBar.setOrientation(LinearLayout.HORIZONTAL);
        titleBar.setGravity(Gravity.CENTER_VERTICAL);
        titleBar.setBackgroundColor(Theme.BG_TITLEBAR);
        titleBar.setPadding(dp(4), 0, dp(2), 0);

        titleBar.addView(iconBtn(R.drawable.ic_menu, this::showMainMenu));
        titleView = tv("VS Code PE", 13, 0xFFCCCCCC);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setPadding(dp(4), 0, 0, 0);
        titleBar.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleBar.addView(iconBtn(R.drawable.ic_undo, () -> {
            if (activeTab >= 0) editor.undo();
        }));
        titleBar.addView(iconBtn(R.drawable.ic_redo, () -> {
            if (activeTab >= 0) editor.redo();
        }));
        titleBar.addView(iconBtn(R.drawable.ic_play, this::runCurrentFile));
        titleBar.addView(iconBtn(R.drawable.ic_build, this::compileAndRunCurrent));
        aiTitleBtn = iconBtn(R.drawable.ic_ai, this::toggleAiSplit);
        aiTitleBtn.setContentDescription("打开内置 AI 工作区助手");
        titleBar.addView(aiTitleBtn);
        titleBar.addView(iconBtn(R.drawable.ic_save, () -> saveActive(false)));
        titleBar.addView(iconBtn(R.drawable.ic_more, this::showCommandPalette));
        column.addView(titleBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));

        // ---------- 主体：活动栏 + 编辑区 ----------
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        editorBody = body;

        activityBar = new ActivityBarView(this);
        if (prefs.fileDock()) activityBar.setSelected(ActivityBarView.IDX_FILES);
        body.addView(activityBar, new LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT));

        fileDock = new FileDockView(this);
        fileDock.setVisibility(prefs.fileDock() ? View.VISIBLE : View.GONE);
        // 文件栏默认停靠在编辑区左侧；用户可在设置中改为右侧停靠（dockRight）

        LinearLayout editorColumn = new LinearLayout(this);
        editorColumnView = editorColumn;
        editorColumn.setOrientation(LinearLayout.VERTICAL);
        editorColumn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        tabStrip = new TabStripView(this);
        editorColumn.addView(tabStrip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)));

        breadcrumb = tv("", 11, 0xFF9A9A9A);
        breadcrumb.setSingleLine(true);
        breadcrumb.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        breadcrumb.setGravity(Gravity.CENTER_VERTICAL);
        breadcrumb.setPadding(dp(12), 0, dp(12), 0);
        breadcrumb.setBackgroundColor(Theme.BG_EDITOR);
        editorColumn.addView(breadcrumb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)));

        // ---------- 查找 / 替换栏 ----------
        findBar = new LinearLayout(this);
        findBar.setOrientation(LinearLayout.VERTICAL);
        findBar.setBackgroundColor(0xFF252526);
        findBar.setPadding(dp(6), dp(5), dp(6), dp(5));
        findBar.setVisibility(View.GONE);

        LinearLayout findRow = new LinearLayout(this);
        findRow.setOrientation(LinearLayout.HORIZONTAL);
        findRow.setGravity(Gravity.CENTER_VERTICAL);

        findInput = new EditText(this);
        findInput.setBackgroundColor(Theme.BG_INPUT);
        findInput.setTextColor(0xFFE7E7E7);
        findInput.setHintTextColor(0xFF8A8A8A);
        findInput.setHint("查找");
        findInput.setTextSize(12);
        findInput.setSingleLine(true);
        findInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        findInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        findInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        findRow.addView(findInput, new LinearLayout.LayoutParams(0, dp(32), 1f));

        findCount = tv("0/0", 10.5f, 0xFFCCCCCC);
        findCount.setGravity(Gravity.CENTER);
        findCount.setMinWidth(dp(46));
        findRow.addView(findCount, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        findCase = tv("Aa", 11, 0xFF8A8A8A);
        findCase.setTypeface(Typeface.MONOSPACE);
        findCase.setPadding(dp(6), dp(4), dp(6), dp(4));
        findCase.setOnClickListener(v -> {
            findCaseSensitive = !findCaseSensitive;
            updateFindToggles();
            runFind();
        });
        findRow.addView(findCase);

        findWord = tv("ab", 11, 0xFF8A8A8A);
        findWord.setTypeface(Typeface.MONOSPACE);
        findWord.setPadding(dp(6), dp(4), dp(6), dp(4));
        findWord.setOnClickListener(v -> {
            findWholeWord = !findWholeWord;
            updateFindToggles();
            runFind();
        });
        findRow.addView(findWord);

        findRegexToggle = tv(".*", 11, 0xFF8A8A8A);
        findRegexToggle.setTypeface(Typeface.MONOSPACE);
        findRegexToggle.setPadding(dp(6), dp(4), dp(6), dp(4));
        findRegexToggle.setOnClickListener(v -> {
            findRegex = !findRegex;
            updateFindToggles();
            runFind();
        });
        findRow.addView(findRegexToggle);

        TextView prev = tv("↑", 15, 0xFFCCCCCC);
        prev.setPadding(dp(7), dp(2), dp(7), dp(2));
        prev.setOnClickListener(v -> {
            editor.findPrev();
            updateFindCount();
            updateStatus();
        });
        findRow.addView(prev);

        TextView next = tv("↓", 15, 0xFFCCCCCC);
        next.setPadding(dp(7), dp(2), dp(7), dp(2));
        next.setOnClickListener(v -> {
            editor.findNext();
            updateFindCount();
            updateStatus();
        });
        findRow.addView(next);

        ImageView closeFindBtn = new ImageView(this);
        closeFindBtn.setImageResource(R.drawable.ic_close);
        closeFindBtn.setColorFilter(0xFFC5C5C5);
        closeFindBtn.setPadding(dp(5), dp(5), dp(5), dp(5));
        closeFindBtn.setOnClickListener(v -> closeFind());
        findRow.addView(closeFindBtn, new LinearLayout.LayoutParams(dp(28), dp(28)));

        findBar.addView(findRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        replaceRow = new LinearLayout(this);
        replaceRow.setOrientation(LinearLayout.HORIZONTAL);
        replaceRow.setGravity(Gravity.CENTER_VERTICAL);
        replaceRow.setVisibility(View.GONE);

        replaceInput = new EditText(this);
        replaceInput.setBackgroundColor(Theme.BG_INPUT);
        replaceInput.setTextColor(0xFFE7E7E7);
        replaceInput.setHintTextColor(0xFF8A8A8A);
        replaceInput.setHint("替换为");
        replaceInput.setTextSize(12);
        replaceInput.setSingleLine(true);
        replaceInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        replaceInput.setPadding(dp(8), dp(6), dp(8), dp(6));
        replaceRow.addView(replaceInput, new LinearLayout.LayoutParams(0, dp(32), 1f));

        TextView replaceOne = tv("替换", 11, 0xFFE7E7E7);
        replaceOne.setPadding(dp(9), dp(7), dp(9), dp(7));
        replaceOne.setBackgroundColor(0xFF3A3D41);
        replaceOne.setOnClickListener(v -> {
            int n;
            if (findRegex) {
                n = editor.replaceCurrentRegex(findInput.getText().toString(), replaceInput.getText().toString(), findCaseSensitive, findWholeWord);
            } else {
                n = editor.replaceCurrent(replaceInput.getText().toString());
            }
            runFind();
            refreshMetaNow();
            if (n > 0) toast("已替换 1 处");
        });
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1lp.leftMargin = dp(6);
        replaceRow.addView(replaceOne, r1lp);

        TextView replaceAll = tv("全部替换", 11, 0xFFE7E7E7);
        replaceAll.setPadding(dp(9), dp(7), dp(9), dp(7));
        replaceAll.setBackgroundColor(0xFF3A3D41);
        replaceAll.setOnClickListener(v -> {
            int n;
            if (findRegex) {
                n = editor.replaceAllRegex(findInput.getText().toString(), replaceInput.getText().toString(), findCaseSensitive, findWholeWord);
            } else {
                n = editor.replaceAll(findInput.getText().toString(), replaceInput.getText().toString(), findCaseSensitive, findWholeWord);
            }
            runFind();
            refreshMetaNow();
            if (editor.lastFindError() != null && !editor.lastFindError().isEmpty()) toast("正则错误：" + editor.lastFindError());
            else toast("已替换 " + n + " 处");
        });
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.leftMargin = dp(6);
        replaceRow.addView(replaceAll, r2lp);

        LinearLayout.LayoutParams rplp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rplp.topMargin = dp(4);
        findBar.addView(replaceRow, rplp);
        editorColumn.addView(findBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- 编辑区 ----------
        editorFrame = new FrameLayout(this);
        editorFrame.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        editor = new CodeEditorView(this);
        editorFrame.addView(editor, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        welcome = new WelcomeView(this);
        editorFrame.addView(welcome, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        editorColumn.addView(editorFrame);

        // ---------- 底部面板 ----------
        panel = new TerminalPanelView(this);
        panel.setVisibility(View.GONE);
        editorColumn.addView(panel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(prefs.panelHeight())));
        panel.setOnClose(() -> setPanelVisible(false));

        symbolBar = new SymbolBarView(this);
        symbolBar.setVisibility(prefs.symbolBar() ? View.VISIBLE : View.GONE);
        editorColumn.addView(symbolBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)));

        if (prefs.dockRight()) {
            body.addView(editorColumn);
            body.addView(fileDock, new LinearLayout.LayoutParams(dp(prefs.dockWidth()), ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            body.addView(fileDock, new LinearLayout.LayoutParams(dp(prefs.dockWidth()), ViewGroup.LayoutParams.MATCH_PARENT));
            body.addView(editorColumn);
        }
        splitHost = new LinearLayout(this);
        splitHost.setOrientation(LinearLayout.VERTICAL);
        splitHost.setBackgroundColor(Theme.BG_EDITOR);
        splitHost.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        aiDivider = buildAiDivider();
        aiDivider.setVisibility(View.GONE);
        splitHost.addView(aiDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)));
        aiPanelContainer = new FrameLayout(this);
        aiPanelContainer.setBackgroundColor(Theme.BG_EDITOR);
        aiPanelContainer.setVisibility(View.GONE);
        splitHost.addView(aiPanelContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0f));
        column.addView(splitHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---------- 全栈工作台：左侧滑出面板（点击状态栏田字形图标展开，v5.2.0 520 修订） ----------
        fullStackPanel = new FullStackPanelView(this, new FullStackPanelView.Callbacks() {
            @Override
            public void onAction(String action) {
                handleFullStackAction(action);
            }

            @Override
            public void onClose() {
                setFullStackPanelVisible(false);
            }
        });
        fullStackPanel.setVisibility(View.GONE);

        // ---------- 状态栏 ----------
        LinearLayout statusBar = new LinearLayout(this);
        statusBar.setOrientation(LinearLayout.HORIZONTAL);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.setBackgroundColor(Theme.BG_STATUS);
        statusBar.setPadding(dp(8), 0, dp(8), 0);
        statusBarView = statusBar;

        TextView branch = tv("工作区", 10, 0xFFFFFFFF);
        branch.setPadding(dp(2), 0, dp(8), 0);
        statusBar.addView(branch);
        statusBranchView = branch;

        statusProblems = tv("错误 0  警告 0", 10, 0xFFFFFFFF);
        statusProblems.setPadding(dp(2), 0, dp(8), 0);
        statusProblems.setOnClickListener(v -> togglePanel(TerminalPanelView.TAB_PROBLEMS));
        statusBar.addView(statusProblems);

        statusTerminal = tv("终端", 10, 0xFFFFFFFF);
        statusTerminal.setPadding(dp(2), 0, dp(8), 0);
        statusTerminal.setOnClickListener(v -> togglePanel(TerminalPanelView.TAB_TERMINAL));
        statusBar.addView(statusTerminal);

        fullStackGridBtn = new ImageView(this);
        fullStackGridBtn.setImageResource(R.drawable.ic_fullstack_grid);
        fullStackGridBtn.setColorFilter(0xFFCCCCCC);
        fullStackGridBtn.setPadding(dp(4), dp(4), dp(4), dp(4));
        fullStackGridBtn.setContentDescription("展开全栈工作台");
        fullStackGridBtn.setOnClickListener(v -> toggleFullStackPanel());
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        gridLp.leftMargin = dp(2);
        statusBar.addView(fullStackGridBtn, gridLp);

        View spacer = new View(this);
        statusBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        statusPos = tv("行 1, 列 1", 10, 0xFFFFFFFF);
        statusPos.setPadding(dp(4), 0, dp(6), 0);
        statusPos.setOnClickListener(v -> showGotoLine());
        statusBar.addView(statusPos);

        statusSpaces = tv("空格: 4", 10, 0xFFFFFFFF);
        statusSpaces.setPadding(dp(4), 0, dp(6), 0);
        statusSpaces.setOnClickListener(v -> showSettings());
        statusBar.addView(statusSpaces);

        statusEncoding = tv("UTF-8", 10, 0xFFFFFFFF);
        statusEncoding.setPadding(dp(4), 0, dp(4), 0);
        statusEncoding.setOnClickListener(v -> showEncodingInfo());
        statusBar.addView(statusEncoding);

        statusEol = tv("LF", 10, 0xFFFFFFFF);
        statusEol.setPadding(dp(4), 0, dp(6), 0);
        statusEol.setOnClickListener(v -> showEolPicker());
        statusBar.addView(statusEol);

        statusLang = tv("纯文本", 10, 0xFFFFFFFF);
        statusLang.setPadding(dp(4), 0, dp(0), 0);
        statusLang.setOnClickListener(v -> showLanguagePicker());
        statusBar.addView(statusLang);

        column.addView(statusBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24)));
        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------- 侧边栏遮罩 + 抽屉 ----------
        scrim = new View(this);
        scrim.setBackgroundColor(0x99000000);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(v -> closeSidebar());
        FrameLayout.LayoutParams scrimLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        scrimLp.leftMargin = dp(44);
        scrimLp.topMargin = dp(38);
        scrimLp.bottomMargin = dp(24);
        root.addView(scrim, scrimLp);

        sidebar = new SidebarView(this);
        sidebar.setVisibility(View.GONE);
        FrameLayout.LayoutParams sideLp = new FrameLayout.LayoutParams(dp(prefs.sidebarWidth()), ViewGroup.LayoutParams.MATCH_PARENT);
        sideLp.gravity = Gravity.START;
        sideLp.leftMargin = dp(44);
        sideLp.topMargin = dp(38);
        sideLp.bottomMargin = dp(24);
        root.addView(sidebar, sideLp);

        // 全栈工作台固定在左侧（覆盖文件栏/编辑区左侧），不再占用底部纵向空间；
        // 仿 Meteor Client ClickGUI：窄分类栏 + 右侧内容列，紧凑单列列表。
        FrameLayout.LayoutParams fsLp = new FrameLayout.LayoutParams(
                Math.min(dp(336), Math.max(dp(240), getResources().getDisplayMetrics().widthPixels - dp(54))),
                ViewGroup.LayoutParams.MATCH_PARENT);
        fsLp.gravity = Gravity.START;
        fsLp.leftMargin = dp(44);
        fsLp.topMargin = dp(38);
        fsLp.bottomMargin = dp(24);
        root.addView(fullStackPanel, fsLp);

        setContentView(root);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            try {
                Rect r = new Rect();
                root.getRootView().getWindowVisibleDisplayFrame(r);
                int screenH = getResources().getDisplayMetrics().heightPixels;
                int diff = screenH - r.bottom;
                updateImeState(diff > dp(120));
            } catch (Exception ignored) {
            }
        });
    }

    private void toggleFullStackPanel() {
        setFullStackPanelVisible(fullStackPanel == null || fullStackPanel.getVisibility() != View.VISIBLE);
    }

    private void setFullStackPanelVisible(boolean show) {
        if (fullStackPanel == null) return;
        if (show) {
            // 与左侧文件侧栏互斥，避免两个抽屉重叠。
            try { closeSidebar(); } catch (Throwable ignored) {}
        }
        fullStackPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) fullStackPanel.bringToFront();
        if (fullStackGridBtn != null) {
            fullStackGridBtn.setColorFilter(show ? 0xFFFFFFFF : 0xFFCCCCCC);
            fullStackGridBtn.setBackgroundColor(show ? 0xFF37373D : 0x00000000);
            fullStackGridBtn.setContentDescription(show ? "收起全栈工作台" : "展开全栈工作台");
        }
        if (show && fullStackPanel != null) {
            fullStackPanel.selectTab(0);
        }
    }

    // ================================================================ 事件绑定

    private void wireEvents() {
        editor.applyPrefs(prefs);
        fileDock.setListener(new FileDockView.Listener() {
            @Override
            public void onSelectTab(int index) {
                selectTab(index);
                editor.focusEditor();
            }

            @Override
            public void onCloseTab(int index) {
                closeTab(index);
            }

            @Override
            public void onOpenFile(Entry e) {
                if (fs != null) openEntry(fs, e, -1);
            }

            @Override
            public void onQuickOpen() {
                showQuickPick("");
            }

            @Override
            public void onCollapse() {
                setFileDockVisible(false, true);
            }

            @Override
            public void onNewFile() {
                showNewFileDialog(fs == null ? null : fs.rootId());
            }

            @Override
            public void onFileLongPress(Entry e) {
                showFileLongPressMenu(e);
            }
        });
        symbolBar.setListener(sym -> {
            if (activeTab < 0) return;
            switch (sym) {
                case "撤销": editor.undo(); break;
                case "重做": editor.redo(); break;
                case "保存": saveActive(false); break;
                case "⇥":
                    editor.insertTab();
                    break;
                case "↵": editor.insertText("\n"); break;
                default: editor.insertText(sym); break;
            }
            editor.focusEditor();
        });
        editor.setListener(new CodeEditorView.Listener() {
            @Override
            public void onContentChanged() {
                if (activeTab >= 0 && activeTab < tabs.size()) {
                    Tab cur = tabs.get(activeTab);
                    boolean wasDirty = cur.state.dirty;
                    // 以编辑器真实状态为准：普通编辑为未保存，AI 同步磁盘内容后保持干净
                    cur.state.dirty = editor.isDirty();
                    // 只在“干净/未保存”状态变化时重建标签栏，避免每次按键都重建视图
                    if (wasDirty != cur.state.dirty) refreshTabs();
                }
                if (prefs.autoSave()) {
                    ui.removeCallbacks(autoSaveRunnable);
                    ui.postDelayed(autoSaveRunnable, 1200);
                }
                scheduleMetaRefresh();
                if (findBar.getVisibility() == View.VISIBLE && !findInput.getText().toString().isEmpty()) {
                    if (findRegex) editor.refreshFindRegex(findInput.getText().toString(), findCaseSensitive, findWholeWord);
                    else editor.refreshFind(findInput.getText().toString(), findCaseSensitive, findWholeWord);
                    updateFindCount();
                }
                updateStatus();
            }

            @Override
            public void onCursorChanged() {
                updateStatus();
                refreshBreadcrumbIfNeeded();
            }

            @Override
            public void onStateChanged() {
                if (findBar.getVisibility() == View.VISIBLE) updateFindCount();
            }

            @Override
            public boolean onEditorShortcut(KeyEvent event) {
                return handleEditorShortcut(event);
            }
        });

        activityBar.setOnSelectListener(idx -> {
            switch (idx) {
                case ActivityBarView.IDX_EXPLORER:
                    toggleSidebar(SidebarView.MODE_EXPLORER);
                    break;
                case ActivityBarView.IDX_SEARCH:
                    toggleSidebar(SidebarView.MODE_SEARCH);
                    break;
                case ActivityBarView.IDX_SOURCE:
                    toggleSidebar(SidebarView.MODE_SOURCE);
                    break;
                case ActivityBarView.IDX_RUN:
                    toggleSidebar(SidebarView.MODE_RUN);
                    break;
                case ActivityBarView.IDX_EXTENSIONS:
                    toggleSidebar(SidebarView.MODE_EXTENSIONS);
                    break;
                case ActivityBarView.IDX_FILES:
                    toggleFileDock();
                    break;
                case ActivityBarView.IDX_SETTINGS:
                    showSettings();
                    break;
            }
        });

        sidebar.setListener(new SidebarView.Listener() {
            @Override
            public void onOpenFile(Entry e, int line) {
                openEntry(fs, e, line);
            }

            @Override
            public void onNewFile(String parentDirId) {
                showNewFileDialog(parentDirId);
            }

            @Override
            public void onNewFolder(String parentDirId) {
                showNewFolderDialog(parentDirId);
            }

            @Override
            public void onRename(Entry e) {
                showRenameDialog(e);
            }

            @Override
            public void onDelete(Entry e) {
                confirmDelete(e);
            }

            @Override
            public void onCompileFile(Entry e) {
                compileFileFromEntry(e);
            }

            @Override
            public void onCreateShortcut(Entry e) {
                createShortcutForEntry(e);
            }

            @Override
            public void onOutlineItem(int line) {
                editor.gotoLine(line);
                closeSidebar();
                editor.focusEditor();
            }

            @Override
            public void onRefreshOutline() {
                refreshOutlineNow();
                refreshTimelineNow();
            }

            @Override
            public void onSelectTab(int tabIndex) {
                selectTab(tabIndex);
                closeSidebar();
            }

            @Override
            public void onRestoreSnapshot(HistoryStore.Snapshot snap, String label) {
                confirmRestoreSnapshot(snap, label);
            }

            @Override
            public void onRunInTerminal() {
                runCurrentFileInTerminal();
            }

            @Override
            public void onOpenTerminal() {
                closeSidebar();
                openTerminal();
            }

            @Override
            public void onRunBuiltin() {
                closeSidebar();
                runCurrentFile();
            }

            @Override
            public void onRunToolchain() {
                closeSidebar();
                compileAndRunCurrent();
            }

            @Override
            public void onOpenGitDiff(GitManager.Change change) {
                closeSidebar();
                openGitDiff(change);
            }

            @Override
            public void onGitRefresh() {
                refreshGitNow();
            }

            @Override
            public void onRunPlugin(String path) {
                closeSidebar();
                runPlugin(path);
            }

            @Override
            public void onDeletePlugin(String path) {
                confirmDeletePlugin(path);
            }

            @Override
            public void onEditPlugin(String path) {
                closeSidebar();
                openPluginInEditor(path);
            }

            @Override
            public void onRefreshPlugins() {
                refreshPlugins();
                toast("已刷新插件与语言包（" + plugins.size() + " 个插件）");
            }

            @Override
            public void onCreatePlugin() {
                closeSidebar();
                showCreatePluginDialog();
            }

            @Override
            public void onImportPlugin() {
                closeSidebar();
                pickPluginFile();
            }

            @Override
            public void onOpenPluginCenter() {
                closeSidebar();
                showPluginCenterDialog();
            }

            @Override
            public void onCreateSamplePlugins() {
                int n = PluginManager.createSamples(MainActivity.this);
                refreshPlugins();
                toast(n > 0 ? "已创建 " + n + " 个示例插件（Python / JS / Shell / Java / C++）" : "示例插件已存在");
            }

            @Override
            public void onDownloadLanguagePack(String id) {
                final LanguagePackManager.Pack p = LanguagePackManager.byId(id);
                if (p == null) return;
                LanguagePackManager.promptInstall(MainActivity.this, p, () -> {
                    refreshLanguagePacks();
                    refreshMetaNow();
                    toast("语言包已就绪：" + p.name);
                });
            }
        });

        tabStrip.setListener(new TabStripView.Listener() {
            @Override
            public void onSelectTab(int index) {
                selectTab(index);
            }

            @Override
            public void onCloseTab(int index) {
                closeTab(index);
            }
        });

        welcome.setListener(new WelcomeView.Listener() {
            @Override
            public void onNewFile() {
                showNewFileDialog(fs == null ? null : fs.rootId());
            }

            @Override
            public void onOpenFile() {
                pickOpenFile();
            }

            @Override
            public void onOpenFolder() {
                pickFolder();
            }

            @Override
            public void onOpenSample() {
                openSample();
            }

            @Override
            public void onOpenRecent(String path) {
                openRecent(path);
            }

            @Override
            public void onOpenShortcuts() {
                showShortcutsHelp();
            }

            @Override
            public void onOpenSettings() {
                showSettings();
            }

            @Override
            public void onOpenCommands() {
                showQuickPick(">");
            }

            @Override
            public void onOpenTerminal() {
                closeSidebar();
                openTerminal();
            }

            @Override
            public void onOpenCompiler() {
                showToolchainInfo();
            }

            @Override
            public void onOpenReverseStudio() {
                startActivity(new Intent(MainActivity.this, ReverseStudioActivity.class));
            }

            @Override
            public void onOpenAiStudio() {
                openAiSplit();
            }
        });

        findInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                runFind();
            }
        });
        findInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                editor.findNext();
                updateFindCount();
                updateStatus();
                return true;
            }
            return false;
        });
    }

    // ================================================================ 工作区

    private void initWorkspace() {
        File ws = new File(getFilesDir(), "workspace");
        if (!ws.exists() || ws.list() == null || ws.list().length == 0) {
            copySample(ws);
            prefs.setSampleVersion(SAMPLE_VERSION);
        } else {
            ensureSampleVersion(ws);
        }
        fs = new LocalFs(ws.getAbsolutePath());

        String last = prefs.lastFolder();
        if (last != null && last.startsWith("content://")) {
            try {
                SafFs sfs = new SafFs(getContentResolver(), Uri.parse(last));
                sfs.list(sfs.rootId()); // 触发一次访问，验证权限是否仍有效
                fs = sfs;
            } catch (Exception ignored) {
            }
        }
        applyWorkspace(fs);
    }

    private void applyWorkspace(Fs newFs) {
        fs = newFs;
        sidebar.setWorkspace(fs);
        panel.setCwd(fs != null && fs.isLocal() ? fs.rootId() : null);
        refreshFileDock();
        updateTitle();
    }

    private void ensureSampleVersion(File ws) {
        if (prefs.sampleVersion() < SAMPLE_VERSION) {
            copySampleForce(ws);
            prefs.setSampleVersion(SAMPLE_VERSION);
        }
    }

    private void copySampleForce(File dst) {
        try {
            dst.mkdirs();
            AssetManager am = getAssets();
            String[] names = am.list("sample");
            if (names == null) return;
            for (String n : names) {
                try (InputStream in = am.open("sample/" + n)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
                    try (FileOutputStream out = new FileOutputStream(new File(dst, n))) {
                        out.write(bos.toByteArray());
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void copySample(File dst) {
        try {
            dst.mkdirs();
            AssetManager am = getAssets();
            String[] names = am.list("sample");
            if (names == null) return;
            for (String n : names) {
                File outF = new File(dst, n);
                if (outF.exists() && outF.length() > 0) continue;
                try (InputStream in = am.open("sample/" + n)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
                    try (FileOutputStream out = new FileOutputStream(new File(dst, n))) {
                        out.write(bos.toByteArray());
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void openSample() {
        File ws = new File(getFilesDir(), "workspace");
        ensureSampleVersion(ws);
        copySample(ws);
        LocalFs lfs = new LocalFs(ws.getAbsolutePath());
        prefs.setLastFolder("");
        applyWorkspace(lfs);
        for (Entry e : lfs.list(lfs.rootId())) {
            if (e.name.equals("Main.java")) {
                openEntry(lfs, e, -1);
                return;
            }
        }
        toast("示例工作区已就绪");
    }

    private void snapshotBeforeWrite(Tab t) {
        try {
            if (t == null || t.fs == null || t.entry == null || t.state == null) return;
            String old = t.fs.read(t.entry.id);
            if (old != null && !old.isEmpty() && !old.equals(t.state.content)) {
                history.snapshot(t.histKey, old);
            }
        } catch (Exception ignored) {
        }
    }

    private void confirmRestoreSnapshot(final HistoryStore.Snapshot snap, final String label) {
        if (snap == null) return;
        if (activeTab < 0) {
            toast("请先打开一个文件");
            return;
        }
        String content = history.read(snap);
        if (content == null) {
            toast("读取快照失败");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("恢复本地历史？")
                .setMessage("将用快照 \"" + label + "\" 替换当前编辑器的内容。\n恢复后内容处于未保存状态，可继续编辑或保存。")
                .setPositiveButton("恢复", (d, w) -> {
                    editor.applyExternalContent(content);
                    closeSidebar();
                    toast("已恢复到 " + label);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================================================================ 标签页 / 打开文件

    private void openEntry(Fs sourceFs, Entry e, int line) {
        if (sourceFs == null || e == null) return;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (t.entry.id.equals(e.id) && t.fs == sourceFs) {
                selectTab(i);
                if (line >= 0) editor.gotoLine(line);
                if (sidebarOpen) closeSidebar();
                return;
            }
        }
        String content = sourceFs.read(e.id);
        if (content == null) {
            toast("无法读取：" + e.name);
            return;
        }
        saveCurrentState();
        Tab t = new Tab();
        t.fs = sourceFs;
        t.entry = e;
        t.name = e.name;
        t.lang = NativeCore.detectLang(e.name);
        LanguagePackManager.Pack extraPack = LanguagePackManager.byFilename(e.name);
        if (extraPack != null) {
            if (LanguagePackManager.isInstalled(this, extraPack.id) || isBuiltinLangId(extraPack.id)) {
                // 内置语法高亮已覆盖 Go / Rust / Ruby / PHP / C# / Kotlin / Swift / Lua / Dart / R，
                // 不再要求联网下载语言包（扩展面板中仍可按需下载官方 language-configuration.json）。
                t.lang = extraPack.id;
            } else {
                t.lang = "plaintext";
                pendingPackForOpen = extraPack;
            }
        }
        t.histKey = HistoryStore.keyFor(sourceFs.name(), e.id);
        if (sourceFs.isLocal()) {
            prefs.addRecent(e.id);
            if (welcome != null) welcome.setRecent(prefs.recentFiles());
        }
        editor.setContent(content, t.lang);
        t.state = editor.exportState();
        tabs.add(t);
        activeTab = tabs.size() - 1;
        showEditor();
        if (line >= 0) editor.gotoLine(line);
        panel.logOutput("[文件] 打开 " + e.name + "（" + content.length() + " 字符，语言 " + t.lang + "）");
        refreshTabs();
        refreshBreadcrumb();
        refreshStatus();
        refreshOutlineNow();
        refreshMetaNow();
        editor.focusEditor();
        if (sidebarOpen) closeSidebar();
        if (pendingPackForOpen != null) {
            final LanguagePackManager.Pack pack = pendingPackForOpen;
            pendingPackForOpen = null;
            final Tab tab = t;
            LanguagePackManager.promptInstall(this, pack, () -> {
                if (!tabs.contains(tab)) return;
                tab.lang = pack.id;
                if (activeTab >= 0 && tabs.get(activeTab) == tab) {
                    editor.setLang(pack.id);
                    saveCurrentState();
                    refreshOutlineNow();
                    refreshMetaNow();
                    updateStatus();
                    refreshBreadcrumb();
                    toast("已启用 " + pack.name + " 语言模式");
                }
            });
        }
    }

    private void selectTab(int idx) {
        if (idx < 0 || idx >= tabs.size()) return;
        if (idx == activeTab) return;
        saveCurrentState();
        activeTab = idx;
        Tab t = tabs.get(idx);
        editor.importState(t.state);
        showEditor();
        refreshTabs();
        refreshBreadcrumb();
        refreshStatus();
        refreshOutlineNow();
        refreshMetaNow();
    }

    private void closeTab(int idx) {
        if (idx < 0 || idx >= tabs.size()) return;
        saveCurrentState();
        final Tab t = tabs.get(idx);
        if (t.state != null && t.state.dirty) {
            new AlertDialog.Builder(this)
                    .setTitle("是否保存 “" + t.name + "”？")
                    .setMessage("关闭前保存更改，或者放弃更改。")
                    .setPositiveButton("保存", (d, w) -> {
                        if (saveTab(t)) doCloseTab(idx);
                    })
                    .setNegativeButton("不保存", (d, w) -> doCloseTab(idx))
                    .setNeutralButton("取消", null)
                    .show();
        } else {
            doCloseTab(idx);
        }
    }

    private boolean saveTab(Tab t) {
        if (t == null) return false;
        if (activeTab >= 0 && activeTab < tabs.size() && tabs.get(activeTab) == t) {
            return saveActive(false);
        }
        snapshotBeforeWrite(t);
        boolean ok = t.fs.write(t.entry.id, t.state.content);
        if (ok) {
            t.state.dirty = false;
            panel.logOutput("[文件] 保存 " + t.name + "（" + t.state.content.length() + " 字符）");
            refreshTabs();
            toast("已保存 " + t.name);
        } else {
            toast("保存失败：" + t.name);
        }
        return ok;
    }

    private void doCloseTab(int idx) {
        tabs.remove(idx);
        if (tabs.isEmpty()) {
            activeTab = -1;
            showWelcome();
            refreshTabs();
            return;
        }
        if (idx == activeTab) {
            activeTab = Math.min(idx, tabs.size() - 1);
            editor.importState(tabs.get(activeTab).state);
        } else if (idx < activeTab) {
            activeTab--;
        }
        showEditor();
        refreshTabs();
        refreshBreadcrumb();
        refreshStatus();
        refreshOutlineNow();
        refreshMetaNow();
    }

    private void saveCurrentState() {
        if (activeTab >= 0 && activeTab < tabs.size()) {
            Tab t = tabs.get(activeTab);
            t.state = editor.exportState();
            t.lang = editor.getLang();
        }
    }

    private boolean saveActive(boolean silent) {
        if (activeTab < 0 || activeTab >= tabs.size()) return false;
        saveCurrentState();
        Tab t = tabs.get(activeTab);
        snapshotBeforeWrite(t);
        boolean ok = t.fs.write(t.entry.id, t.state.content);
        if (ok) {
            t.state.dirty = false;
            editor.markSaved();
            panel.logOutput("[文件] 保存 " + t.name + "（" + t.state.content.length() + " 字符）");
            refreshTabs();
            if (!silent) toast("已保存 " + t.name);
        } else if (!silent) {
            toast("保存失败：" + t.name);
        }
        return ok;
    }

    private void autoSaveActive() {
        if (activeTab >= 0 && activeTab < tabs.size()) {
            Tab t = tabs.get(activeTab);
            if (editor.isDirty()) saveActive(true);
        }
    }

    private void saveAll() {
        int n = 0;
        for (Tab t : tabs) {
            if (t.state == null || !t.state.dirty) continue;
            if (activeTab >= 0 && t == tabs.get(activeTab)) {
                if (saveActive(true)) n++;
            } else {
                snapshotBeforeWrite(t);
                if (t.fs.write(t.entry.id, t.state.content)) {
                    t.state.dirty = false;
                    panel.logOutput("[文件] 保存 " + t.name + "（" + t.state.content.length() + " 字符）");
                    n++;
                }
            }
        }
        refreshTabs();
        toast(n == 0 ? "没有需要保存的文件" : "已保存 " + n + " 个文件");
    }

    private void refreshTabs() {
        if (tabs.isEmpty()) {
            tabStrip.setEmpty();
        } else {
            List<TabStripView.TabInfo> infos = new ArrayList<>();
            for (int i = 0; i < tabs.size(); i++) {
                Tab t = tabs.get(i);
                TabStripView.TabInfo info = new TabStripView.TabInfo();
                info.name = t.name;
                info.dirty = t.state != null && t.state.dirty;
                info.active = i == activeTab;
                infos.add(info);
            }
            tabStrip.setTabs(infos, activeTab);
        }
        refreshScmNow();
        refreshTimelineNow();
        refreshFileDock();
        updateTitle();
    }

    private void showEditor() {
        welcome.setVisibility(View.GONE);
        editor.setVisibility(View.VISIBLE);
        tabStrip.setVisibility(View.VISIBLE);
        breadcrumb.setVisibility(pluginOverlay != null && pluginOverlay.uiBool("hideBreadcrumb", false) ? View.GONE : View.VISIBLE);
        if (symbolBar != null) symbolBar.setVisibility(symbolBarAllowed() ? View.VISIBLE : View.GONE);
        applyDockVisibility();
    }

    private void showWelcome() {
        welcome.setVisibility(View.VISIBLE);
        editor.setVisibility(View.GONE);
        tabStrip.setVisibility(View.GONE);
        breadcrumb.setVisibility(View.GONE);
        findBar.setVisibility(View.GONE);
        if (symbolBar != null) symbolBar.setVisibility(View.GONE);
        if (fileDock != null) fileDock.setVisibility(View.GONE);
        if (editor != null) editor.setMinimapDp(60);
        editor.clearFind();
        statusPos.setText("行 1, 列 1");
        statusLang.setText("纯文本");
        statusSpaces.setText((prefs.insertSpaces() ? "空格: " : "制表符: ") + prefs.tabSize());
        statusEncoding.setText("UTF-8");
        statusEol.setText("LF");
        analyzeGen++;
        if (editor != null) editor.setDiagnostics("[]");
        if (panel != null) panel.setDiagnostics("[]");
        statusProblems.setText("错误 0  警告 0");
        if (welcome != null) welcome.setRecent(prefs.recentFiles());
    }

    private void refreshBreadcrumb() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            breadcrumb.setText("");
            return;
        }
        Tab t = tabs.get(activeTab);
        String rel = t.name;
        String path = t.fs.pathOf(t.entry.id);
        if (path != null) {
            String rootPath = t.fs.rootId();
            if (path.startsWith(rootPath)) {
                String sub = path.substring(rootPath.length());
                if (sub.startsWith("/")) sub = sub.substring(1);
                if (!sub.isEmpty()) rel = sub.replace("/", "  ›  ");
            }
        }
        String sym = currentSymbolName();
        String badge;
        if (RuntimeEngine.isBuiltIn(t.lang)) {
            badge = RuntimeEngine.runtimeName(t.lang) + " 内置运行时";
        } else if ("shell".equals(t.lang)) {
            badge = "终端运行";
        } else if (LanguagePackManager.byId(t.lang) != null) {
            badge = isBuiltinLangId(t.lang)
                    ? langDisplay(t.lang) + " · 内置工具链"
                    : langDisplay(t.lang) + " 语言包";
        } else if (hasRealToolchain(t.lang)) {
            badge = langDisplay(t.lang) + " · 内置工具链";
        } else {
            badge = "";
        }
        breadcrumb.setText(t.fs.name() + "  ›  " + rel + (sym.isEmpty() ? "" : "  ›  " + sym)
                + (badge.isEmpty() ? "" : "   ·   " + badge));
    }

    /** 从已缓存的大纲中找出光标所在符号（用于面包屑） */
    private String currentSymbolName() {
        if (activeTab < 0 || outlineCacheJson == null || outlineCacheJson.equals("[]")) return "";
        try {
            int line = editor.getLineCol()[0] - 1;
            JSONArray arr = new JSONArray(outlineCacheJson);
            String name = "";
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (o.optInt("line") <= line) name = o.optString("name");
                else break;
            }
            return name;
        } catch (Exception e) {
            return "";
        }
    }

    private void updateTitle() {
        if (titleView == null) return;
        if (activeTab >= 0 && activeTab < tabs.size()) {
            Tab t = tabs.get(activeTab);
            titleView.setText(t.name + "  —  " + t.fs.name());
        } else {
            titleView.setText("VS Code PE" + (fs != null ? "  —  " + fs.name() : ""));
        }
    }

    // ================================================================ 状态栏 / 大纲 / 统计

    private void refreshStatus() {
        updateStatus();
    }

    private void updateStatus() {
        if (activeTab < 0) {
            statusPos.setText("行 1, 列 1");
            statusLang.setText("纯文本");
            return;
        }
        int[] lc = editor.getLineCol();
        String pos = "行 " + lc[0] + ", 列 " + lc[1];
        if (editor.hasSelection()) {
            pos += " (" + (editor.getSelEnd() - editor.getSelStart()) + ")";
        }
        statusPos.setText(pos);
        statusLang.setText(langDisplay(editor.getLang()));
        statusSpaces.setText((editor.isInsertSpacesEffective() ? "空格: " : "制表符: ") + editor.getTabSizeEffective());
        statusEncoding.setText("UTF-8");
        statusEol.setText(editor.isCrlf() ? "CRLF" : "LF");
    }

    private final Runnable metaRunnable = () -> {
        if (sidebarOpen) refreshOutlineNow();
        refreshMetaNow();
    };

    private void scheduleMetaRefresh() {
        ui.removeCallbacks(metaRunnable);
        ui.postDelayed(metaRunnable, 420);
    }

    private void refreshOutlineNow() {
        if (activeTab < 0) {
            outlineCacheJson = "[]";
            sidebar.setOutline("[]");
            return;
        }
        outlineCacheJson = NativeCore.outline(editor.getText(), editor.getLang());
        sidebar.setOutline(outlineCacheJson);
        refreshBreadcrumb();
    }

    private void refreshScmNow() {
        List<SidebarView.ScmChange> changes = new ArrayList<>();
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (t.state != null && t.state.dirty) {
                SidebarView.ScmChange c = new SidebarView.ScmChange();
                c.name = t.name;
                c.detail = t.fs.name();
                c.tabIndex = i;
                changes.add(c);
            }
        }
        if (sidebar != null) sidebar.setScmChanges(changes);
        if (activityBar != null) activityBar.setBadge(ActivityBarView.IDX_SOURCE, changes.size());
        refreshGitNow();
    }

    /** 异步刷新真实 Git 状态（仅本地工作区且存在 .git 时调用内置 git）。 */
    private void refreshGitNow() {
        if (sidebar == null) return;
        if (fs == null || !fs.isLocal()) {
            sidebar.setGitStatus(new GitManager.Status());
            return;
        }
        final java.io.File root = new java.io.File(fs.rootId());
        if (!new java.io.File(root, ".git").exists()) {
            sidebar.setGitStatus(new GitManager.Status());
            return;
        }
        if (!ToolchainManager.isReady(this)) {
            GitManager.Status pending = new GitManager.Status();
            pending.message = "内置 Git 工具链正在准备中…";
            sidebar.setGitStatus(pending);
            return;
        }
        if (gitRefreshing) return;
        gitRefreshing = true;
        new Thread(() -> {
            final GitManager.Status st = GitManager.status(MainActivity.this, root);
            runOnUiThread(() -> {
                gitRefreshing = false;
                if (sidebar != null) sidebar.setGitStatus(st);
            });
        }, "git-status").start();
    }

    private void refreshTimelineNow() {
        if (sidebar == null) return;
        if (activeTab < 0 || activeTab >= tabs.size()) {
            sidebar.setTimeline(new ArrayList<>());
        } else {
            sidebar.setTimeline(history.list(tabs.get(activeTab).histKey));
        }
    }

    private void refreshBreadcrumbIfNeeded() {
        if (breadcrumb != null && breadcrumb.getVisibility() == View.VISIBLE) refreshBreadcrumb();
    }

    private void refreshMetaNow() {
        if (activeTab < 0) {
            analyzeGen++;
            panel.setStats("未打开文件");
            panel.setDiagnostics("[]");
            editor.setDiagnostics("[]");
            statusProblems.setText("错误 0  警告 0");
            return;
        }
        final String text = editor.getText();
        final String lang = editor.getLang();
        final int tabAtStart = activeTab;
        String stats = NativeCore.stats(text);
        String pretty = stats;
        try {
            JSONObject o = new JSONObject(stats);
            pretty = o.optInt("lines") + " 行 · " + o.optInt("chars") + " 字符 · " + o.optInt("words") + " 词 · "
                    + o.optInt("bytes") + " 字节 · 语言 " + langDisplay(lang)
                    + (RuntimeEngine.isBuiltIn(lang) ? " · 内置 " + RuntimeEngine.runtimeName(lang) : "")
                    + (!RuntimeEngine.isBuiltIn(lang) && hasRealToolchain(lang) ? " · 内置工具链" : "");
        } catch (Exception ignored) {
        }
        panel.setStats(pretty);
        final int gen = ++analyzeGen;
        new Thread(() -> {
            final String diag = NativeCore.analyze(text, lang);
            ui.post(() -> {
                if (gen != analyzeGen || activeTab != tabAtStart) return;
                applyDiagnostics(diag);
            });
        }, "vscm-analyze").start();
    }

    private void applyDiagnostics(String diag) {
        if (diag == null) diag = "[]";
        panel.setDiagnostics(diag);
        editor.setDiagnostics(diag);
        int errs = 0, warns = 0;
        try {
            JSONArray arr = new JSONArray(diag);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if ("warning".equals(o.optString("severity", "error"))) warns++;
                else errs++;
            }
        } catch (Exception ignored) {
        }
        statusProblems.setText("错误 " + errs + "  警告 " + warns);
    }

    private String errorsToJson(List<RuntimeEngine.Diag> errs) {
        JSONArray arr = new JSONArray();
        for (RuntimeEngine.Diag d : errs) {
            try {
                JSONObject o = new JSONObject();
                o.put("line", d.line);
                o.put("col", d.col);
                o.put("msg", d.msg);
                o.put("severity", d.severity);
                o.put("rule", d.rule);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr.toString();
    }

    private String langDisplay(String id) {
        for (int i = 0; i < LANG_IDS.length; i++) {
            if (LANG_IDS[i].equals(id)) return LANG_NAMES[i];
        }
        LanguagePackManager.Pack p = LanguagePackManager.byId(id);
        if (p != null) return p.name;
        return "纯文本";
    }

    // ================================================================ 侧边栏 / 面板

    private void toggleSidebar(int mode) {
        if (sidebarOpen && sidebarMode == mode) {
            closeSidebar();
            return;
        }
        if (fullStackPanel != null && fullStackPanel.getVisibility() == View.VISIBLE) {
            setFullStackPanelVisible(false);
        }
        sidebarMode = mode;
        hideKeyboard();
        activityBar.setSelected(mode);
        sidebar.setMode(mode);
        if (mode == SidebarView.MODE_SOURCE) {
            refreshScmNow();
            refreshTimelineNow();
        } else if (mode == SidebarView.MODE_EXPLORER) {
            refreshOutlineNow();
            refreshTimelineNow();
        } else if (mode == SidebarView.MODE_SEARCH) {
            refreshMetaNow();
        }
        sidebar.setVisibility(View.VISIBLE);
        sidebar.setTranslationX(-dp(prefs.sidebarWidth()));
        sidebar.animate().translationX(0).setDuration(190).start();
        scrim.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(190).start();
        sidebarOpen = true;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View f = getCurrentFocus();
        if (imm != null && f != null) imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    private void closeSidebar() {
        if (!sidebarOpen) return;
        sidebarOpen = false;
        sidebar.animate().translationX(-dp(prefs.sidebarWidth())).setDuration(160).withEndAction(() -> sidebar.setVisibility(View.GONE)).start();
        scrim.animate().alpha(0f).setDuration(160).withEndAction(() -> scrim.setVisibility(View.GONE)).start();
        applyDockVisibility();
    }

    private void togglePanel(int tabIdx) {
        if (panelVisible && panel.getTab() == tabIdx) {
            setPanelVisible(false);
            return;
        }
        setPanelVisible(true);
        panel.showTab(tabIdx);
        if (tabIdx == TerminalPanelView.TAB_PROBLEMS) refreshMetaNow();
    }

    private void setPanelVisible(boolean visible) {
        panelVisible = visible;
        panel.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            panel.setCwd(fs != null && fs.isLocal() ? fs.rootId() : null);
        }
    }

    // ================================================================ 查找 / 替换

    private void openFind(boolean replace) {
        if (activeTab < 0) {
            toast("请先打开一个文件");
            return;
        }
        findBar.setVisibility(View.VISIBLE);
        replaceRow.setVisibility(replace ? View.VISIBLE : View.GONE);
        if (editor.hasSelection()) {
            String sel = editor.getText().substring(editor.getSelStart(), editor.getSelEnd());
            if (!sel.contains("\n") && sel.length() > 0 && sel.length() < 80) {
                findInput.setText(sel);
                findInput.setSelection(findInput.getText().length());
            }
        }
        findInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT);
        updateFindToggles();
        runFind();
    }

    private void closeFind() {
        findBar.setVisibility(View.GONE);
        editor.clearFind();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(findInput.getWindowToken(), 0);
        editor.requestFocus();
    }

    private void runFind() {
        if (findBar.getVisibility() != View.VISIBLE) return;
        String q = findInput.getText().toString();
        if (q.isEmpty()) {
            editor.clearFind();
        } else if (findRegex) {
            editor.findRegex(q, findCaseSensitive, findWholeWord);
        } else {
            editor.find(q, findCaseSensitive, findWholeWord);
        }
        updateFindCount();
        updateStatus();
    }

    private void updateFindCount() {
        String err = editor.lastFindError();
        if (err != null && !err.isEmpty()) {
            findCount.setText("正则错");
            return;
        }
        int count = editor.findCount();
        if (count == 0) {
            findCount.setText(findInput.getText().length() == 0 ? "0/0" : "无结果");
        } else {
            findCount.setText((editor.findCurrentIndex() + 1) + "/" + count);
        }
    }

    private void updateFindToggles() {
        findCase.setTextColor(findCaseSensitive ? 0xFFFFFFFF : 0xFF8A8A8A);
        findCase.setBackgroundColor(findCaseSensitive ? 0xFF0E639C : 0x00000000);
        findWord.setTextColor(findWholeWord ? 0xFFFFFFFF : 0xFF8A8A8A);
        findWord.setBackgroundColor(findWholeWord ? 0xFF0E639C : 0x00000000);
        if (findRegexToggle != null) {
            findRegexToggle.setTextColor(findRegex ? 0xFFFFFFFF : 0xFF8A8A8A);
            findRegexToggle.setBackgroundColor(findRegex ? 0xFF0E639C : 0x00000000);
        }
    }

    // ================================================================ 文件操作

    private View padView(View v) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), dp(4));
        f.addView(v);
        return f;
    }

    private EditText dialogEdit(String hint, String text) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(text);
        et.setTextColor(0xFFE7E7E7);
        et.setHintTextColor(0xFF8A8A8A);
        et.setTextSize(14);
        et.setSingleLine(true);
        et.setSelectAllOnFocus(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return et;
    }

    private void showNewFileDialog(String parentDirId) {
        if (fs == null) return;
        final String parent = parentDirId == null ? fs.rootId() : parentDirId;
        EditText et = dialogEdit("文件名，例如 Note.java", "");
        new AlertDialog.Builder(this)
                .setTitle("新建文件")
                .setView(padView(et))
                .setPositiveButton("创建", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) return;
                    Entry e = fs.create(parent, name, false);
                    if (e == null) {
                        toast("创建失败（可能已存在同名文件）");
                        return;
                    }
                    sidebar.refreshTree();
                    openEntry(fs, e, -1);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showNewFolderDialog(String parentDirId) {
        if (fs == null) return;
        final String parent = parentDirId == null ? fs.rootId() : parentDirId;
        EditText et = dialogEdit("文件夹名，例如 src", "");
        new AlertDialog.Builder(this)
                .setTitle("新建文件夹")
                .setView(padView(et))
                .setPositiveButton("创建", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) return;
                    Entry e = fs.create(parent, name, true);
                    if (e == null) {
                        toast("创建失败");
                        return;
                    }
                    sidebar.refreshTree();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showRenameDialog(Entry e) {
        if (fs == null) return;
        EditText et = dialogEdit("新名称", e.name);
        new AlertDialog.Builder(this)
                .setTitle("重命名")
                .setView(padView(et))
                .setPositiveButton("重命名", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty() || name.equals(e.name)) return;
                    Entry ne = fs.rename(e.id, name);
                    if (ne == null) {
                        toast("重命名失败");
                        return;
                    }
                    // 更新已打开的标签
                    for (Tab t : tabs) {
                        if (t.entry.id.equals(e.id)) {
                            t.entry = ne;
                            t.name = ne.name;
                            t.lang = NativeCore.detectLang(ne.name);
                            if (activeTab >= 0 && tabs.get(activeTab) == t) {
                                editor.setLang(t.lang);
                                saveCurrentState();
                            }
                        }
                    }
                    refreshTabs();
                    refreshBreadcrumb();
                    sidebar.refreshTree();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDelete(Entry e) {
        if (fs == null) return;
        new AlertDialog.Builder(this)
                .setTitle("删除 “" + e.name + "”？")
                .setMessage(e.dir ? "文件夹及其中的所有内容将被删除，此操作不可撤销。" : "文件将被永久删除，此操作不可撤销。")
                .setPositiveButton("删除", (d, w) -> {
                    boolean ok = fs.delete(e.id);
                    if (!ok) {
                        toast("删除失败");
                        return;
                    }
                    // 关闭相关标签
                    for (int i = tabs.size() - 1; i >= 0; i--) {
                        if (tabs.get(i).entry.id.equals(e.id) || (e.dir && tabs.get(i).entry.id.startsWith(e.id))) {
                            tabs.remove(i);
                            if (i <= activeTab) activeTab--;
                        }
                    }
                    if (tabs.isEmpty()) {
                        activeTab = -1;
                        showWelcome();
                    } else if (activeTab < 0) {
                        activeTab = 0;
                    } else {
                        editor.importState(tabs.get(activeTab).state);
                        showEditor();
                    }
                    refreshTabs();
                    refreshBreadcrumb();
                    refreshStatus();
                    sidebar.refreshTree();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickOpenFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "text/*", "application/json", "application/xml", "application/javascript",
                "application/x-java-source", "application/octet-stream"
        });
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_OPEN_FILE);
        } catch (Exception e) {
            toast("系统没有可用的文件选择器");
        }
    }

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_TREE);
        } catch (Exception e) {
            toast("系统没有可用的文件夹选择器");
        }
    }

    private String queryDisplayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) {
        }
        try {
            if ("file".equals(uri.getScheme())) {
                String path = uri.getPath();
                if (path != null) {
                    int cut = path.lastIndexOf('/');
                    if (cut >= 0 && cut + 1 < path.length()) return path.substring(cut + 1);
                }
            }
        } catch (Exception ignored) {
        }
        return "文件";
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateAiTitleIcon();
        if (aiView != null) {
            try {
                syncAiWorkspace();
            } catch (Throwable ignored) {
            }
        }
        // 从外部页面返回后，同步外部改动与文件树
        try {
            if (activeTab >= 0 && activeTab < tabs.size()) {
                Tab t = tabs.get(activeTab);
                if (t != null && t.fs != null && t.fs.isLocal() && t.entry != null && !t.entry.dir && t.state != null) {
                    File f = new File(t.fs.pathOf(t.entry.id));
                    if (f.isFile()) {
                        String disk = t.fs.read(t.entry.id);
                        String shown = editor.getText();
                        if (disk != null && !disk.equals(shown)) {
                            if (!t.state.dirty) {
                                editor.applyExternalContent(disk);
                                toast("检测到外部修改，已自动刷新当前文件");
                            } else {
                                toast("当前文件已在外部被修改，保留未保存编辑");
                            }
                        }
                    }
                }
            }
            if (fs != null && fs.isLocal() && sidebar != null) sidebar.refreshTree();
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (fullStackPanel != null && fullStackPanel.onActivityResult(requestCode, resultCode, data)) return;
        if (aiView != null && aiView.handleActivityResult(requestCode, resultCode, data)) return;
        if (resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;

        if (requestCode == REQ_OPEN_FILE) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            String name = queryDisplayName(uri);
            UriFileFs ufs = new UriFileFs(getContentResolver(), uri, name);
            openEntry(ufs, new Entry(ufs.rootId(), name, false, 0), -1);
        } else if (requestCode == REQ_TREE) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            try {
                SafFs sfs = new SafFs(getContentResolver(), uri);
                prefs.setLastFolder(uri.toString());
                applyWorkspace(sfs);
                toast("已打开文件夹：" + sfs.name());
            } catch (Exception e) {
                toast("无法打开该文件夹");
            }
        } else if (requestCode == REQ_SAVE_AS) {
            saveToUri(uri);
        } else if (requestCode == REQ_PLUGIN_FILE) {
            try {
                String name = queryDisplayName(uri);
                if (name == null || name.trim().isEmpty()) name = "plugin";
                byte[] raw;
                try (InputStream in = getContentResolver().openInputStream(uri);
                     ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                    if (in == null) {
                        toast("无法读取所选文件");
                        return;
                    }
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        if (bos.size() > 40 * 1024 * 1024) {
                            toast("文件过大（上限 32 MB）");
                            return;
                        }
                    }
                    raw = bos.toByteArray();
                }
                boolean isZip = name.toLowerCase().endsWith(".zip")
                        || (raw.length >= 4 && raw[0] == 'P' && raw[1] == 'K' && (raw[2] == 3 || raw[2] == 5 || raw[2] == 7));
                if (isZip) {
                    toast("正在解压并识别插件包…");
                    PluginManager.installZip(this, name, raw, (plugin, fileCount, error) -> {
                        if (error != null) {
                            toast("ZIP 导入失败：" + error);
                            return;
                        }
                        refreshPlugins();
                        toast("已导入 ZIP 插件包：" + plugin.name + "（" + fileCount + " 个文件）");
                        StringBuilder m = new StringBuilder();
                        m.append("名称：").append(plugin.name).append("\n");
                        m.append("类型：").append(PluginManager.langDisplay(plugin.lang)).append("\n");
                        m.append("主入口：").append(plugin.fileName).append("\n");
                        m.append("文件数：").append(fileCount).append("\n");
                        m.append("位置：").append(plugin.packageDir).append("\n");
                        if (plugin.internal) m.append("状态：已启用（可在扩展面板停用）\n");
                        m.append("\n").append(plugin.desc);
                        AlertDialog.Builder bd = new AlertDialog.Builder(this)
                                .setTitle("插件包已导入")
                                .setMessage(m.toString())
                                .setNegativeButton("关闭", null);
                        if (plugin.internal) {
                            bd.setPositiveButton("编辑插件", (d, w) -> {
                                closeSidebar();
                                openPluginInEditor(plugin.path);
                            });
                        } else {
                            bd.setPositiveButton("运行", (d, w) -> runPlugin(plugin.path));
                            bd.setNeutralButton("编辑插件", (d, w) -> {
                                closeSidebar();
                                openPluginInEditor(plugin.path);
                            });
                        }
                        bd.show();
                    });
                    return;
                }
                String content = new String(raw, StandardCharsets.UTF_8);
                String lang = PluginManager.detectLangByContent(content, name);
                if (!PluginManager.isSupported(lang)) {
                    toast("无法识别这个插件文件：请使用 .zip / .vscm / .js / .sh / .cpp 等");
                    return;
                }
                if ("internal".equals(lang)) {
                    String err = InternalPluginEngine.validate(content);
                    if (err != null) {
                        toast("内部插件清单无效：" + err);
                        return;
                    }
                    if (!name.toLowerCase().endsWith(".vscm")) name = name + ".vscm";
                } else if ("javascript".equals(lang) && !name.toLowerCase().matches(".*\\.(js|mjs|cjs)$")) {
                    name = name + ".js";
                } else if ("shell".equals(lang) && !name.toLowerCase().matches(".*\\.(sh|bash)$")) {
                    name = name + ".sh";
                } else if ("cpp".equals(lang) && !name.toLowerCase().matches(".*\\.(cpp|cc|cxx)$")) {
                    name = name + ".cpp";
                } else if ("python".equals(lang) && !name.toLowerCase().endsWith(".py")) {
                    name = name + ".py";
                } else if ("java".equals(lang) && !name.toLowerCase().endsWith(".java")) {
                    name = name + ".java";
                }
                File f = PluginManager.installText(this, name, content);
                if (f == null) {
                    toast("导入失败");
                } else {
                    boolean isInternal = f.getName().toLowerCase().endsWith(".vscm");
                    if (isInternal) prefs.setInternalPluginEnabled(f.getAbsolutePath(), true);
                    refreshPlugins();
                    toast(isInternal ? "已导入并启用内部插件：" + f.getName() : "已导入插件：" + f.getName());
                }
            } catch (Exception e) {
                toast("导入失败：" + e.getMessage());
            }
        } else if (requestCode == REQ_FONT_FILE) {
            importFontFromUri(uri);
        } else if (requestCode == REQ_BG_IMAGE) {
            importBackgroundFromUri(uri);
        }
    }

    private void saveToUri(Uri uri) {
        if (activeTab < 0 || activeTab >= tabs.size()) return;
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        String name = queryDisplayName(uri);
        String content = editor.getText();
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new IllegalStateException("无法打开输出流");
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Exception e) {
            toast("保存失败：" + e.getMessage());
            return;
        }
        toast("已另存为 " + name);
        UriFileFs ufs = new UriFileFs(getContentResolver(), uri, name);
        openEntry(ufs, new Entry(ufs.rootId(), name, false, content.length()), -1);
    }

    // ================================================================ 设置 / 语言 / 跳转

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        final TextView fontLabel = tv("字号：" + prefs.fontSize() + " sp", 13, Theme.FG);
        box.addView(fontLabel);
        SeekBar seek = new SeekBar(this);
        seek.setMax(14);
        seek.setProgress(Math.max(0, Math.min(14, prefs.fontSize() - 10)));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                fontLabel.setText("字号：" + (10 + progress) + " sp");
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        box.addView(seek, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] tabChoice = {prefs.tabSize()};
        final TextView[] chips = new TextView[3];
        final int[] opts = {2, 4, 8};
        LinearLayout indentRow = new LinearLayout(this);
        indentRow.setOrientation(LinearLayout.HORIZONTAL);
        indentRow.setGravity(Gravity.CENTER_VERTICAL);
        indentRow.setPadding(0, dp(8), 0, dp(8));
        TextView indentTitle = tv("缩进宽度：", 13, Theme.FG);
        indentRow.addView(indentTitle);
        final Runnable updateChips = () -> {
            for (int i = 0; i < chips.length; i++) {
                boolean on = opts[i] == tabChoice[0];
                chips[i].setTextColor(on ? 0xFFFFFFFF : 0xFFCCCCCC);
                chips[i].setBackgroundColor(on ? 0xFF0E639C : 0xFF3C3C3C);
            }
        };
        for (int i = 0; i < opts.length; i++) {
            final int v = opts[i];
            TextView chip = tv(" " + v + " ", 13, 0xFFCCCCCC);
            chip.setPadding(dp(12), dp(5), dp(12), dp(5));
            chip.setOnClickListener(x -> {
                tabChoice[0] = v;
                updateChips.run();
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = dp(8);
            indentRow.addView(chip, clp);
            chips[i] = chip;
        }
        updateChips.run();
        box.addView(indentRow);

        // ---------- v3.0：界面与布局自定义（尺寸 / 位置） ----------
        TextView layoutTitle = tv("界面与布局（尺寸 / 位置自定义）", 12, 0xFF7CFC9A);
        layoutTitle.setTypeface(Typeface.DEFAULT_BOLD);
        layoutTitle.setPadding(0, dp(12), 0, dp(2));
        box.addView(layoutTitle);

        final float[] uiScaleVal = {prefs.uiScale()};
        final TextView uiScaleLabel = tv("界面缩放：" + Math.round(uiScaleVal[0] * 100) + "%（越小一屏信息越多）", 13, Theme.FG);
        box.addView(uiScaleLabel);
        SeekBar uiScaleSeek = new SeekBar(this);
        uiScaleSeek.setMax(50);
        uiScaleSeek.setProgress(Math.round((uiScaleVal[0] - 0.70f) * 100));
        uiScaleSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                uiScaleVal[0] = (0.70f + p / 100f);
                uiScaleLabel.setText("界面缩放：" + Math.round(uiScaleVal[0] * 100) + "%（越小一屏信息越多）");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(uiScaleSeek, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] sideWidthVal = {prefs.sidebarWidth()};
        final TextView sideWidthLabel = tv("侧边抽屉宽度：" + sideWidthVal[0] + " dp", 13, Theme.FG);
        box.addView(sideWidthLabel);
        SeekBar sideWidthSeek = new SeekBar(this);
        sideWidthSeek.setMax(180);
        sideWidthSeek.setProgress(sideWidthVal[0] - 200);
        sideWidthSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                sideWidthVal[0] = 200 + p;
                sideWidthLabel.setText("侧边抽屉宽度：" + sideWidthVal[0] + " dp");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(sideWidthSeek, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] dockWidthVal = {prefs.dockWidth()};
        final TextView dockWidthLabel = tv("文件栏宽度：" + dockWidthVal[0] + " dp", 13, Theme.FG);
        box.addView(dockWidthLabel);
        SeekBar dockWidthSeek = new SeekBar(this);
        dockWidthSeek.setMax(144);
        dockWidthSeek.setProgress(dockWidthVal[0] - 76);
        dockWidthSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                dockWidthVal[0] = 76 + p;
                dockWidthLabel.setText("文件栏宽度：" + dockWidthVal[0] + " dp");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(dockWidthSeek, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final int[] panelHeightVal = {prefs.panelHeight()};
        final TextView panelHeightLabel = tv("终端 / 问题面板高度：" + panelHeightVal[0] + " dp", 13, Theme.FG);
        box.addView(panelHeightLabel);
        SeekBar panelHeightSeek = new SeekBar(this);
        panelHeightSeek.setMax(270);
        panelHeightSeek.setProgress(panelHeightVal[0] - 110);
        panelHeightSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                panelHeightVal[0] = 110 + p;
                panelHeightLabel.setText("终端 / 问题面板高度：" + panelHeightVal[0] + " dp");
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(panelHeightSeek, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final CheckBox cbDockRight = new CheckBox(this);
        cbDockRight.setText("文件栏停靠到编辑区右侧（默认左侧）");
        cbDockRight.setTextColor(Theme.FG);
        cbDockRight.setTextSize(13);
        cbDockRight.setChecked(prefs.dockRight());
        box.addView(cbDockRight);

        // ---------- v5.3.0：字体与自由度（导入字体 / 自定义快捷符号 / 补全收藏） ----------
        TextView freedomTitle = tv("字体、背景图与自由度（v5.3.1）", 12, 0xFF7CFC9A);
        freedomTitle.setTypeface(Typeface.DEFAULT_BOLD);
        freedomTitle.setPadding(0, dp(12), 0, dp(2));
        box.addView(freedomTitle);

        final TextView fontLink = tv("编辑器字体：" + Fonts.displayName(prefs.editorFontPath()) + "…", 13, 0xFF4FC1FF);
        fontLink.setPadding(0, dp(6), 0, dp(4));
        fontLink.setOnClickListener(v -> showFontDialog());
        box.addView(fontLink);

        final TextView bgLink = tv("插件背景图：" + (prefs.backgroundImage().isEmpty() ? "未选择" : "已选择") + "（选择 / 更换图片）…", 13, 0xFF4FC1FF);
        bgLink.setPadding(0, dp(4), 0, dp(4));
        bgLink.setOnClickListener(v -> pickBackgroundImage());
        box.addView(bgLink);

        final TextView symbolLink = tv("底部快捷符号：自定义（当前 " + prefs.symbolBarItems().size() + " 个，也可长按符号栏）…", 13, 0xFF4FC1FF);
        symbolLink.setPadding(0, dp(4), 0, dp(4));
        symbolLink.setOnClickListener(v -> {
            if (symbolBar != null) symbolBar.showCustomizeDialog();
        });
        box.addView(symbolLink);

        final TextView favLink = tv("语法补全收藏：" + prefs.favoriteCompletions().size() + " 项（输入首字母优先置顶，补全列表点 ☆ 收藏）…", 13, 0xFF4FC1FF);
        favLink.setPadding(0, dp(4), 0, dp(8));
        favLink.setOnClickListener(v -> showCompletionFavoritesDialog());
        box.addView(favLink);

        // ---------- v3.0：脚本 API 权限与工具链 ----------
        TextView apiTitle = tv("脚本 API（类 Termux:API · 悬浮窗 / 通知 / 震动 / 剪贴板）", 12, 0xFF7CFC9A);
        apiTitle.setTypeface(Typeface.DEFAULT_BOLD);
        apiTitle.setPadding(0, dp(12), 0, dp(2));
        box.addView(apiTitle);

        final TextView overlayPermBtn = tv("悬浮窗权限：" + (ScriptApiManager.hasOverlayPermission(this) ? "已授予" : "未授予（点击授权）"), 13, 0xFF4FC1FF);
        overlayPermBtn.setPadding(0, dp(6), 0, dp(4));
        overlayPermBtn.setOnClickListener(v -> {
            ScriptApiManager.requestOverlayPermission(this);
        });
        box.addView(overlayPermBtn);

        final TextView notifyPermBtn = tv("通知权限：" + (ScriptApiManager.hasNotificationPermission(this) ? "已授予" : "未授予（点击授权）"), 13, 0xFF4FC1FF);
        notifyPermBtn.setPadding(0, dp(4), 0, dp(4));
        notifyPermBtn.setOnClickListener(v -> {
            ScriptApiManager.requestNotificationPermission(this);
        });
        box.addView(notifyPermBtn);

        final TextView apiHelp = tv("• 查看脚本 API 用法（vscm-toast / notify / vibrate / clipboard / battery / open / share / overlay）…", 13, 0xFF4FC1FF);
        apiHelp.setPadding(0, dp(4), 0, dp(4));
        apiHelp.setOnClickListener(v -> showScriptApiHelp());
        box.addView(apiHelp);

        final CheckBox cbSpaces = new CheckBox(this);
        cbSpaces.setText("使用空格缩进（关闭则使用 Tab）");
        cbSpaces.setTextColor(Theme.FG);
        cbSpaces.setTextSize(13);
        cbSpaces.setChecked(prefs.insertSpaces());
        box.addView(cbSpaces);

        final CheckBox cbMini = new CheckBox(this);
        cbMini.setText("显示右侧缩略图");
        cbMini.setTextColor(Theme.FG);
        cbMini.setTextSize(13);
        cbMini.setChecked(prefs.minimap());
        box.addView(cbMini);

        final CheckBox cbGuides = new CheckBox(this);
        cbGuides.setText("显示缩进参考线");
        cbGuides.setTextColor(Theme.FG);
        cbGuides.setTextSize(13);
        cbGuides.setChecked(prefs.indentGuides());
        box.addView(cbGuides);

        final CheckBox cbAuto = new CheckBox(this);
        cbAuto.setText("自动闭合括号与引号");
        cbAuto.setTextColor(Theme.FG);
        cbAuto.setTextSize(13);
        cbAuto.setChecked(prefs.autoClosing());
        box.addView(cbAuto);

        final CheckBox cbWords = new CheckBox(this);
        cbWords.setText("高亮匹配词（与光标处相同单词）");
        cbWords.setTextColor(Theme.FG);
        cbWords.setTextSize(13);
        cbWords.setChecked(prefs.matchWords());
        box.addView(cbWords);

        final CheckBox cbAutoSave = new CheckBox(this);
        cbAutoSave.setText("自动保存（停止输入 1.2 秒后保存）");
        cbAutoSave.setTextColor(Theme.FG);
        cbAutoSave.setTextSize(13);
        cbAutoSave.setChecked(prefs.autoSave());
        box.addView(cbAutoSave);

        final CheckBox cbCompact = new CheckBox(this);
        cbCompact.setText("紧凑模式（更小行距，一屏显示更多行）");
        cbCompact.setTextColor(Theme.FG);
        cbCompact.setTextSize(13);
        cbCompact.setChecked(prefs.compact());
        box.addView(cbCompact);

        final CheckBox cbDock = new CheckBox(this);
        cbDock.setText("显示文件栏（大列表快捷切换文件，可设左右停靠）");
        cbDock.setTextColor(Theme.FG);
        cbDock.setTextSize(13);
        cbDock.setChecked(prefs.fileDock());
        box.addView(cbDock);

        final CheckBox cbSymbol = new CheckBox(this);
        cbSymbol.setText("显示编码快捷符号栏");
        cbSymbol.setTextColor(Theme.FG);
        cbSymbol.setTextSize(13);
        cbSymbol.setChecked(prefs.symbolBar());
        box.addView(cbSymbol);

        final boolean bundledEdition = ToolchainManager.isOfflineEdition(this);
        final TextView toolchainLink = tv(bundledEdition
                ? "离线语言工具链（内置解压 / 自检 / 重新解压）…"
                : "离线语言工具链（按需下载 / 自检 / 重新下载）…", 13, 0xFF4FC1FF);
        toolchainLink.setPadding(0, dp(12), 0, dp(4));
        toolchainLink.setOnClickListener(v -> showToolchainInfo());
        box.addView(toolchainLink);

        final TextView sourceLink = tv(bundledEdition
                ? "完整离线版：安装包已内置工具链，无需联网下载"
                : "工具链下载源：" + (prefs.toolchainUrl().isEmpty()
                ? "内置多源（" + ToolchainManager.resolveUrls(this).length + " 条，可自定义）" : prefs.toolchainUrl()) + "…", 12, 0xFF9CDCFE);
        sourceLink.setPadding(0, dp(4), 0, dp(4));
        sourceLink.setOnClickListener(v -> showToolchainUrlDialog());
        box.addView(sourceLink);

        final TextView pluginLink = tv("插件与语言包管理…", 13, 0xFF4FC1FF);
        pluginLink.setPadding(0, dp(10), 0, dp(4));
        pluginLink.setOnClickListener(v -> showPluginManagerDialog());
        box.addView(pluginLink);

        final TextView tip = tv("提示：也可以在命令面板（Ctrl+Shift+P）中搜索“切换”快速开关这些选项。", 11, 0xFF8A8A8A);
        tip.setPadding(0, dp(6), 0, dp(2));
        box.addView(tip);

        ScrollView settingsScroll = new ScrollView(this);
        settingsScroll.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog settingsDialog = new AlertDialog.Builder(this)
                .setTitle("设置")
                .setView(settingsScroll)
                .setPositiveButton("完成", (d, w) -> {
                    boolean layoutChanged = Math.abs(prefs.uiScale() - uiScaleVal[0]) > 0.001f
                            || prefs.sidebarWidth() != sideWidthVal[0]
                            || prefs.dockWidth() != dockWidthVal[0]
                            || prefs.panelHeight() != panelHeightVal[0]
                            || prefs.dockRight() != cbDockRight.isChecked();
                    prefs.setFontSize(10 + seek.getProgress());
                    prefs.setTabSize(tabChoice[0]);
                    prefs.setInsertSpaces(cbSpaces.isChecked());
                    prefs.setMinimap(cbMini.isChecked());
                    prefs.setIndentGuides(cbGuides.isChecked());
                    prefs.setAutoClosing(cbAuto.isChecked());
                    prefs.setMatchWords(cbWords.isChecked());
                    prefs.setAutoSave(cbAutoSave.isChecked());
                    prefs.setCompact(cbCompact.isChecked());
                    prefs.setFileDock(cbDock.isChecked());
                    prefs.setSymbolBar(cbSymbol.isChecked());
                    prefs.setUiScale(uiScaleVal[0]);
                    prefs.setSidebarWidth(sideWidthVal[0]);
                    prefs.setDockWidth(dockWidthVal[0]);
                    prefs.setPanelHeight(panelHeightVal[0]);
                    prefs.setDockRight(cbDockRight.isChecked());
                    editor.applyPrefs(prefs);
                    applyUiPrefs();
                    if (symbolBar != null) symbolBar.reload();
                    updateStatus();
                    editor.invalidate();
                    if (layoutChanged) {
                        saveAll();
                        Theme.setUiScale(prefs.uiScale());
                        toast("界面布局已更新");
                        recreate();
                    }
                })
                .setNeutralButton("恢复默认", (d, w) -> {
                    prefs.resetDefaults();
                    editor.applyPrefs(prefs);
                    applyUiPrefs();
                    if (symbolBar != null) symbolBar.reload();
                    updateStatus();
                    editor.invalidate();
                    saveAll();
                    Theme.setUiScale(prefs.uiScale());
                    toast("已恢复默认设置");
                    recreate();
                })
                .setNegativeButton("取消", null)
                .create();
        settingsDialog.show();
        if (settingsDialog.getWindow() != null) {
            WindowManager.LayoutParams lp = settingsDialog.getWindow().getAttributes();
            lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.82f);
            settingsDialog.getWindow().setAttributes(lp);
        }
    }

    // ================================================================ v5.3.0：字体 / 快捷符号 / 补全收藏

    private File fontsDir() {
        File d = new File(getFilesDir(), "fonts");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** 字体选择：内置 JetBrains Mono（默认等宽）/ 系统字体 / 已导入的 TTF·OTF。 */
    private void showFontDialog() {
        final List<String> labels = new ArrayList<>();
        final List<String> specs = new ArrayList<>();
        String cur = prefs.editorFontPath();
        addFontChoice(labels, specs, cur, "", "JetBrains Mono（内置等宽，默认）");
        addFontChoice(labels, specs, cur, Fonts.SPEC_SYSTEM_MONO, "系统等宽字体");
        addFontChoice(labels, specs, cur, Fonts.SPEC_SANS, "系统无衬线字体（非等宽）");
        addFontChoice(labels, specs, cur, Fonts.SPEC_SERIF, "系统衬线字体（非等宽）");
        File[] files = fontsDir().listFiles();
        if (files != null) {
            java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File f : files) {
                String n = f.getName().toLowerCase();
                if (n.endsWith(".ttf") || n.endsWith(".otf") || n.endsWith(".ttc")) {
                    addFontChoice(labels, specs, cur, f.getAbsolutePath(), "导入字体 · " + f.getName());
                }
            }
        }
        labels.add("＋ 导入字体文件（TTF / OTF / TTC）…");
        specs.add("__import__");
        new AlertDialog.Builder(this)
                .setTitle("选择编辑器字体")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    String spec = specs.get(which);
                    if ("__import__".equals(spec)) {
                        pickFontFile();
                    } else {
                        applyEditorFontSpec(spec);
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void addFontChoice(List<String> labels, List<String> specs, String cur, String spec, String label) {
        String c = cur == null ? "" : cur.trim();
        boolean on = c.equals(spec) || (c.isEmpty() && spec.isEmpty());
        labels.add((on ? "✓ " : "   ") + label);
        specs.add(spec);
    }

    private void applyEditorFontSpec(String spec) {
        prefs.setEditorFontPath(spec);
        editor.applyPrefs(prefs);
        editor.invalidate();
        toast("编辑器字体：" + Fonts.displayName(spec));
    }

    private void pickFontFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        // 不用 EXTRA_MIME_TYPES 限定：部分文件选择器会把字体文件识别为 octet-stream，限定后反而选不到。
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_FONT_FILE);
        } catch (Exception e) {
            toast("系统没有可用的文件选择器");
        }
    }

    /** 复制用户选择的字体到应用私有 fonts/ 目录并立即启用。 */
    private void importFontFromUri(Uri uri) {
        try {
            String display = queryDisplayName(uri);
            if (display == null || display.trim().isEmpty()) display = "custom_font.ttf";
            String lower = display.toLowerCase();
            String ext = lower.endsWith(".otf") ? ".otf" : lower.endsWith(".ttc") ? ".ttc" : ".ttf";
            byte[] data;
            try (InputStream in = getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                if (in == null) {
                    toast("无法读取字体文件");
                    return;
                }
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 16 * 1024 * 1024) {
                        toast("字体文件过大（上限 16 MB）");
                        return;
                    }
                    bos.write(buf, 0, n);
                }
                data = bos.toByteArray();
            }
            if (!Fonts.looksLikeFont(data)) {
                toast("这不是有效的 TTF / OTF / TTC 字体文件");
                return;
            }
            String base = display.replaceAll("\\.[Tt][Tt][Ff]$|\\.[Oo][Tt][Ff]$|\\.[Tt][Tt][Cc]$", "")
                    .replaceAll("[^A-Za-z0-9._-]", "_");
            if (base.isEmpty()) base = "custom_font";
            File dest = new File(fontsDir(), base + ext);
            if (dest.exists()) dest = new File(fontsDir(), base + "_" + System.currentTimeMillis() + ext);
            try (FileOutputStream fos = new FileOutputStream(dest)) {
                fos.write(data);
                fos.flush();
            }
            // 先验证系统能解析该字体，避免导入后编辑区字体异常
            try {
                Typeface tf = Typeface.createFromFile(dest);
                if (tf == null) throw new Exception("无法解析");
            } catch (Throwable te) {
                dest.delete();
                toast("字体解析失败，文件可能已损坏或格式不受支持");
                return;
            }
            applyEditorFontSpec(dest.getAbsolutePath());
            toast("已导入并启用字体：" + dest.getName());
        } catch (Exception e) {
            toast("导入字体失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
        }
    }

    /** 补全收藏管理：点击编辑 / 删除，顶部可手动新增（例如缩写 cout、内容 std::cout << | << std::endl;）。 */
    private void showCompletionFavoritesDialog() {
        final List<Prefs.Favorite> favs = prefs.favoriteCompletions();
        String[] labels = new String[favs.size() + 1];
        labels[0] = "＋ 新增语法收藏…";
        for (int i = 0; i < favs.size(); i++) {
            Prefs.Favorite f = favs.get(i);
            String body = f.body == null ? "" : f.body.replace("\n", "↵");
            labels[i + 1] = f.label + "  →  " + (body.isEmpty() ? "仅补全缩写" : body);
        }
        new AlertDialog.Builder(this)
                .setTitle("语法补全收藏（" + favs.size() + " 项 · 输入首字母优先置顶）")
                .setItems(labels, (d, which) -> {
                    if (which == 0) showEditFavoriteDialog(null);
                    else showEditFavoriteDialog(favs.get(which - 1));
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showEditFavoriteDialog(final Prefs.Favorite fav) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        TextView l1 = tv("缩写（输入它时触发，例如 cout；只含字母 / 数字 / 下划线）", 12, 0xFF9A9A9A);
        box.addView(l1);
        final EditText etLabel = new EditText(this);
        etLabel.setSingleLine(true);
        etLabel.setTextSize(15);
        etLabel.setHint("如 cout");
        etLabel.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (fav != null) etLabel.setText(fav.label);
        box.addView(etLabel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView l2 = tv("插入内容（留空 = 只补全缩写；用 | 表示确认后光标位置，例如 std::cout << | << std::endl;）", 12, 0xFF9A9A9A);
        l2.setPadding(0, dp(8), 0, 0);
        box.addView(l2);
        final EditText etBody = new EditText(this);
        etBody.setTextSize(14);
        etBody.setHint("留空则只插入缩写；支持多行代码，| 为光标落点");
        etBody.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        etBody.setMinLines(3);
        etBody.setGravity(Gravity.TOP | Gravity.START);
        if (fav != null) etBody.setText(fav.body);
        box.addView(etBody, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)));

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(fav == null ? "新增语法收藏" : "编辑语法收藏 · " + fav.label)
                .setView(box)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null);
        if (fav != null) b.setNeutralButton("删除", null);
        final AlertDialog dlg = b.create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String label = etLabel.getText().toString().trim();
            if (!label.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                toast("缩写需以字母或下划线开头，只能包含字母、数字、下划线");
                return;
            }
            String body = etBody.getText().toString();
            if (fav != null) {
                // 如果改了缩写，删除旧项
                List<Prefs.Favorite> cur = prefs.favoriteCompletions();
                for (int i = cur.size() - 1; i >= 0; i--) {
                    if (cur.get(i).label.equals(fav.label) || cur.get(i).label.equals(label)) cur.remove(i);
                }
                cur.add(new Prefs.Favorite(label, body));
                prefs.saveFavoriteCompletions(cur);
            } else {
                List<Prefs.Favorite> cur = prefs.favoriteCompletions();
                for (int i = cur.size() - 1; i >= 0; i--) {
                    if (cur.get(i).label.equals(label)) cur.remove(i);
                }
                cur.add(new Prefs.Favorite(label, body));
                prefs.saveFavoriteCompletions(cur);
            }
            dlg.dismiss();
            toast("已保存收藏：" + label + "（输入 " + label.substring(0, 1) + " 时优先显示）");
            showCompletionFavoritesDialog();
        });
        if (fav != null) {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                List<Prefs.Favorite> cur = prefs.favoriteCompletions();
                for (int i = cur.size() - 1; i >= 0; i--) {
                    if (cur.get(i).label.equals(fav.label)) cur.remove(i);
                }
                prefs.saveFavoriteCompletions(cur);
                dlg.dismiss();
                toast("已删除收藏：" + fav.label);
                showCompletionFavoritesDialog();
            });
        }
    }

    private void showLanguagePicker() {
        if (activeTab < 0) return;
        final List<String> ids = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        for (int i = 0; i < LANG_IDS.length; i++) {
            ids.add(LANG_IDS[i]);
            String nm = LANG_NAMES[i];
            if (hasRealToolchain(LANG_IDS[i]) || RuntimeEngine.isBuiltIn(LANG_IDS[i])) nm += "  · 内置编译器";
            names.add(nm);
        }
        for (LanguagePackManager.Pack p : LanguagePackManager.PACKS) {
            if (isBuiltinLangId(p.id)) continue;
            ids.add(p.id);
            names.add(p.name + (LanguagePackManager.isInstalled(this, p.id) ? "（已安装）" : "（需下载）"));
        }
        new AlertDialog.Builder(this)
                .setTitle("选择语言模式")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    final String id = ids.get(which);
                    LanguagePackManager.Pack extra = LanguagePackManager.byId(id);
                    if (extra != null && !LanguagePackManager.isInstalled(this, extra.id)) {
                        LanguagePackManager.promptInstall(this, extra, () -> {
                            refreshLanguagePacks();
                            applyLangMode(extra.id);
                        });
                    } else {
                        applyLangMode(id);
                    }
                })
                .show();
    }

    private void applyLangMode(String id) {
        if (activeTab < 0 || activeTab >= tabs.size()) return;
        Tab t = tabs.get(activeTab);
        t.lang = id;
        editor.setLang(id);
        saveCurrentState();
        refreshOutlineNow();
        refreshMetaNow();
        updateStatus();
        refreshBreadcrumb();
        toast("语言模式：" + langDisplay(id));
    }

    private void showGotoLine() {
        if (activeTab < 0) return;
        EditText et = dialogEdit("行号", "");
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        new AlertDialog.Builder(this)
                .setTitle("跳转到行（1 - " + editor.getLineCount() + "）")
                .setView(padView(et))
                .setPositiveButton("跳转", (d, w) -> {
                    try {
                        int line = Integer.parseInt(et.getText().toString().trim());
                        editor.gotoLine(line - 1);
                        editor.focusEditor();
                    } catch (Exception ignored) {
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================================================================ 主菜单 / 状态栏弹窗

    private void showMainMenu() {
        final String[] sections = {"文件", "编辑", "选择", "查看", "转到", "运行", "AI", "插件", "终端", "逆向", "全栈", "帮助"};
        new AlertDialog.Builder(this)
                .setTitle("VS Code PE")
                .setItems(sections, (d, which) -> showMenuSection(sections[which]))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showMenuSection(String section) {
        String prefix = section + ": ";
        List<CmdDef> list = new ArrayList<>();
        for (CmdDef c : buildCommands()) {
            if (c.name.startsWith(prefix)) list.add(c);
        }
        if (list.isEmpty()) {
            toast("没有可用命令");
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            CmdDef c = list.get(i);
            names[i] = c.name.substring(prefix.length())
                    + (c.shortcut == null || c.shortcut.isEmpty() ? "" : "    " + c.shortcut);
        }
        new AlertDialog.Builder(this)
                .setTitle(section)
                .setItems(names, (d, which) -> list.get(which).action.run())
                .setNegativeButton("返回", (d, w) -> showMainMenu())
                .show();
    }

    private void showEncodingInfo() {
        new AlertDialog.Builder(this)
                .setTitle("文件编码")
                .setMessage("当前编码：UTF-8（无 BOM）\n\n"
                        + "• 所有文本文件均以 UTF-8 读取和保存\n"
                        + "• 非 UTF-8 字节会以替换字符显示\n"
                        + "• 右下角的 LF / CRLF 可点击切换行尾序列，切换后保存生效")
                .setPositiveButton("确定", null)
                .show();
    }

    private void showEolPicker() {
        if (activeTab < 0) {
            toast("请先打开一个文件");
            return;
        }
        String[] opts = {"LF  (\\n) — Unix / Linux / macOS", "CRLF  (\\r\\n) — Windows"};
        new AlertDialog.Builder(this)
                .setTitle("选择行尾序列")
                .setSingleChoiceItems(opts, editor.isCrlf() ? 1 : 0, (d, which) -> {
                    boolean wantCrlf = which == 1;
                    if (wantCrlf != editor.isCrlf()) {
                        editor.convertLineEndings(wantCrlf);
                        updateStatus();
                        refreshMetaNow();
                        toast("行尾序列已切换为 " + (wantCrlf ? "CRLF" : "LF"));
                    }
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================================================================ 命令注册表

    private Runnable onTab(Runnable r) {
        return () -> {
            if (activeTab < 0 || activeTab >= tabs.size()) {
                toast("请先打开一个文件");
                return;
            }
            r.run();
        };
    }

    private List<CmdDef> buildCommands() {
        List<CmdDef> c = new ArrayList<>();

        // ---- 文件
        c.add(new CmdDef("文件: 新建文件", "Ctrl+N", () -> showNewFileDialog(fs == null ? null : fs.rootId())));
        c.add(new CmdDef("文件: 新建文件夹", "", () -> showNewFolderDialog(fs == null ? null : fs.rootId())));
        c.add(new CmdDef("文件: 打开文件…", "Ctrl+O", this::pickOpenFile));
        c.add(new CmdDef("文件: 打开文件夹…", "", this::pickFolder));
        c.add(new CmdDef("文件: 打开示例工作区", "", this::openSample));
        c.add(new CmdDef("文件: 新建文件…", "", () -> showNewFileDialog(fs == null ? null : fs.rootId())));
        c.add(new CmdDef("文件: 切换自动保存", "", this::toggleAutoSave));
        c.add(new CmdDef("文件: 工作区统计…", "", this::showWorkspaceStats));
        c.add(new CmdDef("文件: 最近打开的文件…", "", this::showRecentFilesDialog));
        c.add(new CmdDef("文件: 复制当前文件路径", "", this::copyActivePath));
        c.add(new CmdDef("文件: 打开最近的文件…", "", this::showRecentPicker));
        c.add(new CmdDef("文件: 保存", "Ctrl+S", () -> saveActive(false)));
        c.add(new CmdDef("文件: 另存为…", "Ctrl+Shift+S", this::saveAs));
        c.add(new CmdDef("文件: 保存全部", "", this::saveAll));
        c.add(new CmdDef("文件: 关闭编辑器", "Ctrl+W", () -> {
            if (activeTab >= 0) closeTab(activeTab);
        }));
        c.add(new CmdDef("文件: 关闭所有编辑器", "", this::closeAllTabs));
        c.add(new CmdDef("文件: 首选项: 打开设置", "Ctrl+,", this::showSettings));

        // ---- 编辑
        c.add(new CmdDef("编辑: 撤销", "Ctrl+Z", onTab(() -> editor.undo())));
        c.add(new CmdDef("编辑: 重做", "Ctrl+Y", onTab(() -> editor.redo())));
        c.add(new CmdDef("编辑: 剪切", "Ctrl+X", onTab(() -> {
            if (editor.hasSelection()) editor.cutSelection();
        })));
        c.add(new CmdDef("编辑: 复制", "Ctrl+C", onTab(() -> {
            if (editor.hasSelection()) {
                editor.copySelection();
                toast("已复制");
            }
        })));
        c.add(new CmdDef("编辑: 粘贴", "Ctrl+V", onTab(() -> editor.paste())));
        c.add(new CmdDef("编辑: 格式化文档", "Shift+Alt+F", this::formatDocument));
        c.add(new CmdDef("查看: 预览 Markdown / HTML", "", this::previewCurrent));
        c.add(new CmdDef("编辑: 查找", "Ctrl+F", () -> openFind(false)));
        c.add(new CmdDef("编辑: 替换", "Ctrl+H", () -> openFind(true)));
        c.add(new CmdDef("编辑: 切换行注释", "Ctrl+/", onTab(() -> {
            if (!editor.toggleLineComment()) toast("当前语言不支持行注释");
            else updateStatus();
        })));
        c.add(new CmdDef("编辑: 上移行", "Alt+↑", onTab(() -> {
            editor.moveLine(true);
            updateStatus();
        })));
        c.add(new CmdDef("编辑: 下移行", "Alt+↓", onTab(() -> {
            editor.moveLine(false);
            updateStatus();
        })));
        c.add(new CmdDef("编辑: 复制行", "Shift+Alt+↓", onTab(() -> {
            editor.duplicateLine();
            updateStatus();
        })));
        c.add(new CmdDef("编辑: 删除行", "Ctrl+Shift+K", onTab(() -> {
            editor.deleteLine();
            updateStatus();
        })));
        c.add(new CmdDef("编辑: 折叠所有区域", "", onTab(() -> {
            editor.foldAll();
            toast("已折叠所有区域");
        })));
        c.add(new CmdDef("编辑: 展开所有区域", "", onTab(() -> {
            editor.unfoldAll();
            toast("已展开所有区域");
        })));
        c.add(new CmdDef("编辑: 插入代码模板…", "", this::showSnippetPicker));
        c.add(new CmdDef("编辑: 插入当前日期时间", "", onTab(() -> {
            String ts = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(new java.util.Date());
            editor.insertText(ts);
            editor.focusEditor();
            toast("已插入：" + ts);
        })));
        c.add(new CmdDef("编辑: 清除行尾空格", "", onTab(() -> {
            int n = editor.trimTrailingWhitespace();
            refreshMetaNow();
            toast(n == 0 ? "没有行尾空格" : "已清除 " + n + " 个行尾空白字符");
        })));
        c.add(new CmdDef("编辑: 复制整个文件内容", "", onTab(() -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            String txt = editor.getText();
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("vscode-mobile", txt));
            toast("已复制 " + txt.length() + " 个字符到剪贴板");
        })));
        c.add(new CmdDef("编辑: 选中文本转大写", "", onTab(() -> transformSelection(true))));
        c.add(new CmdDef("编辑: 选中文本转小写", "", onTab(() -> transformSelection(false))));
        c.add(new CmdDef("编辑: 排序选中行（升序）", "", onTab(() -> sortSelectedLines(true))));
        c.add(new CmdDef("编辑: 排序选中行（降序）", "", onTab(() -> sortSelectedLines(false))));
        c.add(new CmdDef("编辑: 删除选中行中的重复行", "", onTab(this::dedupeSelectedLines)));
        c.add(new CmdDef("编辑: 统计选中文本…", "", this::showSelectionStats));
        c.add(new CmdDef("编辑: 在当前行上方插入空行", "", onTab(() -> insertBlankLine(true))));
        c.add(new CmdDef("编辑: 在当前行下方插入空行", "", onTab(() -> insertBlankLine(false))));
        c.add(new CmdDef("编辑: 切换当前行折叠", "", onTab(() -> {
            int line = editor.getLineCol()[0] - 1;
            if (editor.hasFoldAt(line)) editor.toggleFoldAt(line);
            else toast("当前行没有可折叠的区域");
        })));

        // ---- 选择
        c.add(new CmdDef("选择: 全选", "Ctrl+A", onTab(() -> editor.selectAll())));
        c.add(new CmdDef("选择: 选择当前行", "Ctrl+L", onTab(() -> editor.selectLine())));
        c.add(new CmdDef("选择: 增加缩进", "Tab", onTab(() -> editor.indentSelection(false))));
        c.add(new CmdDef("选择: 减少缩进", "Shift+Tab", onTab(() -> editor.indentSelection(true))));

        // ---- 查看
        c.add(new CmdDef("查看: 命令面板…", "Ctrl+Shift+P", () -> showQuickPick(">")));
        c.add(new CmdDef("查看: 快速打开…", "Ctrl+P", () -> showQuickPick("")));
        c.add(new CmdDef("查看: 显示资源管理器", "Ctrl+B", () -> openSidebar(SidebarView.MODE_EXPLORER)));
        c.add(new CmdDef("查看: 显示搜索", "Ctrl+Shift+F", () -> openSidebar(SidebarView.MODE_SEARCH)));
        c.add(new CmdDef("查看: 显示源代码管理", "Ctrl+Shift+G", () -> openSidebar(SidebarView.MODE_SOURCE)));
        c.add(new CmdDef("查看: 显示运行和调试", "", () -> openSidebar(SidebarView.MODE_RUN)));
        c.add(new CmdDef("查看: 显示扩展", "Ctrl+Shift+X", () -> openSidebar(SidebarView.MODE_EXTENSIONS)));
        c.add(new CmdDef("查看: 选择编辑器字体…", "", this::showFontDialog));
        c.add(new CmdDef("查看: 选择插件背景图…", "", this::pickBackgroundImage));
        c.add(new CmdDef("查看: 自定义快捷符号栏…", "", () -> { if (symbolBar != null) symbolBar.showCustomizeDialog(); }));
        c.add(new CmdDef("编辑: 管理语法补全收藏…", "", this::showCompletionFavoritesDialog));
        c.add(new CmdDef("扩展: 内部插件开发说明（改 UI / 输入方式）…", "", this::showInternalPluginDocs));
        c.add(new CmdDef("查看: 切换终端面板", "Ctrl+`", () -> togglePanel(TerminalPanelView.TAB_TERMINAL)));
        c.add(new CmdDef("查看: 显示问题面板", "", () -> togglePanel(TerminalPanelView.TAB_PROBLEMS)));
        c.add(new CmdDef("查看: 显示输出面板", "", () -> togglePanel(TerminalPanelView.TAB_OUTPUT)));
        c.add(new CmdDef("查看: 显示调试控制台", "", () -> togglePanel(TerminalPanelView.TAB_DEBUG)));
        c.add(new CmdDef("查看: 切换左侧文件栏", "", this::toggleFileDock));
        c.add(new CmdDef("查看: 切换快捷符号栏", "", this::toggleSymbolBar));
        c.add(new CmdDef("查看: 切换紧凑模式（显示更多行）", "", this::toggleCompact));
        c.add(new CmdDef("查看: 增大字号", "", () -> changeFontSize(1)));
        c.add(new CmdDef("查看: 减小字号", "", () -> changeFontSize(-1)));
        c.add(new CmdDef("查看: 切换缩略图", "", this::toggleMinimap));
        c.add(new CmdDef("查看: 切换缩进参考线", "", this::toggleIndentGuides));
        c.add(new CmdDef("查看: 切换匹配词高亮", "", this::toggleMatchWords));
        c.add(new CmdDef("查看: 切换自动闭合括号", "", this::toggleAutoClosing));
        c.add(new CmdDef("查看: 选择语言模式", "", this::showLanguagePicker));
        c.add(new CmdDef("查看: 切换行尾序列 (LF / CRLF)", "", onTab(() -> {
            editor.convertLineEndings(!editor.isCrlf());
            updateStatus();
            refreshMetaNow();
            toast("行尾序列：" + (editor.isCrlf() ? "CRLF" : "LF"));
        })));

        // ---- 转到
        c.add(new CmdDef("转到: 跳转到行…", "Ctrl+G", this::showGotoLine));
        c.add(new CmdDef("转到: 跳转到文件顶部", "", onTab(() -> jumpToEdge(true))));
        c.add(new CmdDef("转到: 跳转到文件底部", "", onTab(() -> jumpToEdge(false))));
        c.add(new CmdDef("转到: 转到文件…", "Ctrl+P", () -> showQuickPick("")));
        c.add(new CmdDef("转到: 转到符号…", "", () -> showQuickPick("@")));
        c.add(new CmdDef("转到: 下一个编辑器", "Ctrl+Tab", () -> switchTab(1)));
        c.add(new CmdDef("转到: 上一个编辑器", "Ctrl+Shift+Tab", () -> switchTab(-1)));

        // ---- 运行
        c.add(new CmdDef("运行: 运行当前文件（内置编译器）", "F5", this::runCurrentFile));
        c.add(new CmdDef("运行: 检查当前文件（静态分析）", "", () -> {
            refreshMetaNow();
            setPanelVisible(true);
            panel.showTab(TerminalPanelView.TAB_PROBLEMS);
            toast("已刷新诊断：红色为错误，黄色为警告");
        }));
        c.add(new CmdDef("运行: 在终端中运行当前文件", "", this::runCurrentFileInTerminal));
        c.add(new CmdDef("运行: 打开集成终端", "", this::openTerminal));
        c.add(new CmdDef("运行: 插件与语言包管理…", "", this::showPluginManagerDialog));
        c.add(new CmdDef("插件: 打开插件中心（新建 / 导入 ZIP / 修改本体）…", "", this::showPluginCenterDialog));
        c.add(new CmdDef("插件: 新建插件（JS / Shell / C++ / 内部 UI 插件）…", "", this::showCreatePluginDialog));
        c.add(new CmdDef("插件: 插件市场与示例插件…", "", this::showPluginMarketDialog));
        c.add(new CmdDef("插件: 从网址下载安装插件…", "", this::showInstallPluginFromUrl));
        c.add(new CmdDef("插件: 导入本地插件（ZIP 包 / 脚本 / .vscm）…", "", this::pickPluginFile));
        c.add(new CmdDef("插件: 修改插件本体（打开插件源码）…", "", this::showEditPluginPicker));
        c.add(new CmdDef("插件: ZIP 插件包格式说明…", "", this::showPluginPackageDocs));
        c.add(new CmdDef("运行: 创建示例用户插件", "", () -> {
            int n = PluginManager.createSamples(this);
            refreshPlugins();
            toast(n > 0 ? "已创建 " + n + " 个示例插件" : "示例插件已存在");
        }));
        c.add(new CmdDef("运行: 启动调试", "", () -> {
            openSidebar(SidebarView.MODE_RUN);
            toast("调试适配器（DAP）尚未接入，可使用终端运行或查看问题面板");
        }));
        c.add(new CmdDef("运行: 显示运行和调试", "", () -> openSidebar(SidebarView.MODE_RUN)));
        c.add(new CmdDef("运行: 使用内置真实编译器运行当前文件", "", this::compileAndRunCurrent));
        c.add(new CmdDef("工具链: 自检内置编译器与版本…", "", this::showToolchainInfo));
        c.add(new CmdDef("工具链: 重新解压内置工具链…", "", this::confirmReinstallToolchain));

        // ---- Git（真实内置 git 命令）
        c.add(new CmdDef("Git: 初始化仓库", "", this::gitInit));
        c.add(new CmdDef("Git: 查看工作树状态", "", this::gitShowStatus));
        c.add(new CmdDef("Git: 查看当前文件差异", "", this::gitDiffCurrent));
        c.add(new CmdDef("Git: 暂存全部并提交…", "", this::gitCommitAll));
        c.add(new CmdDef("Git: 查看提交历史", "", this::gitLog));

        // ---- 终端
        c.add(new CmdDef("终端: 打开集成终端", "", this::openTerminal));
        c.add(new CmdDef("终端: 清空终端", "", () -> {
            panel.clear();
            toast("终端已清空");
        }));
        c.add(new CmdDef("终端: 显示输出", "", () -> togglePanel(TerminalPanelView.TAB_OUTPUT)));
        c.add(new CmdDef("终端: 显示问题", "", () -> togglePanel(TerminalPanelView.TAB_PROBLEMS)));
        c.add(new CmdDef("终端: 显示调试控制台", "", () -> togglePanel(TerminalPanelView.TAB_DEBUG)));

        // ---- 帮助
        c.add(new CmdDef("帮助: 更新日志与公告（v5.1.0）", "", this::showChangelog));
        c.add(new CmdDef("帮助: 键盘快捷键", "", this::showShortcutsHelp));
        c.add(new CmdDef("帮助: 设置", "", this::showSettings));
        c.add(new CmdDef("帮助: 插件与语言包管理", "", this::showPluginManagerDialog));
        c.add(new CmdDef("帮助: 关于", "", this::showAbout));

        // ---- 全栈工作台（统一入口与外部工具适配）
        c.add(new CmdDef("全栈: 展开全栈工作台", "", () -> setFullStackPanelVisible(true)));
        c.add(new CmdDef("全栈: 学习路线与 Git 入门", "", () -> { setFullStackPanelVisible(true); if (fullStackPanel != null) fullStackPanel.selectTab(0); }));
        c.add(new CmdDef("全栈: 逆向与安全工具适配（IDA/Ghidra/jadx 等）", "", () -> { setFullStackPanelVisible(true); if (fullStackPanel != null) fullStackPanel.selectTab(1); }));
        c.add(new CmdDef("全栈: 录音 / 剪辑 / 发布平台", "", () -> { setFullStackPanelVisible(true); if (fullStackPanel != null) fullStackPanel.selectTab(0); }));

        // ---- 逆向
        c.add(new CmdDef("逆向: 打开 APK 逆向工作室", "", () -> startActivity(new Intent(MainActivity.this, ReverseStudioActivity.class))));
        c.add(new CmdDef("逆向: APK 反编译管理器", "", () -> startActivity(new Intent(MainActivity.this, ReverseStudioActivity.class))));

        // ---- 内置 AI 工作区助手（与应用一体化，直接读写工作区）
        c.add(new CmdDef("AI: 打开 / 收起内置 AI 工作区助手", "", this::toggleAiSplit));
        c.add(new CmdDef("AI: 配置模型与 API 端点", "", () -> {
            openAiSplit();
            ui.post(() -> {
                if (aiView != null) aiView.showSettings();
            });
        }));
        c.add(new CmdDef("AI: 解释当前文件", "", () -> runAiQuickAction("请阅读当前打开的文件，用简洁的中文解释它的作用、关键结构和执行流程，不要修改任何文件。")));
        c.add(new CmdDef("AI: 检查并修复当前文件", "", () -> runAiQuickAction("请阅读当前打开的文件，查找可能的 Bug、空指针、资源泄漏和边界问题；确认后直接用 replace_in_file 修复，并说明改了什么。")));
        c.add(new CmdDef("AI: 为当前文件补全注释", "", () -> runAiQuickAction("请阅读当前打开的文件，为关键的类、函数和复杂逻辑补充简洁的中文注释，只做必要修改，不要改变原有逻辑。")));
        c.add(new CmdDef("AI: 生成或更新项目 README", "", () -> runAiQuickAction("请先 list_files 了解当前工作区，然后生成或更新 README.md，说明项目用途、目录结构、运行方式和注意事项。")));
        c.add(new CmdDef("Agent: 切换工作模式（Ask / Plan / Agent / Code）", "", () -> {
            openAiSplit();
            ui.post(() -> { if (aiView != null) aiView.openModePicker(); });
        }));
        c.add(new CmdDef("Agent: 打开 Agent 管理（记忆/权限/MCP/技能/模型档案/工作流）", "", () -> {
            openAiSplit();
            ui.post(() -> { if (aiView != null) aiView.openAgentMenu(); });
        }));
        c.add(new CmdDef("Agent: 重试上一轮", "", () -> {
            openAiSplit();
            ui.post(() -> { if (aiView != null) aiView.retryLastRound(); });
        }));
        c.add(new CmdDef("Agent: 新建会话", "", () -> {
            openAiSplit();
            ui.post(() -> { if (aiView != null) aiView.startNewSession(); });
        }));
        return c;
    }

    private void switchTab(int delta) {
        if (tabs.size() < 2) return;
        int idx = (activeTab + delta + tabs.size()) % tabs.size();
        selectTab(idx);
    }

    private void openSidebar(int mode) {
        if (sidebarOpen && sidebarMode == mode) return;
        toggleSidebar(mode);
    }

    private void openTerminal() {
        setPanelVisible(true);
        panel.showTab(TerminalPanelView.TAB_TERMINAL);
        panel.focusInput();
    }

    // ================================================================ 左侧文件栏 / 符号栏 / 偏好

    private void refreshFileDock() {
        if (fileDock == null) return;
        List<FileDockView.OpenInfo> open = new ArrayList<>();
        String activeId = null;
        if (activeTab >= 0 && activeTab < tabs.size()) activeId = tabs.get(activeTab).entry.id;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            FileDockView.OpenInfo o = new FileDockView.OpenInfo();
            o.name = t.name;
            o.dirty = t.state != null && t.state.dirty;
            o.active = i == activeTab;
            open.add(o);
        }
        List<FileDockView.FileInfo> files = new ArrayList<>();
        if (fs != null) {
            List<Entry> all = new ArrayList<>();
            try {
                collectFiles(fs, fs.rootId(), 0, all, 300);
            } catch (Exception ignored) {
            }
            for (Entry e : all) {
                if (e.dir) continue;
                FileDockView.FileInfo f = new FileDockView.FileInfo();
                f.name = e.name;
                f.rel = relPath(fs, e);
                f.lang = NativeCore.detectLang(e.name);
                f.active = activeId != null && activeId.equals(e.id);
                f.entry = e;
                files.add(f);
            }
        }
        fileDock.setData(open, files, fs != null);
    }

    private void toggleFileDock() {
        boolean show = fileDock == null || fileDock.getVisibility() != View.VISIBLE;
        setFileDockVisible(show, true);
    }

    private void setFileDockVisible(boolean show, boolean savePref) {
        if (savePref) prefs.setFileDock(show);
        if (show) dockImeHidden = false;
        if (fileDock != null) fileDock.setVisibility(show && activeTab >= 0 && !imeVisible && !sidebarOpen ? View.VISIBLE : View.GONE);
        if (activityBar != null) activityBar.setSelected(show ? ActivityBarView.IDX_FILES : ActivityBarView.IDX_EXPLORER);
        applyDockVisibility();
        if (savePref) toast("文件栏：" + (show ? "已显示" : "已隐藏"));
    }

    private void applyDockVisibility() {
        if (fileDock == null) return;
        boolean show = prefs.fileDock() && activeTab >= 0 && !imeVisible && !sidebarOpen && !dockImeHidden;
        if (show) {
            fileDock.setVisibility(View.VISIBLE);
        } else if (!dockImeHidden) {
            fileDock.setVisibility(View.GONE);
        }
        if (editor != null) editor.setMinimapDp(show ? 40 : 60);
    }

    private void updateImeState(boolean visible) {
        if (imeVisible == visible) return;
        imeVisible = visible;
        if (fileDock == null) return;
        if (visible) {
            if (fileDock.getVisibility() == View.VISIBLE && prefs.fileDock()) {
                dockImeHidden = true;
                fileDock.setVisibility(View.GONE);
                if (editor != null) editor.setMinimapDp(60);
            }
        } else if (dockImeHidden) {
            dockImeHidden = false;
            applyDockVisibility();
        }
    }

    private void toggleSymbolBar() {
        prefs.setSymbolBar(!prefs.symbolBar());
        applyUiPrefs();
        toast("快捷符号栏：" + (prefs.symbolBar() ? "已显示" : "已隐藏"));
    }

    private void toggleCompact() {
        prefs.setCompact(!prefs.compact());
        editor.applyPrefs(prefs);
        editor.invalidate();
        toast("紧凑模式：" + (prefs.compact() ? "开（行距更紧凑）" : "关"));
    }

    private void toggleAutoSave() {
        prefs.setAutoSave(!prefs.autoSave());
        toast("自动保存：" + (prefs.autoSave() ? "开" : "关"));
    }

    private void changeFontSize(int delta) {
        int v = Math.max(10, Math.min(24, prefs.fontSize() + delta));
        prefs.setFontSize(v);
        editor.applyPrefs(prefs);
        editor.invalidate();
        updateStatus();
        toast("字号：" + v + " sp");
    }

    private void applyUiPrefs() {
        applyDockVisibility();
        if (symbolBar != null) {
            symbolBar.reload();
            symbolBar.setVisibility(symbolBarAllowed() ? View.VISIBLE : View.GONE);
        }
        if (activityBar != null) activityBar.setSelected(prefs.fileDock() ? ActivityBarView.IDX_FILES : ActivityBarView.IDX_EXPLORER);
    }

    private void toggleMinimap() {
        prefs.setMinimap(!prefs.minimap());
        editor.applyPrefs(prefs);
        editor.invalidate();
        toast("缩略图：" + (prefs.minimap() ? "已显示" : "已隐藏"));
    }

    private void toggleIndentGuides() {
        prefs.setIndentGuides(!prefs.indentGuides());
        editor.applyPrefs(prefs);
        editor.invalidate();
        toast("缩进参考线：" + (prefs.indentGuides() ? "开" : "关"));
    }

    private void toggleMatchWords() {
        prefs.setMatchWords(!prefs.matchWords());
        editor.applyPrefs(prefs);
        editor.invalidate();
        toast("匹配词高亮：" + (prefs.matchWords() ? "开" : "关"));
    }

    private void toggleAutoClosing() {
        prefs.setAutoClosing(!prefs.autoClosing());
        editor.applyPrefs(prefs);
        editor.invalidate();
        toast("自动闭合括号与引号：" + (prefs.autoClosing() ? "开" : "关"));
    }

    // ================================================================ 快速打开 / 命令面板

    private static boolean fuzzyMatch(String text, String query) {
        if (query == null || query.isEmpty()) return true;
        if (text.contains(query)) return true;
        int i = 0;
        for (int j = 0; j < text.length() && i < query.length(); j++) {
            if (text.charAt(j) == query.charAt(i)) i++;
        }
        return i == query.length();
    }

    private String relPath(Fs f, Entry e) {
        String p = f.pathOf(e.id);
        if (p == null) return e.name;
        String root = f.rootId();
        if (root != null && p.startsWith(root)) {
            String sub = p.substring(root.length());
            if (sub.startsWith("/")) sub = sub.substring(1);
            if (!sub.isEmpty()) return sub;
        }
        return p;
    }

    private void collectFiles(Fs f, String dirId, int depth, List<Entry> out, int limit) {
        if (depth > 6 || out.size() >= limit) return;
        List<Entry> list;
        try {
            list = f.list(dirId);
        } catch (Exception e) {
            return;
        }
        if (list == null) return;
        for (Entry e : list) {
            if (out.size() >= limit) return;
            out.add(e);
            if (e.dir) collectFiles(f, e.id, depth + 1, out, limit);
        }
    }

    private void showQuickPick(String prefix) {
        final String init = prefix == null ? "" : prefix;
        final List<QuickItem> items = new ArrayList<>();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(10), dp(16), dp(4));

        final EditText input = dialogEdit("输入文件名，或 : 行号、@ 符号、> 命令", init);
        input.setSelectAllOnFocus(false);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        input.setSelection(init.length());
        box.addView(input, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340));
        llp.topMargin = dp(6);
        box.addView(lv, llp);

        final BaseAdapter adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return items.size();
            }

            @Override
            public Object getItem(int position) {
                return items.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                    row = (LinearLayout) convertView;
                } else {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(18), dp(8), dp(18), dp(8));
                    TextView t1 = new TextView(MainActivity.this);
                    t1.setTextColor(0xFFE7E7E7);
                    t1.setTextSize(14);
                    TextView t2 = new TextView(MainActivity.this);
                    t2.setTextColor(0xFF8A8A8A);
                    t2.setTextSize(11);
                    row.addView(t1);
                    row.addView(t2);
                    row.setTag(new TextView[]{t1, t2});
                }
                TextView[] tvs = (TextView[]) row.getTag();
                QuickItem it = items.get(position);
                tvs[0].setText(it.title == null ? "" : it.title);
                boolean hasDetail = it.detail != null && !it.detail.isEmpty();
                tvs[1].setText(hasDetail ? it.detail : "");
                tvs[1].setVisibility(hasDetail ? View.VISIBLE : View.GONE);
                return row;
            }
        };
        lv.setAdapter(adapter);

        final Runnable rebuild = () -> {
            items.clear();
            String raw = input.getText().toString();
            if (raw.startsWith(">")) {
                String q = raw.substring(1).trim().toLowerCase();
                for (CmdDef c : buildCommands()) {
                    if (q.isEmpty() || fuzzyMatch(c.name.toLowerCase(), q)) {
                        QuickItem qi = new QuickItem();
                        qi.title = c.name;
                        qi.detail = c.shortcut == null ? "" : c.shortcut;
                        qi.action = c.action;
                        items.add(qi);
                    }
                }
                for (final PluginManager.Plugin p : plugins) {
                    String runLabel = "插件: 运行 " + p.name + "（" + p.fileName + "）";
                    if (q.isEmpty() || fuzzyMatch(runLabel.toLowerCase(), q) || fuzzyMatch(("plugin " + p.name).toLowerCase(), q)) {
                        QuickItem qi = new QuickItem();
                        qi.title = runLabel;
                        qi.detail = (p.runnable ? "可运行" : "仅高亮") + " · " + PluginManager.langDisplay(p.lang)
                                + (p.version.isEmpty() ? "" : " · v" + p.version);
                        qi.action = () -> runPlugin(p.path);
                        items.add(qi);
                    }
                    String editLabel = "插件: 编辑 " + p.fileName;
                    if (q.isEmpty() || fuzzyMatch(editLabel.toLowerCase(), q)) {
                        QuickItem qi = new QuickItem();
                        qi.title = editLabel;
                        qi.detail = "在编辑器中打开插件源码";
                        qi.action = () -> openPluginInEditor(p.path);
                        items.add(qi);
                    }
                }
            } else if (raw.startsWith(":")) {
                String q = raw.substring(1).trim();
                int maxLine = activeTab >= 0 ? editor.getLineCount() : 1;
                int n = q.isEmpty() ? 1 : -1;
                if (!q.isEmpty()) {
                    try {
                        n = Integer.parseInt(q);
                    } catch (Exception ignored) {
                    }
                }
                QuickItem qi = new QuickItem();
                if (n >= 1 && n <= maxLine && activeTab >= 0) {
                    qi.title = "转到第 " + n + " 行";
                    qi.detail = "当前文件共 " + maxLine + " 行 · " + tabs.get(activeTab).name;
                    final int target = n - 1;
                    qi.action = () -> {
                        editor.gotoLine(target);
                        editor.focusEditor();
                    };
                } else {
                    qi.title = "无效的行号";
                    qi.detail = "请输入 1 - " + maxLine + " 之间的数字" + (activeTab < 0 ? "（当前没有打开的文件）" : "");
                }
                items.add(qi);
            } else if (raw.startsWith("@")) {
                String q = raw.substring(1).trim().toLowerCase();
                if (activeTab >= 0) {
                    String json = NativeCore.outline(editor.getText(), editor.getLang());
                    try {
                        JSONArray arr = new JSONArray(json);
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            String name = o.optString("name");
                            String kind = o.optString("kind");
                            if (!q.isEmpty() && !fuzzyMatch(name.toLowerCase(), q)) continue;
                            QuickItem qi = new QuickItem();
                            qi.title = name;
                            qi.detail = (kind.isEmpty() ? "符号" : kind) + " · 第 " + (o.optInt("line") + 1) + " 行";
                            final int line = o.optInt("line");
                            qi.action = () -> {
                                editor.gotoLine(line);
                                editor.focusEditor();
                            };
                            items.add(qi);
                        }
                    } catch (Exception ignored) {
                    }
                    if (items.isEmpty()) {
                        QuickItem none = new QuickItem();
                        none.title = "没有匹配的符号";
                        none.detail = "当前文件的大纲为空，或没有名称匹配的符号";
                        items.add(none);
                    }
                } else {
                    QuickItem none = new QuickItem();
                    none.title = "请先打开一个文件";
                    items.add(none);
                }
            } else {
                String q = raw.trim().toLowerCase();
                // 已打开的编辑器优先
                for (int i = 0; i < tabs.size(); i++) {
                    Tab t = tabs.get(i);
                    if (!q.isEmpty() && !fuzzyMatch(t.name.toLowerCase(), q)) continue;
                    QuickItem qi = new QuickItem();
                    qi.title = t.name + (t.state != null && t.state.dirty ? "  ●" : "");
                    qi.detail = "已打开的编辑器 · " + t.fs.name();
                    final int idx = i;
                    qi.action = () -> {
                        selectTab(idx);
                        editor.focusEditor();
                    };
                    items.add(qi);
                }
                // 工作区文件
                if (fs != null) {
                    List<Entry> all = new ArrayList<>();
                    collectFiles(fs, fs.rootId(), 0, all, 400);
                    for (Entry e : all) {
                        if (e.dir) continue;
                        String rel = relPath(fs, e);
                        if (!q.isEmpty() && !fuzzyMatch(e.name.toLowerCase(), q) && !fuzzyMatch(rel.toLowerCase(), q)) continue;
                        QuickItem qi = new QuickItem();
                        qi.title = e.name;
                        qi.detail = rel;
                        final Entry fe = e;
                        qi.action = () -> {
                            openEntry(fs, fe, -1);
                            editor.focusEditor();
                        };
                        items.add(qi);
                        if (items.size() >= 500) break;
                    }
                }
                if (items.isEmpty()) {
                    QuickItem none = new QuickItem();
                    none.title = "没有匹配的结果";
                    none.detail = "输入文件名、> 命令、@ 符号或 : 行号";
                    items.add(none);
                }
            }
            adapter.notifyDataSetChanged();
            if (!items.isEmpty()) lv.setSelection(0);
        };
        rebuild.run();

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                rebuild.run();
            }
        });

        final AlertDialog[] holder = new AlertDialog[1];
        final Runnable pickFirst = () -> {
            if (items.isEmpty()) return;
            QuickItem qi = items.get(0);
            if (qi.action == null) return;
            if (holder[0] != null) holder[0].dismiss();
            qi.action.run();
        };

        lv.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= items.size()) return;
            QuickItem qi = items.get(position);
            if (qi.action == null) return;
            if (holder[0] != null) holder[0].dismiss();
            qi.action.run();
        });

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                pickFirst.run();
                return true;
            }
            return false;
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("快速打开")
                .setView(box)
                .setNegativeButton("关闭", null)
                .create();
        holder[0] = dialog;
        dialog.show();
        if (dialog.getWindow() != null) {
            int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.94f);
            dialog.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        input.requestFocus();
        input.setSelection(input.getText().length());
    }

    private void showCommandPalette() {
        showQuickPick(">");
    }

    private void showRecentPicker() {
        final List<String> recent = prefs.recentFiles();
        if (recent.isEmpty()) {
            toast("还没有最近打开的文件");
            return;
        }
        String[] labels = new String[recent.size()];
        for (int i = 0; i < recent.size(); i++) {
            File f = new File(recent.get(i));
            labels[i] = f.getName() + "\n" + recent.get(i);
        }
        new AlertDialog.Builder(this)
                .setTitle("最近打开")
                .setItems(labels, (d, which) -> openRecent(recent.get(which)))
                .setNeutralButton("清除列表", (d, w) -> {
                    prefs.clearRecent();
                    if (welcome != null) welcome.setRecent(prefs.recentFiles());
                    toast("已清除最近打开记录");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void openRecent(String path) {
        if (path == null || path.isEmpty()) return;
        File f = new File(path);
        if (!f.exists() || f.isDirectory()) {
            toast("文件已不存在：" + f.getName());
            return;
        }
        if (fs != null && fs.isLocal() && path.startsWith(fs.rootId() + File.separator)) {
            openEntry(fs, new Entry(path, f.getName(), false, f.length()), -1);
            return;
        }
        File parent = f.getParentFile();
        LocalFs lfs = new LocalFs(parent == null ? "/" : parent.getAbsolutePath());
        openEntry(lfs, new Entry(f.getAbsolutePath(), f.getName(), false, f.length()), -1);
    }

    // ================================================================ 快捷键 / 运行 / 另存为

    private boolean handleEditorShortcut(KeyEvent event) {
        int kc = event.getKeyCode();
        boolean ctrl = event.isCtrlPressed() || event.isMetaPressed();
        boolean shift = event.isShiftPressed();
        if (!ctrl) return false;

        // 不要求打开文件的全局快捷键
        switch (kc) {
            case KeyEvent.KEYCODE_S:
                if (shift) saveAs();
                else saveActive(false);
                return true;
            case KeyEvent.KEYCODE_P:
                showQuickPick(shift ? ">" : "");
                return true;
            case KeyEvent.KEYCODE_O:
                if (shift) pickFolder();
                else pickOpenFile();
                return true;
            case KeyEvent.KEYCODE_N:
                showNewFileDialog(fs == null ? null : fs.rootId());
                return true;
            case KeyEvent.KEYCODE_B:
                openSidebar(SidebarView.MODE_EXPLORER);
                return true;
            case KeyEvent.KEYCODE_J:
                togglePanel(TerminalPanelView.TAB_TERMINAL);
                return true;
            case KeyEvent.KEYCODE_GRAVE:
                if (panelVisible) setPanelVisible(false);
                else openTerminal();
                return true;
            case KeyEvent.KEYCODE_COMMA:
                showSettings();
                return true;
            case KeyEvent.KEYCODE_F:
                if (shift) {
                    openSidebar(SidebarView.MODE_SEARCH);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_G:
                if (shift) {
                    openSidebar(SidebarView.MODE_SOURCE);
                    return true;
                }
                break;
            case KeyEvent.KEYCODE_X:
                if (shift) {
                    openSidebar(SidebarView.MODE_EXTENSIONS);
                    return true;
                }
                break;
        }

        if (activeTab < 0) return false;

        switch (kc) {
            case KeyEvent.KEYCODE_F:
                openFind(false);
                return true;
            case KeyEvent.KEYCODE_H:
                openFind(true);
                return true;
            case KeyEvent.KEYCODE_G:
                showGotoLine();
                return true;
            case KeyEvent.KEYCODE_Z:
                if (shift) editor.redo();
                else editor.undo();
                return true;
            case KeyEvent.KEYCODE_Y:
                editor.redo();
                return true;
            case KeyEvent.KEYCODE_A:
                editor.selectAll();
                return true;
            case KeyEvent.KEYCODE_SLASH:
                if (!editor.toggleLineComment()) toast("当前语言不支持行注释");
                else updateStatus();
                return true;
            case KeyEvent.KEYCODE_D:
                if (shift) {
                    editor.duplicateLine();
                    updateStatus();
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_K:
                if (shift) {
                    editor.deleteLine();
                    updateStatus();
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_L:
                editor.selectLine();
                return true;
            case KeyEvent.KEYCODE_W:
                closeTab(activeTab);
                return true;
            case KeyEvent.KEYCODE_C:
                if (editor.hasSelection()) {
                    editor.copySelection();
                    toast("已复制");
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_X:
                if (editor.hasSelection()) {
                    editor.cutSelection();
                    updateStatus();
                    return true;
                }
                return false;
            case KeyEvent.KEYCODE_V:
                editor.paste();
                updateStatus();
                return true;
            case KeyEvent.KEYCODE_TAB:
                switchTab(shift ? -1 : 1);
                return true;
            case KeyEvent.KEYCODE_LEFT_BRACKET:
            case KeyEvent.KEYCODE_RIGHT_BRACKET:
                editor.indentSelection(shift || kc == KeyEvent.KEYCODE_LEFT_BRACKET);
                return true;
        }
        return false;
    }

    // ================================================================ 内置工具链（真实编译器）

    private boolean isBuiltinLangId(String id) {
        if (id == null) return false;
        for (String x : LANG_IDS) if (x.equals(id)) return true;
        return false;
    }

    /** 当前语言是否由内置离线工具链提供真实编译器 / 解释器（Go/Rust/Ruby/PHP/Lua/Kotlin/SQLite/TypeScript 等）。 */
    private boolean hasRealToolchain(String lang) {
        return realCompilerName(lang, "") != null;
    }

    private String realCompilerName(String lang, String fileName) {
        if (lang == null) lang = "plaintext";
        String lower = fileName == null ? "" : fileName.toLowerCase();
        if (lower.endsWith(".ts") || lower.endsWith(".tsx") || lower.endsWith(".jsx")) {
            return "esbuild + Node.js";
        }
        switch (lang) {
            case "python": return "Python 3";
            case "javascript": return "Node.js";
            case "java": return "OpenJDK 21";
            case "c": return "Clang / LLVM (C)";
            case "cpp": return "Clang / LLVM (C++)";
            case "shell": return "Bash";
            case "go": return "Go";
            case "rust": return "Rust (rustc)";
            case "ruby": return "Ruby";
            case "php": return "PHP";
            case "lua": return "Lua 5.4";
            case "kotlin": return "Kotlin (kotlinc) + OpenJDK";
            case "sql": return "SQLite 3";
            default: return null;
        }
    }

    /** 根据扩展名生成内置工具链下的编译 / 运行命令（在从 APK 解压的 Termux 前缀 + proot 中执行）。 */
    private String buildRunCommand(String name) {
        String lower = name.toLowerCase();
        int dot = lower.lastIndexOf('.');
        String ext = dot >= 0 ? lower.substring(dot) : "";
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String q = shq(name);
        String qs = shq(stem);
        switch (ext) {
            case ".py": return "python3 " + q;
            case ".js": case ".mjs": case ".cjs": return "node " + q;
            case ".ts": case ".tsx": case ".jsx":
                return "esbuild " + q + " --outfile=" + qs + ".js && node " + qs + ".js";
            case ".sh": case ".bash": return "bash " + q;
            case ".java": {
                String cls = name.substring(0, name.length() - 5);
                return "javac -encoding UTF-8 " + q + " && java -cp . " + shq(cls);
            }
            case ".kt": case ".kts":
                return "kotlinc " + q + " -include-runtime -d " + qs + ".jar && java -jar " + qs + ".jar";
            case ".c": return "cc " + q + " -o " + qs + ".out && ./" + qs + ".out";
            case ".cpp": case ".cc": case ".cxx":
                return "c++ -std=c++17 " + q + " -o " + qs + ".out && ./" + qs + ".out";
            case ".go": return "go run " + q;
            case ".rs": return "rustc " + q + " -o " + qs + ".out && ./" + qs + ".out";
            case ".rb": return "ruby " + q;
            case ".php": return "php " + q;
            case ".lua": return "lua54 " + q;
            case ".sql": return "sqlite3 :memory: < " + q;
            default: return "sh " + q;
        }
    }

    /**
     * 工具栏「编译」按钮：使用内置真实工具链编译并运行当前文件。
     * 首次使用会等待 APK 内工具链解压完成后自动执行。
     */
    private void compileAndRunCurrent() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("没有打开的文件");
            return;
        }
        Tab t = tabs.get(activeTab);
        if (!t.fs.isLocal()) {
            toast("远程文件无法调用本地编译器");
            return;
        }
        saveActive(true);
        if (!ToolchainManager.isReady(this)) {
            toast("首次使用：正在准备内置工具链，解压完成后会自动编译运行…");
            ensureToolchainOnLaunch();
            return;
        }
        runCurrentFileInTerminal();
    }

    /**
     * v3.0 轻量包：首次启动不自动下载，而是弹窗询问是否下载离线工具链。
     * 点击「立即下载并安装」后进入一次性流程：下载（支持断点续传）→ 校验 → 解压 → 清理压缩包，
     * 流程期间对话框不可取消，失败可一键续传重试。
     */
    private void ensureToolchainOnLaunch() {
        if (ToolchainManager.isReady(this)) return;
        if (toolchainDialogShowing || toolchainFlowRunning || toolchainPromptShowing) return;
        toolchainPromptShowing = true;
        final boolean bundled = ToolchainManager.isOfflineEdition(this);
        if (bundled) {
            new AlertDialog.Builder(this)
                    .setTitle("解压内置离线工具链？")
                    .setMessage("当前为完整离线版，安装包已内置全部工具链，无需联网下载。\n\n"
                            + "• 首次解压后占用：约 2.9 GB（完成后可完全离线使用）\n"
                            + "• 请至少预留 3 GB 可用存储空间\n\n"
                            + "包含：Clang（C/C++）、OpenJDK 21、Kotlin、Gradle、Python 3 + pip/numpy/pandas/scipy/pillow、"
                            + "Node.js + npm + esbuild、Go、Rust + rust-analyzer、Ruby、PHP、Lua 5.4、SQLite、Git、Bash、ripgrep、jq、CMake/Make/Ninja/proot 等。\n\n"
                            + "点击「立即解压」后无需联网即可完成；也可以稍后在设置或欢迎页解压。")
                    .setPositiveButton("立即解压", (d, w) -> {
                        toolchainPromptShowing = false;
                        startToolchainInstallFlow(false);
                    })
                    .setNegativeButton("稍后再说", (d, w) -> {
                        toolchainPromptShowing = false;
                        pendingScriptPath = null;
                        toast("可稍后在“设置 → 离线语言工具链”中解压");
                    })
                    .setOnCancelListener(d -> toolchainPromptShowing = false)
                    .setCancelable(true)
                    .show();
            return;
        }
        long partial = ToolchainManager.partialDownloadBytes(this);
        String extra = partial > 0
                ? "\n\n检测到上次已下载 " + (partial / 1024 / 1024) + " MB，点击下载将自动断点续传。"
                : "";
        new AlertDialog.Builder(this)
                .setTitle("下载离线语言工具链？")
                .setMessage("当前为在线版（" + currentApkSizeHint() + "），未内置离线语言工具链，首次使用编译功能时需要联网下载一次。\n\n"
                        + "• 下载大小：约 1.0 GB（gzip 压缩包，8 线程分段加速 + 断点续传，全部使用 GitHub 加速源并自动切换）\n"
                        + "• 解压后占用：约 2.9 GB（仅首次安装，完成后可完全离线使用）\n"
                        + "• 请至少预留 4 GB 可用存储空间\n\n"
                        + "包含：Clang（C/C++）、OpenJDK 21、Kotlin、Gradle、Python 3 + pip/numpy/pandas/scipy/pillow、"
                        + "Node.js + npm + esbuild、Go、Rust + rust-analyzer、Ruby、PHP、Lua 5.4、SQLite、Git、Bash、ripgrep、jq、CMake/Make/Ninja/proot 等。\n\n"
                        + "新用户点击「立即下载并安装」后将一次性完成下载与解压；也可以选择「暂不下载」，之后在设置或欢迎页随时安装。"
                        + extra)
                .setPositiveButton("立即下载并安装", (d, w) -> {
                    toolchainPromptShowing = false;
                    startToolchainInstallFlow(false);
                })
                .setNegativeButton("暂不下载", (d, w) -> {
                    toolchainPromptShowing = false;
                    pendingScriptPath = null;
                    toast("可稍后在“设置 → 离线语言工具链”中下载安装");
                })
                .setOnCancelListener(d -> toolchainPromptShowing = false)
                .setCancelable(true)
                .show();
    }

    private String currentApkSizeHint() {
        return ToolchainManager.isOfflineEdition(this) ? "完整离线版" : "约 12 MB 在线版";
    }

    /** 启动一次性下载 + 解压流程（不可取消；reinstall=true 表示先清理旧前缀重新下载） */
    private void startToolchainInstallFlow(boolean reinstall) {
        if (ToolchainManager.isReady(this) && !reinstall) return;
        if (toolchainFlowRunning) {
            // 已转入后台下载/解压：再次点击入口时把进度弹窗重新显示出来，不重复启动任务。
            if (toolchainFlowDialog != null && !toolchainFlowDialog.isShowing()) {
                toolchainDialogShowing = true;
                try { toolchainFlowDialog.show(); } catch (Throwable ignored) {}
            }
            return;
        }
        if (toolchainDialogShowing) return;
        final boolean bundled = ToolchainManager.isOfflineEdition(this);
        toolchainFlowRunning = true;
        toolchainDialogShowing = true;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(8));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(bundled ? "解压内置离线工具链" : "安装离线语言工具链");
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(0xFFE7E7E7);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // v5.2.0：弹窗顶部提供“忽略”——收起弹窗后继续后台下载/解压，用户可以同时写代码。
        TextView ignoreBtn = new TextView(this);
        ignoreBtn.setText("忽略");
        ignoreBtn.setTextSize(12.5f);
        ignoreBtn.setTextColor(0xFF9CDCFE);
        ignoreBtn.setPadding(dp(12), dp(4), dp(6), dp(4));
        ignoreBtn.setContentDescription("忽略弹窗并在后台继续");
        titleRow.addView(ignoreBtn);
        box.addView(titleRow);

        TextView status = new TextView(this);
        status.setTextSize(12.5f);
        status.setTextColor(0xFFCCCCCC);
        status.setPadding(0, dp(8), 0, dp(4));
        status.setText(bundled
                ? "正在准备解压安装包内的完整工具链…\nClang · OpenJDK · Kotlin · Python · Node.js · Go · Rust · Ruby · PHP · Lua · Git · SQLite"
                : "准备中…\nClang · OpenJDK · Kotlin · Python · Node.js · Go · Rust · Ruby · PHP · Lua · Git · SQLite");
        box.addView(status);

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        bar.setIndeterminate(true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        blp.topMargin = dp(10);
        bar.setLayoutParams(blp);
        box.addView(bar);

        TextView hint = new TextView(this);
        hint.setTextSize(10.5f);
        hint.setTextColor(0xFF8A8A8A);
        hint.setPadding(0, dp(8), 0, 0);
        hint.setText(bundled
                ? "安装包已内置完整工具链，无需联网；首次解压约需 2.9 GB 空间，解压完成后可完全离线使用。安装期间请保持应用在前台。"
                : "8 线程分段加速，支持断点续传与多条 GitHub 加速源自动切换；解压完成后自动删除 1 GB 压缩包。安装期间请保持应用在前台。");
        box.addView(hint);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(box)
                .setCancelable(true)
                .create();
        dialog.setCanceledOnTouchOutside(false);
        toolchainFlowDialog = dialog;
        ignoreBtn.setOnClickListener(v -> {
            toolchainDialogShowing = false;
            if (dialog.isShowing()) dialog.dismiss();
            toast(bundled ? "已转入后台解压，可继续写代码；完成后会提示" : "已转入后台下载，可继续写代码；完成后会提示");
        });
        dialog.setOnCancelListener(d -> {
            // 返回键等同“忽略”：不中断后台任务
            toolchainDialogShowing = false;
            toast(bundled ? "已转入后台解压，可继续写代码；完成后会提示" : "已转入后台下载，可继续写代码；完成后会提示");
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        ToolchainManager.Transfer transfer = (phase, current, total, speed, detail) -> runOnUiThread(() -> {
            if (!dialog.isShowing()) return;
            if ("download".equals(phase)) {
                long tot = total > 0 ? total : ToolchainManager.EXPECTED_ARCHIVE_BYTES;
                int permille = (int) Math.max(0, Math.min(1000, current * 1000L / Math.max(1, tot)));
                bar.setIndeterminate(tot <= 0);
                bar.setProgress(permille);
                title.setText("第 1 / 2 步 · 正在下载离线工具链");
                String sp = speed > 0 ? String.format(java.util.Locale.US, "%.2f MB/s", speed / 1048576.0) : "…";
                String eta = "";
                if (speed > 32768 && current < tot) {
                    long sec = (tot - current) / speed;
                    eta = " · 预计剩余 " + (sec / 60) + " 分 " + (sec % 60) + " 秒";
                }
                status.setText("已下载 " + (current / 1048576) + " / " + (tot / 1048576) + " MB（"
                        + String.format(java.util.Locale.US, "%.1f%%", permille / 10.0) + "）\n速度 " + sp + eta
                        + "\n\n新用户只需完成这一次安装；中断后会自动续传。" + (detail == null || detail.isEmpty() ? "" : "\n" + detail));
            } else if ("verify".equals(phase)) {
                bar.setIndeterminate(true);
                title.setText(bundled ? "已校验内置工具链" : "第 2 / 2 步 · 校验压缩包");
                status.setText(bundled
                        ? "安装包内置工具链校验通过（约 " + (current / 1048576) + " MB），正在准备解压…"
                        : "压缩包下载完成（" + (current / 1048576) + " MB），校验通过，正在准备解压…");
            } else {
                // extract：按约 2.9 GB 估算百分比
                long est = 2950L * 1024 * 1024;
                int permille = (int) Math.max(0, Math.min(999, current * 1000L / est));
                bar.setIndeterminate(false);
                bar.setProgress(permille);
                title.setText(bundled ? "正在解压内置离线工具链" : "第 2 / 2 步 · 正在解压离线工具链");
                String tail = detail == null ? "" : detail;
                if (tail.length() > 42) tail = "…" + tail.substring(tail.length() - 42);
                status.setText("已解压 " + (current / 1048576) + " MB（约 " + (permille / 10) + "%）\n" + tail
                        + (bundled
                        ? "\n\n正在从安装包解压内置工具链，无需联网；期间请保持应用在前台（可锁屏）。"
                        : "\n\n解压完成后将自动删除 1 GB 压缩包；期间请保持应用在前台（可锁屏）。"));
            }
        });
        ToolchainManager.Progress legacy = (bytes, path) -> {
            // 由 Transfer 统一驱动 UI，这里保持接口兼容
        };
        ToolchainManager.Callback cb = (ok, msg) -> runOnUiThread(() -> {
            toolchainFlowRunning = false;
            toolchainDialogShowing = false;
            if (dialog.isShowing()) dialog.dismiss();
            toolchainFlowDialog = null;
            if (ok) {
                ScriptApiManager.ensureClientInstalled(MainActivity.this);
                toast("离线工具链安装完成：clang / javac / kotlinc / python3 / node / go / rustc / ruby / php / lua / git / vscm-api");
                refreshScmNow();
                if (activeTab >= 0 && activeTab < tabs.size()) refreshBreadcrumb();
                consumePendingScript();
            } else {
                showToolchainError(msg);
            }
        });
        if (reinstall) {
            ToolchainManager.reinstall(this, transfer, legacy, cb);
        } else {
            ToolchainManager.ensureInstalled(this, transfer, legacy, cb);
        }
    }

    private void showToolchainError(String msg) {
        if (isFinishing() || isDestroyed()) return;
        final boolean bundled = ToolchainManager.isOfflineEdition(this);
        new AlertDialog.Builder(this)
                .setTitle(bundled ? "内置工具链解压未完成" : "工具链安装未完成")
                .setMessage(msg + (bundled
                        ? "\n\n点击「重试解压」将重新从安装包解压，无需联网。\n请确认设备剩余存储空间大于 3 GB。"
                        : "\n\n已下载的部分会保留，点击「继续下载」将自动断点续传，无需从头开始。\n请确认网络可用且设备剩余存储空间大于 4 GB。"))
                .setPositiveButton(bundled ? "重试解压" : "继续下载", (d, w) -> startToolchainInstallFlow(false))
                .setNegativeButton("稍后再试", null)
                .show();
    }

    /** 设置 / 欢迎页入口：查看工具链状态、下载或解压安装、编译器版本自检、重新安装。 */
    private void showToolchainInfo() {
        final boolean bundled = ToolchainManager.isOfflineEdition(this);
        if (!ToolchainManager.isReady(this)) {
            if (bundled) {
                String msg = "当前为完整离线版，安装包已内置全部工具链，无需联网下载：\n\n"
                        + "• 首次解压后占用：约 2.9 GB（完成后可完全离线使用）\n"
                        + "• 请至少预留 3 GB 可用存储空间\n"
                        + "• 解压失败可直接重试，不会清除工作区文件与设置\n\n"
                        + "包含：Clang（C/C++）、OpenJDK 21、Kotlin、Gradle、Python 3 + pip/numpy/pandas/scipy/pillow、"
                        + "Node.js + npm + esbuild、Go、Rust + rust-analyzer、Ruby、PHP、Lua 5.4、SQLite 3、Git、ripgrep、jq、cmake、make、ninja、binutils、pkg-config、proot 等。";
                new AlertDialog.Builder(this)
                        .setTitle("解压内置离线工具链")
                        .setMessage(msg)
                        .setPositiveButton("解压并安装", (d, w) -> startToolchainInstallFlow(false))
                        .setNegativeButton("关闭", null)
                        .show();
                return;
            }
            long partial = ToolchainManager.partialDownloadBytes(this);
            String[] urls = ToolchainManager.resolveUrls(this);
            String msg = "当前为在线版（" + currentApkSizeHint() + "），离线工具链按需下载：\n\n"
                    + "• 下载约 1.0 GB（8 线程分段加速 + 断点续传），解压约 2.9 GB\n"
                    + "• 解压完成后删除压缩包，之后可完全离线编译\n"
                    + "• 内置 " + urls.length + " 条下载源，单条失效会自动切换下一条\n"
                    + (partial > 0 ? "• 已缓存部分下载：" + (partial / 1048576) + " MB，点击可继续\n\n" : "\n")
                    + "包含：Clang（C/C++）、OpenJDK 21、Kotlin、Gradle、Python 3 + pip/numpy/pandas/scipy/pillow、"
                    + "Node.js + npm + esbuild、Go、Rust + rust-analyzer、Ruby、PHP、Lua 5.4 + lua-language-server、"
                    + "SQLite 3、Git、ripgrep、jq、cmake、make、ninja、binutils、pkg-config、proot 等。\n\n"
                    + "当前优先源：" + (prefs.toolchainUrl().isEmpty() ? ToolchainManager.URL_PRIMARY + "（内置）" : prefs.toolchainUrl());
            new AlertDialog.Builder(this)
                    .setTitle("下载离线语言工具链")
                    .setMessage(msg)
                    .setPositiveButton("下载并安装", (d, w) -> startToolchainInstallFlow(false))
                    .setNeutralButton("自定义下载源", (d, w) -> showToolchainUrlDialog())
                    .setNegativeButton("关闭", null)
                    .show();
            return;
        }
        toast("正在自检离线工具链版本…");
        new Thread(() -> {
            final ToolchainManager.CmdResult r = ToolchainManager.selfCheck(this);
            final String report = "工具链目录：\n" + ToolchainManager.prefixDir(this).getAbsolutePath()
                    + "\n\n" + (r.output == null || r.output.trim().isEmpty()
                    ? ("（无输出，退出码 " + r.code + "）") : r.output.trim())
                    + "\n\n说明：以上命令全部来自" + (bundled ? "安装包内置" : "按需下载并")
                    + "解压到应用私有目录的离线工具链（arm64-v8a），通过 proot 映射 /data/data/com.termux/files/usr 前缀运行。";
            runOnUiThread(() -> {
                TextView tv = new TextView(this);
                tv.setTextSize(11.5f);
                tv.setTypeface(Typeface.MONOSPACE);
                tv.setTextColor(0xFFDDDDDD);
                tv.setTextIsSelectable(true);
                tv.setPadding(dp(18), dp(14), dp(18), dp(8));
                tv.setText(report);
                ScrollView sv = new ScrollView(this);
                sv.addView(tv);
                AlertDialog dlg = new AlertDialog.Builder(this)
                        .setTitle("离线工具链自检")
                        .setView(sv)
                        .setPositiveButton("关闭", null)
                        .setNeutralButton(bundled ? "重新解压" : "重新下载", (d, w) -> confirmReinstallToolchain())
                        .setNegativeButton("打开终端", (d, w) -> openTerminal())
                        .create();
                dlg.show();
                if (dlg.getWindow() != null) {
                    WindowManager.LayoutParams lp = dlg.getWindow().getAttributes();
                    lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
                    dlg.getWindow().setAttributes(lp);
                }
            });
        }, "toolchain-check").start();
    }

    private void showToolchainUrlDialog() {
        if (ToolchainManager.isOfflineEdition(this)) {
            toast("完整离线版已内置工具链，无需设置在线下载源");
            return;
        }
        final EditText input = dialogEdit("下载源 URL（留空恢复内置多源）", prefs.toolchainUrl());
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("自定义工具链下载源")
                .setMessage("默认内置 " + ToolchainManager.resolveUrls(this).length + " 条下载源（GitHub Release 直链 + 多个独立加速镜像），任意一条失效会自动切换，无需手动干预。\n\n"
                        + "当前主源：" + ToolchainManager.URL_PRIMARY + "\n\n"
                        + "如果下载速度慢，也可填写自己的镜像/直链（须为相同的 gzip tar 包，支持 Range 更佳）。")
                .setView(padView(input))
                .setPositiveButton("保存", (d, w) -> {
                    prefs.setToolchainUrl(input.getText().toString().trim());
                    toast("已保存下载源");
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("清空恢复内置", (d, w) -> {
                    prefs.setToolchainUrl("");
                    toast("已恢复内置多源下载");
                })
                .show();
    }

    private void confirmReinstallToolchain() {
        if (toolchainFlowRunning || toolchainDialogShowing) return;
        final boolean bundled = ToolchainManager.isOfflineEdition(this);
        new AlertDialog.Builder(this)
                .setTitle(bundled ? "重新解压内置工具链？" : "重新下载并安装工具链？")
                .setMessage(bundled
                        ? "将删除已解压的编译器与包（约 2.9 GB），然后重新从安装包解压内置工具链（无需联网）。\n\n不会删除你的工作区文件、设置、插件与脚本 API 配置。"
                        : "将删除已解压的编译器与包（约 2.9 GB）并清除旧的下载缓存，然后从内置多条下载源重新获取约 1.0 GB 压缩包（自动切换与断点续传）后一次性解压。\n\n不会删除你的工作区文件、设置、插件与脚本 API 配置。")
                .setPositiveButton(bundled ? "重新解压" : "重新下载", (d, w) -> startToolchainInstallFlow(true))
                .setNegativeButton("取消", null)
                .show();
    }

    // ================================================================ 长按文件菜单 / 桌面快捷方式 / 脚本 API

    /** 文件栏（FileDockView）长按文件时的弹出菜单，与资源管理器的长按菜单能力对齐。 */
    private void showFileLongPressMenu(Entry e) {
        if (e == null) return;
        List<String> items = new ArrayList<>();
        items.add("打开");
        if (!e.dir) {
            items.add("编译并运行");
            items.add("创建桌面快捷方式");
            items.add("复制完整路径");
        }
        items.add("重命名");
        items.add("删除");
        final String[] arr = items.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(e.name)
                .setItems(arr, (d, which) -> {
                    String pick = arr[which];
                    if (pick.equals("打开")) {
                        if (fs != null) openEntry(fs, e, -1);
                    } else if (pick.equals("编译并运行")) {
                        compileFileFromEntry(e);
                    } else if (pick.startsWith("创建桌面快捷方式")) {
                        createShortcutForEntry(e);
                    } else if (pick.equals("复制完整路径")) {
                        try {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("path", e.id));
                            toast("已复制路径：" + e.id);
                        } catch (Exception ex) {
                            toast("复制失败");
                        }
                    } else if (pick.equals("重命名")) {
                        showRenameDialog(e);
                    } else if (pick.equals("删除")) {
                        confirmDelete(e);
                    }
                })
                .show();
    }

    /** 长按文件 → 编译并运行：先打开该文件（确保保存/语言模式正确），然后调用真实工具链。 */
    private void compileFileFromEntry(Entry e) {
        if (e == null || e.dir) return;
        if (fs == null || !fs.isLocal()) {
            toast("编译仅支持本地工作区文件");
            return;
        }
        openEntry(fs, e, -1);
        ui.postDelayed(this::compileAndRunCurrent, 260);
    }

    /** 长按文件 → 创建桌面快捷方式（仅本地文件；shell 脚本点击后直接用内置 bash 运行）。 */
    private void createShortcutForEntry(Entry e) {
        if (e == null || e.dir) return;
        if (fs == null || !fs.isLocal()) {
            toast("仅本地文件可创建桌面快捷方式");
            return;
        }
        final File f = new File(e.id);
        if (!f.isFile()) {
            toast("文件不存在：" + e.id);
            return;
        }
        String lower = f.getName().toLowerCase();
        boolean isShell = lower.endsWith(".sh") || lower.endsWith(".bash");
        if (!isShell) {
            new AlertDialog.Builder(this)
                    .setTitle("创建桌面快捷方式？")
                    .setMessage("" + f.getName() + " 不是 .sh / .bash 脚本，点击桌面图标时仍会用内置 bash 执行它。\n\n建议为 shell 脚本创建快捷方式；非 shell 文本文件可能会报语法错误。")
                    .setPositiveButton("仍然创建", (d, w) -> pinScriptShortcut(f))
                    .setNegativeButton("取消", null)
                    .show();
        } else {
            pinScriptShortcut(f);
        }
    }

    private void pinScriptShortcut(final File f) {
        final String path = f.getAbsolutePath();
        final Intent run = new Intent(this, MainActivity.class);
        run.setAction(ACTION_RUN_SCRIPT);
        run.putExtra(EXTRA_SCRIPT_PATH, path);
        run.putExtra("shortcut_created_at", System.currentTimeMillis());
        run.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        String shortLabel = f.getName();
        if (shortLabel.length() > 12) shortLabel = shortLabel.substring(0, 11) + "…";
        final String label = shortLabel;
        final String longLabel = "运行脚本：" + f.getName();
        final String sid = "vscm_script_" + Integer.toHexString(path.hashCode());

        if (Build.VERSION.SDK_INT >= 26) {
            try {
                ShortcutManager sm = (ShortcutManager) getSystemService(Context.SHORTCUT_SERVICE);
                if (sm != null && sm.isRequestPinShortcutSupported()) {
                    ShortcutInfo si = new ShortcutInfo.Builder(this, sid)
                            .setShortLabel(label)
                            .setLongLabel(longLabel)
                            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                            .setIntent(run)
                            .build();
                    Intent cb = new Intent(this, ShortcutPinReceiver.class);
                    cb.setAction(ShortcutPinReceiver.ACTION_PIN_RESULT);
                    cb.putExtra("label", label);
                    PendingIntent pi = PendingIntent.getBroadcast(this, sid.hashCode(), cb,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    boolean ok = sm.requestPinShortcut(si, pi.getIntentSender());
                    if (ok) {
                        toast("已请求创建桌面图标，请在系统弹窗中点击「添加」");
                    } else {
                        toast("系统拒绝了快捷方式请求（可能桌面已满或启动器不支持）");
                    }
                    return;
                }
            } catch (Throwable t) {
                toast("创建快捷方式失败：" + t.getMessage());
                return;
            }
        }
        // Android 7.x 旧版桌面兼容回退
        try {
            Intent legacy = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            legacy.putExtra(Intent.EXTRA_SHORTCUT_NAME, label);
            legacy.putExtra(Intent.EXTRA_SHORTCUT_INTENT, run);
            legacy.putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                    Intent.ShortcutIconResource.fromContext(this, R.mipmap.ic_launcher));
            legacy.putExtra("duplicate", false);
            sendBroadcast(legacy);
            toast("已发送创建快捷方式请求（旧版桌面），请查看桌面");
        } catch (Throwable t) {
            toast("当前桌面不支持固定快捷方式：" + t.getMessage());
        }
    }

    /** 处理点击桌面快捷方式启动的 RUN_SCRIPT Intent；若工具链未安装则先进入下载引导。 */
    private void handleScriptShortcutIntent(Intent intent) {
        if (intent == null || !ACTION_RUN_SCRIPT.equals(intent.getAction())) return;
        String path = intent.getStringExtra(EXTRA_SCRIPT_PATH);
        // 立刻清除 extra，避免 Activity 因设置变更 recreate 时重复执行脚本
        intent.removeExtra(EXTRA_SCRIPT_PATH);
        intent.setAction(Intent.ACTION_MAIN);
        if (path == null || path.trim().isEmpty()) return;
        pendingScriptPath = path.trim();
        // 用 post 延后到界面初始化完成后执行
        ui.postDelayed(this::consumePendingScript, 450);
    }

    private void consumePendingScript() {
        if (pendingScriptPath == null) return;
        final File f = new File(pendingScriptPath);
        if (!f.isFile()) {
            pendingScriptPath = null;
            toast("快捷方式指向的脚本不存在：" + f.getAbsolutePath());
            return;
        }
        if (!ToolchainManager.isReady(this)) {
            // 保留 pendingScriptPath，工具链安装完成后会自动继续运行
            ensureToolchainOnLaunch();
            return;
        }
        pendingScriptPath = null;
        closeSidebar();
        openTerminal();
        runFileWithToolchainInTerminal(f);
    }

    /** 设置里「查看脚本 API 用法」：命令清单 + 示例脚本 + 一键授权入口。 */
    private void showScriptApiHelp() {
        String msg = "VS Code PE 为脚本提供类 Termux:API 的本机能力（无需 root，仅本机回环 + 随机令牌校验）：\n\n"
                + "【快捷命令（工具链就绪后自动位于 PATH）】\n"
                + "• vscm-toast <文本> —— 弹出 Toast\n"
                + "• vscm-notify <标题> <内容> —— 发送系统通知\n"
                + "• vscm-vibrate [毫秒] —— 震动（默认 400ms）\n"
                + "• vscm-clipboard get | set <文本> —— 读取 / 写入剪贴板\n"
                + "• vscm-battery —— 输出电量与充电状态，如 92% charging\n"
                + "• vscm-open <URL> —— 用系统浏览器 / 应用打开\n"
                + "• vscm-share <文本> —— 调起系统分享面板\n"
                + "• vscm-overlay <文本> [毫秒] —— 显示可拖动悬浮窗（0 表示一直显示，点击关闭）\n"
                + "• vscm-overlay-status —— 查看悬浮窗权限状态\n\n"
                + "【示例脚本 demo-api.sh】\n"
                + "#!/data/data/com.termux/files/usr/bin/bash\n"
                + "vscm-toast \"Hello from VS Code PE\"\n"
                + "vscm-notify \"构建完成\" \"exit code = 0\"\n"
                + "vscm-vibrate 300\n"
                + "vscm-clipboard set \"hello from script\"\n"
                + "vscm-overlay \"悬浮窗运行中…\" 5000\n"
                + "echo \"电量：$(vscm-battery)\"\n"
                + "vscm-open https://example.com\n\n"
                + "【用法】在编辑器中新建 .sh 文件粘贴上面内容并保存；长按文件 →「编译并运行」测试，"
                + "或长按 →「创建桌面快捷方式」把脚本固定到桌面，点击桌面图标即可直接执行。\n\n"
                + "悬浮窗权限与 Android 13+ 通知权限需要手动授予，可点下方按钮快捷跳转。";
        new AlertDialog.Builder(this)
                .setTitle("脚本 API 用法（类 Termux:API）")
                .setMessage(msg)
                .setPositiveButton("关闭", null)
                .setNeutralButton("授予悬浮窗权限", (d, w) -> ScriptApiManager.requestOverlayPermission(this))
                .setNegativeButton("授予通知权限", (d, w) -> ScriptApiManager.requestNotificationPermission(this))
                .show();
    }

    // ================================================================ 真实 Git 操作（内置 git）

    private boolean requireGitWorkspace() {
        if (fs == null || !fs.isLocal()) {
            toast("Git 仅支持本地工作区（请先打开本地文件夹）");
            return false;
        }
        if (!ToolchainManager.isReady(this)) {
            toast("内置 Git 工具链正在准备中…");
            ensureToolchainOnLaunch();
            return false;
        }
        return true;
    }

    /** 把任意文本输出到下方输出面板并展开。 */
    private void showGitOutput(String title, String text) {
        if (panel == null) return;
        panel.showTab(TerminalPanelView.TAB_OUTPUT);
        panel.logOutput("── " + title + " ──\n" + (text == null || text.trim().isEmpty() ? "（无输出）" : text.trim()) + "\n");
        if (!panelVisible || panel.getVisibility() != View.VISIBLE) togglePanel(TerminalPanelView.TAB_OUTPUT);
        refreshScmNow();
    }

    private void gitInit() {
        if (!requireGitWorkspace()) return;
        final java.io.File root = new java.io.File(fs.rootId());
        toast("正在初始化 Git 仓库…");
        new Thread(() -> {
            final ToolchainManager.CmdResult r = GitManager.run(MainActivity.this, root, "init 2>&1", 30_000);
            runOnUiThread(() -> {
                showGitOutput("git init", r.output);
                toast(r.ok() ? "Git 仓库已初始化" : "git init 失败：" + r.output.trim());
            });
        }, "git-init").start();
    }

    private void gitShowStatus() {
        if (!requireGitWorkspace()) return;
        final java.io.File root = new java.io.File(fs.rootId());
        new Thread(() -> {
            final GitManager.Status st = GitManager.status(MainActivity.this, root);
            final StringBuilder sb = new StringBuilder();
            if (!st.isRepo) {
                sb.append(st.message.isEmpty() ? "尚未初始化 Git 仓库" : st.message);
            } else {
                sb.append("分支：").append(st.branch).append("\n");
                if (!st.message.isEmpty()) sb.append(st.message).append("\n");
                if (st.changes.isEmpty()) {
                    sb.append("工作树干净，没有未提交的更改。\n");
                } else {
                    sb.append(st.changes.size()).append(" 项更改：\n");
                    for (GitManager.Change ch : st.changes) {
                        sb.append("  [").append(ch.status).append("] ").append(ch.detail).append("  ").append(ch.path).append("\n");
                    }
                }
            }
            runOnUiThread(() -> {
                if (sidebar != null) sidebar.setGitStatus(st);
                showGitOutput("git status", sb.toString());
            });
        }, "git-status-cmd").start();
    }

    private void gitDiffCurrent() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("没有打开的文件");
            return;
        }
        if (!requireGitWorkspace()) return;
        saveActive(false);
        final Tab t = tabs.get(activeTab);
        final java.io.File root = new java.io.File(fs.rootId());
        final String rel = relativePath(root, t.entry);
        if (rel == null) {
            toast("当前文件不在工作区内");
            return;
        }
        new Thread(() -> {
            final String diff = GitManager.diffFile(MainActivity.this, root, rel, false);
            runOnUiThread(() -> showGitOutput("git diff " + rel, diff));
        }, "git-diff").start();
    }

    private String relativePath(java.io.File root, Entry e) {
        try {
            java.io.File f = new java.io.File(e.id);
            String rp = root.getCanonicalPath();
            String fp = f.getCanonicalPath();
            if (!fp.startsWith(rp)) return null;
            String rel = fp.substring(rp.length());
            while (rel.startsWith("/") || rel.startsWith("\\")) rel = rel.substring(1);
            return rel.replace('\\', '/');
        } catch (Exception ex) {
            return null;
        }
    }

    private void gitCommitAll() {
        if (!requireGitWorkspace()) return;
        final java.io.File root = new java.io.File(fs.rootId());
        if (!new java.io.File(root, ".git").exists()) {
            new AlertDialog.Builder(this)
                    .setTitle("尚未初始化 Git 仓库")
                    .setMessage("当前工作区还没有 .git 仓库。是否现在初始化？")
                    .setPositiveButton("初始化仓库", (d, w) -> gitInit())
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        EditText input = new EditText(this);
        input.setHint("提交说明（Commit message）");
        input.setTextColor(Theme.FG);
        input.setHintTextColor(0xFF888888);
        input.setBackgroundColor(0xFF252526);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), dp(4));
        wrap.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("Git: 暂存全部并提交")
                .setView(wrap)
                .setPositiveButton("暂存并提交", (d, w) -> {
                    final String msg = input.getText().toString().trim();
                    final String commitMsg = msg.isEmpty() ? "更新工作区 (VS Code Mobile)" : msg;
                    final String git = "git -c safe.directory='*' -c user.name='VS Code Mobile' -c user.email='vscode-mobile@local' -C " + shq(root.getAbsolutePath()) + " ";
                    new Thread(() -> {
                        ToolchainManager.CmdResult r = ToolchainManager.runSync(MainActivity.this,
                                git + "add -A 2>&1 && " + git + "commit -m " + shq(commitMsg) + " 2>&1", root, 60_000);
                        runOnUiThread(() -> {
                            showGitOutput("git commit -m " + shq(commitMsg), r.output);
                            toast(r.ok() ? "已提交到 Git 仓库" : "提交未产生新提交（可能没有改动）");
                        });
                    }, "git-commit").start();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void gitLog() {
        if (!requireGitWorkspace()) return;
        final java.io.File root = new java.io.File(fs.rootId());
        toast("正在读取 Git 提交历史…");
        new Thread(() -> {
            final ToolchainManager.CmdResult r = GitManager.run(MainActivity.this, root,
                    "log --oneline --decorate --color=never -n 40 2>&1", 30_000);
            runOnUiThread(() -> {
                if (!r.output.toLowerCase().contains("not a git repository") && !r.output.contains("does not have any commits")) {
                    showGitOutput("git log", r.output);
                } else {
                    new AlertDialog.Builder(this)
                            .setTitle("Git 提交历史")
                            .setMessage(r.output.trim())
                            .setPositiveButton("初始化仓库", (d, w) -> gitInit())
                            .setNegativeButton("关闭", null)
                            .show();
                }
            });
        }, "git-log").start();
    }

    /** 点击 SCM 面板中的更改项：打开文件并显示真实 diff。 */
    private void openGitDiff(GitManager.Change change) {
        if (change == null || fs == null || !fs.isLocal()) return;
        final java.io.File root = new java.io.File(fs.rootId());
        final java.io.File f = new java.io.File(root, change.path);
        if (f.isFile()) {
            Entry e = new Entry(f.getAbsolutePath(), f.getName(), false, f.length());
            openEntry(fs, e, -1);
        } else if ("D".equals(change.status)) {
            toast("文件已删除，仅显示差异");
        }
        if (!f.isFile() && change.origPath != null && !change.origPath.isEmpty()) {
            java.io.File old = new java.io.File(root, change.origPath);
            if (old.isFile()) {
                Entry e = new Entry(old.getAbsolutePath(), old.getName(), false, old.length());
                openEntry(fs, e, -1);
            }
        }
        if (!ToolchainManager.isReady(this)) {
            toast("内置 Git 工具链正在准备中…");
            ensureToolchainOnLaunch();
            return;
        }
        final boolean untracked = "U".equals(change.status) || "A".equals(change.status);
        new Thread(() -> {
            final String diff = GitManager.diffFile(MainActivity.this, root, change.path, untracked);
            final String body = (diff == null || diff.trim().isEmpty())
                    ? (change.origPath == null ? "" : GitManager.diffFile(MainActivity.this, root, change.origPath, untracked))
                    : diff;
            runOnUiThread(() -> showGitOutput("差异 · " + change.path + "  [" + change.status + " " + change.detail + "]", body));
        }, "git-diff-open").start();
    }

    // ================================================================ 格式化 / 预览

    /** 编辑: 格式化文档。JSON 使用内置格式化器；C 系语言调用内置 clang-format；其余语言给出提示。 */
    private void formatDocument() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("没有打开的文件");
            return;
        }
        final Tab t = tabs.get(activeTab);
        final String text = editor.getText();
        String lower = t.entry.name.toLowerCase();
        if (lower.endsWith(".json")) {
            try {
                String out = formatJson(text);
                if (out.equals(text)) {
                    toast("JSON 已是规范格式");
                } else {
                    editor.applyExternalContent(out);
                    toast("已格式化 JSON");
                }
            } catch (Exception ex) {
                toast("JSON 格式错误，无法格式化：" + ex.getMessage());
            }
            return;
        }
        final boolean clangFamily = lower.endsWith(".c") || lower.endsWith(".h") || lower.endsWith(".cpp")
                || lower.endsWith(".hpp") || lower.endsWith(".cc") || lower.endsWith(".cxx")
                || lower.endsWith(".java") || lower.endsWith(".js") || lower.endsWith(".mjs")
                || lower.endsWith(".ts") || lower.endsWith(".tsx") || lower.endsWith(".jsx")
                || lower.endsWith(".kt") || lower.endsWith(".kts") || lower.endsWith(".cs")
                || lower.endsWith(".go") || lower.endsWith(".rs") || lower.endsWith(".m")
                || lower.endsWith(".mm");
        if (!clangFamily) {
            // 去除行尾空白并确保末尾换行（安全、无损的通用清理）
            StringBuilder sb = new StringBuilder();
            for (String line : text.split("\n", -1)) {
                sb.append(line.replaceAll("[ \\t]+$", "")).append("\n");
            }
            while (sb.length() > 1 && sb.charAt(sb.length() - 1) == '\n' && sb.charAt(sb.length() - 2) == '\n') {
                sb.setLength(sb.length() - 1);
            }
            String out = sb.toString();
            if (!out.equals(text)) {
                editor.applyExternalContent(out);
                toast("已清理行尾空白（当前语言暂不支持 clang-format）");
            } else {
                toast("当前语言暂不支持自动格式化（支持 JSON 与 C/C++/Java/JS/TS/Go/Rust/Kotlin/C#）");
            }
            return;
        }
        if (!ToolchainManager.isReady(this)) {
            toast("内置 clang-format 正在准备中…");
            ensureToolchainOnLaunch();
            return;
        }
        toast("正在使用内置 clang-format 格式化…");
        final String name = t.entry.name;
        new Thread(() -> {
            String result = null;
            String error = null;
            try {
                java.io.File tmp = new java.io.File(getCacheDir(), "fmt_" + System.currentTimeMillis() + "_" + name.replaceAll("[^A-Za-z0-9._-]", "_"));
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp)) {
                    fos.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                ToolchainManager.CmdResult r = ToolchainManager.runSync(this,
                        "clang-format -i -style='{BasedOnStyle: LLVM, IndentWidth: 4, ColumnLimit: 0}' " + shq(tmp.getAbsolutePath())
                                + " 2>&1; clang-format --version 2>&1 | head -n 1", null, 25);
                if (r.code == 0 && tmp.exists() && tmp.length() > 0) {
                    byte[] buf = new byte[(int) tmp.length()];
                    try (java.io.FileInputStream fis = new java.io.FileInputStream(tmp)) {
                        int off = 0;
                        while (off < buf.length) {
                            int n = fis.read(buf, off, buf.length - off);
                            if (n < 0) break;
                            off += n;
                        }
                    }
                    result = new String(buf, java.nio.charset.StandardCharsets.UTF_8);
                } else {
                    error = r.output == null || r.output.isEmpty() ? ("退出码 " + r.code) : r.output;
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            } catch (Throwable ex) {
                error = ex.toString();
            }
            final String res = result;
            final String err = error;
            runOnUiThread(() -> {
                if (res != null) {
                    if (res.equals(text)) toast("代码已是 clang-format 规范格式");
                    else {
                        editor.applyExternalContent(res);
                        toast("已使用内置 clang-format 格式化");
                    }
                } else {
                    toast("格式化失败：" + (err == null ? "未知错误" : err.trim()));
                }
            });
        }, "clang-format").start();
    }

    /** 轻量 JSON 格式化器（不依赖组织/平台实现，保留对象键顺序与原始数字/字符串）。 */
    private static String formatJson(String src) {
        StringBuilder out = new StringBuilder(src.length() + 64);
        int indent = 0;
        boolean inStr = false, esc = false;
        int n = src.length();
        for (int i = 0; i < n; i++) {
            char c = src.charAt(i);
            if (inStr) {
                out.append(c);
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
                continue;
            }
            switch (c) {
                case '"':
                    inStr = true;
                    out.append(c);
                    break;
                case '{':
                case '[': {
                    int j = i + 1;
                    while (j < n && Character.isWhitespace(src.charAt(j))) j++;
                    if (j < n && ((c == '{' && src.charAt(j) == '}') || (c == '[' && src.charAt(j) == ']'))) {
                        out.append(c).append(src.charAt(j));
                        i = j;
                    } else {
                        out.append(c);
                        indent++;
                        newline(out, indent);
                    }
                    break;
                }
                case '}':
                case ']':
                    indent = Math.max(0, indent - 1);
                    newline(out, indent);
                    out.append(c);
                    break;
                case ',':
                    out.append(',');
                    newline(out, indent);
                    break;
                case ':':
                    out.append(": ");
                    break;
                default:
                    if (Character.isWhitespace(c)) break;
                    out.append(c);
            }
        }
        return out.toString();
    }

    private static void newline(StringBuilder sb, int indent) {
        sb.append('\n');
        for (int i = 0; i < indent * 2; i++) sb.append(' ');
    }

    /** 查看 Markdown / HTML 实时渲染预览。 */
    private void previewCurrent() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("没有打开的文件");
            return;
        }
        Tab t = tabs.get(activeTab);
        String lower = t.entry.name.toLowerCase();
        String text = editor.getText();
        String html;
        if (lower.endsWith(".html") || lower.endsWith(".htm") || "html".equals(t.lang)) {
            String style = "<style>html{color-scheme:dark;background:#1e1e1e;color:#d4d4d4;font-family:-apple-system,sans-serif;"
                    + "padding:12px;}a{color:#4fc1ff;}pre{background:#2d2d2d;padding:10px;border-radius:6px;overflow:auto;}"
                    + "code{font-family:monospace;}img{max-width:100%;}</style>";
            if (text.contains("</head>")) html = text.replace("</head>", style + "</head>");
            else if (text.contains("<html")) html = text.replaceFirst(">", ">" + style);
            else html = "<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>" + style + "</head><body>" + text + "</body></html>";
        } else if (lower.endsWith(".md") || lower.endsWith(".markdown") || "markdown".equals(t.lang)) {
            html = markdownToHtml(text);
        } else {
            toast("预览支持 Markdown（.md/.markdown）与 HTML（.html/.htm）文件");
            return;
        }
        WebView wv = new WebView(this);
        wv.setBackgroundColor(0xFF1E1E1E);
        wv.getSettings().setJavaScriptEnabled(true);
        wv.getSettings().setDomStorageEnabled(true);
        wv.getSettings().setAllowFileAccess(true);
        wv.getSettings().setSupportZoom(true);
        wv.getSettings().setBuiltInZoomControls(true);
        wv.getSettings().setDisplayZoomControls(false);
        wv.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("预览 · " + t.entry.name)
                .setView(wv)
                .setPositiveButton("关闭", null)
                .setNeutralButton("刷新", (d, w) -> previewCurrent())
                .create();
        dlg.show();
        if (dlg.getWindow() != null) {
            WindowManager.LayoutParams lp = dlg.getWindow().getAttributes();
            lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.80f);
            lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.96f);
            dlg.getWindow().setAttributes(lp);
        }
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String mdInline(String s) {
        String h = escapeHtml(s);
        h = h.replaceAll("`([^`]+)`", "<code>$1</code>");
        h = h.replaceAll("\\*\\*([^*]+)\\*\\*", "<strong>$1</strong>");
        h = h.replaceAll("(?<!\\*)\\*([^*]+)\\*(?!\\*)", "<em>$1</em>");
        h = h.replaceAll("!\\[([^\\]]*)\\]\\(([^)]+)\\)", "<img alt=\"$1\" src=\"$2\">");
        h = h.replaceAll("\\[([^\\]]+)\\]\\(([^)]+)\\)", "<a href=\"$2\">$1</a>");
        return h;
    }

    private static String markdownToHtml(String md) {
        StringBuilder body = new StringBuilder();
        String[] lines = md.replace("\r\n", "\n").split("\n", -1);
        boolean inCode = false;
        boolean inList = false;
        boolean inQuote = false;
        String codeLang = "";
        StringBuilder code = new StringBuilder();
        for (String line : lines) {
            if (inCode) {
                if (line.trim().startsWith("```")) {
                    body.append("<pre><code>").append(escapeHtml(code.toString())).append("</code></pre>");
                    code.setLength(0);
                    inCode = false;
                } else {
                    code.append(line).append('\n');
                }
                continue;
            }
            if (line.trim().startsWith("```")) {
                if (inList) { body.append("</ul>"); inList = false; }
                if (inQuote) { body.append("</blockquote>"); inQuote = false; }
                inCode = true;
                codeLang = line.trim().substring(3).trim();
                continue;
            }
            String tr = line.trim();
            if (tr.isEmpty()) {
                if (inList) { body.append("</ul>"); inList = false; }
                if (inQuote) { body.append("</blockquote>"); inQuote = false; }
                continue;
            }
            if (tr.startsWith("```")) continue;
            if (tr.matches("^#{1,6}\\s+.*")) {
                if (inList) { body.append("</ul>"); inList = false; }
                if (inQuote) { body.append("</blockquote>"); inQuote = false; }
                int lvl = 0;
                while (lvl < tr.length() && tr.charAt(lvl) == '#') lvl++;
                body.append("<h").append(lvl).append(">").append(mdInline(tr.substring(lvl).trim())).append("</h").append(lvl).append(">");
            } else if (tr.startsWith("> ")) {
                if (inList) { body.append("</ul>"); inList = false; }
                if (!inQuote) { body.append("<blockquote>"); inQuote = true; }
                body.append("<p>").append(mdInline(tr.substring(2))).append("</p>");
            } else if (tr.startsWith("- ") || tr.startsWith("* ") || tr.startsWith("+ ")) {
                if (inQuote) { body.append("</blockquote>"); inQuote = false; }
                if (!inList) { body.append("<ul>"); inList = true; }
                body.append("<li>").append(mdInline(tr.substring(2))).append("</li>");
            } else if (tr.matches("^-{3,}$") || tr.matches("^\\*{3,}$")) {
                if (inList) { body.append("</ul>"); inList = false; }
                if (inQuote) { body.append("</blockquote>"); inQuote = false; }
                body.append("<hr>");
            } else {
                if (inList) { body.append("</ul>"); inList = false; }
                if (inQuote) { body.append("</blockquote>"); inQuote = false; }
                body.append("<p>").append(mdInline(tr)).append("</p>");
            }
        }
        if (inCode) body.append("<pre><code>").append(escapeHtml(code.toString())).append("</code></pre>");
        if (inList) body.append("</ul>");
        if (inQuote) body.append("</blockquote>");
        return "<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>body{margin:0;padding:14px 16px 28px;background:#1e1e1e;color:#d4d4d4;font-family:-apple-system,'Segoe UI',Roboto,sans-serif;"
                + "font-size:15px;line-height:1.65;}h1,h2,h3,h4{color:#e8e8e8;border-bottom:1px solid #333;padding-bottom:6px;}"
                + "h1{font-size:24px}h2{font-size:20px}h3{font-size:17px}a{color:#4fc1ff;}code{background:#2d2d2d;color:#ce9178;"
                + "padding:1px 5px;border-radius:4px;font-family:monospace;font-size:13px;}pre{background:#252526;border:1px solid #333;"
                + "padding:10px 12px;border-radius:6px;overflow:auto;}pre code{background:none;color:#dcdcdc;padding:0;}"
                + "blockquote{border-left:3px solid #007acc;margin:8px 0;padding:2px 12px;color:#aaaaaa;background:#252526;}"
                + "ul{padding-left:22px;}li{margin:3px 0;}hr{border:none;border-top:1px solid #3c3c3c;margin:14px 0;}"
                + "img{max-width:100%;}p{margin:8px 0;}table{border-collapse:collapse;}td,th{border:1px solid #444;padding:4px 8px;}</style></head><body>"
                + body + "</body></html>";
    }

    private static String shq(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** 在集成终端用内置真实工具链运行任意本地文件（当前文件 / 插件脚本）。 */
    private void runFileWithToolchainInTerminal(File f) {
        if (f == null || !f.isFile()) {
            toast("文件不存在");
            return;
        }
        if (!ToolchainManager.isReady(this)) {
            toast("内置工具链正在准备中，解压完成后可运行…");
            ensureToolchainOnLaunch();
            return;
        }
        String dir = f.getParent() == null ? "/" : f.getParent();
        String cmd = "cd " + shq(dir) + " && " + buildRunCommand(f.getName());
        closeSidebar();
        setPanelVisible(true);
        panel.showTab(TerminalPanelView.TAB_TERMINAL);
        if (fs != null && fs.isLocal()) panel.setCwd(fs.rootId());
        else panel.setCwd(dir);
        panel.runCommand(cmd);
    }

    private void runCurrentFileInTerminal() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("请先打开一个文件");
            return;
        }
        Tab t = tabs.get(activeTab);
        if (!t.fs.isLocal()) {
            toast("集成终端仅支持本地工作区");
            return;
        }
        saveActive(true);
        String path = t.entry.id;
        File f = new File(path);
        String dir = f.getParent() == null ? "/" : f.getParent();
        String name = f.getName();
        String cmd = buildRunCommand(name);
        String root = t.fs.rootId();
        if (!dir.equals(root)) {
            cmd = "cd " + shq(dir) + " && " + cmd;
        }
        closeSidebar();
        setPanelVisible(true);
        panel.showTab(TerminalPanelView.TAB_TERMINAL);
        panel.setCwd(root);
        panel.runCommand(cmd);
    }

    private void saveAs() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("请先打开一个文件");
            return;
        }
        saveCurrentState();
        Tab t = tabs.get(activeTab);
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, t.name);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_SAVE_AS);
        } catch (Exception e) {
            toast("系统没有可用的文件保存器");
        }
    }

    private void closeAllTabs() {
        if (tabs.isEmpty()) return;
        int dirty = 0;
        for (Tab t : tabs) {
            if (t.state != null && t.state.dirty) dirty++;
        }
        final Runnable clearAll = () -> {
            tabs.clear();
            activeTab = -1;
            showWelcome();
            refreshTabs();
            refreshBreadcrumb();
            refreshStatus();
        };
        if (dirty == 0) {
            clearAll.run();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("关闭所有编辑器？")
                .setMessage("有 " + dirty + " 个文件存在未保存的更改。")
                .setPositiveButton("全部保存并关闭", (d, w) -> {
                    saveAll();
                    clearAll.run();
                })
                .setNegativeButton("不保存", (d, w) -> clearAll.run())
                .setNeutralButton("取消", null)
                .show();
    }

    private void showChangelog() {
        String msg = "VS Code PE v5.4.1（插件系统增强版）\n\n"
                + "【v5.4.1 新增：背景图磨砂模糊与液态玻璃支持】\n"
                + "• 新增 ui.backgroundImageBlur（0～30dp）：背景图支持模糊，Android 12+ 直接用系统 RenderEffect 实现磨砂玻璃；\n"
                + "• 配合 ui.modules 半透明模块色（#AARRGGBB）与 @pick 背景图，可做液态玻璃亮色 / 暗色 / 极光 / 樱花等主题插件；\n"
                + "• 配套插件合集提供 30+ 个插件（含自定义背景图、6 款液态玻璃、主题、布局、输入规则、JS / Shell / C++ / Python 插件包）；\n"
                + "• 保留 v5.4.0 全部插件系统能力。\n\n"
                + "【v5.4.0 新增：插件系统专版】\n"
                + "• 任意 ZIP 插件包导入：安全解压到 plugins/<包名>/，支持 plugin.json / manifest.json 或自动识别入口；\n"
                + "• 全语言插件兼容：JS（QuickJS，含 Node 工具链自动切换）/ Shell（插件包内 cd 到包目录）/ C++（内置解释器或 Clang 工具链）/ Python / Java / .vscm；\n"
                + "• 插件中心（屏幕上直接操作）：新建插件（JS / Shell / C++ / 内部 UI 插件 / Python 并立即编辑）、导入 ZIP 或文件、修改任意插件本体；\n"
                + "• 扩展面板顶部新增新建、导入、插件中心按钮，列表标记 ZIP 插件包与包目录；\n"
                + "• 内部插件继续支持自定义背景图（@pick 自动选图 / 透明度 / 压暗 / 填充 / 作用范围）与 10 个模块的尺寸、配色、显隐；\n"
                + "• 修复 / 保留：字体导入、JetBrains Mono 等宽字、快捷符号自定义、补全收藏置顶等全部既有能力。\n\n"
                + "【v5.3.1 内部插件增强】\n"
                + "• 新增 ui.backgroundImage* 背景图字段与 ui.modules 模块尺寸/配色/显隐覆盖（titleBar / activityBar / fileDock / tabBar / breadcrumb / symbolBar / statusBar / sidebar / terminal / editor）。\n\n"
                + "【v5.1.0 新增】\n"
                + "• 全新「全栈工作台」：从学习、编码、Git 到逆向、安全、录音、剪辑、AI 模型与发布平台统一入口；\n"
                + "• 专业工具适配层：内置工具链 / 外部 CLI / 外部应用 / 网页入口统一探测与拉起，不重写专业工具；\n"
                + "• 逆向与安全：内置 APK 逆向工作室 + jadx、apktool、Ghidra、radare2、Frida、IDA Pro 路径/远程适配；\n"
                + "• 录制与剪辑：系统录音机、相机录像、视频库、剪映/CapCut、FFmpeg/FFprobe 与选片分享；\n"
                + "• 模型与发布：AI 模型工作区、OpenAI 兼容端点、B站/抖音/YouTube 创作中心一键直达；\n"
                + "• 标题栏新增「全栈」入口，主菜单新增全栈分类，全栈工作台可一键回到终端/Git/AI/工具链。\n\n"
                + "【v5.0.2（在线版 / 完整离线版 + 多源下载修复）】\n\n"
                + "【v5.0.2 新增与修复】\n"
                + "• 同一版本提供两种安装包：\n"
                + "  1) 在线版：APK 只含应用本体（约 12 MB），首次使用工具链时联网下载（约 1.0 GB）；\n"
                + "  2) 完整离线版：APK 内置完整工具链（约 1.0 GB），首次启动直接解压，无需联网。\n"
                + "• 在线版内置 5 条备用下载源（GitHub Release 直链 + 4 个独立加速镜像），单条失效自动切换下一条；\n"
                + "• 修复 v5.0.1 指向不存在的 GitHub Release 资产导致所有下载源均 404 的问题；\n"
                + "• 工具链探测、失败原因诊断与自定义源保留；完整离线版不会弹出网络下载源设置；\n"
                + "• 修复关于页版本号仍停留在 v5.0.0、在线包体积提示不准确等文案问题；\n"
                + "• 源码包只保留可编译源码，不再夹带历史 APK。\n\n"
                + "【v5.0.1 修复（B 站用户反馈）】\n"
                + "• 内置工具链默认下载源整体失效（旧 aka.doubaocdn.com 短链 404/403）导致首次启动弹「工具链下载失败 HTTP 403」：\n"
                + "  1) 默认源改为 GitHub Release 资产 + ghproxy 国内加速镜像；\n"
                + "  2) 下载前先对每个源做健康检查（HEAD/Range 探测），全部不可用时直接给出逐源诊断和解决办法，不再盲目重试；\n"
                + "  3) 支持在 设置 → 离线工具链 → 「工具链下载源」自定义直连地址；\n"
                + "  4) 失败原因细分：DNS 解析失败 / 连接超时 / TLS 证书错误 / HTTP 403 404 410 429 5xx；\n"
                + "  5) 新源文件大小与旧包不一致时自动清理旧缓存并按新大小分段下载；\n"
                + "  6) 支持手动放置 toolchain_download.pak 到应用 files 目录后点「继续下载」。\n\n"
                + "【v5.0.0（Operit Agent 内部融合版）】\n"
                + "【核心】保留原有全部界面与功能，不重写 UI；内部接入 Operit 级 Agent 内核：\n"
                + "• 同进程同工作区多步 Agent 循环：理解 → 计划 → 调用工具 → 读取结果 → 修正 → 交付\n"
                + "• 工作模式：Ask（只读问答）/ Plan（只出计划）/ Agent（自动规划执行）/ Code（直接改代码），AI 面板顶部「模式」切换\n"
                + "• 流式输出、思考折叠、停止、重试上一轮、步骤记录、Token 统计与预算上限（Agent 菜单可调）\n"
                + "• 长对话自动摘要压缩，不丢关键文件路径与结论\n\n"
                + "【工具与权限】\n"
                + "• 每个工具独立 Allow / Ask / Deny，默认 Ask；执行命令、删除、覆盖、提交等危险操作先弹窗展示完整命令/路径/diff\n"
                + "• 支持本次允许、永久允许、拒绝；工具带超时、取消与异常包装\n"
                + "• 40+ 内置工具：文件读写/精确替换/删除/遍历/搜索/TODO/ZIP、终端、编译运行、Git、web_search/web_fetch、通知/剪贴板/分享/振动/电池/设备信息/打开应用、记忆/技能/计划/子智能体\n\n"
                + "【Agent 能力】\n"
                + "• 记忆：会话/项目/用户三层，可查看编辑删除、导入导出、关键词检索；自动加载 .vscodepe/AGENT.md\n"
                + "• 计划：update_plan 实时任务清单；检查点：改文件前自动快照，一键回滚\n"
                + "• Skills：7 个内置技能（编码/调试/重构/测试/安全审计/APK 分析/项目初始化），支持 SKILL.md、zip、URL 安装与启停\n"
                + "• MCP 客户端：Streamable HTTP / SSE，initialize、tools/list、tools/call、resources/read，MCP 工具自动进入权限审批\n"
                + "• 工具包：.vcp（shell/python/js）注册为 pkg_<name> 工具\n"
                + "• 工作流：JSON 步骤 tool/llm/condition/loop/confirm，变量插值，导入导出，一键运行\n"
                + "• 子智能体：Architect / Coder / Reviewer / Tester / Researcher\n"
                + "• 多模型档案：OpenAI 兼容（流式）/ Anthropic / Gemini，Key 池轮换与档案回退；摘要/视觉模型可单独指定\n"
                + "• 语音输入与 TTS 朗读、图片附件（视觉模型）\n"
                + "• 会话管理：列表、重命名、置顶、归档、搜索、分支、导出 Markdown/JSON\n\n"
                + "【入口】AI 面板顶部新增「模式」与「Agent」按钮；原「设置」保留并新增协议类型。\n"
                + "【签名】与旧版同包名同证书，可直接覆盖安装并保留数据与工作区。";
        new AlertDialog.Builder(this)
                .setTitle("更新日志与公告 · v5.4.1")
                .setMessage(msg)
                .setPositiveButton("确定", null)
                .show();
    }

    private void showShortcutsHelp() {
        String msg = "【文件与导航】\n"
                + "Ctrl+S 保存  ·  Ctrl+Shift+S 另存为  ·  Ctrl+O 打开文件  ·  Ctrl+N 新建文件\n"
                + "Ctrl+W 关闭当前标签  ·  Ctrl+Tab 下一个标签  ·  Ctrl+, 设置\n"
                + "Ctrl+P 快速打开（文件名 / @ 符号 / : 行号）  ·  Ctrl+Shift+P 命令面板（>）\n"
                + "Ctrl+G 跳转到行  ·  Ctrl+B 资源管理器  ·  Ctrl+` 终端面板\n\n"
                + "【编辑】\n"
                + "Ctrl+F 查找  ·  Ctrl+H 替换  ·  Ctrl+Z 撤销  ·  Ctrl+Y 重做  ·  Ctrl+A 全选\n"
                + "Ctrl+C / X / V 复制 / 剪切 / 粘贴  ·  Ctrl+/ 切换行注释  ·  Ctrl+L 选择当前行\n"
                + "Alt+↑ / Alt+↓ 上移 / 下移行  ·  Shift+Alt+↓ 复制行  ·  Ctrl+Shift+K 删除行\n"
                + "Tab / Shift+Tab 增加 / 减少缩进  ·  Ctrl+] / Ctrl+[ 缩进 / 反缩进\n\n"
                + "【触摸操作】\n"
                + "• 左侧活动栏「文件」图标或「文件」栏：停靠式文件列表，可快速切换已打开文件与工作区文件（输入时自动收起）\n"
                + "• 底部快捷符号栏：常用符号、撤销、重做、保存（设置中可关闭）\n"
                + "• 点击行号右侧的 > / v 折叠或展开代码块\n"
                + "• 长按文本选择、复制、剪切、粘贴、全选；面板输出长按可复制全部\n"
                + "• 点击右侧文件排列缩略图或滚动条快速跳转\n"
                + "• 键入 ( [ { \" ' ` 自动配对闭合；在 {|} 之间回车自动展开\n"
                + "• 匹配括号高亮 + 相同单词高亮 + 缩进参考线 + 紧凑模式";
        new AlertDialog.Builder(this)
                .setTitle("键盘快捷键")
                .setMessage(msg)
                .setPositiveButton("确定", null)
                .show();
    }

    // ================================================================ 关于

    private void showAbout() {
        String abis = Build.SUPPORTED_ABIS == null ? "-" : TextUtils.join(", ", Build.SUPPORTED_ABIS);
        final boolean bundled = ToolchainManager.isOfflineEdition(this);
        String tc = ToolchainManager.isReady(this)
                ? "已安装（离线可用）"
                : (bundled ? "已内置于安装包，首次启动解压（约 2.9 GB，无需联网）"
                : "首次启动按需下载（在线版约 12 MB，工具链约 1.0 GB，内置多源自动切换）");
        String msg = "版本：5.4.1（" + (bundled ? "完整离线版" : "在线版") + "，versionCode 29）"
                + "\n引擎：" + NativeCore.version()
                + "\n界面：Java（Android SDK 34，targetSdk 28 以允许执行私有目录工具链）"
                + "\n核心：C++17 · CMake · NDK 27"
                + "\n内置真实工具链：" + tc
                + "\n  · Clang / LLVM 21（C / C++ / clang-format / lld / clang-tidy）"
                + "\n  · OpenJDK 21 + Kotlin 2.5 + Gradle + Maven"
                + "\n  · Python 3 + pip + numpy / pandas / scipy / pillow"
                + "\n  · Node.js + npm + esbuild（TypeScript / TSX）"
                + "\n  · Go · Rust + rust-analyzer · Ruby · PHP · Lua 5.4 + lua-language-server"
                + "\n  · SQLite 3 · Git · Bash · ripgrep · jq · CMake / Make / Ninja / binutils · proot"
                + "\n  · 压缩包约 1 GB，解压后约 3 GB，存于应用私有目录，全程离线"
                + "\n轻量内置运行时：PocketPy（Python）· QuickJS（JavaScript）· 自研 C/C++/Java 解释器（无工具链时仍可使用）"
                + "\n静态分析：C/C++ 内存泄漏 / 空指针 / 重复释放 / 释放后使用（红色波浪线）· Java 空指针 · Python 语法与缩进 · JS 严格相等"
                + "\n插件系统：plugins/ 目录自动识别任意语言脚本与 ZIP 插件包（v5.4.1 插件中心：屏幕上新建 / 导入 ZIP / 修改插件本体；支持 JS / Shell / C++ / Python / Java / .vscm，plugin.json 清单；背景图支持模糊磨砂）"
                + "\n语言包：Go / Rust / Ruby / PHP / C# / Kotlin / Swift / Lua / Dart / R 可选联网下载配置（内置高亮已覆盖，不再强制下载）"
                + "\n新增能力：正则查找替换（捕获组 $1 / ${name}）· 真实 Git 状态/差异/提交/日志 · 多语言真实编译运行"
                + " · 内置工具链自检与重新解压 · JSON 格式化 + clang-format · Markdown / HTML 实时预览"
                + "\nAgent 内核（Operit 融合）：Ask / Plan / Agent / Code 四模式 · 多步工具循环 · 流式输出 · 停止/重试 · Token 统计与预算"
                + "\n  · 工具注册表与权限：每工具 Allow/Ask/Deny，默认 Ask，危险操作展示完整命令/路径/diff，本次/永久允许或拒绝"
                + "\n  · 工具：文件读写/精确替换/删除/信息/TODO 扫描/ZIP 备份 · 终端与编译运行 · Git 状态/diff/提交/日志"
                + "\n  · 联网：web_search / web_fetch（DuckDuckGo，Bing 回退）· 系统：通知/剪贴板/分享/振动/电池/设备信息/打开应用"
                + "\n  · 记忆（会话/项目/用户三层 + AGENT.md 规则）· 计划 update_plan · 检查点一键回滚 · 上下文自动摘要压缩"
                + "\n  · Skills（SKILL.md，7 个内置技能，目录/zip/URL 安装）· MCP（Streamable HTTP/SSE）· 工具包 .vcp"
                + "\n  · 工作流（JSON 编排 tool/llm/condition/loop/confirm）· 子智能体 Architect/Coder/Reviewer/Tester/Researcher"
                + "\n  · 多模型档案（OpenAI 兼容 / Anthropic / Gemini，Key 池与回退）· 会话管理（分支/置顶/归档/搜索/导出）"
                + "\n  · 语音输入（系统识别）· TTS 朗读（长按 AI 回复）· 图片附件（视觉模型）"
                + "\n打包 ABI：arm64-v8a 与 armeabi-v7a 分别打包"
                + "\n设备 ABI：" + abis
                + "\n工作区：" + (fs == null ? "-" : fs.name() + (fs.isLocal() ? "（私有目录）" : "（SAF）"))
                + "\n\n原有功能全部保留：语法高亮 · 代码折叠 · 自动闭合 · 行操作 · 缩进参考线 · 匹配词高亮 · 缩略图 · 查找替换"
                + " · 大纲/面包屑 · 智能补全 · 多标签 · 命令面板/快速打开 · 本地历史 · 源代码管理 · 运行和调试"
                + " · 扩展/插件/语言包 · 集成终端（4 标签）· 键盘快捷键 · SAF 文件夹 · 文件栏 · 符号栏 · 紧凑模式 · 自动保存";
        new AlertDialog.Builder(this)
                .setTitle("关于 VS Code PE")
                .setMessage(msg)
                .setPositiveButton("确定", null)
                .show();
    }

    // ================================================================ 运行 / 插件 / 语言包

    private void refreshPlugins() {
        String root = (fs != null && fs.isLocal()) ? fs.rootId() : null;
        plugins.clear();
        plugins.addAll(PluginManager.scan(this, root));
        refreshLanguagePacks();
        // v5.3.0：内部插件（.vscm）启用状态变化后，立即重算 UI / 输入补丁并应用到编辑器与主界面。
        applyInternalPluginOverlay();
    }

    /** 汇总已启用的内部插件，应用界面覆盖并刷新编辑器中的输入规则 / 字体 / 配色。 */
    private void applyInternalPluginOverlay() {
        pluginOverlay = InternalPluginEngine.build(this, plugins);
        if (editor != null) editor.setPluginOverlay(pluginOverlay);
        applyPluginUiOverlay();
    }

    private boolean symbolBarAllowed() {
        boolean modVisible = true;
        if (pluginOverlay != null && pluginOverlay.moduleHas("symbolBar", "visible")) {
            modVisible = pluginOverlay.moduleBool("symbolBar", "visible", true);
        }
        return prefs != null && prefs.symbolBar() && activeTab >= 0 && modVisible
                && !(pluginOverlay != null && pluginOverlay.uiBool("hideSymbolBar", false));
    }

    // ================================================================ v5.3.1 背景图 / 模块尺寸配色

    private static int alphaColor(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static float bgClamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** 计算模块尺寸（dp）：先取 width/height，再按 min/max 与硬上下限夹取。 */
    private int resolveModuleDp(InternalPluginEngine.Overlay ov, String mod, String sizeKey,
                                String minKey, String maxKey, int baseDp, int hardMin, int hardMax) {
        int v = ov.moduleHas(mod, sizeKey) ? ov.moduleInt(mod, sizeKey, baseDp) : baseDp;
        int lo = hardMin, hi = hardMax;
        if (ov.moduleHas(mod, minKey)) {
            int x = ov.moduleInt(mod, minKey, lo);
            if (x > 0) lo = x;
        }
        if (ov.moduleHas(mod, maxKey)) {
            int x = ov.moduleInt(mod, maxKey, hi);
            if (x > 0) hi = x;
        }
        if (lo > hi) { int t = lo; lo = hi; hi = t; }
        lo = Math.max(hardMin, Math.min(hardMax, lo));
        hi = Math.max(hardMin, Math.min(hardMax, hi));
        return Math.max(lo, Math.min(hi, v));
    }

    /** 模块背景：插件显式 bg 优先；否则 all 背景图作用域下给默认底色加半透明，让背景图透出。 */
    private int moduleBg(InternalPluginEngine.Overlay ov, String mod, int defaultOpaque, boolean allScope) {
        if (ov.moduleHas(mod, "bg")) return ov.moduleColor(mod, "bg", defaultOpaque);
        if (allScope) return alphaColor(defaultOpaque, 0x99);
        return defaultOpaque;
    }

    private void tintTitleBarIcons(int fg) {
        if (titleBarView == null) return;
        for (int i = 0; i < titleBarView.getChildCount(); i++) {
            View ch = titleBarView.getChildAt(i);
            if (ch instanceof ImageView) ((ImageView) ch).setColorFilter(fg);
        }
    }

    private void applyModuleStyles(InternalPluginEngine.Overlay ov, boolean allScope) {
        try {
            // ---------- 标题栏 ----------
            if (titleBarView != null) {
                int h = resolveModuleDp(ov, "titleBar", "height", "minHeight", "maxHeight", 38, 28, 80);
                ViewGroup.LayoutParams lp = titleBarView.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.height != dp(h)) {
                    lp.height = dp(h);
                    titleBarView.setLayoutParams(lp);
                }
                int bg = moduleBg(ov, "titleBar", Theme.BG_TITLEBAR, allScope);
                titleBarView.setBackgroundColor(bg);
                int fg = ov.moduleHas("titleBar", "fg") ? ov.moduleColor("titleBar", "fg", 0xFFCCCCCC) : 0xFFCCCCCC;
                if (titleView != null) titleView.setTextColor(fg);
                tintTitleBarIcons(fg);
                if (ov.moduleHas("titleBar", "visible")) {
                    titleBarView.setVisibility(ov.moduleBool("titleBar", "visible", true) ? View.VISIBLE : View.GONE);
                } else {
                    titleBarView.setVisibility(View.VISIBLE);
                }
            }

            // ---------- 活动栏 ----------
            boolean activityVisible = !ov.uiBool("hideActivityBar", false);
            if (ov.moduleHas("activityBar", "visible")) activityVisible = ov.moduleBool("activityBar", "visible", true);
            if (activityBar != null) {
                int w = resolveModuleDp(ov, "activityBar", "width", "minWidth", "maxWidth", 44, 28, 80);
                ViewGroup.LayoutParams lp = activityBar.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.width != dp(w)) {
                    lp.width = dp(w);
                    activityBar.setLayoutParams(lp);
                }
                int bg = ov.moduleHas("activityBar", "bg") ? ov.moduleColor("activityBar", "bg", 0xFF333333)
                        : (allScope ? alphaColor(0xFF333333, 0x99) : -1);
                int fg = ov.moduleHas("activityBar", "fg") ? ov.moduleColor("activityBar", "fg", 0xFFFFFFFF) : -1;
                activityBar.setPluginStyle(bg, fg);
                activityBar.setVisibility(activityVisible ? View.VISIBLE : View.GONE);
            }

            // ---------- 文件栏 ----------
            if (fileDock != null) {
                int w = resolveModuleDp(ov, "fileDock", "width", "minWidth", "maxWidth", prefs.dockWidth(), 76, 260);
                ViewGroup.LayoutParams lp = fileDock.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.width != dp(w)) {
                    lp.width = dp(w);
                    fileDock.setLayoutParams(lp);
                }
                int bg = ov.moduleHas("fileDock", "bg") ? ov.moduleColor("fileDock", "bg", 0xFF252526)
                        : (allScope ? alphaColor(0xFF252526, 0x99) : -1);
                int headerBg = bg == -1 ? -1 : (Color.alpha(bg) == 0 ? 0x332D2D30 : alphaColor(bg, Math.max(Color.alpha(bg), 200)));
                int fg = ov.moduleHas("fileDock", "fg") ? ov.moduleColor("fileDock", "fg", 0xFFDDDDDD) : -1;
                fileDock.setPluginStyle(bg, headerBg, fg);
                if (ov.moduleHas("fileDock", "visible")) {
                    fileDock.setVisibility(ov.moduleBool("fileDock", "visible", true) ? View.VISIBLE : View.GONE);
                } else {
                    fileDock.setVisibility(prefs.fileDock() ? View.VISIBLE : View.GONE);
                }
            }

            // ---------- 标签栏 ----------
            if (tabStrip != null) {
                int h = resolveModuleDp(ov, "tabBar", "height", "minHeight", "maxHeight", 36, 24, 72);
                ViewGroup.LayoutParams lp = tabStrip.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.height != dp(h)) {
                    lp.height = dp(h);
                    tabStrip.setLayoutParams(lp);
                }
                int bg = ov.moduleHas("tabBar", "bg") ? ov.moduleColor("tabBar", "bg", 0xFF252526)
                        : (allScope ? alphaColor(0xFF252526, 0x99) : -1);
                int fg = ov.moduleHas("tabBar", "fg") ? ov.moduleColor("tabBar", "fg", 0xFFFFFFFF) : -1;
                tabStrip.setPluginStyle(bg, fg);
                if (ov.moduleHas("tabBar", "visible")) {
                    tabStrip.setVisibility(ov.moduleBool("tabBar", "visible", true) ? View.VISIBLE : View.GONE);
                } else {
                    tabStrip.setVisibility(activeTab >= 0 ? View.VISIBLE : View.GONE);
                }
            }

            // ---------- 面包屑 ----------
            if (breadcrumb != null) {
                int h = resolveModuleDp(ov, "breadcrumb", "height", "minHeight", "maxHeight", 22, 16, 48);
                ViewGroup.LayoutParams lp = breadcrumb.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.height != dp(h)) {
                    lp.height = dp(h);
                    breadcrumb.setLayoutParams(lp);
                }
                int bg = ov.moduleHas("breadcrumb", "bg") ? ov.moduleColor("breadcrumb", "bg", Theme.BG_EDITOR)
                        : (allScope ? alphaColor(Theme.BG_EDITOR, 0x99) : Theme.BG_EDITOR);
                breadcrumb.setBackgroundColor(bg);
                int legacyAccent = ov.ui.has("accent") ? ov.uiColor("accent", 0xFF9A9A9A) : 0xFF9A9A9A;
                int fg = ov.moduleHas("breadcrumb", "fg") ? ov.moduleColor("breadcrumb", "fg", legacyAccent) : legacyAccent;
                breadcrumb.setTextColor(fg);
                boolean vis = activeTab >= 0 && !ov.uiBool("hideBreadcrumb", false);
                if (ov.moduleHas("breadcrumb", "visible")) vis = activeTab >= 0 && ov.moduleBool("breadcrumb", "visible", true);
                breadcrumb.setVisibility(vis ? View.VISIBLE : View.GONE);
            }

            // ---------- 符号栏 ----------
            if (symbolBar != null) {
                int h = resolveModuleDp(ov, "symbolBar", "height", "minHeight", "maxHeight", 30, 20, 72);
                ViewGroup.LayoutParams lp = symbolBar.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.height != dp(h)) {
                    lp.height = dp(h);
                    symbolBar.setLayoutParams(lp);
                }
                int bg = ov.moduleHas("symbolBar", "bg") ? ov.moduleColor("symbolBar", "bg", 0xFF252526)
                        : (allScope ? alphaColor(0xFF252526, 0x99) : -1);
                int fg = ov.moduleHas("symbolBar", "fg") ? ov.moduleColor("symbolBar", "fg", 0xFFE0E0E0) : -1;
                symbolBar.setPluginStyle(bg, fg);
                symbolBar.setVisibility(symbolBarAllowed() ? View.VISIBLE : View.GONE);
            }

            // ---------- 状态栏 ----------
            if (statusBarView != null) {
                int h = resolveModuleDp(ov, "statusBar", "height", "minHeight", "maxHeight", 24, 16, 48);
                ViewGroup.LayoutParams lp = statusBarView.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.height != dp(h)) {
                    lp.height = dp(h);
                    statusBarView.setLayoutParams(lp);
                }
                int legacyBg = ov.ui.has("statusBg") ? ov.uiColor("statusBg", Theme.BG_STATUS) : Theme.BG_STATUS;
                int bg = ov.moduleHas("statusBar", "bg") ? ov.moduleColor("statusBar", "bg", legacyBg)
                        : (allScope && !ov.ui.has("statusBg") ? alphaColor(Theme.BG_STATUS, 0x99) : legacyBg);
                statusBarView.setBackgroundColor(bg);
                int legacyAccent = ov.ui.has("accent") ? ov.uiColor("accent", 0xFFCCCCCC) : 0xFFCCCCCC;
                int fg = ov.moduleHas("statusBar", "fg") ? ov.moduleColor("statusBar", "fg", 0xFFFFFFFF) : 0xFFFFFFFF;
                for (int i = 0; i < statusBarView.getChildCount(); i++) {
                    View ch = statusBarView.getChildAt(i);
                    if (ch instanceof TextView) ((TextView) ch).setTextColor(fg);
                }
                if (fullStackGridBtn != null) {
                    fullStackGridBtn.setColorFilter(ov.moduleHas("statusBar", "fg") ? fg : legacyAccent);
                }
                boolean vis = !ov.uiBool("hideStatusBar", false);
                if (ov.moduleHas("statusBar", "visible")) vis = ov.moduleBool("statusBar", "visible", true);
                statusBarView.setVisibility(vis ? View.VISIBLE : View.GONE);
            }

            // ---------- 侧栏 ----------
            if (sidebar != null) {
                int w = resolveModuleDp(ov, "sidebar", "width", "minWidth", "maxWidth", prefs.sidebarWidth(), 180, 460);
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sidebar.getLayoutParams();
                int left = activityVisible ? dp(44) : 0;
                if (lp.width != dp(w) || lp.leftMargin != left) {
                    lp.width = dp(w);
                    lp.leftMargin = left;
                    sidebar.setLayoutParams(lp);
                }
                int bg = ov.moduleHas("sidebar", "bg") ? ov.moduleColor("sidebar", "bg", Theme.BG_SIDEBAR)
                        : (allScope ? alphaColor(Theme.BG_SIDEBAR, 0x99) : -1);
                int fg = ov.moduleHas("sidebar", "fg") ? ov.moduleColor("sidebar", "fg", 0xFFBBBBBB) : -1;
                sidebar.setPluginStyle(bg, fg);
            }

            // ---------- 终端面板 ----------
            if (panel != null) {
                int h = resolveModuleDp(ov, "terminal", "height", "minHeight", "maxHeight", prefs.panelHeight(), 90, 460);
                ViewGroup.LayoutParams lp = panel.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams && lp.height != dp(h)) {
                    lp.height = dp(h);
                    panel.setLayoutParams(lp);
                }
                int bg = ov.moduleHas("terminal", "bg") ? ov.moduleColor("terminal", "bg", 0xFF1E1E1E)
                        : (allScope ? alphaColor(0xFF1E1E1E, 0x99) : -1);
                panel.setPluginStyle(bg);
            }

            // ---------- 编辑区 / 欢迎页背景（editor 模块的 bg/fg 由 CodeEditorView 消费） ----------
            if (welcome != null) {
                int ebg = ov.uiColor("editorBg", -1);
                if (ov.moduleHas("editor", "bg")) ebg = ov.moduleColor("editor", "bg", ebg);
                if (ebg == -1 && customBgView != null && customBgView.getVisibility() == View.VISIBLE) ebg = 0xB31E1E1E;
                welcome.setBackgroundColor(ebg != -1 ? ebg : Theme.BG_EDITOR);
            }
        } catch (Exception ignored) {
        }
    }

    /** 解析并显示内部插件背景图（支持绝对路径、工作区相对路径、@pick / @user）。 */
    private void applyBackgroundImage(InternalPluginEngine.Overlay ov) {
        if (customBgView == null) return;
        String spec = ov.uiString("backgroundImage", "").trim();
        String path = null;
        if ("@pick".equals(spec) || "@user".equals(spec)) {
            path = prefs.backgroundImage();
        } else if (!spec.isEmpty()) {
            if (spec.startsWith("file://")) {
                try { path = Uri.parse(spec).getPath(); } catch (Exception ignored) { path = null; }
            } else {
                File f = new File(spec);
                if (!f.isAbsolute()) f = new File(new File(getFilesDir(), "workspace"), spec);
                path = f.getAbsolutePath();
            }
        }
        if (path == null || path.trim().isEmpty()) {
            hideCustomBackground();
            return;
        }
        File f = new File(path);
        if (!f.isFile() || !f.canRead()) {
            hideCustomBackground();
            return;
        }
        float opacity = bgClamp(ov.uiFloat("backgroundImageOpacity", 0.45f), 0f, 1f);
        if (opacity <= 0.001f) {
            hideCustomBackground();
            return;
        }
        String key = f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
        if (!key.equals(customBgKey) || customBgBitmap == null || customBgBitmap.isRecycled()) {
            if (customBgBitmap != null && !customBgBitmap.isRecycled()) {
                try { customBgBitmap.recycle(); } catch (Exception ignored) {}
            }
            customBgKey = key;
            customBgBitmap = decodeSampledBitmap(f.getAbsolutePath(), 2048);
        }
        if (customBgBitmap == null) {
            hideCustomBackground();
            return;
        }
        customBgView.setImageBitmap(customBgBitmap);
        customBgView.setAlpha(opacity);
        String fit = ov.uiString("backgroundImageFit", "cover");
        ImageView.ScaleType st = ImageView.ScaleType.CENTER_CROP;
        if ("contain".equals(fit)) st = ImageView.ScaleType.FIT_CENTER;
        else if ("stretch".equals(fit)) st = ImageView.ScaleType.FIT_XY;
        else if ("center".equals(fit)) st = ImageView.ScaleType.CENTER;
        customBgView.setScaleType(st);
        float dim = bgClamp(ov.uiFloat("backgroundImageDim", 0f), 0f, 1f);
        if (dim > 0.001f) customBgView.setColorFilter(Color.argb((int) (dim * 255), 0, 0, 0));
        else customBgView.clearColorFilter();
        // v5.4.1：背景图模糊（Android 12+ 支持 RenderEffect），配合半透明模块实现液态玻璃 / 磨砂玻璃
        float blurDp = bgClamp(ov.uiFloat("backgroundImageBlur", 0f), 0f, 30f);
        if (Build.VERSION.SDK_INT >= 31) {
            if (blurDp > 0.01f) {
                float radiusPx = Math.max(1f, dp(Math.round(blurDp)));
                customBgView.setRenderEffect(RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP));
            } else {
                customBgView.setRenderEffect(null);
            }
        }
        customBgView.setVisibility(View.VISIBLE);
    }

    private void hideCustomBackground() {
        if (customBgView != null) {
            customBgView.setVisibility(View.GONE);
            if (Build.VERSION.SDK_INT >= 31) {
                try { customBgView.setRenderEffect(null); } catch (Exception ignored) {}
            }
            customBgView.setImageDrawable(null);
        }
        customBgKey = "";
        if (customBgBitmap != null) {
            if (!customBgBitmap.isRecycled()) {
                try { customBgBitmap.recycle(); } catch (Exception ignored) {}
            }
            customBgBitmap = null;
        }
    }

    private static Bitmap decodeSampledBitmap(String path, int maxSide) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            int w = bounds.outWidth, h = bounds.outHeight;
            int sample = 1;
            if (w > 0 && h > 0) {
                int max = Math.max(w, h);
                while (max / sample > maxSide) sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(path, opts);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 打开系统图片选择器（内部插件 backgroundImage:"@pick" 与设置共用）。 */
    private void pickBackgroundImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_BG_IMAGE);
        } catch (Exception e) {
            toast("系统没有可用的图片选择器");
        }
    }

    /** 把用户选择的图片复制到应用私有 backgrounds/ 目录，并立即刷新背景。 */
    private void importBackgroundFromUri(Uri uri) {
        if (uri == null) return;
        try {
            String display = queryDisplayName(uri);
            String lower = display == null ? "" : display.toLowerCase();
            String ext = ".png";
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) ext = ".jpg";
            else if (lower.endsWith(".webp")) ext = ".webp";
            else if (lower.endsWith(".bmp")) ext = ".bmp";
            else if (lower.endsWith(".gif")) ext = ".gif";
            File dir = new File(getFilesDir(), "backgrounds");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, "bg_" + System.currentTimeMillis() + ext);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream fos = new FileOutputStream(out)) {
                if (in == null) {
                    toast("无法读取图片");
                    return;
                }
                byte[] buf = new byte[16384];
                int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 32 * 1024 * 1024) {
                        toast("图片过大（上限 32 MB）");
                        out.delete();
                        return;
                    }
                    fos.write(buf, 0, n);
                }
            }
            prefs.setBackgroundImage(out.getAbsolutePath());
            refreshPlugins();
            toast("背景图已更新");
        } catch (Exception e) {
            toast("导入背景图失败：" + e.getMessage());
        }
    }

    private void applyPluginUiOverlay() {
        if (pluginOverlay == null) pluginOverlay = new InternalPluginEngine.Overlay();
        JSONObject ui = pluginOverlay.ui;

        // ---------- v5.3.1 背景图（最先算，决定各模块是否透明） ----------
        applyBackgroundImage(pluginOverlay);
        boolean bgActive = customBgView != null && customBgView.getVisibility() == View.VISIBLE;
        String bgScope = pluginOverlay.uiString("backgroundImageScope", "editor");
        boolean allScope = bgActive && "all".equals(bgScope);
        if (columnView != null) columnView.setBackgroundColor(bgActive ? Color.TRANSPARENT : Theme.BG_EDITOR);
        if (splitHost != null) splitHost.setBackgroundColor(bgActive ? Color.TRANSPARENT : Theme.BG_EDITOR);
        if (editorColumnView != null) editorColumnView.setBackgroundColor(Color.TRANSPARENT);
        if (editorFrame != null) editorFrame.setBackgroundColor(Color.TRANSPARENT);

        boolean hideActivity = pluginOverlay.uiBool("hideActivityBar", false);
        if (pluginOverlay.moduleHas("activityBar", "visible")) hideActivity = !pluginOverlay.moduleBool("activityBar", "visible", true);
        int left = hideActivity ? 0 : dp(44);
        try {
            if (scrim != null && scrim.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) scrim.getLayoutParams();
                if (lp.leftMargin != left) { lp.leftMargin = left; scrim.setLayoutParams(lp); }
            }
            if (fullStackPanel != null && fullStackPanel.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) fullStackPanel.getLayoutParams();
                if (lp.leftMargin != left) { lp.leftMargin = left; fullStackPanel.setLayoutParams(lp); }
            }
        } catch (Exception ignored) {
        }

        if (statusBranchView != null) {
            statusBranchView.setText(pluginOverlay.uiString("statusText", "工作区"));
        }

        // ---------- 旧版 ui.symbolBar 覆盖（模块配色 / 高度在 applyModuleStyles 里统一应用） ----------
        if (symbolBar != null) {
            JSONArray syms = ui.optJSONArray("symbolBar");
            if (syms != null) {
                List<String> list = new ArrayList<>();
                for (int i = 0; i < syms.length(); i++) {
                    String x = syms.optString(i, "");
                    if (!x.isEmpty() && list.size() < 60) list.add(x);
                }
                symbolBar.setPluginSymbols(list.isEmpty() ? null : list);
            } else {
                symbolBar.setPluginSymbols(null);
            }
        }

        // ---------- 模块尺寸 / 配色 / 可见性（titleBar/activityBar/fileDock/tabBar/breadcrumb/symbolBar/statusBar/sidebar/terminal/editor） ----------
        applyModuleStyles(pluginOverlay, allScope);

        if (editor != null) editor.invalidate();
    }

    private void refreshLanguagePacks() {
        if (sidebar == null) return;
        sidebar.setPlugins(plugins, LanguagePackManager.installedIds(this).toArray(new String[0]));
    }

    private String readTextFile(String path) {
        try (InputStream in = new java.io.FileInputStream(path);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 512 * 1024) break;
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private void runCurrentFile() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("请先打开一个文件");
            return;
        }
        saveActive(true);
        final Tab t = tabs.get(activeTab);
        final String lang = t.lang;
        if ("shell".equals(lang)) {
            runCurrentFileInTerminal();
            return;
        }
        if (!RuntimeEngine.isBuiltIn(lang)) {
            final String compiler = realCompilerName(lang, t.name);
            if (compiler != null) {
                new AlertDialog.Builder(this)
                        .setTitle(langDisplay(lang) + " · 内置工具链")
                        .setMessage("已内置 " + compiler + "（离线可用）。\n\n"
                                + "是否使用内置真实工具链编译 / 解释并运行当前文件？\n\n"
                                + "提示：工具栏上的「编译」按钮和「运行: 使用内置真实编译器运行当前文件」命令可直接调用；"
                                + "扩展面板仍可按需下载官方 language-configuration.json 语言包。")
                        .setPositiveButton("编译并运行", (d, w) -> compileAndRunCurrent())
                        .setNeutralButton("语言模式", (d, w) -> showLanguagePicker())
                        .setNegativeButton("取消", null)
                        .show();
            } else {
                new AlertDialog.Builder(this)
                        .setTitle("没有可用的编译器")
                        .setMessage("当前语言模式（" + langDisplay(lang) + "）没有内置编译器。\n\n"
                                + "已内置编译器 / 运行时：Clang（C/C++）、OpenJDK + Kotlin、Python 3、Node.js、Go、Rust、Ruby、PHP、Lua、SQLite、Bash；"
                                + "另有离线轻量解释器 PocketPy / QuickJS / mini_c。\n\n"
                                + "仍可在集成终端中按自定义命令运行，或打开语言模式切换语法高亮。")
                        .setPositiveButton("打开终端", (d, w) -> compileAndRunCurrent())
                        .setNeutralButton("语言模式", (d, w) -> showLanguagePicker())
                        .setNegativeButton("关闭", null)
                        .show();
            }
            return;
        }
        final String src = editor.getText();
        setPanelVisible(true);
        panel.logOutput("[运行] " + t.name + "  ·  " + RuntimeEngine.runtimeName(lang));
        RuntimeEngine.runAsync(src, lang, "", r -> {
            StringBuilder sb = new StringBuilder();
            sb.append("[运行] ").append(t.name).append("  (")
                    .append(r.engine.isEmpty() ? RuntimeEngine.runtimeName(lang) : r.engine)
                    .append(", ").append(r.ms).append(" ms)\n");
            if (!r.output.isEmpty()) sb.append(r.output);
            else if (r.ok) sb.append("（程序正常结束，无输出）\n");
            if (!r.ok) {
                sb.append("\n--- 错误 ---\n");
                for (RuntimeEngine.Diag d : r.errors) {
                    sb.append("第 ").append(d.line).append(" 行第 ").append(d.col).append(" 列：").append(d.msg).append("\n");
                }
            }
            panel.logOutput(sb.toString().trim());
            panel.showTab(TerminalPanelView.TAB_OUTPUT);
            if (!r.ok) {
                applyDiagnostics(errorsToJson(r.errors));
                panel.showTab(TerminalPanelView.TAB_PROBLEMS);
                toast("运行失败：" + r.errors.size() + " 个错误（已在编辑器中标记）");
            } else {
                refreshMetaNow();
                toast("运行完成 · " + r.ms + " ms" + (r.output.isEmpty() ? "" : " · 输出 " + r.output.split("\n").length + " 行"));
            }
        });
    }

    private void runPlugin(String path) {
        PluginManager.Plugin p = null;
        for (PluginManager.Plugin x : plugins) {
            if (x.path.equals(path)) { p = x; break; }
        }
        if (p == null) {
            refreshPlugins();
            for (PluginManager.Plugin x : plugins) {
                if (x.path.equals(path)) { p = x; break; }
            }
        }
        if (p == null) {
            toast("插件不存在或已被删除");
            return;
        }
        final PluginManager.Plugin plugin = p;
        // v5.3.0：内部插件（.vscm）点击即启用 / 停用，立即修改界面与输入方式
        if (plugin.internal) {
            boolean now = !prefs.isInternalPluginEnabled(plugin.path);
            prefs.setInternalPluginEnabled(plugin.path, now);
            refreshPlugins();
            toast(now ? "已启用内部插件：" + plugin.name : "已停用内部插件：" + plugin.name);
            // v5.3.1：背景图插件首次启用自动弹出图片选择器
            if (now && "@pick".equals(pluginOverlay.uiString("backgroundImage", "")) && prefs.backgroundImage().isEmpty()) {
                pickBackgroundImage();
            }
            return;
        }
        if ("shell".equals(plugin.lang)) {
            setPanelVisible(true);
            panel.showTab(TerminalPanelView.TAB_TERMINAL);
            panel.logOutput("[插件] " + plugin.name + " · " + plugin.fileName);
            if (plugin.packageDir != null && !plugin.packageDir.isEmpty()) {
                panel.runCommand("cd " + shq(plugin.packageDir) + " && sh " + shq(plugin.path));
            } else {
                panel.runCommand("sh " + shq(plugin.path));
            }
            return;
        }
        if (!RuntimeEngine.isBuiltIn(plugin.lang)) {
            if (hasRealToolchain(plugin.lang)) {
                runFileWithToolchainInTerminal(new File(plugin.path));
                return;
            }
            LanguagePackManager.Pack pack = LanguagePackManager.byId(plugin.lang);
            if (pack != null && !LanguagePackManager.isInstalled(this, pack.id)) {
                LanguagePackManager.promptInstall(this, pack, () -> {
                    refreshLanguagePacks();
                    runPlugin(path);
                });
                return;
            }
            toast("插件语言 " + PluginManager.langDisplay(plugin.lang) + " 暂无内置运行时（可在集成终端自行运行）");
            return;
        }
        final String src = readTextFile(plugin.path);
        if (src == null) {
            toast("无法读取插件文件");
            return;
        }
        // v5.4.0：JS 插件若使用 Node API（require / process / module.exports）且内置工具链已就绪，优先用 Node.js 运行
        if ("javascript".equals(plugin.lang) && ToolchainManager.isReady(this)
                && (src.contains("require(") || src.contains("process.") || src.contains("module.exports"))) {
            runFileWithToolchainInTerminal(new File(plugin.path));
            return;
        }
        final String stdin = activeTab >= 0 ? editor.getText() : "";
        setPanelVisible(true);
        panel.logOutput("[插件] 运行 " + plugin.name + " · " + plugin.fileName
                + " (" + PluginManager.langDisplay(plugin.lang) + ")");
        RuntimeEngine.runAsync(src, plugin.lang, stdin, r -> {
            StringBuilder sb = new StringBuilder();
            sb.append("[插件] ").append(plugin.name).append("  (").append(r.ms).append(" ms)\n");
            if (!r.output.isEmpty()) sb.append(r.output);
            else if (r.ok) sb.append("（插件正常结束，无输出）\n");
            if (!r.ok) {
                for (RuntimeEngine.Diag d : r.errors) {
                    sb.append("第 ").append(d.line).append(" 行：").append(d.msg).append("\n");
                }
            }
            panel.logOutput(sb.toString().trim());
            panel.showTab(TerminalPanelView.TAB_OUTPUT);
            toast(r.ok ? "插件执行完成：" + plugin.name : "插件执行失败：" + plugin.name);
        });
    }

    private void confirmDeletePlugin(final String path) {
        new AlertDialog.Builder(this)
                .setTitle("删除插件？")
                .setMessage("将从插件目录删除：\n" + path + "\n\n删除后无法恢复。")
                .setPositiveButton("删除", (d, w) -> {
                    if (PluginManager.delete(new PluginManager.Plugin() {{ this.path = path; }})) {
                        refreshPlugins();
                        toast("插件已删除");
                    } else {
                        toast("删除失败");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v5.4.0：插件中心（屏幕上创建 / 导入 ZIP / 修改插件本体 / 插件市场）。 */
    private void showPluginCenterDialog() {
        int internalOn = 0, packaged = 0;
        for (PluginManager.Plugin x : plugins) {
            if (x.internal && x.enabled) internalOn++;
            if (x.packaged) packaged++;
        }
        String info = "当前插件：" + plugins.size() + " 个（已启用内部插件 " + internalOn + " 个，插件包 " + packaged + " 个）\n"
                + "插件目录：" + PluginManager.dir(this).getAbsolutePath() + "\n"
                + "支持 ZIP 插件包、.vscm 内部插件以及 .js / .sh / .cpp / .py / .java 等脚本插件。";
        final String[] opts = {
                "新建插件（JavaScript / Shell / C++ / 内部 UI 插件）…",
                "导入插件（ZIP 插件包 / .vscm / .js / .sh / .cpp）…",
                "修改插件本体（打开插件源码编辑）…",
                "管理内部插件启用状态（" + internalOn + " 个已启用）…",
                "插件市场 / 示例插件库…",
                "从网址下载安装插件…",
                "ZIP 插件包格式与运行说明…",
                "内部插件（.vscm）开发说明：改 UI / 改输入方式…",
                "下载语言包…",
                "刷新插件与语言包"
        };
        new AlertDialog.Builder(this)
                .setTitle("插件中心 · v5.4.1")
                .setMessage(info)
                .setItems(opts, (d, which) -> {
                    switch (which) {
                        case 0: showCreatePluginDialog(); break;
                        case 1: pickPluginFile(); break;
                        case 2: showEditPluginPicker(); break;
                        case 3: showInternalPluginToggleDialog(); break;
                        case 4: showPluginMarketDialog(); break;
                        case 5: showInstallPluginFromUrl(); break;
                        case 6: showPluginPackageDocs(); break;
                        case 7: showInternalPluginDocs(); break;
                        case 8: showLanguagePacksDialog(); break;
                        case 9:
                            refreshPlugins();
                            toast("已刷新：" + plugins.size() + " 个插件");
                            break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** v5.4.0：屏幕上直接创建插件并立即打开源码编辑。 */
    private void showCreatePluginDialog() {
        final String[] labels = {
                "JavaScript 插件（.js · QuickJS 内置运行时）",
                "Shell 插件（.sh · /system/bin/sh）",
                "C++ 插件（.cpp · 内置解释器 / Clang 工具链）",
                "内部 UI 插件（.vscm · 改配色 / 背景图 / 模块尺寸 / 输入方式）",
                "Python 插件（.py · PocketPy 内置运行时）"
        };
        final String[] langs = {"javascript", "shell", "cpp", "internal", "python"};
        new AlertDialog.Builder(this)
                .setTitle("新建插件 · 选择类型")
                .setItems(labels, (d, which) -> {
                    final String lang = langs[which];
                    EditText et = dialogEdit("插件名称，例如 我的工具", "我的插件");
                    et.setSingleLine(true);
                    new AlertDialog.Builder(this)
                            .setTitle("新建插件 · 输入名称")
                            .setView(padView(et))
                            .setPositiveButton("创建并编辑", (dd, w) -> {
                                String name = et.getText().toString().trim();
                                if (name.isEmpty()) name = "我的插件";
                                File f = PluginManager.createPlugin(MainActivity.this, name, lang);
                                if (f == null) {
                                    toast("创建失败");
                                    return;
                                }
                                refreshPlugins();
                                toast("已创建插件：" + f.getName() + "，正在打开编辑");
                                closeSidebar();
                                openPluginInEditor(f.getAbsolutePath());
                            })
                            .setNegativeButton("取消", null)
                            .show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v5.4.0：选择要修改本体的插件并打开源码 / manifest / 主入口。 */
    private void showEditPluginPicker() {
        if (plugins.isEmpty()) {
            toast("还没有插件，先在插件中心新建或导入一个");
            return;
        }
        String[] names = new String[plugins.size()];
        for (int i = 0; i < plugins.size(); i++) {
            PluginManager.Plugin p = plugins.get(i);
            names[i] = p.name + " · " + PluginManager.langDisplay(p.lang)
                    + (p.packaged ? " · 插件包" : "") + "\n" + p.fileName;
        }
        new AlertDialog.Builder(this)
                .setTitle("修改插件本体（打开源码）")
                .setItems(names, (d, which) -> {
                    closeSidebar();
                    openPluginInEditor(plugins.get(which).path);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** v5.4.0：ZIP 插件包格式说明。 */
    private void showPluginPackageDocs() {
        String text = "ZIP 插件包（v5.4.1）\n\n"
                + "把任意 JS / Shell / C++ / Python / Java 插件或 .vscm 内部插件打成 .zip，\n"
                + "在插件中心点「导入插件（ZIP 插件包 / 脚本 / .vscm）…」选中即可。\n\n"
                + "【推荐结构】\n"
                + "my-plugin/\n"
                + "  plugin.json        ← 可选清单（没有也能自动识别）\n"
                + "  index.js            ← 主入口（也可 index.sh / main.cpp / index.vscm 等）\n"
                + "  lib/ 或 assets/     ← 附带文件（运行时工作目录会切到插件包目录）\n\n"
                + "【plugin.json 字段】\n"
                + "{\n"
                + "  \"name\": \"插件名称\",\n"
                + "  \"version\": \"1.0.0\",\n"
                + "  \"author\": \"作者\",\n"
                + "  \"description\": \"说明\",\n"
                + "  \"tags\": \"标签1,标签2\",\n"
                + "  \"main\": \"index.js\",\n"
                + "  \"type\": \"script\"   // 可写 script / internal\n"
                + "}\n\n"
                + "【自动识别规则（没有 plugin.json 时）】\n"
                + "1. 依次找 index.js / main.js / plugin.js /\n"
                + "   index.sh / main.sh / plugin.sh /\n"
                + "   index.cpp / main.cpp / plugin.cpp /\n"
                + "   index.vscm / *.vscm，再找任意 .py/.java 等受支持文件；\n"
                + "2. 支持标准入口 main(); / 支持 STDIN_TEXT（当前编辑器内容）用于 JS / Python；\n"
                + "3. Shell 与 C++ 工具链插件运行时工作目录自动切到插件包目录，可直接读包内文件；\n"
                + "4. 如果 plugin.json 本身写成 .vscm 内容（含 \"vscmPlugin\"），直接按内部插件处理。\n\n"
                + "【安全限制】\n"
                + "• ZIP 上传/选择上限 32 MB，解压后上限 48 MB，最多 300 个文件；\n"
                + "• 拒绝 ../ 越界路径与绝对路径，单文件上限 16 MB；\n"
                + "• 同名插件包再次导入会替换旧目录；\n"
                + "• 脚本插件在应用内运行，Shell / 工具链插件沿用应用现有沙盒权限，不会获得额外系统权限。\n\n"
                + "【v5.4.1 液态玻璃提示】\n"
                + "内部插件 .vscm 可设置 ui.backgroundImageBlur（0～30dp，Android 12+ 生效），配合 ui.backgroundImage:\"@pick\" 与 modules 中的 #AARRGGBB 半透明颜色即可实现磨砂 / 液态玻璃界面。";
        TextView msg = tv(text, 12, 0xFFD4D4D4);
        msg.setTypeface(Fonts.bundledMono(this));
        msg.setTextIsSelectable(true);
        msg.setPadding(dp(16), dp(10), dp(16), dp(6));
        ScrollView sv = new ScrollView(this);
        sv.addView(msg, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("ZIP 插件包格式说明")
                .setView(sv)
                .setPositiveButton("导入 ZIP 插件包…", (d, w) -> pickPluginFile())
                .setNegativeButton("关闭", null)
                .create();
        dlg.show();
        if (dlg.getWindow() != null) {
            WindowManager.LayoutParams lp = dlg.getWindow().getAttributes();
            lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
            dlg.getWindow().setAttributes(lp);
        }
    }

    private void showPluginManagerDialog() {
        // 统一入口到插件中心
        showPluginCenterDialog();
    }

    /** 内部插件开发说明 + 一键安装三个示例。 */
    private void showInternalPluginDocs() {
        TextView msg = tv(InternalPluginEngine.docs(), 12, 0xFFD4D4D4);
        msg.setTypeface(Fonts.bundledMono(this));
        msg.setTextIsSelectable(true);
        msg.setPadding(dp(16), dp(10), dp(16), dp(6));
        ScrollView sv = new ScrollView(this);
        sv.addView(msg, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("内部插件开发说明（.vscm）")
                .setView(sv)
                .setPositiveButton("安装 3 个内部插件示例", (d, w) -> installInternalSamples())
                .setNegativeButton("关闭", null)
                .create();
        dlg.show();
        if (dlg.getWindow() != null) {
            WindowManager.LayoutParams lp = dlg.getWindow().getAttributes();
            lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
            dlg.getWindow().setAttributes(lp);
        }
    }

    private void installInternalSamples() {
        String[][] defs = {
                {"minimal_ui.vscm", InternalPluginEngine.sampleMinimal()},
                {"input_rules.vscm", InternalPluginEngine.sampleInput()},
                {"status_symbols.vscm", InternalPluginEngine.sampleStatus()}
        };
        int installed = 0;
        for (String[] d : defs) {
            File f = PluginManager.installText(this, d[0], d[1]);
            if (f != null) {
                prefs.setInternalPluginEnabled(f.getAbsolutePath(), false); // 默认先不全部叠加，由用户在管理里按需启用
                installed++;
            }
        }
        refreshPlugins();
        toast("已安装 " + installed + " 个内部插件示例，可在“管理内部插件”中启用");
    }

    /** 多选启用 / 停用内部插件。 */
    private void showInternalPluginToggleDialog() {
        final List<PluginManager.Plugin> internals = new ArrayList<>();
        for (PluginManager.Plugin x : plugins) if (x.internal) internals.add(x);
        if (internals.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("内部插件")
                    .setMessage("还没有安装内部插件（.vscm）。\n\n可以在插件市场安装“内部插件”示例，或在“内部插件开发说明”中查看写法后导入自己的插件。")
                    .setPositiveButton("打开插件市场", (d, w) -> showPluginMarketDialog())
                    .setNeutralButton("安装 3 个示例", (d, w) -> installInternalSamples())
                    .setNegativeButton("关闭", null)
                    .show();
            return;
        }
        String[] labels = new String[internals.size()];
        final boolean[] checked = new boolean[internals.size()];
        for (int i = 0; i < internals.size(); i++) {
            PluginManager.Plugin x = internals.get(i);
            checked[i] = prefs.isInternalPluginEnabled(x.path);
            labels[i] = (checked[i] ? "● " : "○ ") + x.name + (x.version.isEmpty() ? "" : "  v" + x.version)
                    + "\n" + x.desc;
        }
        new AlertDialog.Builder(this)
                .setTitle("内部插件启用状态（点击勾选）")
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("应用", (d, w) -> {
                    for (int i = 0; i < internals.size(); i++) {
                        prefs.setInternalPluginEnabled(internals.get(i).path, checked[i]);
                    }
                    refreshPlugins();
                    int on = 0;
                    for (boolean b : checked) if (b) on++;
                    toast("已应用：" + on + " 个内部插件生效");
                })
                .setNeutralButton("全部停用", (d, w) -> {
                    for (PluginManager.Plugin x : internals) prefs.setInternalPluginEnabled(x.path, false);
                    refreshPlugins();
                    toast("已停用全部内部插件，界面与输入已恢复");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showPluginMarketDialog() {
        final List<PluginManager.Template> list = PluginManager.templates();
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            PluginManager.Template t = list.get(i);
            names[i] = t.name + "  ·  " + PluginManager.langDisplay(t.lang) + "  ·  " + t.fileName + "\n" + t.desc;
        }
        new AlertDialog.Builder(this)
                .setTitle("插件市场（内置模板 · 点击安装）")
                .setItems(names, (d, which) -> {
                    final PluginManager.Template t = list.get(which);
                    new AlertDialog.Builder(this)
                            .setTitle("安装插件 " + t.name + "？")
                            .setMessage("文件：" + t.fileName + "\n类型：" + PluginManager.langDisplay(t.lang)
                                    + "\n说明：" + t.desc + "\n\n" + ("internal".equals(t.lang)
                                    ? "这是内部插件：安装后立即启用，可直接修改界面配色 / 布局 / 符号栏与输入方式；可在扩展面板点击停用。"
                                    : "将写入应用插件目录，安装后可在扩展面板和命令面板中运行。"))
                            .setPositiveButton("安装", (dd, ww) -> {
                                File f = PluginManager.installTemplate(this, t, true);
                                if (f != null && "internal".equals(t.lang)) {
                                    prefs.setInternalPluginEnabled(f.getAbsolutePath(), true);
                                }
                                refreshPlugins();
                                toast(f == null ? "安装失败" : ("已安装" + ("internal".equals(t.lang) ? "并启用" : "") + "插件：" + t.name));
                            })
                            .setNegativeButton("取消", null)
                            .show();
                })
                .setPositiveButton("从网址下载…", (d, w) -> showInstallPluginFromUrl())
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showInstallPluginFromUrl() {
        EditText et = dialogEdit("插件源码网址（http/https，支持 .py/.js/.sh/.java/.cpp 等）", "");
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this)
                .setTitle("从网址下载插件")
                .setMessage("将联网下载插件源码并保存到插件目录，自动按扩展名或内容识别语言。")
                .setView(padView(et))
                .setPositiveButton("下载并安装", (d, w) -> {
                    String url = et.getText().toString().trim();
                    if (url.isEmpty()) {
                        toast("请输入网址");
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("确认下载？")
                            .setMessage("即将从网络下载：\n" + url + "\n\n下载后自动保存为插件，是否继续？")
                            .setPositiveButton("下载", (dd, ww) -> PluginManager.downloadFromUrl(this, url, (path, error) -> {
                                if (error != null) {
                                    toast("下载失败：" + error);
                                } else {
                                    refreshPlugins();
                                    String fn = new File(path).getName();
                                    toast("插件已安装：" + fn);
                                    new AlertDialog.Builder(this)
                                            .setTitle("插件下载完成")
                                            .setMessage("已安装：" + fn + "\n位置：" + path + "\n\n是否立即运行？")
                                            .setPositiveButton("运行", (ddd, wwww) -> runPlugin(path))
                                            .setNegativeButton("关闭", null)
                                            .show();
                                }
                            }))
                            .setNegativeButton("取消", null)
                            .show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickPluginFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_PLUGIN_FILE);
        } catch (Exception e) {
            toast("系统没有可用的文件选择器");
        }
    }

    private void openPluginInEditor(String path) {
        File f = new File(path);
        File dir = f.getParentFile();
        if (dir == null) return;
        LocalFs lfs = new LocalFs(dir.getAbsolutePath());
        Entry e = new Entry(f.getAbsolutePath(), f.getName(), false, 0);
        closeSidebar();
        openEntry(lfs, e, -1);
    }

    private void showLanguagePacksDialog() {
        final List<LanguagePackManager.Pack> packs = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (LanguagePackManager.Pack p : LanguagePackManager.PACKS) {
            packs.add(p);
            names.add(p.name + (LanguagePackManager.isInstalled(this, p.id) ? "（已安装）" : "（未安装，点击下载）"));
        }
        new AlertDialog.Builder(this)
                .setTitle("语言包")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    final LanguagePackManager.Pack p = packs.get(which);
                    LanguagePackManager.promptInstall(this, p, () -> {
                        refreshLanguagePacks();
                        toast("已安装 " + p.name + " 语言包");
                    });
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showSnippetPicker() {
        if (activeTab < 0) {
            toast("请先打开一个文件");
            return;
        }
        final String[][] snippets = {
                {"Java · 类与 main 方法", "public class Main {\n    public static void main(String[] args) {\n        System.out.println(\"Hello, World!\");\n    }\n}\n"},
                {"C++ · iostream 模板", "#include <iostream>\nusing namespace std;\n\nint main() {\n    cout << \"Hello, World!\" << endl;\n    return 0;\n}\n"},
                {"C · stdio 模板", "#include <stdio.h>\n\nint main() {\n    printf(\"Hello, World!\\n\");\n    return 0;\n}\n"},
                {"Python · 函数与入口", "def main():\n    print(\"Hello, World!\")\n\n\nif __name__ == \"__main__\":\n    main()\n"},
                {"JavaScript · 函数模板", "function main() {\n  console.log(\"Hello, World!\");\n}\n\nmain();\n"},
                {"HTML5 · 页面骨架", "<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n  <meta charset=\"UTF-8\">\n  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n  <title>页面</title>\n</head>\n<body>\n  <h1>Hello</h1>\n</body>\n</html>\n"},
                {"Shell · 脚本头", "#!/system/bin/sh\nset -e\n\necho \"Hello, Shell\"\n"},
                {"JSON · 对象模板", "{\n  \"name\": \"demo\",\n  \"version\": 1,\n  \"items\": []\n}\n"},
                {"for 循环（C/Java/JS）", "for (int i = 0; i < 10; i++) {\n    \n}\n"},
                {"try-catch 模板", "try {\n    \n} catch (Exception e) {\n    e.printStackTrace();\n}\n"}
        };
        String[] names = new String[snippets.length];
        for (int i = 0; i < snippets.length; i++) names[i] = snippets[i][0];
        new AlertDialog.Builder(this)
                .setTitle("插入代码模板（在光标处插入）")
                .setItems(names, (d, which) -> {
                    editor.insertText(snippets[which][1]);
                    editor.focusEditor();
                    toast("已插入：" + snippets[which][0]);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showWorkspaceStats() {
        if (fs == null) {
            toast("未打开工作区");
            return;
        }
        List<Entry> all = new ArrayList<>();
        try {
            collectFiles(fs, fs.rootId(), 0, all, 2000);
        } catch (Exception ignored) {
        }
        int files = 0, dirs = 0;
        long bytes = 0, lines = 0;
        java.util.Map<String, Integer> byExt = new java.util.HashMap<>();
        for (Entry e : all) {
            if (e.dir) {
                dirs++;
                continue;
            }
            files++;
            bytes += Math.max(0, e.size);
            String name = e.name;
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 ? name.substring(dot + 1).toLowerCase() : "无扩展名";
            Integer old = byExt.get(ext);
            byExt.put(ext, old == null ? 1 : old + 1);
            String content = null;
            try {
                content = fs.read(e.id);
            } catch (Exception ignored) {
            }
            if (content != null) {
                int n = 1;
                for (int i = 0; i < content.length(); i++) if (content.charAt(i) == '\n') n++;
                lines += n;
            }
        }
        List<java.util.Map.Entry<String, Integer>> list = new ArrayList<>(byExt.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder sb = new StringBuilder();
        sb.append("工作区：").append(fs.name()).append("\n");
        sb.append("文件：").append(files).append(" 个 · 文件夹：").append(dirs).append(" 个\n");
        sb.append("总大小：").append(bytes).append(" 字节（约 ").append(String.format("%.1f", bytes / 1024.0)).append(" KB）\n");
        sb.append("文本总行数：").append(lines).append(" 行\n\n按类型统计：\n");
        for (int i = 0; i < Math.min(list.size(), 12); i++) {
            sb.append("  .").append(list.get(i).getKey()).append("  × ").append(list.get(i).getValue()).append("\n");
        }
        new AlertDialog.Builder(this)
                .setTitle("工作区统计")
                .setMessage(sb.toString())
                .setPositiveButton("关闭", null)
                .show();
    }

    private void transformSelection(boolean upper) {
        if (activeTab < 0) return;
        if (!editor.hasSelection()) {
            toast("请先选中要转换的文本");
            return;
        }
        int s = editor.getSelStart(), e = editor.getSelEnd();
        String cur = editor.getText().substring(Math.min(s, e), Math.max(s, e));
        String out = upper ? cur.toUpperCase() : cur.toLowerCase();
        if (out.equals(cur)) {
            toast("选中文本没有大小写变化");
            return;
        }
        editor.replaceSelection(out);
        editor.focusEditor();
        toast(upper ? "已转为大写" : "已转为小写");
    }

    private void sortSelectedLines(boolean asc) {
        if (activeTab < 0) return;
        if (!editor.hasSelection()) {
            toast("请先选中要排序的多行文本");
            return;
        }
        int s = Math.min(editor.getSelStart(), editor.getSelEnd());
        int e = Math.max(editor.getSelStart(), editor.getSelEnd());
        String cur = editor.getText().substring(s, e);
        String[] lines = cur.split("\n", -1);
        if (lines.length < 2) {
            toast("至少选中两行才能排序");
            return;
        }
        java.util.Arrays.sort(lines, (a, b) -> asc ? a.compareToIgnoreCase(b) : b.compareToIgnoreCase(a));
        String out = String.join("\n", lines);
        if (out.equals(cur)) {
            toast("选中行已是有序的");
            return;
        }
        editor.replaceRange(s, e, out);
        editor.setSelection(s, s + out.length());
        editor.focusEditor();
        toast((asc ? "已按升序排序 " : "已按降序排序 ") + lines.length + " 行");
    }

    private void dedupeSelectedLines() {
        if (activeTab < 0) return;
        if (!editor.hasSelection()) {
            toast("请先选中要处理的文本");
            return;
        }
        int s = Math.min(editor.getSelStart(), editor.getSelEnd());
        int e = Math.max(editor.getSelStart(), editor.getSelEnd());
        String cur = editor.getText().substring(s, e);
        String[] lines = cur.split("\n", -1);
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        StringBuilder sb = new StringBuilder();
        int removed = 0;
        boolean first = true;
        for (String ln : lines) {
            if (seen.add(ln)) {
                if (!first) sb.append('\n');
                sb.append(ln);
                first = false;
            } else {
                removed++;
            }
        }
        if (removed == 0) {
            toast("选中行中没有重复行");
            return;
        }
        String out = sb.toString();
        editor.replaceRange(s, e, out);
        editor.setSelection(s, s + out.length());
        editor.focusEditor();
        toast("已删除 " + removed + " 行重复内容");
    }

    private void showSelectionStats() {
        if (activeTab < 0) {
            toast("请先打开一个文件");
            return;
        }
        boolean hasSel = editor.hasSelection();
        String txt;
        if (hasSel) {
            int s = Math.min(editor.getSelStart(), editor.getSelEnd());
            int e = Math.max(editor.getSelStart(), editor.getSelEnd());
            txt = editor.getText().substring(s, e);
        } else {
            txt = editor.getText();
        }
        int chars = txt.length();
        int charsNoSpace = 0, words = 0, lines = txt.isEmpty() ? 0 : 1, nonEmptyLines = 0;
        boolean inWord = false;
        int lineHasChar = 0;
        for (int i = 0; i < chars; i++) {
            char ch = txt.charAt(i);
            if (ch == '\n') {
                lines++;
                if (lineHasChar > 0) nonEmptyLines++;
                lineHasChar = 0;
            } else if (!Character.isWhitespace(ch)) {
                lineHasChar++;
            }
            if (!Character.isWhitespace(ch)) charsNoSpace++;
            boolean w = Character.isLetterOrDigit(ch) || ch == '_';
            if (w && !inWord) words++;
            inWord = w;
        }
        if (lineHasChar > 0) nonEmptyLines++;
        int selLines = hasSel ? editor.getSelectionLineCount() : lines;
        StringBuilder sb = new StringBuilder();
        sb.append("范围：").append(hasSel ? "当前选中内容" : "整个文件").append("\n");
        sb.append("字符数：").append(chars).append("（不含空白 ").append(charsNoSpace).append("）\n");
        sb.append("词数：").append(words).append("\n");
        sb.append("行数：").append(lines).append("（非空 ").append(nonEmptyLines).append("，选中 ").append(selLines).append("）\n");
        sb.append("字节数（UTF-8）：").append(txt.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).append("\n");
        new AlertDialog.Builder(this)
                .setTitle("文本统计")
                .setMessage(sb.toString())
                .setPositiveButton("关闭", null)
                .show();
    }

    private void insertBlankLine(boolean above) {
        if (activeTab < 0) return;
        String txt = editor.getText();
        int pos = editor.getCursor();
        if (pos < 0) pos = 0;
        if (pos > txt.length()) pos = txt.length();
        if (above) {
            int at;
            if (pos == 0) {
                at = 0;
            } else if (txt.charAt(pos - 1) == '\n') {
                at = pos;
            } else {
                int ls = txt.lastIndexOf('\n', pos - 1);
                at = ls + 1;
            }
            editor.replaceRange(at, at, "\n");
            editor.setCursor(at + 1, true);
        } else {
            int le = txt.indexOf('\n', pos);
            int at = le < 0 ? txt.length() : le;
            editor.replaceRange(at, at, "\n");
            editor.setCursor(at + 1, true);
        }
        editor.focusEditor();
    }

    private void jumpToEdge(boolean top) {
        if (activeTab < 0) return;
        editor.setCursor(top ? 0 : editor.getText().length(), true);
        editor.focusEditor();
    }

    private void copyActivePath() {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            toast("没有打开的文件");
            return;
        }
        Tab t = tabs.get(activeTab);
        Fs tf = t.fs != null ? t.fs : fs;
        String p = (tf != null && t.entry != null) ? relPath(tf, t.entry) : t.name;
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("vscode-mobile", p));
        toast("已复制路径：" + p);
    }

    private void showRecentFilesDialog() {
        final List<String> recent = prefs.recentFiles();
        if (recent.isEmpty()) {
            toast("暂无最近打开的文件");
            return;
        }
        String[] names = new String[recent.size()];
        for (int i = 0; i < recent.size(); i++) {
            File f = new File(recent.get(i));
            names[i] = f.getName() + "\n" + recent.get(i);
        }
        new AlertDialog.Builder(this)
                .setTitle("最近打开的文件")
                .setItems(names, (d, which) -> openRecent(recent.get(which)))
                .setNeutralButton("清空记录", (d, w) -> {
                    prefs.clearRecent();
                    if (welcome != null) welcome.setRecent(prefs.recentFiles());
                    toast("已清空最近记录");
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
