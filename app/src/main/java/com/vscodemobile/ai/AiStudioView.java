/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.app.Activity
 *  android.app.AlertDialog$Builder
 *  android.content.Context
 *  android.graphics.Typeface
 *  android.graphics.drawable.Drawable
 *  android.graphics.drawable.GradientDrawable
 *  android.os.Handler
 *  android.os.Looper
 *  android.text.SpannableStringBuilder
 *  android.text.TextUtils$TruncateAt
 *  android.text.style.BackgroundColorSpan
 *  android.text.style.ForegroundColorSpan
 *  android.text.style.RelativeSizeSpan
 *  android.text.style.StyleSpan
 *  android.text.style.TypefaceSpan
 *  android.view.View
 *  android.view.ViewGroup$LayoutParams
 *  android.view.inputmethod.InputMethodManager
 *  android.widget.Button
 *  android.widget.EditText
 *  android.widget.LinearLayout
 *  android.widget.LinearLayout$LayoutParams
 *  android.widget.ScrollView
 *  android.widget.TextView
 *  android.widget.Toast
 *  org.json.JSONArray
 *  org.json.JSONObject
 */
package com.vscodemobile.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.view.ViewGroup;
import com.vscodemobile.agent.AgentEngine;
import com.vscodemobile.agent.AgentMode;
import com.vscodemobile.agent.BuiltinTools;
import com.vscodemobile.agent.CheckpointManager;
import com.vscodemobile.agent.LlmClient;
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
import com.vscodemobile.agent.WebTools;
import com.vscodemobile.agent.WorkflowEngine;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.vscodemobile.ai.AiChatClient;
import com.vscodemobile.ai.AiConfig;
import com.vscodemobile.ai.AiMessage;
import com.vscodemobile.ai.AiWorkspace;
import com.vscodemobile.core.Prefs;
import com.vscodemobile.reverse.ReverseUi;
import com.vscodemobile.util.Theme;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

public class AiStudioView
extends LinearLayout {
    private final Activity host;
    private FileChangeListener changeListener;
    private static final int MAX_TOOL_ROUNDS = 12;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService exec;
    private AiConfig config;
    private AiWorkspace workspace;
    private AiChatClient client;
    private final List<AiMessage> messages = new ArrayList<AiMessage>();
    private final Map<String, AiWorkspace.Change> changeByCallId = new HashMap<String, AiWorkspace.Change>();
    private final Map<String, String> resultByCallId = new HashMap<String, String>();
    private volatile AiChatClient.CancelToken cancelToken;
    private volatile boolean busy;
    private String currentFileRel = "";
    private String extraRootLabel = "";
    private String extraRootPath = "";
    private File sessionFile;
    private LinearLayout chatBox;
    private ScrollView chatScroll;
    private EditText input;
    private Button sendBtn;
    private Button changesBtn;
    private TextView headerMeta;
    private TextView wsPathView;
    private View welcomeCard;
    private String mModelLine = "";

    // ===== Operit Agent 融合状态（v5.0.0） =====
    public static final int REQ_VOICE = 7801;
    public static final int REQ_IMAGE = 7802;
    AgentMode agentMode = AgentMode.AGENT;
    ToolRegistry tools;
    PermissionStore perms;
    MemoryStore memory;
    SkillManager skills;
    ModelProfiles profiles;
    SubAgentTools subAgents;
    CheckpointManager checkpoints;
    McpManager mcp;
    ToolPackageManager toolPkgs;
    WorkflowEngine workflows;
    SessionStore sessions;
    Button modeBtn;
    String sessionId = "";
    String pendingImageDataUrl = "";
    private TextToSpeech tts;
    private boolean ttsReady = false;
    int lastPromptTokens = 0, lastCompletionTokens = 0;
    long lastRoundMs = 0;

    public AiStudioView(Activity host, String currentFileRel) {
        super((Context)host);
        this.host = host;
        this.setOrientation(1);
        this.setBackgroundColor(-14803426);
        this.setLayoutParams((ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -1));
        try {
            Theme.setUiScale(new Prefs((Context)host).uiScale());
        }
        catch (Throwable throwable) {
            // empty catch block
        }
        this.exec = Executors.newSingleThreadExecutor();
        this.config = AiConfig.load((Context)host);
        this.workspace = new AiWorkspace(new File(this.config.effectiveWorkspaceRoot((Context)host)));
        this.client = new AiChatClient((Context)host);
        this.sessionFile = new File(host.getFilesDir(), "ai/session.json");
        this.sessionFile.getParentFile().mkdirs();
        this.currentFileRel = currentFileRel == null ? "" : currentFileRel;
        this.initAgent();
        this.addView(this.buildUi(), (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -1));
        this.loadSession();
        this.refreshHeader();
        this.rebuildChat();
        this.updateChangeCount();
    }

    private View buildUi() {
        LinearLayout root = ReverseUi.vertical((Context)this.host);
        root.setBackgroundColor(-14803426);
        LinearLayout bar = ReverseUi.horizontal((Context)this.host);
        bar.setBackgroundColor(-14998996);
        bar.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 6.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 6.0f));
        this.wsPathView = ReverseUi.tv((Context)this.host, "", -6370305, 10.5f, true);
        this.wsPathView.setSingleLine(true);
        this.wsPathView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView((View)this.wsPathView, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(0, -2, 1.0f));
        Button filesBtn = this.smallBtn("\u6587\u4ef6");
        filesBtn.setOnClickListener(v -> this.showWorkspaceFiles());
        Button switchBtn = this.smallBtn("\u5207\u6362");
        switchBtn.setOnClickListener(v -> this.showWorkspaceSwitcher());
        Button setBtn = this.smallBtn("\u8bbe\u7f6e");
        setBtn.setOnClickListener(v -> this.showSettings());
        bar.addView((View)filesBtn);
        bar.addView(this.filesBtnGap());
        bar.addView((View)switchBtn);
        bar.addView(this.filesBtnGap());
        bar.addView((View)setBtn);
        this.modeBtn = this.smallBtn("模式 " + this.agentMode.label);
        this.modeBtn.setOnClickListener(v -> AgentPanels.showModePicker(this));
        bar.addView((View)this.modeBtn);
        bar.addView(this.filesBtnGap());
        Button agentBtn = this.smallBtn("Agent");
        agentBtn.setOnClickListener(v -> AgentPanels.showAgentMenu(this));
        bar.addView((View)agentBtn);
        root.addView((View)bar);
        this.chatScroll = new ScrollView((Context)this.host);
        this.chatScroll.setFillViewport(true);
        this.chatScroll.setBackgroundColor(-14803426);
        this.chatBox = ReverseUi.vertical((Context)this.host);
        this.chatBox.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 12.0f));
        this.chatScroll.addView((View)this.chatBox, new ViewGroup.LayoutParams(-1, -2));
        root.addView((View)this.chatScroll, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, 0, 1.0f));
        LinearLayout quick = ReverseUi.horizontal((Context)this.host);
        quick.setBackgroundColor(-14998996);
        quick.setPadding(Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 4.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 4.0f));
        this.changesBtn = this.smallBtn("\u4fee\u6539 0");
        this.changesBtn.setOnClickListener(v -> this.showChanges());
        Button undoBtn = this.smallBtn("\u64a4\u9500\u6700\u8fd1");
        undoBtn.setOnClickListener(v -> this.undoLast());
        Button revertBtn = this.smallBtn("\u5168\u90e8\u8fd8\u539f");
        revertBtn.setOnClickListener(v -> this.confirmRevertAll());
        Button clearBtn = this.smallBtn("\u6e05\u7a7a\u5bf9\u8bdd");
        clearBtn.setOnClickListener(v -> this.confirmClear());
        quick.addView((View)this.changesBtn);
        quick.addView(this.filesBtnGap());
        quick.addView((View)undoBtn);
        quick.addView(this.filesBtnGap());
        quick.addView((View)revertBtn);
        quick.addView(this.filesBtnGap());
        quick.addView((View)clearBtn);
        root.addView((View)quick);
        HorizontalScrollView quickPrompts = new HorizontalScrollView((Context)this.host);
        quickPrompts.setHorizontalScrollBarEnabled(false);
        quickPrompts.setBackgroundColor(-14998996);
        LinearLayout qpRow = ReverseUi.horizontal((Context)this.host);
        qpRow.setPadding(Theme.dp((Context)this.host, 8.0f), 0, Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 6.0f));
        String[][] actions = new String[][]{
            {"解释当前文件", "请阅读当前打开的文件，用简洁的中文解释它的作用、关键结构和执行流程，不要修改任何文件。"},
            {"检查并修复", "请阅读当前打开的文件，查找可能的 Bug、空指针、资源泄漏和边界问题；确认后直接用 replace_in_file 修复，并说明改了什么。"},
            {"补全注释", "请阅读当前打开的文件，为关键的类、函数和复杂逻辑补充简洁的中文注释，只做必要修改，不要改变原有逻辑。"},
            {"生成 README", "请先 list_files 了解当前工作区，然后生成或更新 README.md，说明项目用途、目录结构、运行方式和注意事项。"}
        };
        for (String[] act : actions) {
            final String prompt = act[1];
            Button chip = this.smallBtn(act[0]);
            chip.setOnClickListener(v -> this.sendQuickPrompt(prompt));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.rightMargin = Theme.dp((Context)this.host, 6.0f);
            qpRow.addView((View)chip, (ViewGroup.LayoutParams)clp);
        }
        quickPrompts.addView((View)qpRow, new FrameLayout.LayoutParams(-2, -2));
        root.addView((View)quickPrompts, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(-1, -2));
        LinearLayout inputBar = ReverseUi.horizontal((Context)this.host);
        inputBar.setBackgroundColor(-14342874);
        inputBar.setPadding(Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 6.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 6.0f));
        this.input = new EditText((Context)this.host);
        this.input.setHint((CharSequence)"\u8ba9 AI \u4fee\u6539\u5de5\u4f5c\u533a\u4ee3\u7801\uff0c\u4f8b\u5982\uff1a\u7ed9 index.html \u589e\u52a0\u6df1\u8272\u6a21\u5f0f\u5207\u6362");
        this.input.setHintTextColor(-8551024);
        this.input.setTextColor(-1643021);
        this.input.setTextSize(13.0f);
        this.input.setBackgroundColor(-15920873);
        this.input.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 8.0f));
        this.input.setInputType(147457);
        this.input.setMinLines(1);
        this.input.setMaxLines(4);
        this.input.setSingleLine(false);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -2, 1.0f);
        ilp.rightMargin = Theme.dp((Context)this.host, 6.0f);
        inputBar.addView((View)this.input, (ViewGroup.LayoutParams)ilp);
        this.sendBtn = ReverseUi.btn((Context)this.host, "\u53d1\u9001", true);
        this.sendBtn.setOnClickListener(v -> this.onSendClicked());
        inputBar.addView((View)this.sendBtn);
        root.addView((View)inputBar);
        return root;
    }

    private Button smallBtn(String text) {
        Button b = ReverseUi.btn((Context)this.host, text, false);
        b.setTextSize(11.0f);
        b.setPadding(Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 5.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 5.0f));
        return b;
    }

    private View filesBtnGap() {
        return ReverseUi.gap((Context)this.host, 6);
    }

    private void refreshHeader() {
        String extra;
        this.headerMeta = null;
        this.wsPathView.setText((CharSequence)("\u5de5\u4f5c\u533a " + this.workspace.rootPath()));
        String string = extra = this.currentFileRel == null || this.currentFileRel.isEmpty() ? "" : " \u00b7 \u5f53\u524d\u6587\u4ef6 " + this.currentFileRel;
        if (this.config == null) {
            return;
        }
        String ep = AiConfig.normalizeEndpoint(this.config.endpoint);
        try {
            URL u = new URL(ep);
            String host = u.getHost();
            this.mModelLine = "\u6a21\u578b " + this.config.model + " \u00b7 " + host + extra + " \u00b7 \u6a21\u5f0f " + (this.agentMode == null ? "Agent" : this.agentMode.label);
        }
        catch (Exception e) {
            this.mModelLine = "\u6a21\u578b " + this.config.model + extra;
        }
    }

    public void setFileChangeListener(FileChangeListener l) {
        this.changeListener = l;
    }

    private void notifyFileChanged(String relPath) {
        FileChangeListener l = this.changeListener;
        if (l != null && relPath != null && !relPath.isEmpty()) {
            try {
                l.onWorkspaceFileChanged(relPath);
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
    }

    public String currentWorkspacePath() {
        return this.workspace == null ? "" : this.workspace.rootPath();
    }

    public void setCurrentFileRel(String rel) {
        this.currentFileRel = rel == null ? "" : rel;
        this.refreshHeader();
    }

    public void bindWorkspace(File dir) {
        if (dir == null) {
            return;
        }
        try {
            File canon = dir.getCanonicalFile();
            if (!canon.exists()) {
                canon.mkdirs();
            }
            if (!canon.isDirectory()) {
                return;
            }
            if (this.workspace != null && this.workspace.rootPath().equals(canon.getAbsolutePath())) {
                this.refreshHeader();
                return;
            }
            if (this.busy) {
                return;
            }
            this.workspace = new AiWorkspace(canon);
            this.refreshHeader();
            this.updateChangeCount();
            if (this.messages.isEmpty()) {
                this.rebuildChat();
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    public void setProjectWorkspace(String label, String path) {
        this.extraRootLabel = label == null ? "" : label;
        this.extraRootPath = path == null ? "" : path;
    }

    public boolean isBusy() {
        return this.busy;
    }

    private void showWorkspaceSwitcher() {
        if (this.busy) {
            this.toast("AI \u6b63\u5728\u6267\u884c\uff0c\u8bf7\u5148\u505c\u6b62");
            return;
        }
        ArrayList<String[]> opts = new ArrayList<String[]>();
        String def = new File(this.host.getFilesDir(), "workspace").getAbsolutePath();
        opts.add(new String[]{"\u9ed8\u8ba4\u4ee3\u7801\u5de5\u4f5c\u533a", def, "1"});
        if (!this.extraRootPath.isEmpty() && new File(this.extraRootPath).isDirectory()) {
            opts.add(new String[]{"\u5f53\u524d APK \u9879\u76ee\uff1a" + this.extraRootLabel, this.extraRootPath, "0"});
        }
        opts.add(new String[]{"\u624b\u52a8\u8f93\u5165\u76ee\u5f55\u2026", "", "0"});
        CharSequence[] names = new String[opts.size()];
        for (int i = 0; i < opts.size(); ++i) {
            names[i] = ((String[])opts.get(i))[0] + "\n" + (((String[])opts.get(i))[1].isEmpty() ? "" : ((String[])opts.get(i))[1]);
        }
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)"\u5207\u6362 AI \u5de5\u4f5c\u533a").setItems(names, (d, which) -> {
            String[] pick = (String[])opts.get(which);
            if (pick[1].isEmpty()) {
                this.promptManualWorkspace();
            } else {
                this.applyWorkspace(new File(pick[1]), "1".equals(pick[2]));
            }
        }).setNegativeButton((CharSequence)"\u53d6\u6d88", null).show();
    }

    private void promptManualWorkspace() {
        EditText et = new EditText((Context)this.host);
        et.setText((CharSequence)this.workspace.rootPath());
        et.setTextSize(12.5f);
        et.setTextColor(-1643021);
        et.setBackgroundColor(-15920873);
        et.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 8.0f));
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)"\u8f93\u5165\u5de5\u4f5c\u533a\u6839\u76ee\u5f55\uff08\u7edd\u5bf9\u8def\u5f84\u6216 files \u4e0b\u76f8\u5bf9\u8def\u5f84\uff09").setView((View)et).setPositiveButton((CharSequence)"\u5207\u6362", (d, w) -> {
            String p = et.getText().toString().trim();
            if (p.isEmpty()) {
                return;
            }
            File f = p.startsWith("/") ? new File(p) : new File(this.host.getFilesDir(), p);
            this.applyWorkspace(f, f.getAbsolutePath().equals(this.defPath()));
        }).setNegativeButton((CharSequence)"\u53d6\u6d88", null).show();
    }

    private String defPath() {
        return new File(this.host.getFilesDir(), "workspace").getAbsolutePath();
    }

    private void applyWorkspace(File dir, boolean isDefault) {
        if (!dir.exists()) {
            dir.mkdirs();
        }
        if (!dir.isDirectory()) {
            this.toast("\u4e0d\u662f\u6709\u6548\u76ee\u5f55\uff1a" + dir.getAbsolutePath());
            return;
        }
        this.config.workspaceRoot = isDefault ? "" : dir.getAbsolutePath();
        this.config.save((Context)this.host);
        this.workspace = new AiWorkspace(dir);
        this.refreshHeader();
        this.updateChangeCount();
        if (this.messages.isEmpty()) {
            this.rebuildChat();
        }
        this.toast("\u5de5\u4f5c\u533a\u5df2\u5207\u6362\uff1a" + dir.getAbsolutePath());
    }

    private View makeWelcomeCard() {
        String[] examples;
        LinearLayout card = this.cardView(-15327704, -13813174);
        card.addView((View)ReverseUi.tv((Context)this.host, "AI \u534f\u540c\u5de5\u4f5c\u5ba4", -1643021, 15.0f, false));
        ((TextView)card.getChildAt(card.getChildCount() - 1)).setTypeface(Typeface.DEFAULT_BOLD);
        TextView desc = ReverseUi.tv((Context)this.host, "AI \u53ef\u4ee5\u76f4\u63a5\u8bfb\u5199\u5f53\u524d\u5de5\u4f5c\u533a\u91cc\u7684\u4ee3\u7801\uff1a\u5148\u8bfb\u6587\u4ef6\u3001\u518d\u6539\u4ee3\u7801\uff0c\u6bcf\u6b21\u4fee\u6539\u90fd\u4f1a\u5728\u5bf9\u8bdd\u91cc\u5b9e\u65f6\u663e\u793a diff\uff0c\u5e76\u652f\u6301\u4e00\u952e\u64a4\u9500\u3002\n\n\u5de5\u4f5c\u65b9\u5f0f\uff1a\u8c03\u7528\u4f60\u914d\u7f6e\u7684\u4efb\u610f OpenAI \u517c\u5bb9\u6a21\u578b\u7aef\u70b9\uff08OpenAI / DeepSeek / \u901a\u4e49 / OpenRouter / Ollama \u7b49\uff09\uff0c\u7531\u6a21\u578b\u901a\u8fc7\u5de5\u5177\u8c03\u7528\u64cd\u4f5c\u5de5\u4f5c\u533a\uff1b\u5168\u90e8\u6539\u52a8\u90fd\u5728\u672c\u673a\u5b8c\u6210\uff0c\u4e0d\u4e0a\u4f20\u5176\u4ed6\u5185\u5bb9\u3002", -6641740, 12.0f, false);
        desc.setLineSpacing(0.0f, 1.45f);
        desc.setPadding(0, Theme.dp((Context)this.host, 6.0f), 0, Theme.dp((Context)this.host, 8.0f));
        card.addView((View)desc);
        TextView cfg = ReverseUi.tv((Context)this.host, this.mModelLine, -8797953, 11.0f, true);
        cfg.setPadding(0, 0, 0, Theme.dp((Context)this.host, 8.0f));
        card.addView((View)cfg);
        if (!this.config.isConfigured() || this.config.apiKey == null || this.config.apiKey.trim().isEmpty()) {
            TextView warn = ReverseUi.tv((Context)this.host, "\u5c1a\u672a\u586b\u5199 API Key\uff1a\u5982\u679c\u4f7f\u7528\u4e91\u7aef\u6a21\u578b\u8bf7\u5148\u5728\u300c\u8bbe\u7f6e\u300d\u91cc\u586b\u5199\uff1b\u672c\u5730 Ollama \u53ef\u7559\u7a7a\u3002", -1854655, 11.0f, false);
            warn.setPadding(0, 0, 0, Theme.dp((Context)this.host, 6.0f));
            card.addView((View)warn);
        }
        LinearLayout row = ReverseUi.horizontal((Context)this.host);
        Button setBtn = ReverseUi.btn((Context)this.host, "\u914d\u7f6e\u6a21\u578b", true);
        setBtn.setOnClickListener(v -> this.showSettings());
        Button fileBtn = ReverseUi.btn((Context)this.host, "\u67e5\u770b\u5de5\u4f5c\u533a\u6587\u4ef6", false);
        fileBtn.setOnClickListener(v -> this.showWorkspaceFiles());
        row.addView((View)setBtn);
        row.addView(ReverseUi.gap((Context)this.host, 8));
        row.addView((View)fileBtn);
        card.addView((View)row);
        TextView chipsTitle = ReverseUi.tv((Context)this.host, "\u8bd5\u8bd5\u8fd9\u4e9b\u6307\u4ee4", -7629666, 11.0f, false);
        chipsTitle.setPadding(0, Theme.dp((Context)this.host, 12.0f), 0, Theme.dp((Context)this.host, 4.0f));
        card.addView((View)chipsTitle);
        for (String ex : examples = new String[]{"\u5148\u5217\u51fa\u5de5\u4f5c\u533a\u6587\u4ef6\uff0c\u8bfb\u4e00\u4e0b\u4e3b\u8981\u6587\u4ef6\uff0c\u544a\u8bc9\u6211\u8fd9\u4e2a\u9879\u76ee\u80fd\u505a\u4ec0\u4e48", "\u68c0\u67e5\u5de5\u4f5c\u533a\u91cc\u7684\u4ee3\u7801\u6709\u6ca1\u6709\u660e\u663e bug\uff0c\u76f4\u63a5\u4fee\u6539\u5e76\u8bf4\u660e\u539f\u56e0", "\u7ed9\u73b0\u6709\u7f51\u9875\u52a0\u4e00\u4e2a\u6df1\u8272\u6a21\u5f0f\u5207\u6362\u6309\u94ae\uff0c\u4fdd\u6301\u539f\u6709\u98ce\u683c", "\u5728\u5de5\u4f5c\u533a\u521b\u5efa\u4e00\u4e2a index.html\uff0c\u505a\u4e00\u4e2a\u7b80\u6d01\u7684\u5f85\u529e\u4e8b\u9879\u5de5\u5177"}) {
            TextView chip = ReverseUi.tv((Context)this.host, "\u203a " + ex, -10967297, 12.0f, false);
            chip.setPadding(Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 8.0f));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(-15920873);
            bg.setStroke(Math.max(1, Theme.dp((Context)this.host, 1.0f)), -14272694);
            bg.setCornerRadius(Theme.dpf((Context)this.host, 6.0f));
            chip.setBackground((Drawable)bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Theme.dp((Context)this.host, 5.0f);
            chip.setOnClickListener(v -> {
                this.input.setText((CharSequence)ex);
                this.input.setSelection(this.input.getText().length());
                this.input.requestFocus();
            });
            card.addView((View)chip, (ViewGroup.LayoutParams)lp);
        }
        return card;
    }

    private LinearLayout cardView(int color, int stroke) {
        LinearLayout l = ReverseUi.vertical((Context)this.host);
        l.setPadding(Theme.dp((Context)this.host, 11.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 11.0f), Theme.dp((Context)this.host, 10.0f));
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setStroke(Math.max(1, Theme.dp((Context)this.host, 1.0f)), stroke);
        g.setCornerRadius(Theme.dpf((Context)this.host, 8.0f));
        l.setBackground((Drawable)g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Theme.dp((Context)this.host, 8.0f);
        l.setLayoutParams((ViewGroup.LayoutParams)lp);
        return l;
    }

    private void rebuildChat() {
        this.chatBox.removeAllViews();
        this.welcomeCard = this.makeWelcomeCard();
        this.chatBox.addView(this.welcomeCard);
        for (AiMessage m : this.messages) {
            if ("user".equals(m.role)) {
                this.addUserView(m.content, false);
                continue;
            }
            if ("assistant".equals(m.role)) {
                if (m.content != null && !m.content.isEmpty() || m.reasoning != null && !m.reasoning.isEmpty()) {
                    AssistantHolder h = this.addAssistantView(false, false);
                    h.setFinal(m);
                    continue;
                }
                if (m.toolCalls == null || m.toolCalls.isEmpty()) continue;
                continue;
            }
            if (!"tool".equals(m.role)) continue;
            AiWorkspace.Change c = this.changeByCallId.get(m.toolCallId);
            this.addToolRow(m.name, "", m.content, c, false);
        }
        this.updateWelcomeVisibility();
        this.scrollBottom();
    }

    private void updateWelcomeVisibility() {
        if (this.welcomeCard != null) {
            this.welcomeCard.setVisibility(this.messages.isEmpty() ? 0 : 8);
        }
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager)this.host.getSystemService("input_method");
            if (imm != null) {
                imm.hideSoftInputFromWindow(this.input.getWindowToken(), 0);
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private void scrollBottom() {
        this.chatScroll.post(() -> this.chatScroll.fullScroll(130));
    }

    private void addUserView(String text, boolean scroll) {
        LinearLayout card = this.cardView(-14800326, -13746089);
        TextView role = ReverseUi.tv((Context)this.host, "\u4f60", -8797953, 10.5f, false);
        role.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView((View)role);
        TextView tv = ReverseUi.tv((Context)this.host, text == null ? "" : text, -1643021, 13.5f, false);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(0.0f, 1.45f);
        tv.setPadding(0, Theme.dp((Context)this.host, 4.0f), 0, 0);
        card.addView((View)tv);
        this.chatBox.addView((View)card);
        if (scroll) {
            this.scrollBottom();
        }
    }

    private AssistantHolder addAssistantView(boolean streaming, boolean scroll) {
        AssistantHolder h = new AssistantHolder();
        h.card = this.cardView(-15328478, -13814981);
        LinearLayout top = ReverseUi.horizontal((Context)this.host);
        TextView role = ReverseUi.tv((Context)this.host, "AI \u52a9\u624b", -8460409, 10.5f, false);
        role.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView((View)role);
        h.state = ReverseUi.tv((Context)this.host, streaming ? "\u6b63\u5728\u601d\u8003\u2026" : "AI", -7629666, 10.5f, false);
        h.state.setPadding(Theme.dp((Context)this.host, 8.0f), 0, 0, 0);
        top.addView((View)h.state);
        h.card.addView((View)top);
        h.reasonView = ReverseUi.tv((Context)this.host, "", -8551024, 11.5f, false);
        h.reasonView.setLineSpacing(0.0f, 1.4f);
        h.reasonView.setPadding(Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 6.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 6.0f));
        GradientDrawable rbg = new GradientDrawable();
        rbg.setColor(-15920873);
        rbg.setCornerRadius(Theme.dpf((Context)this.host, 5.0f));
        h.reasonView.setBackground((Drawable)rbg);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Theme.dp((Context)this.host, 6.0f);
        h.reasonView.setVisibility(8);
        h.reasonView.setOnClickListener(v -> {
            if (h.reasoning.length() == 0) {
                return;
            }
            h.collapsedReason = !h.collapsedReason;
            h.update();
        });
        h.card.addView((View)h.reasonView, (ViewGroup.LayoutParams)rlp);
        h.contentView = ReverseUi.tv((Context)this.host, "", -1643021, 13.5f, false);
        h.contentView.setLineSpacing(0.0f, 1.5f);
        h.contentView.setTextIsSelectable(true);
        h.contentView.setPadding(0, Theme.dp((Context)this.host, 6.0f), 0, Theme.dp((Context)this.host, 2.0f));
        h.contentView.setVisibility(8);
        h.contentView.setOnLongClickListener(v -> {
            if (h.content.length() > 0) this.speakText(h.content.toString());
            return true;
        });
        h.card.addView((View)h.contentView);
        this.chatBox.addView((View)h.card);
        if (scroll) {
            this.scrollBottom();
        }
        return h;
    }

    private void addErrorView(String text) {
        LinearLayout card = this.cardView(-14018793, -10738138);
        TextView title = ReverseUi.tv((Context)this.host, "\u8bf7\u6c42\u5931\u8d25", -33934, 11.0f, false);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView((View)title);
        TextView tv = ReverseUi.tv((Context)this.host, text, -19287, 12.5f, false);
        tv.setLineSpacing(0.0f, 1.4f);
        tv.setTextIsSelectable(true);
        tv.setPadding(0, Theme.dp((Context)this.host, 4.0f), 0, 0);
        card.addView((View)tv);
        this.chatBox.addView((View)card);
        this.scrollBottom();
    }

    private void addSystemNote(String text) {
        TextView tv = ReverseUi.tv((Context)this.host, text, -7629666, 11.0f, false);
        tv.setGravity(17);
        tv.setPadding(0, Theme.dp((Context)this.host, 4.0f), 0, Theme.dp((Context)this.host, 8.0f));
        this.chatBox.addView((View)tv);
        this.scrollBottom();
    }

    private void addToolRow(String name, String argsJson, String result, AiWorkspace.Change change, boolean scroll) {
        boolean error;
        String n = name == null ? "" : name;
        boolean modify = n.equals("write_file") || n.equals("replace_in_file");
        boolean bl = error = result != null && result.startsWith("\u9519\u8bef");
        LinearLayout card = this.cardView(-15591134, error ? -10738138 : (modify ? -14730708 : -14536638));
        String title = n.equals("write_file") ? "\u5199\u5165\u6587\u4ef6" : (n.equals("replace_in_file") ? "\u66ff\u6362\u4ee3\u7801" : (n.equals("read_file") ? "\u8bfb\u53d6\u6587\u4ef6" : (n.equals("list_files") ? "\u67e5\u770b\u76ee\u5f55" : (n.equals("search_code") ? "\u641c\u7d22\u4ee3\u7801" : n))));
        String summary = "";
        String path = "";
        try {
            JSONObject a = new JSONObject(argsJson == null || argsJson.trim().isEmpty() ? "{}" : argsJson);
            path = a.optString("path", "");
            if (n.equals("search_code")) {
                path = "\u201c" + a.optString("query", "") + "\u201d" + (path.isEmpty() ? "" : " @ " + path);
            }
        }
        catch (Exception a) {
            // empty catch block
        }
        if (modify && change != null) {
            summary = change.path + "    +" + change.added + "  -" + change.removed;
        } else if (n.equals("read_file")) {
            summary = (change != null ? change.path : path) + "    " + (result == null ? 0 : result.length()) + " \u5b57\u7b26";
        } else if (n.equals("list_files")) {
            int lines = result == null ? 0 : result.split("\n").length;
            summary = (path.isEmpty() ? "." : path) + "    " + lines + " \u884c";
        } else {
            summary = n.equals("search_code") ? path + "    " + (result == null || result.startsWith("\u672a\u627e\u5230") ? "\u65e0\u5339\u914d" : "\u6709\u5339\u914d") : (error && result != null ? (result.length() > 120 ? result.substring(0, 120) + "\u2026" : result) : path);
        }
        LinearLayout head = ReverseUi.horizontal((Context)this.host);
        TextView tag = ReverseUi.tv((Context)this.host, title, error ? -33934 : (modify ? -8460409 : -8797953), 10.5f, false);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView((View)tag);
        TextView sum = ReverseUi.tv((Context)this.host, "  " + summary, -3550759, 11.5f, true);
        sum.setSingleLine(true);
        sum.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        head.addView((View)sum, (ViewGroup.LayoutParams)new LinearLayout.LayoutParams(0, -2, 1.0f));
        card.addView((View)head);
        if (modify && change != null) {
            List<AiWorkspace.DiffRow> rows = AiWorkspace.buildDiff(change.before, change.after, 1);
            TextView diffView = ReverseUi.tv((Context)this.host, "", -3550759, 10.5f, true);
            diffView.setLineSpacing(0.0f, 1.35f);
            diffView.setPadding(Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 7.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 7.0f));
            GradientDrawable dbg = new GradientDrawable();
            dbg.setColor(-15920873);
            dbg.setCornerRadius(Theme.dpf((Context)this.host, 5.0f));
            diffView.setBackground((Drawable)dbg);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int shown = 0;
            for (AiWorkspace.DiffRow r : rows) {
                if (shown >= 18) {
                    sb.append((CharSequence)"\u2026 \u5171 ").append((CharSequence)String.valueOf(rows.size())).append((CharSequence)" \u884c\uff0c\u70b9\u51fb\u67e5\u770b\u5b8c\u6574 diff\n");
                    break;
                }
                this.appendDiffRow(sb, r);
                ++shown;
            }
            diffView.setText((CharSequence)sb);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
            dlp.topMargin = Theme.dp((Context)this.host, 7.0f);
            card.addView((View)diffView, (ViewGroup.LayoutParams)dlp);
            TextView hint = ReverseUi.tv((Context)this.host, "\u70b9\u51fb\u67e5\u770b\u5b8c\u6574 diff \u00b7 \u53ef\u5728\u4e0b\u65b9\u300c\u64a4\u9500\u6700\u8fd1\u300d\u6062\u590d", -8551024, 10.0f, false);
            hint.setPadding(0, Theme.dp((Context)this.host, 4.0f), 0, 0);
            card.addView((View)hint);
        } else if (n.equals("read_file") && result != null) {
            String preview = result.length() > 260 ? result.substring(0, 260) + "\u2026" : result;
            TextView pv = ReverseUi.tv((Context)this.host, preview, -6445133, 10.5f, true);
            pv.setPadding(Theme.dp((Context)this.host, 6.0f), Theme.dp((Context)this.host, 4.0f), 0, 0);
            pv.setMaxLines(4);
            pv.setEllipsize(TextUtils.TruncateAt.END);
            card.addView((View)pv);
        }
        AiWorkspace.Change fc = change;
        String fr = result;
        card.setClickable(true);
        card.setOnClickListener(v -> {
            if (fc != null) {
                this.showDiff(fc);
            } else {
                this.showToolResult(title, fr);
            }
        });
        this.chatBox.addView((View)card);
        if (scroll) {
            this.scrollBottom();
        }
    }

    private void appendDiffRow(SpannableStringBuilder sb, AiWorkspace.DiffRow r) {
        int start = sb.length();
        if (r.type == '@') {
            sb.append((CharSequence)r.text).append('\n');
        } else {
            sb.append(r.type).append(' ').append((CharSequence)(r.text == null ? "" : r.text)).append('\n');
        }
        int end = sb.length();
        if (r.type == '+') {
            sb.setSpan((Object)new ForegroundColorSpan(-8460409), start, end, 33);
            sb.setSpan((Object)new BackgroundColorSpan(-15587814), start, end, 33);
        } else if (r.type == '-') {
            sb.setSpan((Object)new ForegroundColorSpan(-25451), start, end, 33);
            sb.setSpan((Object)new BackgroundColorSpan(-13953512), start, end, 33);
        } else if (r.type == '@') {
            sb.setSpan((Object)new ForegroundColorSpan(-8797953), start, end, 33);
        } else {
            sb.setSpan((Object)new ForegroundColorSpan(-7629666), start, end, 33);
        }
    }

    private CharSequence formatMarkdown(String text, int baseColor) {
        if (text == null) {
            return "";
        }
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = text.split("\n", -1);
        boolean inCode = false;
        for (int i = 0; i < lines.length; ++i) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                inCode = !inCode;
                continue;
            }
            if (inCode) {
                int s = out.length();
                out.append((CharSequence)line).append('\n');
                out.setSpan((Object)new TypefaceSpan("monospace"), s, out.length(), 33);
                out.setSpan((Object)new BackgroundColorSpan(-15920873), s, out.length(), 33);
                out.setSpan((Object)new RelativeSizeSpan(0.93f), s, out.length(), 33);
                out.setSpan((Object)new ForegroundColorSpan(-6370305), s, out.length(), 33);
                continue;
            }
            boolean heading = trimmed.startsWith("#");
            if (heading) {
                int cut;
                for (cut = 0; cut < trimmed.length() && trimmed.charAt(cut) == '#'; ++cut) {
                }
                line = trimmed.substring(cut).trim();
            }
            this.appendInline(out, line, baseColor);
            out.append('\n');
            if (!heading) continue;
            int s = out.length() - line.length() - 1;
            out.setSpan((Object)new StyleSpan(1), s, out.length(), 33);
            out.setSpan((Object)new RelativeSizeSpan(1.1f), s, out.length(), 33);
        }
        if (out.length() > 0 && out.charAt(out.length() - 1) == '\n') {
            out.delete(out.length() - 1, out.length());
        }
        return out;
    }

    private void appendInline(SpannableStringBuilder out, String line, int baseColor) {
        int i = 0;
        while (i < line.length()) {
            int s;
            int end;
            if (line.startsWith("**", i) && (end = line.indexOf("**", i + 2)) > i) {
                s = out.length();
                out.append((CharSequence)line, i + 2, end);
                out.setSpan((Object)new StyleSpan(1), s, out.length(), 33);
                i = end + 2;
                continue;
            }
            if (line.charAt(i) == '`' && (end = line.indexOf(96, i + 1)) > i) {
                s = out.length();
                out.append((CharSequence)line, i + 1, end);
                out.setSpan((Object)new TypefaceSpan("monospace"), s, out.length(), 33);
                out.setSpan((Object)new ForegroundColorSpan(-8797953), s, out.length(), 33);
                out.setSpan((Object)new BackgroundColorSpan(-15920873), s, out.length(), 33);
                i = end + 1;
                continue;
            }
            out.append(line.charAt(i));
            ++i;
        }
    }

    /** 快捷动作：由命令面板或快捷标签触发，直接发送预设指令。 */
    public void sendQuickPrompt(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) return;
        if (this.busy) {
            this.toast("AI 正在执行，请先停止或稍候");
            return;
        }
        if (this.config == null || !this.config.isConfigured()) {
            this.toast("请先配置模型端点与模型名");
            this.showSettings();
            return;
        }
        this.input.setText(prompt);
        this.onSendClicked();
    }

    private void onSendClicked() {
        if (this.busy) {
            this.cancelCurrent();
            return;
        }
        String text = this.input.getText().toString().trim();
        if (text.isEmpty()) {
            this.toast("\u8bf7\u8f93\u5165\u6307\u4ee4");
            return;
        }
        if (!this.config.isConfigured()) {
            this.toast("\u8bf7\u5148\u914d\u7f6e\u6a21\u578b\u7aef\u70b9\u4e0e\u6a21\u578b\u540d");
            this.showSettings();
            return;
        }
        this.input.setText((CharSequence)"");
        this.hideKeyboard();
        final String raw = text;
        if (raw.indexOf('@') >= 0) {
            this.sendBtn.setEnabled(false);
            this.addSystemNote("正在收集 @ 上下文…");
            this.exec.execute(() -> {
                final String expanded = this.expandAtContext(raw);
                this.ui.post(() -> this.finishSend(raw, expanded));
            });
        } else {
            this.finishSend(raw, raw);
        }
    }

    /** 真正发送：展示用户原文，但把展开后的上下文交给模型。 */
    private void finishSend(String raw, String expanded) {
        if (this.sendBtn != null) this.sendBtn.setEnabled(true);
        AiMessage um = AiMessage.user(expanded == null || expanded.trim().isEmpty() ? raw : expanded);
        if (this.pendingImageDataUrl != null && !this.pendingImageDataUrl.isEmpty()) {
            um.imageDataUrl = this.pendingImageDataUrl;
            this.pendingImageDataUrl = "";
            this.addSystemNote("已附加图片，将随本条消息发送给模型（需模型支持视觉输入）");
        }
        if (this.sessionId == null || this.sessionId.isEmpty()) this.sessionId = "s" + System.currentTimeMillis();
        this.messages.add(um);
        this.updateWelcomeVisibility();
        this.addUserView(raw, true);
        this.saveSession();
        this.startConversationRound();
    }

    private static String clipText(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "\n…（已截断）";
    }

    /** 展开 @file: / @folder: / @symbol: / @web: / @current: 以及 @相对路径 引用。 */
    private String expandAtContext(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw);
        int added = 0;
        java.util.HashSet<String> seen = new java.util.HashSet<String>();
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("@(file|folder|symbol|web|current):([^\\s]+)").matcher(raw);
            while (m.find()) {
                String type = m.group(1);
                String arg = m.group(2);
                if (!seen.add(type + ":" + arg)) continue;
                String block = "";
                try {
                    if ("file".equals(type)) block = clipText(this.workspace.readText(arg), 14000);
                    else if ("folder".equals(type)) block = clipText(this.workspace.listFilesText(arg), 8000);
                    else if ("symbol".equals(type)) block = clipText(this.workspace.searchText(arg, ".", 40), 8000);
                    else if ("web".equals(type)) block = clipText(WebTools.fetch(this.host, arg, 8000), 9000);
                    else if ("current".equals(type)) {
                        if (this.currentFileRel != null && !this.currentFileRel.isEmpty()) block = clipText(this.workspace.readText(this.currentFileRel), 14000);
                        else block = "（当前没有在编辑器中打开的文件）";
                    }
                } catch (Exception e) {
                    block = "读取失败：" + (e.getMessage() == null ? e.toString() : e.getMessage());
                }
                if (added > 36000) block = clipText(block, 3000);
                if (block != null && !block.isEmpty()) {
                    sb.append("\n\n【上下文 @").append(type).append(":").append(arg).append("】\n").append(block);
                    added += block.length();
                }
            }
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(?<![\\w@])@((?:[\\w.-]+/)*[\\w.-]+\\.[A-Za-z0-9]+)").matcher(raw);
            while (m2.find()) {
                String rel = m2.group(1);
                if (!seen.add("file:" + rel)) continue;
                try {
                    String block = clipText(this.workspace.readText(rel), added > 36000 ? 3000 : 12000);
                    sb.append("\n\n【上下文 @file:").append(rel).append("】\n").append(block);
                    added += block.length();
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    private void cancelCurrent() {
        AiChatClient.CancelToken t = this.cancelToken;
        if (t != null) {
            t.cancel();
        }
        this.sendBtn.setText((CharSequence)"\u505c\u6b62\u4e2d\u2026");
        this.sendBtn.setEnabled(false);
    }

    private void setBusyUi(boolean b) {
        this.busy = b;
        this.sendBtn.setText((CharSequence)(b ? "\u505c\u6b62" : "\u53d1\u9001"));
        this.sendBtn.setEnabled(true);
        this.sendBtn.setBackground((Drawable)ReverseUi.chipBg((Context)this.host, b ? -9557205 : -16745780, b ? -7652806 : -14705424));
    }

    private void startConversationRound() {
        if (this.busy) {
            return;
        }
        this.cancelToken = new AiChatClient.CancelToken();
        this.setBusyUi(true);
        final AiChatClient.CancelToken token = this.cancelToken;
        this.exec.execute(() -> this.runConversation(token));
    }

    private android.content.SharedPreferences agentPrefs() {
        return this.host.getSharedPreferences("vscodepe_agent_state", 0);
    }

    private int agentMaxRounds() {
        return Math.max(2, Math.min(this.agentPrefs().getInt("max_rounds", 24), 60));
    }

    private int agentBudget() {
        return Math.max(2000, Math.min(this.agentPrefs().getInt("budget", 300000), 5000000));
    }

    private boolean agentCompact() {
        return this.agentPrefs().getBoolean("compact", true);
    }

    /** 初始化 Operit Agent 内核（工具注册表、记忆、技能、MCP、工具包、工作流、会话）。 */
    private void initAgent() {
        this.perms = new PermissionStore(this.host);
        this.memory = new MemoryStore(this.host);
        this.skills = new SkillManager(this.host);
        this.profiles = new ModelProfiles(this.host);
        this.profiles.syncFromConfig(this.config);
        this.subAgents = new SubAgentTools(this.host, this.profiles);
        this.checkpoints = new CheckpointManager(this.host);
        this.tools = new ToolRegistry(this.host, this.perms);
        BuiltinTools.registerAll(this.tools, this.host, this.memory, this.skills);
        this.subAgents.register(this.tools);
        this.mcp = new McpManager(this.host);
        this.mcp.registerCached(this.tools);
        this.toolPkgs = new ToolPackageManager(this.host);
        this.toolPkgs.refreshInto(this.tools);
        this.workflows = new WorkflowEngine(this.host);
        this.sessions = new SessionStore(this.host);
        this.tools.setApprover((spec, detail) -> this.askToolApproval(spec, detail));
        this.agentMode = AgentMode.fromName(this.agentPrefs().getString("mode", "AGENT"));
        if (this.sessionId == null || this.sessionId.isEmpty()) this.sessionId = "s" + System.currentTimeMillis();
    }

    /** 在主线程弹窗询问工具执行权限：本次允许 / 永久允许 / 拒绝。工作线程阻塞等待。 */
    private int askToolApproval(final ToolSpec spec, final String detail) {
        final int[] result = new int[]{ToolRegistry.DENY};
        final CountDownLatch latch = new CountDownLatch(1);
        this.ui.post(() -> {
            try {
                StringBuilder msg = new StringBuilder();
                msg.append("工具：").append(spec.name).append("（").append(spec.category).append("）\n");
                msg.append(spec.description).append("\n\n").append(detail == null ? "" : detail);
                String text = msg.toString();
                if (text.length() > 8000) text = text.substring(0, 8000) + "\n…（已截断）";
                TextView tv = ReverseUi.tv((Context)this.host, text, -1643021, 11.5f, true);
                tv.setTextIsSelectable(true);
                tv.setLineSpacing(0.0f, 1.35f);
                tv.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f));
                tv.setBackgroundColor(-15920873);
                ScrollView sv = new ScrollView((Context)this.host);
                sv.addView((View)tv, new ViewGroup.LayoutParams(-1, -2));
                AlertDialog dlg = new AlertDialog.Builder((Context)this.host)
                        .setTitle((CharSequence)("权限确认 · " + spec.name))
                        .setView((View)sv)
                        .setPositiveButton((CharSequence)"永久允许", (d, w) -> {
                            result[0] = ToolRegistry.ALLOW_ALWAYS;
                            latch.countDown();
                        })
                        .setNeutralButton((CharSequence)"本次允许", (d, w) -> {
                            result[0] = ToolRegistry.ALLOW_ONCE;
                            latch.countDown();
                        })
                        .setNegativeButton((CharSequence)"拒绝", (d, w) -> {
                            result[0] = ToolRegistry.DENY;
                            latch.countDown();
                        })
                        .setOnCancelListener(d -> {
                            result[0] = ToolRegistry.DENY;
                            latch.countDown();
                        })
                        .create();
                dlg.setCanceledOnTouchOutside(false);
                dlg.show();
            } catch (Exception e) {
                result[0] = ToolRegistry.DENY;
                latch.countDown();
            }
        });
        try {
            if (!latch.await(300, TimeUnit.SECONDS)) {
                this.ui.post(() -> this.toast("工具授权超时，已拒绝"));
                return ToolRegistry.DENY;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ToolRegistry.DENY;
        }
        return result[0];
    }

    /** 调用 AgentEngine 执行一轮完整的多步 Agent 任务。 */
    private void runConversation(final AiChatClient.CancelToken token) {
        try {
            final AiWorkspace ws = this.workspace;
            if (ws == null) {
                this.runOnMainBlocking(() -> this.addErrorView("AI 工作区未初始化"));
                return;
            }
            final AgentEngine engine = new AgentEngine(this.host, ws, this.tools, this.profiles, this.memory, this.skills, this.subAgents, this.checkpoints);
            final AgentEngine.Options opt = new AgentEngine.Options();
            opt.mode = this.agentMode;
            opt.maxRounds = this.agentMaxRounds();
            opt.maxTotalTokens = this.agentBudget();
            opt.compact = this.agentCompact();
            opt.systemPrompt = this.buildSystemPrompt();
            final AssistantHolder[] holderRef = new AssistantHolder[1];
            AgentEngine.Listener listener = new AgentEngine.Listener() {
                @Override
                public void onRoundStart(int round) {
                    AiStudioView.this.runOnMainBlocking(() -> {
                        if (AiStudioView.this.messages.isEmpty()) AiStudioView.this.updateWelcomeVisibility();
                        holderRef[0] = AiStudioView.this.addAssistantView(true, true);
                    });
                }

                @Override
                public void onDelta(final String d) {
                    AiStudioView.this.ui.post(() -> {
                        AssistantHolder h = holderRef[0];
                        if (h == null) return;
                        h.content.append(d);
                        h.state.setText("正在生成…");
                        h.update();
                    });
                }

                @Override
                public void onReasoning(final String d) {
                    AiStudioView.this.ui.post(() -> {
                        AssistantHolder h = holderRef[0];
                        if (h == null) return;
                        h.reasoning.append(d);
                        h.state.setText("正在思考…");
                        h.collapsedReason = false;
                        h.update();
                    });
                }

                @Override
                public void onAssistantFinal(final AiMessage m, int round) {
                    AiStudioView.this.runOnMainBlocking(() -> {
                        AssistantHolder h = holderRef[0];
                        if (h != null) h.setFinal(m);
                        AiStudioView.this.saveSession();
                        if (m.toolCalls != null) {
                            for (AiMessage.ToolCall tc : m.toolCalls) AiStudioView.this.addSystemNote("调用工具：" + tc.name);
                        }
                    });
                }

                @Override
                public void onToolStart(String name, String args) {
                }

                @Override
                public void onToolResult(final String callId, final String name, final String args, final String result, final AiWorkspace.Change change) {
                    AiStudioView.this.runOnMainBlocking(() -> {
                        if (change != null) AiStudioView.this.changeByCallId.put(callId, change);
                        AiStudioView.this.resultByCallId.put(callId, result);
                        AiStudioView.this.addToolRow(name, args, result, change, true);
                        AiStudioView.this.updateChangeCount();
                        AiStudioView.this.saveSession();
                        if (change != null) AiStudioView.this.notifyFileChanged(change.path);
                    });
                }

                @Override
                public void onSystemNote(final String text) {
                    AiStudioView.this.ui.post(() -> AiStudioView.this.addSystemNote(text));
                }

                @Override
                public void onError(final String message) {
                    AiStudioView.this.ui.post(() -> AiStudioView.this.addErrorView(message));
                }

                @Override
                public void onDone(final AgentEngine.Stats st) {
                    AiStudioView.this.runOnMainBlocking(() -> {
                        AiStudioView.this.lastPromptTokens += st.promptTokens;
                        AiStudioView.this.lastCompletionTokens += st.completionTokens;
                        AiStudioView.this.lastRoundMs = st.elapsedMs;
                        if (AiStudioView.this.cancelToken == token) {
                            AiStudioView.this.setBusyUi(false);
                            AiStudioView.this.cancelToken = null;
                        }
                        AiStudioView.this.updateWelcomeVisibility();
                        AiStudioView.this.refreshHeader();
                        if (!st.cancelled && st.lastError != null && !st.lastError.isEmpty()) {
                            AiStudioView.this.toast("请求失败，详见对话中的错误提示");
                        } else if (!st.cancelled && st.rounds > 0) {
                            int tk = st.promptTokens + st.completionTokens;
                            AiStudioView.this.toast("完成 " + st.rounds + " 轮 · " + st.elapsedMs + " ms" + (tk > 0 ? " · tokens " + tk : ""));
                        }
                    });
                }
            };
            engine.run(this.config, opt, this.messages, listener, token);
        } catch (Exception e) {
            this.runOnMainBlocking(() -> this.addErrorView(e.getMessage() == null ? e.toString() : e.getMessage()));
        } finally {
            this.runOnMainBlocking(() -> {
                if (this.cancelToken == token) {
                    this.setBusyUi(false);
                    this.cancelToken = null;
                }
            });
        }
    }

    private String buildSystemPrompt() {
        List<AiWorkspace.FileItem> items;
        StringBuilder sb = new StringBuilder();
        String customPrompt = this.agentPrefs().getString("system_prompt", "");
        if (customPrompt != null && !customPrompt.trim().isEmpty()) {
            sb.append("【自定义系统提示词】\n").append(customPrompt.trim()).append("\n\n");
        }
        sb.append("\u4f60\u662f\u96c6\u6210\u5728 Android \u5f00\u53d1\u5e94\u7528 VS Code PE \u91cc\u7684 AI \u534f\u540c\u7f16\u7a0b\u52a9\u624b\uff0c\u53ef\u4ee5\u8c03\u7528\u5de5\u5177\u76f4\u63a5\u8bfb\u5199\u7528\u6237\u5f53\u524d\u5de5\u4f5c\u533a\u3002\n");
        sb.append("\u5de5\u4f5c\u533a\u6839\u76ee\u5f55\uff1a").append(this.workspace.rootPath()).append("\n");
        if (this.currentFileRel != null && !this.currentFileRel.isEmpty()) {
            sb.append("\u7528\u6237\u5f53\u524d\u5728\u7f16\u8f91\u5668\u4e2d\u6253\u5f00\u7684\u6587\u4ef6\uff08\u76f8\u5bf9\u8def\u5f84\uff09\uff1a").append(this.currentFileRel).append("\n");
        }
        if ((items = this.workspace.listFiles(60)).isEmpty()) {
            sb.append("\u5de5\u4f5c\u533a\u5f53\u524d\u4e3a\u7a7a\u3002\n");
        } else {
            sb.append("\u5de5\u4f5c\u533a\u6587\u4ef6\u5feb\u7167\uff08\u6700\u591a 60 \u9879\uff0c\u6700\u65b0\u72b6\u6001\u4ee5 list_files \u4e3a\u51c6\uff09\uff1a\n");
            for (AiWorkspace.FileItem it : items) {
                sb.append(it.dir ? "[D] " : "    ").append(it.path);
                if (!it.dir) {
                    sb.append(" (").append(it.size).append(" B)");
                }
                sb.append('\n');
            }
        }
        sb.append("\n\u5de5\u4f5c\u89c4\u5219\uff1a\n");
        sb.append("1. \u4fee\u6539\u524d\u5148\u7528 list_files / read_file / search_code \u4e86\u89e3\u9879\u76ee\u4e0e\u539f\u6587\uff0c\u4e0d\u8981\u51ed\u7a7a\u731c\u6d4b\u6587\u4ef6\u5185\u5bb9\u3002\n");
        sb.append("2. \u4fee\u6539\u5df2\u6709\u6587\u4ef6\u4f18\u5148\u7528 replace_in_file \u505a\u7cbe\u786e\u5c40\u90e8\u66ff\u6362\uff1b\u65b0\u6587\u4ef6\u6216\u9700\u8981\u6574\u6587\u4ef6\u91cd\u5199\u65f6\u624d\u7528 write_file\u3002\n");
        sb.append("3. \u8def\u5f84\u4e00\u5f8b\u4f7f\u7528\u5de5\u4f5c\u533a\u76f8\u5bf9\u8def\u5f84\uff1b\u4e0d\u8981\u5c1d\u8bd5\u8bbf\u95ee\u5de5\u4f5c\u533a\u4ee5\u5916\u7684\u8def\u5f84\u3002\n");
        sb.append("4. \u6bcf\u6b21\u4fee\u6539\u90fd\u4f1a\u7acb\u5373\u751f\u6548\u5e76\u5c55\u793a\u7ed9\u7528\u6237\uff1b\u5b8c\u6210\u540e\u7b80\u6d01\u8bf4\u660e\u6539\u4e86\u54ea\u4e9b\u6587\u4ef6\u3001\u6539\u4e86\u4ec0\u4e48\u3001\u4e3a\u4ec0\u4e48\u3002\n");
        sb.append("5. \u5982\u679c\u5de5\u5177\u8fd4\u56de\u9519\u8bef\uff0c\u5148\u8bfb\u53d6\u9519\u8bef\u4fe1\u606f\u5e76\u4fee\u6b63\u53c2\u6570\u6216\u91cd\u65b0\u8bfb\u53d6\u6587\u4ef6\uff0c\u4e0d\u8981\u91cd\u590d\u540c\u6837\u7684\u5931\u8d25\u8c03\u7528\u3002\n");
        sb.append("6. \u56de\u7b54\u4f7f\u7528\u4e2d\u6587\uff0c\u76f4\u63a5\u3001\u6e05\u6670\uff0c\u4e0d\u8981\u8f93\u51fa\u5bd2\u6684\u3002\u53ea\u5904\u7406\u4ee3\u7801\u4e0e\u5de5\u7a0b\u76f8\u5173\u4efb\u52a1\u3002\n");
        return sb.toString();
    }

    private String friendlyError(Exception e) {
        String m = e.getMessage();
        if (m == null) {
            m = e.toString();
        }
        String low = m.toLowerCase(Locale.US);
        StringBuilder sb = new StringBuilder();
        sb.append(m);
        if (low.contains("http 401") || low.contains("unauthorized") || low.contains("invalid api key")) {
            sb.append("\n\n\u5efa\u8bae\uff1a\u68c0\u67e5\u300c\u8bbe\u7f6e\u300d\u91cc\u7684 API Key \u662f\u5426\u6b63\u786e\u3001\u662f\u5426\u6709\u8be5\u6a21\u578b\u6743\u9650\u3002");
        } else if (low.contains("http 404")) {
            sb.append("\n\n\u5efa\u8bae\uff1a\u68c0\u67e5\u63a5\u53e3\u5730\u5740\u662f\u5426\u8865\u5168\u4e3a /chat/completions\uff0c\u4ee5\u53ca\u6a21\u578b\u540d\u662f\u5426\u5b58\u5728\u4e8e\u8be5\u670d\u52a1\u5546\u3002");
        } else if (low.contains("http 429")) {
            sb.append("\n\n\u5efa\u8bae\uff1a\u89e6\u53d1\u4e86\u901f\u7387\u6216\u989d\u5ea6\u9650\u5236\uff0c\u7a0d\u540e\u91cd\u8bd5\u6216\u66f4\u6362\u6a21\u578b/\u7aef\u70b9\u3002");
        } else if (low.contains("connect") || low.contains("connection") || low.contains("failed to connect") || low.contains("timeout")) {
            sb.append("\n\n\u5efa\u8bae\uff1a\u68c0\u67e5\u7f51\u7edc\u4e0e\u7aef\u70b9\u5730\u5740\uff1b\u82e5\u4f7f\u7528 Ollama \u672c\u5730\u7aef\u70b9\uff0c\u786e\u8ba4\u672c\u5730\u670d\u52a1\u5df2\u542f\u52a8\u4e14\u7aef\u53e3\u53ef\u8bbf\u95ee\uff08\u5982 http://127.0.0.1:11434/v1/chat/completions\uff09\u3002");
        } else if (low.contains("unsupported") || low.contains("tools")) {
            sb.append("\n\n\u5efa\u8bae\uff1a\u5f53\u524d\u6a21\u578b\u53ef\u80fd\u4e0d\u652f\u6301\u5de5\u5177\u8c03\u7528\uff08tools\uff09\u3002\u8bf7\u6362\u7528\u652f\u6301 function calling \u7684\u6a21\u578b\uff0c\u4f8b\u5982 deepseek-chat\u3001qwen-plus\u3001gpt-4o-mini \u7b49\u3002");
        }
        return sb.toString();
    }

    private void runOnMainBlocking(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        this.ui.post(() -> {
            try {
                r.run();
            }
            finally {
                latch.countDown();
            }
        });
        try {
            latch.await(30L, TimeUnit.SECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void updateChangeCount() {
        int n = this.workspace == null ? 0 : this.workspace.changes().size();
        this.changesBtn.setText((CharSequence)("\u4fee\u6539 " + n));
    }

    private void showChanges() {
        List<AiWorkspace.Change> list = this.workspace.changes();
        if (list.isEmpty()) {
            this.toast("\u672c\u6b21\u4f1a\u8bdd\u8fd8\u6ca1\u6709\u4fee\u6539\u8fc7\u6587\u4ef6");
            return;
        }
        CharSequence[] items = new String[list.size()];
        for (int i = 0; i < list.size(); ++i) {
            AiWorkspace.Change c = list.get(i);
            items[i] = AiWorkspace.timeLabel(c.time) + "  " + c.tool + "  " + c.path + "  +" + c.added + " -" + c.removed;
        }
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)("\u672c\u6b21\u4f1a\u8bdd\u7684\u4fee\u6539\u8bb0\u5f55\uff08" + list.size() + "\uff09")).setItems(items, (d, which) -> this.showDiff((AiWorkspace.Change)list.get(which))).setPositiveButton((CharSequence)"\u5173\u95ed", null).setNeutralButton((CharSequence)"\u5168\u90e8\u8fd8\u539f", (d, w) -> this.confirmRevertAll()).show();
    }

    private void showDiff(AiWorkspace.Change c) {
        boolean isLatest;
        if (c == null) {
            return;
        }
        List<AiWorkspace.DiffRow> rows = AiWorkspace.buildDiff(c.before, c.after, 3);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (!c.existedBefore) {
            int s = sb.length();
            sb.append((CharSequence)"\u65b0\u5efa\u6587\u4ef6\n").append('\n');
            sb.setSpan((Object)new ForegroundColorSpan(-8460409), s, sb.length(), 33);
            sb.setSpan((Object)new StyleSpan(1), s, sb.length(), 33);
        }
        int shown = 0;
        for (AiWorkspace.DiffRow r : rows) {
            if (shown >= 1500) {
                sb.append((CharSequence)"\u2026\uff08diff \u8fc7\u957f\uff0c\u4ec5\u663e\u793a\u524d 1500 \u884c\uff09\n");
                break;
            }
            this.appendDiffRow(sb, r);
            ++shown;
        }
        if (rows.isEmpty()) {
            sb.append((CharSequence)(c.existedBefore ? "\uff08\u5185\u5bb9\u672a\u53d8\u5316\uff09\n" : "\uff08\u7a7a\u6587\u4ef6\uff09\n"));
        }
        TextView tv = ReverseUi.tv((Context)this.host, "", -1643021, 11.0f, true);
        tv.setText((CharSequence)sb);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(0.0f, 1.35f);
        tv.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f));
        tv.setBackgroundColor(-15920873);
        ScrollView sv = new ScrollView((Context)this.host);
        sv.setFillViewport(true);
        sv.addView((View)tv, new ViewGroup.LayoutParams(-1, -2));
        AlertDialog.Builder b = new AlertDialog.Builder((Context)this.host);
        b.setTitle((CharSequence)(c.path + "    +" + c.added + " -" + c.removed));
        b.setView((View)sv);
        b.setPositiveButton((CharSequence)"\u5173\u95ed", null);
        boolean bl = isLatest = !this.workspace.changes().isEmpty() && this.workspace.changes().get((int)(this.workspace.changes().size() - 1)).id.equals(c.id);
        if (isLatest) {
            b.setNegativeButton((CharSequence)"\u64a4\u9500\u8fd9\u6b21\u4fee\u6539", (d, w) -> this.undoLast());
        }
        b.show();
    }

    private void showToolResult(String title, String result) {
        String text;
        String string = text = result == null ? "" : result;
        if (text.length() > 60000) {
            text = text.substring(0, 60000) + "\n\u2026\uff08\u5185\u5bb9\u8fc7\u957f\uff0c\u5df2\u622a\u65ad\uff09";
        }
        TextView tv = ReverseUi.tv((Context)this.host, text, -1643021, 11.0f, true);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(0.0f, 1.35f);
        tv.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f));
        tv.setBackgroundColor(-15920873);
        ScrollView sv = new ScrollView((Context)this.host);
        sv.addView((View)tv, new ViewGroup.LayoutParams(-1, -2));
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)title).setView((View)sv).setPositiveButton((CharSequence)"\u5173\u95ed", null).show();
    }

    private void undoLast() {
        if (this.busy) {
            this.toast("AI \u6b63\u5728\u6267\u884c\uff0c\u8bf7\u5148\u505c\u6b62\u6216\u7b49\u5f85\u5b8c\u6210");
            return;
        }
        try {
            AiWorkspace.Change c = this.workspace.undoLast();
            if (c == null) {
                this.toast("\u6ca1\u6709\u53ef\u64a4\u9500\u7684\u4fee\u6539");
                return;
            }
            this.addSystemNote("\u5df2\u64a4\u9500 " + c.tool + "\uff1a" + c.path + " \u5df2\u6062\u590d\u4e3a\u4fee\u6539\u524d\u5185\u5bb9");
            this.updateChangeCount();
            this.notifyFileChanged(c.path);
            this.toast("\u5df2\u64a4\u9500\uff1a" + c.path);
        }
        catch (Exception e) {
            this.toast("\u64a4\u9500\u5931\u8d25\uff1a" + e.getMessage());
        }
    }

    private void confirmRevertAll() {
        if (this.busy) {
            this.toast("AI \u6b63\u5728\u6267\u884c\uff0c\u8bf7\u5148\u505c\u6b62\u6216\u7b49\u5f85\u5b8c\u6210");
            return;
        }
        List<AiWorkspace.Change> list = this.workspace.changes();
        if (list.isEmpty()) {
            this.toast("\u6ca1\u6709\u53ef\u8fd8\u539f\u7684\u4fee\u6539");
            return;
        }
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)"\u5168\u90e8\u8fd8\u539f\uff1f").setMessage((CharSequence)("\u5c06\u628a\u672c\u6b21\u4f1a\u8bdd\u4fee\u6539\u8fc7\u7684 " + list.size() + " \u6b21\u53d8\u66f4\u6309\u5012\u5e8f\u6062\u590d\u4e3a\u539f\u59cb\u5185\u5bb9\uff08\u5305\u62ec\u5220\u9664\u65b0\u5efa\u7684\u6587\u4ef6\uff09\u3002\u6b64\u64cd\u4f5c\u4e0d\u53ef\u518d\u64a4\u9500\u3002")).setPositiveButton((CharSequence)"\u5168\u90e8\u8fd8\u539f", (d, w) -> {
            try {
                List<AiWorkspace.Change> snapshot = this.workspace.changes();
                int n = this.workspace.revertAll();
                this.updateChangeCount();
                this.addSystemNote("\u5df2\u5168\u90e8\u8fd8\u539f " + n + " \u6b21\u4fee\u6539");
                LinkedHashSet<String> paths = new LinkedHashSet<String>();
                for (AiWorkspace.Change cc : snapshot) {
                    paths.add(cc.path);
                }
                for (String pp : paths) {
                    this.notifyFileChanged(pp);
                }
                this.toast("\u5df2\u8fd8\u539f " + n + " \u6b21\u4fee\u6539");
            }
            catch (Exception e) {
                this.toast("\u8fd8\u539f\u5931\u8d25\uff1a" + e.getMessage());
            }
        }).setNegativeButton((CharSequence)"\u53d6\u6d88", null).show();
    }

    private void confirmClear() {
        if (this.busy) {
            this.toast("AI \u6b63\u5728\u6267\u884c\uff0c\u8bf7\u5148\u505c\u6b62");
            return;
        }
        if (this.messages.isEmpty()) {
            this.toast("\u5bf9\u8bdd\u5df2\u7ecf\u662f\u7a7a\u7684");
            return;
        }
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)"\u6e05\u7a7a\u5bf9\u8bdd\uff1f").setMessage((CharSequence)"\u53ea\u6e05\u7a7a\u804a\u5929\u8bb0\u5f55\uff0c\u4e0d\u4f1a\u8fd8\u539f\u5df2\u4fee\u6539\u7684\u6587\u4ef6\u3002\u6587\u4ef6\u4fee\u6539\u53ef\u5728\u300c\u4fee\u6539\u8bb0\u5f55\u300d\u4e2d\u5355\u72ec\u64a4\u9500\u3002").setPositiveButton((CharSequence)"\u6e05\u7a7a", (d, w) -> {
            this.messages.clear();
            this.saveSession();
            this.rebuildChat();
            this.toast("\u5bf9\u8bdd\u5df2\u6e05\u7a7a");
        }).setNegativeButton((CharSequence)"\u53d6\u6d88", null).show();
    }

    private void showWorkspaceFiles() {
        List<AiWorkspace.FileItem> items = this.workspace.listFiles(250);
        if (items.isEmpty()) {
            new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)"\u5de5\u4f5c\u533a\u6587\u4ef6").setMessage((CharSequence)("\u5de5\u4f5c\u533a\u5f53\u524d\u4e3a\u7a7a\uff1a\n" + this.workspace.rootPath() + "\n\n\u53ef\u4ee5\u8ba9 AI \u521b\u5efa\u6587\u4ef6\uff0c\u4f8b\u5982\u53d1\u9001\uff1a\u201c\u5728\u5de5\u4f5c\u533a\u521b\u5efa\u4e00\u4e2a index.html \u5f85\u529e\u5de5\u5177\u201d\u3002")).setPositiveButton((CharSequence)"\u77e5\u9053\u4e86", null).show();
            return;
        }
        CharSequence[] names = new String[items.size()];
        for (int i = 0; i < items.size(); ++i) {
            AiWorkspace.FileItem it = items.get(i);
            names[i] = (it.dir ? "[\u76ee\u5f55] " : "        ") + it.path + (it.dir ? "" : "  (" + it.size + " B)");
        }
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)("\u5de5\u4f5c\u533a\u6587\u4ef6\uff08" + items.size() + "\uff09")).setItems(names, (d, which) -> {
            AiWorkspace.FileItem it = (AiWorkspace.FileItem)items.get(which);
            if (it.dir) {
                this.showDirListing(it.path);
            } else {
                this.previewWorkspaceFile(it.path);
            }
        }).setNegativeButton((CharSequence)"\u5173\u95ed", null).show();
    }

    private void showDirListing(String dirPath) {
        try {
            String text = this.workspace.listFilesText(dirPath);
            TextView tv = ReverseUi.tv((Context)this.host, text, -1643021, 11.0f, true);
            tv.setTextIsSelectable(true);
            ScrollView sv = new ScrollView((Context)this.host);
            sv.addView((View)tv);
            new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)dirPath).setView((View)sv).setPositiveButton((CharSequence)"\u5173\u95ed", null).show();
        }
        catch (Exception e) {
            this.toast(e.getMessage());
        }
    }

    private void previewWorkspaceFile(String rel) {
        try {
            String text = this.workspace.readText(rel);
            if (text.length() > 20000) {
                text = text.substring(0, 20000) + "\n\u2026\uff08\u9884\u89c8\u622a\u65ad\uff09";
            }
            TextView tv = ReverseUi.tv((Context)this.host, text, -1643021, 11.0f, true);
            tv.setTextIsSelectable(true);
            tv.setPadding(Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f), Theme.dp((Context)this.host, 10.0f));
            tv.setBackgroundColor(-15920873);
            ScrollView sv = new ScrollView((Context)this.host);
            sv.addView((View)tv, new ViewGroup.LayoutParams(-1, -2));
            new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)rel).setView((View)sv).setPositiveButton((CharSequence)"\u5173\u95ed", null).show();
        }
        catch (Exception e) {
            new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)rel).setMessage((CharSequence)("\u65e0\u6cd5\u9884\u89c8\uff1a" + e.getMessage())).setPositiveButton((CharSequence)"\u5173\u95ed", null).show();
        }
    }

    public void showSettings() {
        if (this.busy) {
            this.toast("AI \u6b63\u5728\u6267\u884c\uff0c\u8bf7\u5148\u505c\u6b62");
            return;
        }
        LinearLayout box = ReverseUi.vertical((Context)this.host);
        int pad = Theme.dp((Context)this.host, 18.0f);
        box.setPadding(pad, Theme.dp((Context)this.host, 8.0f), pad, Theme.dp((Context)this.host, 8.0f));
        box.addView((View)this.label("\u63a5\u53e3\u5730\u5740\uff08OpenAI \u517c\u5bb9 /chat/completions\uff09"));
        EditText ep = this.field(this.config.endpoint, 17);
        box.addView((View)ep);
        TextView epHint = ReverseUi.tv((Context)this.host, "\u652f\u6301\u53ea\u586b Base URL \u81ea\u52a8\u8865\u5168\uff1aOpenAI /v1\u3001DeepSeek\u3001\u901a\u4e49 compatible-mode/v1\u3001OpenRouter /api/v1\u3001Ollama http://127.0.0.1:11434/v1\u3002", -8551024, 10.0f, false);
        epHint.setPadding(0, Theme.dp((Context)this.host, 3.0f), 0, 0);
        box.addView((View)epHint);
        box.addView((View)this.label("API Key\uff08\u672c\u5730\u6a21\u578b\u53ef\u7559\u7a7a\uff09"));
        EditText key = this.field(this.config.apiKey, 129);
        box.addView((View)key);
        box.addView((View)this.label("\u6a21\u578b\u540d\u79f0"));
        EditText model = this.field(this.config.model, 1);
        box.addView((View)model);
        box.addView((View)this.label("\u63a5\u53e3\u534f\u8bae\uff08openai / anthropic / gemini\uff09"));
        EditText apiType = this.field(this.config.apiType == null ? "openai" : this.config.apiType, 1);
        box.addView((View)apiType);
        box.addView((View)this.label("\u5de5\u4f5c\u533a\u6839\u76ee\u5f55\uff08\u7559\u7a7a = \u9ed8\u8ba4\u5de5\u4f5c\u533a\uff09"));
        EditText ws = this.field(this.workspace == null ? this.config.effectiveWorkspaceRoot((Context)this.host) : this.workspace.rootPath(), 1);
        box.addView((View)ws);
        box.addView((View)this.label("\u989d\u5916\u8bf7\u6c42\u5934\uff08\u53ef\u9009\uff0c\u6bcf\u884c\u4e00\u4e2a Key: Value\uff09"));
        EditText headers = this.field("\u4f8b\u5982 X-Api-Key: xxx", 131073);
        headers.setSingleLine(false);
        headers.setMinLines(2);
        headers.setMaxLines(4);
        headers.setText((CharSequence)this.config.extraHeaders);
        box.addView((View)headers);
        TextView note = ReverseUi.tv((Context)this.host, "\u8bf4\u660e\uff1a\u914d\u7f6e\u4ec5\u4fdd\u5b58\u5728\u672c\u5e94\u7528\u79c1\u6709\u76ee\u5f55\uff1b\u5bf9\u8bdd\u8fc7\u7a0b\u4e2d\u6a21\u578b\u4f1a\u6536\u5230\u4f60\u7684\u6307\u4ee4\u3001\u5de5\u4f5c\u533a\u6587\u4ef6\u5185\u5bb9\u4e0e\u5de5\u5177\u7ed3\u679c\uff0c\u5e76\u53d1\u9001\u5230\u4f60\u586b\u5199\u7684\u7aef\u70b9\u3002\u4f7f\u7528\u7b2c\u4e09\u65b9\u7aef\u70b9\u65f6\u8bf7\u9075\u5b88\u5176\u9690\u79c1\u653f\u7b56\uff1b\u4e0d\u5efa\u8bae\u5728\u5bf9\u8bdd\u4e2d\u7c98\u8d34\u5bc6\u94a5\u7b49\u654f\u611f\u4fe1\u606f\u3002", -8551024, 10.5f, false);
        note.setLineSpacing(0.0f, 1.35f);
        note.setPadding(0, Theme.dp((Context)this.host, 10.0f), 0, 0);
        box.addView((View)note);
        ScrollView sv = new ScrollView((Context)this.host);
        sv.addView((View)box, new ViewGroup.LayoutParams(-1, -2));
        new AlertDialog.Builder((Context)this.host).setTitle((CharSequence)"AI \u6a21\u578b\u4e0e\u5de5\u4f5c\u533a\u8bbe\u7f6e").setView((View)sv).setPositiveButton((CharSequence)"\u4fdd\u5b58", (d, w) -> {
            String rootRaw;
            this.config.endpoint = AiConfig.normalizeEndpoint(ep.getText().toString());
            this.config.apiKey = key.getText().toString().trim();
            this.config.model = model.getText().toString().trim();
            this.config.apiType = apiType.getText().toString().trim();
            if (this.config.apiType.isEmpty()) this.config.apiType = "openai";
            this.config.workspaceRoot = rootRaw = ws.getText().toString().trim();
            this.config.extraHeaders = headers.getText().toString().trim();
            this.config.save((Context)this.host);
            if (this.profiles != null) {
                ModelProfiles.Profile ap = this.profiles.active();
                ap.endpoint = this.config.endpoint;
                ap.keys = this.config.apiKey;
                ap.model = this.config.model;
                ap.extraHeaders = this.config.extraHeaders;
                ap.apiType = this.config.apiType;
                this.profiles.upsert(ap);
            }
            this.workspace = new AiWorkspace(new File(this.config.effectiveWorkspaceRoot((Context)this.host)));
            this.refreshHeader();
            if (this.welcomeCard != null && this.messages.isEmpty()) {
                this.rebuildChat();
            }
            this.toast("\u5df2\u4fdd\u5b58\uff0c\u6a21\u578b\uff1a" + this.config.model);
        }).setNegativeButton((CharSequence)"\u53d6\u6d88", null).show();
    }

    private TextView label(String s) {
        TextView t = ReverseUi.tv((Context)this.host, s, -7629666, 11.0f, false);
        t.setPadding(0, Theme.dp((Context)this.host, 10.0f), 0, Theme.dp((Context)this.host, 4.0f));
        return t;
    }

    private EditText field(String value, int inputType) {
        EditText e = new EditText((Context)this.host);
        e.setText((CharSequence)(value == null ? "" : value));
        e.setTextSize(12.5f);
        e.setTextColor(-1643021);
        e.setHintTextColor(-9537919);
        e.setInputType(inputType);
        e.setBackgroundColor(-15920873);
        e.setPadding(Theme.dp((Context)this.host, 9.0f), Theme.dp((Context)this.host, 8.0f), Theme.dp((Context)this.host, 9.0f), Theme.dp((Context)this.host, 8.0f));
        return e;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private void saveSession() {
        try {
            JSONArray arr = new JSONArray();
            List<AiMessage> list = this.messages;
            synchronized (list) {
                int from;
                for (int i = from = Math.max(0, this.messages.size() - 80); i < this.messages.size(); ++i) {
                    arr.put((Object)this.messages.get(i).toPersistJson());
                }
            }
            byte[] data = arr.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(this.sessionFile);){
                out.write(data);
            }
            this.persistAgentSession();
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    /** 同步保存到多会话存储（files/agent/sessions）。 */
    private void persistAgentSession() {
        if (this.sessions == null || this.messages.isEmpty()) return;
        try {
            if (this.sessionId == null || this.sessionId.isEmpty()) this.sessionId = "s" + System.currentTimeMillis();
            SessionStore.Session s = this.sessions.load(this.sessionId);
            if (s == null) {
                s = new SessionStore.Session();
                s.id = this.sessionId;
            }
            s.mode = this.agentMode == null ? "AGENT" : this.agentMode.name();
            if (s.name == null || s.name.isEmpty()) {
                String first = "";
                for (AiMessage m : this.messages) {
                    if ("user".equals(m.role) && m.content != null) {
                        first = m.content.trim();
                        break;
                    }
                }
                if (!first.isEmpty()) s.name = first.length() > 24 ? first.substring(0, 24) + "…" : first;
            }
            s.messages.clear();
            synchronized (this.messages) {
                s.messages.addAll(this.messages);
            }
            this.sessions.save(s);
        } catch (Exception ignored) {
        }
    }

    private void loadSession() {
        if (!this.sessionFile.isFile()) {
            return;
        }
        try {
            int from;
            byte[] data = AiStudioView.readAll(this.sessionFile);
            JSONArray arr = new JSONArray(new String(data, StandardCharsets.UTF_8));
            this.messages.clear();
            for (int i = from = Math.max(0, arr.length() - 40); i < arr.length(); ++i) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                AiMessage m = AiMessage.fromJson(o);
                if (!"user".equals(m.role) && !"assistant".equals(m.role) && !"tool".equals(m.role)) continue;
                this.messages.add(m);
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    private static byte[] readAll(File f) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(f);){
            int n;
            byte[] buf = new byte[8192];
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
        }
        return bos.toByteArray();
    }

    public void onDestroy() {
        AiChatClient.CancelToken t = this.cancelToken;
        if (t != null) {
            t.cancel();
        }
        if (this.exec != null) {
            this.exec.shutdownNow();
        }
        try {
            if (this.tts != null) this.tts.shutdown();
        } catch (Throwable ignored) {
        }
    }

    // ===== 供 AgentPanels / MainActivity 调用的入口 =====

    Activity act() {
        return this.host;
    }

    AiConfig cfg() {
        return this.config;
    }

    AiWorkspace ws() {
        return this.workspace;
    }

    List<AiMessage> msgs() {
        return this.messages;
    }

    ExecutorService execSvc() {
        return this.exec;
    }

    void uiPost(Runnable r) {
        this.ui.post(r);
    }

    void setInputText(String s) {
        this.ui.post(() -> {
            if (this.input == null) return;
            this.input.setText((CharSequence)(s == null ? "" : s));
            this.input.setSelection(this.input.getText().length());
            this.input.requestFocus();
        });
    }

    void uiNote(String s) {
        this.addSystemNote(s);
    }

    void uiToast(String s) {
        this.toast(s);
    }

    void uiRefresh() {
        this.refreshHeader();
        this.updateChangeCount();
    }

    void uiSave() {
        this.saveSession();
    }

    void uiRebuild() {
        this.rebuildChat();
    }

    void uiNotify(String rel) {
        this.notifyFileChanged(rel);
    }

    void uiStartRound() {
        this.startConversationRound();
    }

    void uiShowSettings() {
        this.showSettings();
    }

    /** 命令面板入口：打开模式选择。 */
    public void openModePicker() {
        AgentPanels.showModePicker(this);
    }

    /** 命令面板入口：打开 Agent 管理菜单。 */
    public void openAgentMenu() {
        AgentPanels.showAgentMenu(this);
    }

    /** 命令面板入口：重试上一轮。 */
    public void retryLastRound() {
        List<AiMessage> msgs = this.messages;
        if (this.busy) {
            this.toast("AI 正在执行，请先停止");
            return;
        }
        int idx = -1;
        synchronized (msgs) {
            for (int i = msgs.size() - 1; i >= 0; i--) {
                if ("user".equals(msgs.get(i).role)) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                this.toast("没有可重试的消息");
                return;
            }
            while (msgs.size() > idx + 1) msgs.remove(msgs.size() - 1);
        }
        this.rebuildChat();
        this.saveSession();
        this.addSystemNote("正在重试上一轮请求…");
        this.startConversationRound();
    }

    void setAgentMode(AgentMode m) {
        if (m == null) return;
        this.agentMode = m;
        this.agentPrefs().edit().putString("mode", m.name()).apply();
        if (this.modeBtn != null) this.modeBtn.setText((CharSequence)("模式 " + m.label));
        this.refreshHeader();
    }

    /** 在工作流 / 子智能体完成后，把结果追加为一条助手消息。 */
    void appendAssistantResult(final String text) {
        this.ui.post(() -> {
            AiMessage m = new AiMessage("assistant", text == null ? "" : text);
            synchronized (this.messages) {
                this.messages.add(m);
            }
            AssistantHolder h = this.addAssistantView(false, true);
            h.setFinal(m);
            this.updateWelcomeVisibility();
            this.saveSession();
        });
    }

    /** 打开一条历史会话（会话管理界面调用）。 */
    void openSession(final SessionStore.Session s) {
        this.ui.post(() -> {
            if (s == null) return;
            this.sessionId = s.id;
            this.setAgentMode(AgentMode.fromName(s.mode));
            synchronized (this.messages) {
                this.messages.clear();
                this.messages.addAll(s.messages);
            }
            this.rebuildChat();
            this.refreshHeader();
            this.toast("已打开会话：" + s.name);
        });
    }

    public boolean handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_VOICE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                ArrayList<String> res = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                if (res != null && !res.isEmpty()) {
                    String t = res.get(0);
                    String cur = this.input.getText() == null ? "" : this.input.getText().toString();
                    this.input.setText((CharSequence)(cur + t));
                    this.input.setSelection(this.input.getText().length());
                    this.toast("已识别：" + t);
                }
            } else {
                this.toast("未识别到语音");
            }
            return true;
        }
        if (requestCode == REQ_IMAGE) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                this.attachImage(data.getData());
            }
            return true;
        }
        return false;
    }

    /** 系统语音识别输入（RecognizerIntent，无需额外权限）。 */
    void startVoiceInput() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "说出要输入的内容");
            if (i.resolveActivity(this.host.getPackageManager()) == null) {
                this.toast("设备没有可用的语音识别服务");
                return;
            }
            this.host.startActivityForResult(i, REQ_VOICE);
        } catch (Exception e) {
            this.toast("无法启动语音识别：" + e.getMessage());
        }
    }

    /** 选择图片作为下一条消息的视觉附件。 */
    void pickImage() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            this.host.startActivityForResult(i, REQ_IMAGE);
        } catch (Exception e) {
            this.toast("无法打开图片选择器：" + e.getMessage());
        }
    }

    /** 应用一个模型档案到当前聊天配置。 */
    void applyProfile(ModelProfiles.Profile p) {
        if (p == null) return;
        String type = p.apiType == null || p.apiType.isEmpty() ? "openai" : p.apiType;
        this.config.apiType = type;
        if ("openai".equalsIgnoreCase(type)) this.config.endpoint = AiConfig.normalizeEndpoint(p.endpoint);
        else this.config.endpoint = p.endpoint == null ? "" : p.endpoint.trim();
        String[] keys = p.keyList();
        this.config.apiKey = keys.length > 0 ? keys[0] : "";
        this.config.model = p.model;
        this.config.extraHeaders = p.extraHeaders;
        this.config.save((Context)this.host);
        if (this.profiles != null) this.profiles.setActive(p.name);
        this.refreshHeader();
    }

    /** 新建一个空白会话。 */
    public void startNewSession() {
        this.ui.post(() -> {
            this.sessionId = "s" + System.currentTimeMillis();
            synchronized (this.messages) {
                this.messages.clear();
            }
            this.changeByCallId.clear();
            this.resultByCallId.clear();
            this.rebuildChat();
            this.updateWelcomeVisibility();
            this.refreshHeader();
            this.toast("已新建会话");
        });
    }

    void persistSessionNow() {
        this.persistAgentSession();
    }

    private void attachImage(Uri uri) {
        try {
            java.io.InputStream in = this.host.getContentResolver().openInputStream(uri);
            if (in == null) {
                this.toast("无法读取图片");
                return;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 4 * 1024 * 1024) break;
            }
            in.close();
            byte[] data = bos.toByteArray();
            if (data.length == 0) {
                this.toast("图片为空");
                return;
            }
            String mime = this.host.getContentResolver().getType(uri);
            if (mime == null || !mime.startsWith("image/")) mime = "image/png";
            String b64 = android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP);
            this.pendingImageDataUrl = "data:" + mime + ";base64," + b64;
            this.addSystemNote("已附加图片（约 " + (data.length / 1024) + " KB），发送下一条消息时会一并提交给模型");
        } catch (Exception e) {
            this.toast("读取图片失败：" + e.getMessage());
        }
    }

    /** 使用系统 TTS 朗读文本（长按助手回复触发）。 */
    void speakText(String text) {
        if (text == null || text.trim().isEmpty()) return;
        final String t = text.length() > 4000 ? text.substring(0, 4000) : text;
        try {
            if (this.tts == null) {
                this.tts = new TextToSpeech(this.host, status -> {
                    this.ttsReady = status == TextToSpeech.SUCCESS;
                    if (this.ttsReady) {
                        try {
                            int r = this.tts.setLanguage(Locale.CHINA);
                            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                                this.tts.setLanguage(Locale.US);
                            }
                            this.tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "agent");
                            this.ui.post(() -> this.toast("正在朗读"));
                        } catch (Throwable ignored) {
                        }
                    } else {
                        this.ui.post(() -> this.toast("设备没有可用的语音合成引擎"));
                    }
                });
                this.toast("正在初始化语音合成…");
            } else if (this.ttsReady) {
                this.tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "agent");
                this.toast("正在朗读");
            } else {
                this.toast("语音合成尚未就绪或不可用");
            }
        } catch (Throwable e) {
            this.toast("语音合成不可用");
        }
    }

    String agentStatsLine() {
        String mode = this.agentMode == null ? "Agent" : this.agentMode.label;
        int tk = this.lastPromptTokens + this.lastCompletionTokens;
        return "模式 " + mode + " · 轮次上限 " + this.agentMaxRounds() + " · Token 预算 " + this.agentBudget() + (tk > 0 ? " · 本次已用 " + tk + " tokens" : "") + (this.lastRoundMs > 0 ? " · 上轮耗时 " + this.lastRoundMs + " ms" : "");
    }

    private void toast(String s) {
        Toast.makeText((Context)this.host, (CharSequence)s, (int)0).show();
    }

    public static interface FileChangeListener {
        public void onWorkspaceFileChanged(String var1);
    }

    private final class AssistantHolder {
        LinearLayout card;
        TextView state;
        TextView contentView;
        TextView reasonView;
        StringBuilder content = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        StringBuilder reasoningShown = new StringBuilder();
        boolean finished;
        boolean collapsedReason;

        private AssistantHolder() {
        }

        void update() {
            if (this.reasoning.length() > 0) {
                this.reasonView.setVisibility(0);
                if (this.collapsedReason) {
                    this.reasonView.setMaxLines(3);
                    this.reasonView.setEllipsize(TextUtils.TruncateAt.END);
                } else {
                    this.reasonView.setMaxLines(Integer.MAX_VALUE);
                    this.reasonView.setEllipsize(null);
                }
                this.reasonView.setText((CharSequence)this.reasoning.toString().trim());
            } else {
                this.reasonView.setVisibility(8);
            }
            if (this.content.length() > 0) {
                this.contentView.setVisibility(0);
                this.contentView.setText(AiStudioView.this.formatMarkdown(this.content.toString(), -1643021));
            }
            AiStudioView.this.scrollBottom();
        }

        void setFinal(AiMessage m) {
            this.finished = true;
            this.content.setLength(0);
            this.reasoning.setLength(0);
            if (m.content != null) {
                this.content.append(m.content);
            }
            if (m.reasoning != null) {
                this.reasoning.append(m.reasoning);
            }
            this.collapsedReason = true;
            this.state.setText((CharSequence)"AI \u00b7 \u5b8c\u6210");
            this.state.setTextColor(-7629666);
            if (this.content.length() == 0 && this.reasoning.length() == 0) {
                this.contentView.setVisibility(0);
                this.contentView.setText((CharSequence)(m.toolCalls != null && !m.toolCalls.isEmpty() ? "\uff08\u8c03\u7528\u5de5\u5177\u4e2d\u2026\uff09" : "\uff08\u7a7a\u54cd\u5e94\uff09"));
            } else {
                this.update();
            }
        }
    }
}

