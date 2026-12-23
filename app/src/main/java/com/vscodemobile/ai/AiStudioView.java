package com.vscodemobile.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.Prefs;
import com.vscodemobile.reverse.ReverseUi;
import com.vscodemobile.util.Theme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * AI 协同工作室：应用内 AI 读写工作区代码，流式对话 + 工具调用 + 实时 diff + 一键撤销。
 * 通过 OpenAI 兼容协议接入任意模型端点（含 Operit 代理 / 本地反代 / Ollama 等）。
 */
public class AiStudioView extends LinearLayout {
    public interface FileChangeListener {
        void onWorkspaceFileChanged(String relPath);
    }

    private final Activity host;
    private FileChangeListener changeListener;
    private static final int MAX_TOOL_ROUNDS = 12;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService exec;
    private AiConfig config;
    private AiWorkspace workspace;
    private AiChatClient client;
    private final List<AiMessage> messages = new ArrayList<>();
    private final Map<String, AiWorkspace.Change> changeByCallId = new HashMap<>();
    private final Map<String, String> resultByCallId = new HashMap<>();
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

    public AiStudioView(Activity host, String currentFileRel) {
        super(host);
        this.host = host;
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG_EDITOR);
        setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        try {
            Theme.setUiScale(new Prefs(host).uiScale());
        } catch (Throwable ignored) {
        }
        exec = Executors.newSingleThreadExecutor();
        config = AiConfig.load(host);
        workspace = new AiWorkspace(new File(config.effectiveWorkspaceRoot(host)));
        client = new AiChatClient(host);
        sessionFile = new File(host.getFilesDir(), "ai/session.json");
        sessionFile.getParentFile().mkdirs();
        this.currentFileRel = currentFileRel == null ? "" : currentFileRel;
        addView(buildUi(), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        loadSession();
        refreshHeader();
        rebuildChat();
        updateChangeCount();
    }

    // ================================================================ 界面构建

    private View buildUi() {
        LinearLayout root = ReverseUi.vertical(host);
        root.setBackgroundColor(Theme.BG_EDITOR);

        LinearLayout bar = ReverseUi.horizontal(host);
        bar.setBackgroundColor(0xFF1B222C);
        bar.setPadding(Theme.dp(host, 10), Theme.dp(host, 6), Theme.dp(host, 8), Theme.dp(host, 6));
        wsPathView = ReverseUi.tv(host, "", 0xFF9ECBFF, 10.5f, true);
        wsPathView.setSingleLine(true);
        wsPathView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        bar.addView(wsPathView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button filesBtn = smallBtn("文件");
        filesBtn.setOnClickListener(v -> showWorkspaceFiles());
        Button switchBtn = smallBtn("切换");
        switchBtn.setOnClickListener(v -> showWorkspaceSwitcher());
        Button setBtn = smallBtn("设置");
        setBtn.setOnClickListener(v -> showSettings());
        bar.addView(filesBtn);
        bar.addView(filesBtnGap());
        bar.addView(switchBtn);
        bar.addView(filesBtnGap());
        bar.addView(setBtn);
        root.addView(bar);

        chatScroll = new ScrollView(host);
        chatScroll.setFillViewport(true);
        chatScroll.setBackgroundColor(Theme.BG_EDITOR);
        chatBox = ReverseUi.vertical(host);
        chatBox.setPadding(Theme.dp(host, 10), Theme.dp(host, 8), Theme.dp(host, 10), Theme.dp(host, 12));
        chatScroll.addView(chatBox, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(chatScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout quick = ReverseUi.horizontal(host);
        quick.setBackgroundColor(0xFF1B222C);
        quick.setPadding(Theme.dp(host, 8), Theme.dp(host, 4), Theme.dp(host, 8), Theme.dp(host, 4));
        changesBtn = smallBtn("修改 0");
        changesBtn.setOnClickListener(v -> showChanges());
        Button undoBtn = smallBtn("撤销最近");
        undoBtn.setOnClickListener(v -> undoLast());
        Button revertBtn = smallBtn("全部还原");
        revertBtn.setOnClickListener(v -> confirmRevertAll());
        Button clearBtn = smallBtn("清空对话");
        clearBtn.setOnClickListener(v -> confirmClear());
        quick.addView(changesBtn);
        quick.addView(filesBtnGap());
        quick.addView(undoBtn);
        quick.addView(filesBtnGap());
        quick.addView(revertBtn);
        quick.addView(filesBtnGap());
        quick.addView(clearBtn);
        root.addView(quick);

        LinearLayout inputBar = ReverseUi.horizontal(host);
        inputBar.setBackgroundColor(0xFF252526);
        inputBar.setPadding(Theme.dp(host, 8), Theme.dp(host, 6), Theme.dp(host, 8), Theme.dp(host, 6));
        input = new EditText(host);
        input.setHint("让 AI 修改工作区代码，例如：给 index.html 增加深色模式切换");
        input.setHintTextColor(0xFF7D8590);
        input.setTextColor(0xFFE6EDF3);
        input.setTextSize(13);
        input.setBackgroundColor(0xFF0D1117);
        input.setPadding(Theme.dp(host, 10), Theme.dp(host, 8), Theme.dp(host, 10), Theme.dp(host, 8));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(1);
        input.setMaxLines(4);
        input.setSingleLine(false);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.rightMargin = Theme.dp(host, 6);
        inputBar.addView(input, ilp);
        sendBtn = ReverseUi.btn(host, "发送", true);
        sendBtn.setOnClickListener(v -> onSendClicked());
        inputBar.addView(sendBtn);
        root.addView(inputBar);
        return root;
    }

    private Button smallBtn(String text) {
        Button b = ReverseUi.btn(host, text, false);
        b.setTextSize(11);
        b.setPadding(Theme.dp(host, 8), Theme.dp(host, 5), Theme.dp(host, 8), Theme.dp(host, 5));
        return b;
    }

    private View filesBtnGap() {
        return ReverseUi.gap(host, 6);
    }

    private void refreshHeader() {
        headerMeta = null;
        wsPathView.setText("工作区 " + workspace.rootPath());
        String extra = (currentFileRel == null || currentFileRel.isEmpty()) ? "" : " · 当前文件 " + currentFileRel;
        // 顶栏副标题通过重新设置标题不方便，这里在欢迎卡中展示配置信息；同时更新窗口标题供最近任务识别
        if (config == null) return;
        String ep = AiConfig.normalizeEndpoint(config.endpoint);
        try {
            java.net.URL u = new java.net.URL(ep);
            String host = u.getHost();
            mModelLine = "模型 " + config.model + " · " + host + extra;
        } catch (Exception e) {
            mModelLine = "模型 " + config.model + extra;
        }
    }

    private String mModelLine = "";

    public void setFileChangeListener(FileChangeListener l) {
        changeListener = l;
    }

    private void notifyFileChanged(String relPath) {
        FileChangeListener l = changeListener;
        if (l != null && relPath != null && !relPath.isEmpty()) {
            try {
                l.onWorkspaceFileChanged(relPath);
            } catch (Exception ignored) {
            }
        }
    }

    public String currentWorkspacePath() {
        return workspace == null ? "" : workspace.rootPath();
    }

    public void setCurrentFileRel(String rel) {
        currentFileRel = rel == null ? "" : rel;
        refreshHeader();
    }

    /** 宿主把 AI 工作区绑定到编辑器当前打开的本地目录（不写入持久化偏好，避免污染默认设置）。 */
    public void bindWorkspace(File dir) {
        if (dir == null) return;
        try {
            File canon = dir.getCanonicalFile();
            if (!canon.exists()) canon.mkdirs();
            if (!canon.isDirectory()) return;
            if (workspace != null && workspace.rootPath().equals(canon.getAbsolutePath())) {
                refreshHeader();
                return;
            }
            if (busy) return;
            workspace = new AiWorkspace(canon);
            refreshHeader();
            updateChangeCount();
            if (messages.isEmpty()) rebuildChat();
        } catch (Exception ignored) {
        }
    }

    /** 由宿主页面注入当前 APK 项目目录，AI 可一键切换到反编译/解包目录。 */
    public void setProjectWorkspace(String label, String path) {
        extraRootLabel = label == null ? "" : label;
        extraRootPath = path == null ? "" : path;
    }

    public boolean isBusy() {
        return busy;
    }

    private void showWorkspaceSwitcher() {
        if (busy) {
            toast("AI 正在执行，请先停止");
            return;
        }
        final java.util.List<String[]> opts = new java.util.ArrayList<>();
        final String def = new File(host.getFilesDir(), "workspace").getAbsolutePath();
        opts.add(new String[]{"默认代码工作区", def, "1"});
        if (!extraRootPath.isEmpty() && new File(extraRootPath).isDirectory()) {
            opts.add(new String[]{"当前 APK 项目：" + extraRootLabel, extraRootPath, "0"});
        }
        opts.add(new String[]{"手动输入目录…", "", "0"});
        String[] names = new String[opts.size()];
        for (int i = 0; i < opts.size(); i++) names[i] = opts.get(i)[0] + "\n" + (opts.get(i)[1].isEmpty() ? "" : opts.get(i)[1]);
        new AlertDialog.Builder(host)
                .setTitle("切换 AI 工作区")
                .setItems(names, (d, which) -> {
                    String[] pick = opts.get(which);
                    if (pick[1].isEmpty()) {
                        promptManualWorkspace();
                    } else {
                        applyWorkspace(new File(pick[1]), "1".equals(pick[2]));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void promptManualWorkspace() {
        final EditText et = new EditText(host);
        et.setText(workspace.rootPath());
        et.setTextSize(12.5f);
        et.setTextColor(0xFFE6EDF3);
        et.setBackgroundColor(0xFF0D1117);
        et.setPadding(Theme.dp(host, 10), Theme.dp(host, 8), Theme.dp(host, 10), Theme.dp(host, 8));
        new AlertDialog.Builder(host)
                .setTitle("输入工作区根目录（绝对路径或 files 下相对路径）")
                .setView(et)
                .setPositiveButton("切换", (d, w) -> {
                    String p = et.getText().toString().trim();
                    if (p.isEmpty()) return;
                    File f = p.startsWith("/") ? new File(p) : new File(host.getFilesDir(), p);
                    applyWorkspace(f, f.getAbsolutePath().equals(defPath()));
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String defPath() {
        return new File(host.getFilesDir(), "workspace").getAbsolutePath();
    }

    private void applyWorkspace(File dir, boolean isDefault) {
        if (!dir.exists()) dir.mkdirs();
        if (!dir.isDirectory()) {
            toast("不是有效目录：" + dir.getAbsolutePath());
            return;
        }
        config.workspaceRoot = isDefault ? "" : dir.getAbsolutePath();
        config.save(host);
        workspace = new AiWorkspace(dir);
        refreshHeader();
        updateChangeCount();
        if (messages.isEmpty()) rebuildChat();
        toast("工作区已切换：" + dir.getAbsolutePath());
    }


    // ================================================================ 欢迎卡 / 消息渲染

    private View makeWelcomeCard() {
        LinearLayout card = cardView(0xFF161E28, 0xFF2D3A4A);
        card.addView(ReverseUi.tv(host, "AI 协同工作室", 0xFFE6EDF3, 15, false));
        ((TextView) card.getChildAt(card.getChildCount() - 1)).setTypeface(Typeface.DEFAULT_BOLD);
        TextView desc = ReverseUi.tv(host,
                "AI 可以直接读写当前工作区里的代码：先读文件、再改代码，每次修改都会在对话里实时显示 diff，并支持一键撤销。\n\n"
                        + "工作方式：调用你配置的任意 OpenAI 兼容模型端点（OpenAI / DeepSeek / 通义 / OpenRouter / Ollama / Operit 本地反代等），由模型通过工具调用操作工作区；全部改动都在本机完成，不上传其他内容。",
                0xFF9AA7B4, 12, false);
        desc.setLineSpacing(0, 1.45f);
        desc.setPadding(0, Theme.dp(host, 6), 0, Theme.dp(host, 8));
        card.addView(desc);
        TextView cfg = ReverseUi.tv(host, mModelLine, 0xFF79C0FF, 11, true);
        cfg.setPadding(0, 0, 0, Theme.dp(host, 8));
        card.addView(cfg);
        if (!config.isConfigured() || (config.apiKey == null || config.apiKey.trim().isEmpty())) {
            TextView warn = ReverseUi.tv(host, "尚未填写 API Key：如果使用云端模型请先在「设置」里填写；本地 Ollama / Operit 反代可留空。", 0xFFE3B341, 11, false);
            warn.setPadding(0, 0, 0, Theme.dp(host, 6));
            card.addView(warn);
        }
        LinearLayout row = ReverseUi.horizontal(host);
        Button setBtn = ReverseUi.btn(host, "配置模型", true);
        setBtn.setOnClickListener(v -> showSettings());
        Button fileBtn = ReverseUi.btn(host, "查看工作区文件", false);
        fileBtn.setOnClickListener(v -> showWorkspaceFiles());
        row.addView(setBtn);
        row.addView(ReverseUi.gap(host, 8));
        row.addView(fileBtn);
        card.addView(row);

        TextView chipsTitle = ReverseUi.tv(host, "试试这些指令", 0xFF8B949E, 11, false);
        chipsTitle.setPadding(0, Theme.dp(host, 12), 0, Theme.dp(host, 4));
        card.addView(chipsTitle);
        String[] examples = new String[]{
                "先列出工作区文件，读一下主要文件，告诉我这个项目能做什么",
                "检查工作区里的代码有没有明显 bug，直接修改并说明原因",
                "给现有网页加一个深色模式切换按钮，保持原有风格",
                "在工作区创建一个 index.html，做一个简洁的待办事项工具"
        };
        for (String ex : examples) {
            TextView chip = ReverseUi.tv(host, "› " + ex, 0xFF58A6FF, 12, false);
            chip.setPadding(Theme.dp(host, 8), Theme.dp(host, 8), Theme.dp(host, 8), Theme.dp(host, 8));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF0D1117);
            bg.setStroke(Math.max(1, Theme.dp(host, 1)), 0xFF26374A);
            bg.setCornerRadius(Theme.dpf(host, 6));
            chip.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Theme.dp(host, 5);
            chip.setOnClickListener(v -> {
                input.setText(ex);
                input.setSelection(input.getText().length());
                input.requestFocus();
            });
            card.addView(chip, lp);
        }
        return card;
    }

    private LinearLayout cardView(int color, int stroke) {
        LinearLayout l = ReverseUi.vertical(host);
        l.setPadding(Theme.dp(host, 11), Theme.dp(host, 10), Theme.dp(host, 11), Theme.dp(host, 10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setStroke(Math.max(1, Theme.dp(host, 1)), stroke);
        g.setCornerRadius(Theme.dpf(host, 8));
        l.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(host, 8);
        l.setLayoutParams(lp);
        return l;
    }

    private void rebuildChat() {
        chatBox.removeAllViews();
        welcomeCard = makeWelcomeCard();
        chatBox.addView(welcomeCard);
        for (AiMessage m : messages) {
            if ("user".equals(m.role)) {
                addUserView(m.content, false);
            } else if ("assistant".equals(m.role)) {
                if ((m.content != null && !m.content.isEmpty()) || (m.reasoning != null && !m.reasoning.isEmpty())) {
                    AssistantHolder h = addAssistantView(false, false);
                    h.setFinal(m);
                } else if (m.toolCalls != null && !m.toolCalls.isEmpty()) {
                    // 不展示纯 tool_calls 的中间消息，工具结果行会单独显示
                }
            } else if ("tool".equals(m.role)) {
                AiWorkspace.Change c = changeByCallId.get(m.toolCallId);
                addToolRow(m.name, "", m.content, c, false);
            }
        }
        updateWelcomeVisibility();
        scrollBottom();
    }

    private void updateWelcomeVisibility() {
        if (welcomeCard != null) welcomeCard.setVisibility(messages.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) host.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    private void scrollBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void addUserView(String text, boolean scroll) {
        LinearLayout card = cardView(0xFF1E2A3A, 0xFF2E4057);
        TextView role = ReverseUi.tv(host, "你", 0xFF79C0FF, 10.5f, false);
        role.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(role);
        TextView tv = ReverseUi.tv(host, text == null ? "" : text, 0xFFE6EDF3, 13.5f, false);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(0, 1.45f);
        tv.setPadding(0, Theme.dp(host, 4), 0, 0);
        card.addView(tv);
        chatBox.addView(card);
        if (scroll) scrollBottom();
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

        void update() {
            if (reasoning.length() > 0) {
                reasonView.setVisibility(View.VISIBLE);
                if (collapsedReason) {
                    reasonView.setMaxLines(3);
                    reasonView.setEllipsize(TextUtils.TruncateAt.END);
                } else {
                    reasonView.setMaxLines(Integer.MAX_VALUE);
                    reasonView.setEllipsize(null);
                }
                reasonView.setText(reasoning.toString().trim());
            } else {
                reasonView.setVisibility(View.GONE);
            }
            if (content.length() > 0) {
                contentView.setVisibility(View.VISIBLE);
                contentView.setText(formatMarkdown(content.toString(), 0xFFE6EDF3));
            }
            scrollBottom();
        }

        void setFinal(AiMessage m) {
            finished = true;
            content.setLength(0);
            reasoning.setLength(0);
            if (m.content != null) content.append(m.content);
            if (m.reasoning != null) reasoning.append(m.reasoning);
            collapsedReason = true;
            state.setText("AI · 完成");
            state.setTextColor(0xFF8B949E);
            if (content.length() == 0 && reasoning.length() == 0) {
                contentView.setVisibility(View.VISIBLE);
                contentView.setText(m.toolCalls != null && !m.toolCalls.isEmpty() ? "（调用工具中…）" : "（空响应）");
            } else {
                update();
            }
        }
    }

    private AssistantHolder addAssistantView(boolean streaming, boolean scroll) {
        AssistantHolder h = new AssistantHolder();
        h.card = cardView(0xFF161B22, 0xFF2D333B);
        LinearLayout top = ReverseUi.horizontal(host);
        TextView role = ReverseUi.tv(host, "AI 助手", 0xFF7EE787, 10.5f, false);
        role.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(role);
        h.state = ReverseUi.tv(host, streaming ? "正在思考…" : "AI", 0xFF8B949E, 10.5f, false);
        h.state.setPadding(Theme.dp(host, 8), 0, 0, 0);
        top.addView(h.state);
        h.card.addView(top);
        h.reasonView = ReverseUi.tv(host, "", 0xFF7D8590, 11.5f, false);
        h.reasonView.setLineSpacing(0, 1.4f);
        h.reasonView.setPadding(Theme.dp(host, 8), Theme.dp(host, 6), Theme.dp(host, 8), Theme.dp(host, 6));
        GradientDrawable rbg = new GradientDrawable();
        rbg.setColor(0xFF0D1117);
        rbg.setCornerRadius(Theme.dpf(host, 5));
        h.reasonView.setBackground(rbg);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Theme.dp(host, 6);
        h.reasonView.setVisibility(View.GONE);
        h.reasonView.setOnClickListener(v -> {
            if (h.reasoning.length() == 0) return;
            h.collapsedReason = !h.collapsedReason;
            h.update();
        });
        h.card.addView(h.reasonView, rlp);
        h.contentView = ReverseUi.tv(host, "", 0xFFE6EDF3, 13.5f, false);
        h.contentView.setLineSpacing(0, 1.5f);
        h.contentView.setTextIsSelectable(true);
        h.contentView.setPadding(0, Theme.dp(host, 6), 0, Theme.dp(host, 2));
        h.contentView.setVisibility(View.GONE);
        h.card.addView(h.contentView);
        chatBox.addView(h.card);
        if (scroll) scrollBottom();
        return h;
    }

    private void addErrorView(String text) {
        LinearLayout card = cardView(0xFF2A1717, 0xFF5C2626);
        TextView title = ReverseUi.tv(host, "请求失败", 0xFFFF7B72, 11, false);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);
        TextView tv = ReverseUi.tv(host, text, 0xFFFFB4A9, 12.5f, false);
        tv.setLineSpacing(0, 1.4f);
        tv.setTextIsSelectable(true);
        tv.setPadding(0, Theme.dp(host, 4), 0, 0);
        card.addView(tv);
        chatBox.addView(card);
        scrollBottom();
    }

    private void addSystemNote(String text) {
        TextView tv = ReverseUi.tv(host, text, 0xFF8B949E, 11, false);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, Theme.dp(host, 4), 0, Theme.dp(host, 8));
        chatBox.addView(tv);
        scrollBottom();
    }

    private void addToolRow(String name, String argsJson, String result, AiWorkspace.Change change, boolean scroll) {
        String n = name == null ? "" : name;
        boolean modify = n.equals("write_file") || n.equals("replace_in_file");
        boolean error = result != null && result.startsWith("错误");
        LinearLayout card = cardView(0xFF121922, error ? 0xFF5C2626 : (modify ? 0xFF1F3A2C : 0xFF223042));
        String title;
        if (n.equals("write_file")) title = "写入文件";
        else if (n.equals("replace_in_file")) title = "替换代码";
        else if (n.equals("read_file")) title = "读取文件";
        else if (n.equals("list_files")) title = "查看目录";
        else if (n.equals("search_code")) title = "搜索代码";
        else title = n;
        String summary = "";
        String path = "";
        try {
            JSONObject a = new JSONObject(argsJson == null || argsJson.trim().isEmpty() ? "{}" : argsJson);
            path = a.optString("path", "");
            if (n.equals("search_code")) path = "“" + a.optString("query", "") + "”" + (path.isEmpty() ? "" : " @ " + path);
        } catch (Exception ignored) {
        }
        if (modify && change != null) {
            summary = change.path + "    +" + change.added + "  -" + change.removed;
        } else if (n.equals("read_file")) {
            summary = (change != null ? change.path : path) + "    " + (result == null ? 0 : result.length()) + " 字符";
        } else if (n.equals("list_files")) {
            int lines = result == null ? 0 : result.split("\n").length;
            summary = (path.isEmpty() ? "." : path) + "    " + lines + " 行";
        } else if (n.equals("search_code")) {
            summary = path + "    " + (result == null || result.startsWith("未找到") ? "无匹配" : "有匹配");
        } else if (error && result != null) {
            summary = result.length() > 120 ? result.substring(0, 120) + "…" : result;
        } else {
            summary = path;
        }

        LinearLayout head = ReverseUi.horizontal(host);
        TextView tag = ReverseUi.tv(host, title, error ? 0xFFFF7B72 : (modify ? 0xFF7EE787 : 0xFF79C0FF), 10.5f, false);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(tag);
        TextView sum = ReverseUi.tv(host, "  " + summary, 0xFFC9D1D9, 11.5f, true);
        sum.setSingleLine(true);
        sum.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        head.addView(sum, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        if (modify && change != null) {
            List<AiWorkspace.DiffRow> rows = AiWorkspace.buildDiff(change.before, change.after, 1);
            TextView diffView = ReverseUi.tv(host, "", 0xFFC9D1D9, 10.5f, true);
            diffView.setLineSpacing(0, 1.35f);
            diffView.setPadding(Theme.dp(host, 8), Theme.dp(host, 7), Theme.dp(host, 8), Theme.dp(host, 7));
            GradientDrawable dbg = new GradientDrawable();
            dbg.setColor(0xFF0D1117);
            dbg.setCornerRadius(Theme.dpf(host, 5));
            diffView.setBackground(dbg);
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int shown = 0;
            for (AiWorkspace.DiffRow r : rows) {
                if (shown >= 18) {
                    sb.append("… 共 ").append(String.valueOf(rows.size())).append(" 行，点击查看完整 diff\n");
                    break;
                }
                appendDiffRow(sb, r);
                shown++;
            }
            diffView.setText(sb);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Theme.dp(host, 7);
            card.addView(diffView, dlp);
            TextView hint = ReverseUi.tv(host, "点击查看完整 diff · 可在下方「撤销最近」恢复", 0xFF7D8590, 10, false);
            hint.setPadding(0, Theme.dp(host, 4), 0, 0);
            card.addView(hint);
        } else if (n.equals("read_file") && result != null) {
            String preview = result.length() > 260 ? result.substring(0, 260) + "…" : result;
            TextView pv = ReverseUi.tv(host, preview, 0xFF9DA7B3, 10.5f, true);
            pv.setPadding(Theme.dp(host, 6), Theme.dp(host, 4), 0, 0);
            pv.setMaxLines(4);
            pv.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(pv);
        }

        final AiWorkspace.Change fc = change;
        final String fr = result;
        card.setClickable(true);
        card.setOnClickListener(v -> {
            if (fc != null) showDiff(fc);
            else showToolResult(title, fr);
        });
        chatBox.addView(card);
        if (scroll) scrollBottom();
    }

    private void appendDiffRow(SpannableStringBuilder sb, AiWorkspace.DiffRow r) {
        int start = sb.length();
        if (r.type == '@') sb.append(r.text).append('\n');
        else sb.append(r.type).append(' ').append(r.text == null ? "" : r.text).append('\n');
        int end = sb.length();
        if (r.type == '+') {
            sb.setSpan(new ForegroundColorSpan(0xFF7EE787), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new BackgroundColorSpan(0xFF12261A), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else if (r.type == '-') {
            sb.setSpan(new ForegroundColorSpan(0xFFFF9C95), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new BackgroundColorSpan(0xFF2B1618), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else if (r.type == '@') {
            sb.setSpan(new ForegroundColorSpan(0xFF79C0FF), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else {
            sb.setSpan(new ForegroundColorSpan(0xFF8B949E), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    // ================================================================ Markdown 轻量渲染

    private CharSequence formatMarkdown(String text, int baseColor) {
        if (text == null) return "";
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = text.split("\n", -1);
        boolean inCode = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                inCode = !inCode;
                continue;
            }
            if (inCode) {
                int s = out.length();
                out.append(line).append('\n');
                out.setSpan(new TypefaceSpan("monospace"), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(0xFF0D1117), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(0.93f), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(0xFF9ECBFF), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            boolean heading = trimmed.startsWith("#");
            if (heading) {
                int cut = 0;
                while (cut < trimmed.length() && trimmed.charAt(cut) == '#') cut++;
                line = trimmed.substring(cut).trim();
            }
            appendInline(out, line, baseColor);
            out.append('\n');
            if (heading) {
                int s = out.length() - line.length() - 1;
                out.setSpan(new StyleSpan(Typeface.BOLD), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(1.1f), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (out.length() > 0 && out.charAt(out.length() - 1) == '\n') out.delete(out.length() - 1, out.length());
        return out;
    }

    private void appendInline(SpannableStringBuilder out, String line, int baseColor) {
        int i = 0;
        while (i < line.length()) {
            if (line.startsWith("**", i)) {
                int end = line.indexOf("**", i + 2);
                if (end > i) {
                    int s = out.length();
                    out.append(line, i + 2, end);
                    out.setSpan(new StyleSpan(Typeface.BOLD), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            if (line.charAt(i) == '`') {
                int end = line.indexOf('`', i + 1);
                if (end > i) {
                    int s = out.length();
                    out.append(line, i + 1, end);
                    out.setSpan(new TypefaceSpan("monospace"), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new ForegroundColorSpan(0xFF79C0FF), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new BackgroundColorSpan(0xFF0D1117), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            out.append(line.charAt(i));
            i++;
        }
    }

    // ================================================================ 发送与工具循环

    private void onSendClicked() {
        if (busy) {
            cancelCurrent();
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            toast("请输入指令");
            return;
        }
        if (!config.isConfigured()) {
            toast("请先配置模型端点与模型名");
            showSettings();
            return;
        }
        input.setText("");
        hideKeyboard();
        AiMessage um = AiMessage.user(text);
        messages.add(um);
        updateWelcomeVisibility();
        addUserView(text, true);
        saveSession();
        startConversationRound();
    }

    private void cancelCurrent() {
        AiChatClient.CancelToken t = cancelToken;
        if (t != null) t.cancel();
        sendBtn.setText("停止中…");
        sendBtn.setEnabled(false);
    }

    private void setBusyUi(boolean b) {
        busy = b;
        sendBtn.setText(b ? "停止" : "发送");
        sendBtn.setEnabled(true);
        sendBtn.setBackground(ReverseUi.chipBg(host, b ? 0xFF6E2B2B : Theme.ACCENT, b ? 0xFF8B3A3A : 0xFF1F9CF0));
    }

    private void startConversationRound() {
        if (busy) return;
        cancelToken = new AiChatClient.CancelToken();
        setBusyUi(true);
        final AiChatClient.CancelToken token = cancelToken;
        exec.execute(() -> runConversation(token));
    }

    private void runConversation(final AiChatClient.CancelToken token) {
        try {
            for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
                if (token.isCancelled()) throw new java.io.IOException("已取消");
                final AssistantHolder[] holderRef = new AssistantHolder[1];
                runOnMainBlocking(() -> {
                    if (messages.isEmpty()) updateWelcomeVisibility();
                    holderRef[0] = addAssistantView(true, true);
                });
                final AssistantHolder holder = holderRef[0];
                final List<AiMessage> request = new ArrayList<>();
                request.add(AiMessage.system(buildSystemPrompt()));
                synchronized (messages) {
                    request.addAll(messages);
                }
                AiChatClient.Result res;
                try {
                    res = client.chat(config, request, AiWorkspace.toolDefinitions(), new AiChatClient.StreamListener() {
                        @Override
                        public void onDelta(String contentDelta) {
                            ui.post(() -> {
                                holder.content.append(contentDelta);
                                holder.state.setText("正在生成…");
                                holder.update();
                            });
                        }

                        @Override
                        public void onReasoningDelta(String reasoningDelta) {
                            ui.post(() -> {
                                holder.reasoning.append(reasoningDelta);
                                holder.state.setText("正在思考…");
                                holder.collapsedReason = false;
                                holder.update();
                            });
                        }

                        @Override
                        public void onToolName(String id, String name) {
                            ui.post(() -> holder.state.setText("准备调用工具：" + name));
                        }
                    }, token);
                } catch (Exception e) {
                    if (token.isCancelled()) {
                        runOnMainBlocking(() -> {
                            holder.finished = true;
                            holder.state.setText("AI · 已停止");
                            if (holder.content.length() == 0) holder.contentView.setVisibility(View.GONE);
                        });
                        return;
                    }
                    final String em = friendlyError(e);
                    runOnMainBlocking(() -> {
                        chatBox.removeView(holder.card);
                        addErrorView(em);
                    });
                    return;
                }
                final AiMessage assistant = res.message;
                final AiChatClient.Result fres = res;
                runOnMainBlocking(() -> {
                    holder.setFinal(assistant);
                    synchronized (messages) {
                        messages.add(assistant);
                    }
                    saveSession();
                });
                if (assistant.toolCalls == null || assistant.toolCalls.isEmpty()) {
                    return;
                }
                // 依次执行工具调用
                for (AiMessage.ToolCall tc : assistant.toolCalls) {
                    if (token.isCancelled()) throw new java.io.IOException("已取消");
                    final String[] stateRef = new String[1];
                    runOnMainBlocking(() -> stateRef[0] = "执行工具 " + tc.name + "…");
                    List<AiWorkspace.Change> made = new ArrayList<>();
                    String toolResult = workspace.executeTool(tc.name, tc.arguments, made);
                    final AiWorkspace.Change change = made.isEmpty() ? null : made.get(made.size() - 1);
                    if (change != null) changeByCallId.put(tc.id, change);
                    resultByCallId.put(tc.id, toolResult);
                    final AiMessage toolMsg = AiMessage.toolResult(tc.id, tc.name, toolResult);
                    runOnMainBlocking(() -> {
                        synchronized (messages) {
                            messages.add(toolMsg);
                        }
                        addToolRow(tc.name, tc.arguments, toolResult, change, true);
                        updateChangeCount();
                        saveSession();
                        if (change != null) notifyFileChanged(change.path);
                    });
                }
            }
            runOnMainBlocking(() -> addSystemNote("已达到单轮最大工具调用次数（" + MAX_TOOL_ROUNDS + " 轮），已停止。可继续发送指令。"));
        } catch (Exception e) {
            if (!token.isCancelled()) {
                final String em = friendlyError(e);
                runOnMainBlocking(() -> addErrorView(em));
            }
        } finally {
            runOnMainBlocking(() -> {
                if (cancelToken == token) {
                    setBusyUi(false);
                    cancelToken = null;
                }
            });
        }
    }

    private String buildSystemPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("你是集成在 Android 开发应用 VS Code PE 里的 AI 协同编程助手，可以调用工具直接读写用户当前工作区。\n");
        sb.append("工作区根目录：").append(workspace.rootPath()).append("\n");
        if (currentFileRel != null && !currentFileRel.isEmpty()) {
            sb.append("用户当前在编辑器中打开的文件（相对路径）：").append(currentFileRel).append("\n");
        }
        // 附上轻量目录快照，帮助模型第一轮就了解工程
        List<AiWorkspace.FileItem> items = workspace.listFiles(60);
        if (items.isEmpty()) {
            sb.append("工作区当前为空。\n");
        } else {
            sb.append("工作区文件快照（最多 60 项，最新状态以 list_files 为准）：\n");
            for (AiWorkspace.FileItem it : items) {
                sb.append(it.dir ? "[D] " : "    ").append(it.path);
                if (!it.dir) sb.append(" (").append(it.size).append(" B)");
                sb.append('\n');
            }
        }
        sb.append("\n工作规则：\n");
        sb.append("1. 修改前先用 list_files / read_file / search_code 了解项目与原文，不要凭空猜测文件内容。\n");
        sb.append("2. 修改已有文件优先用 replace_in_file 做精确局部替换；新文件或需要整文件重写时才用 write_file。\n");
        sb.append("3. 路径一律使用工作区相对路径；不要尝试访问工作区以外的路径。\n");
        sb.append("4. 每次修改都会立即生效并展示给用户；完成后简洁说明改了哪些文件、改了什么、为什么。\n");
        sb.append("5. 如果工具返回错误，先读取错误信息并修正参数或重新读取文件，不要重复同样的失败调用。\n");
        sb.append("6. 回答使用中文，直接、清晰，不要输出寒暄。只处理代码与工程相关任务。\n");
        return sb.toString();
    }

    private String friendlyError(Exception e) {
        String m = e.getMessage();
        if (m == null) m = e.toString();
        String low = m.toLowerCase(Locale.US);
        StringBuilder sb = new StringBuilder();
        sb.append(m);
        if (low.contains("http 401") || low.contains("unauthorized") || low.contains("invalid api key")) {
            sb.append("\n\n建议：检查「设置」里的 API Key 是否正确、是否有该模型权限。");
        } else if (low.contains("http 404")) {
            sb.append("\n\n建议：检查接口地址是否补全为 /chat/completions，以及模型名是否存在于该服务商。");
        } else if (low.contains("http 429")) {
            sb.append("\n\n建议：触发了速率或额度限制，稍后重试或更换模型/端点。");
        } else if (low.contains("connect") || low.contains("connection") || low.contains("failed to connect") || low.contains("timeout")) {
            sb.append("\n\n建议：检查网络与端点地址；若使用 Operit / Ollama 本地端点，确认本地服务已启动且端口可访问（如 http://127.0.0.1:11434/v1/chat/completions）。");
        } else if (low.contains("unsupported") || low.contains("tools")) {
            sb.append("\n\n建议：当前模型可能不支持工具调用（tools）。请换用支持 function calling 的模型，例如 deepseek-chat、qwen-plus、gpt-4o-mini 等。");
        }
        return sb.toString();
    }

    private void runOnMainBlocking(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        ui.post(() -> {
            try {
                r.run();
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ================================================================ 修改记录 / diff / 撤销

    private void updateChangeCount() {
        int n = workspace == null ? 0 : workspace.changes().size();
        changesBtn.setText("修改 " + n);
    }

    private void showChanges() {
        List<AiWorkspace.Change> list = workspace.changes();
        if (list.isEmpty()) {
            toast("本次会话还没有修改过文件");
            return;
        }
        String[] items = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            AiWorkspace.Change c = list.get(i);
            items[i] = AiWorkspace.timeLabel(c.time) + "  " + c.tool + "  " + c.path + "  +" + c.added + " -" + c.removed;
        }
        new AlertDialog.Builder(host)
                .setTitle("本次会话的修改记录（" + list.size() + "）")
                .setItems(items, (d, which) -> showDiff(list.get(which)))
                .setPositiveButton("关闭", null)
                .setNeutralButton("全部还原", (d, w) -> confirmRevertAll())
                .show();
    }

    private void showDiff(final AiWorkspace.Change c) {
        if (c == null) return;
        List<AiWorkspace.DiffRow> rows = AiWorkspace.buildDiff(c.before, c.after, 3);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (!c.existedBefore) {
            int s = sb.length();
            sb.append("新建文件\n").append('\n');
            sb.setSpan(new ForegroundColorSpan(0xFF7EE787), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int shown = 0;
        for (AiWorkspace.DiffRow r : rows) {
            if (shown >= 1500) {
                sb.append("…（diff 过长，仅显示前 1500 行）\n");
                break;
            }
            appendDiffRow(sb, r);
            shown++;
        }
        if (rows.isEmpty()) sb.append(c.existedBefore ? "（内容未变化）\n" : "（空文件）\n");
        TextView tv = ReverseUi.tv(host, "", 0xFFE6EDF3, 11, true);
        tv.setText(sb);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(0, 1.35f);
        tv.setPadding(Theme.dp(host, 10), Theme.dp(host, 10), Theme.dp(host, 10), Theme.dp(host, 10));
        tv.setBackgroundColor(0xFF0D1117);
        ScrollView sv = new ScrollView(host);
        sv.setFillViewport(true);
        sv.addView(tv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(host);
        b.setTitle(c.path + "    +" + c.added + " -" + c.removed);
        b.setView(sv);
        b.setPositiveButton("关闭", null);
        final boolean isLatest = !workspace.changes().isEmpty()
                && workspace.changes().get(workspace.changes().size() - 1).id.equals(c.id);
        if (isLatest) {
            b.setNegativeButton("撤销这次修改", (d, w) -> undoLast());
        }
        b.show();
    }

    private void showToolResult(String title, String result) {
        String text = result == null ? "" : result;
        if (text.length() > 60000) text = text.substring(0, 60000) + "\n…（内容过长，已截断）";
        TextView tv = ReverseUi.tv(host, text, 0xFFE6EDF3, 11, true);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(0, 1.35f);
        tv.setPadding(Theme.dp(host, 10), Theme.dp(host, 10), Theme.dp(host, 10), Theme.dp(host, 10));
        tv.setBackgroundColor(0xFF0D1117);
        ScrollView sv = new ScrollView(host);
        sv.addView(tv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(host)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void undoLast() {
        if (busy) {
            toast("AI 正在执行，请先停止或等待完成");
            return;
        }
        try {
            AiWorkspace.Change c = workspace.undoLast();
            if (c == null) {
                toast("没有可撤销的修改");
                return;
            }
            addSystemNote("已撤销 " + c.tool + "：" + c.path + " 已恢复为修改前内容");
            updateChangeCount();
            notifyFileChanged(c.path);
            toast("已撤销：" + c.path);
        } catch (Exception e) {
            toast("撤销失败：" + e.getMessage());
        }
    }

    private void confirmRevertAll() {
        if (busy) {
            toast("AI 正在执行，请先停止或等待完成");
            return;
        }
        final List<AiWorkspace.Change> list = workspace.changes();
        if (list.isEmpty()) {
            toast("没有可还原的修改");
            return;
        }
        new AlertDialog.Builder(host)
                .setTitle("全部还原？")
                .setMessage("将把本次会话修改过的 " + list.size() + " 次变更按倒序恢复为原始内容（包括删除新建的文件）。此操作不可再撤销。")
                .setPositiveButton("全部还原", (d, w) -> {
                    try {
                        java.util.List<AiWorkspace.Change> snapshot = workspace.changes();
                        int n = workspace.revertAll();
                        updateChangeCount();
                        addSystemNote("已全部还原 " + n + " 次修改");
                        java.util.LinkedHashSet<String> paths = new java.util.LinkedHashSet<>();
                        for (AiWorkspace.Change cc : snapshot) paths.add(cc.path);
                        for (String pp : paths) notifyFileChanged(pp);
                        toast("已还原 " + n + " 次修改");
                    } catch (Exception e) {
                        toast("还原失败：" + e.getMessage());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmClear() {
        if (busy) {
            toast("AI 正在执行，请先停止");
            return;
        }
        if (messages.isEmpty()) {
            toast("对话已经是空的");
            return;
        }
        new AlertDialog.Builder(host)
                .setTitle("清空对话？")
                .setMessage("只清空聊天记录，不会还原已修改的文件。文件修改可在「修改记录」中单独撤销。")
                .setPositiveButton("清空", (d, w) -> {
                    messages.clear();
                    saveSession();
                    rebuildChat();
                    toast("对话已清空");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ================================================================ 工作区文件 / 设置

    private void showWorkspaceFiles() {
        final List<AiWorkspace.FileItem> items = workspace.listFiles(250);
        if (items.isEmpty()) {
            new AlertDialog.Builder(host)
                    .setTitle("工作区文件")
                    .setMessage("工作区当前为空：\n" + workspace.rootPath() + "\n\n可以让 AI 创建文件，例如发送：“在工作区创建一个 index.html 待办工具”。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        String[] names = new String[items.size()];
        for (int i = 0; i < items.size(); i++) {
            AiWorkspace.FileItem it = items.get(i);
            names[i] = (it.dir ? "[目录] " : "        ") + it.path + (it.dir ? "" : "  (" + it.size + " B)");
        }
        new AlertDialog.Builder(host)
                .setTitle("工作区文件（" + items.size() + "）")
                .setItems(names, (d, which) -> {
                    AiWorkspace.FileItem it = items.get(which);
                    if (it.dir) {
                        showDirListing(it.path);
                    } else {
                        previewWorkspaceFile(it.path);
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showDirListing(String dirPath) {
        try {
            String text = workspace.listFilesText(dirPath);
            TextView tv = ReverseUi.tv(host, text, 0xFFE6EDF3, 11, true);
            tv.setTextIsSelectable(true);
            ScrollView sv = new ScrollView(host);
            sv.addView(tv);
            new AlertDialog.Builder(host).setTitle(dirPath).setView(sv).setPositiveButton("关闭", null).show();
        } catch (Exception e) {
            toast(e.getMessage());
        }
    }

    private void previewWorkspaceFile(String rel) {
        try {
            String text = workspace.readText(rel);
            if (text.length() > 20000) text = text.substring(0, 20000) + "\n…（预览截断）";
            TextView tv = ReverseUi.tv(host, text, 0xFFE6EDF3, 11, true);
            tv.setTextIsSelectable(true);
            tv.setPadding(Theme.dp(host, 10), Theme.dp(host, 10), Theme.dp(host, 10), Theme.dp(host, 10));
            tv.setBackgroundColor(0xFF0D1117);
            ScrollView sv = new ScrollView(host);
            sv.addView(tv, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            new AlertDialog.Builder(host).setTitle(rel).setView(sv).setPositiveButton("关闭", null).show();
        } catch (Exception e) {
            new AlertDialog.Builder(host).setTitle(rel).setMessage("无法预览：" + e.getMessage()).setPositiveButton("关闭", null).show();
        }
    }

    public void showSettings() {
        if (busy) {
            toast("AI 正在执行，请先停止");
            return;
        }
        LinearLayout box = ReverseUi.vertical(host);
        int pad = Theme.dp(host, 18);
        box.setPadding(pad, Theme.dp(host, 8), pad, Theme.dp(host, 8));

        box.addView(label("接口地址（OpenAI 兼容 /chat/completions）"));
        final EditText ep = field(config.endpoint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(ep);
        TextView epHint = ReverseUi.tv(host,
                "支持只填 Base URL 自动补全：OpenAI /v1、DeepSeek、通义 compatible-mode/v1、OpenRouter /api/v1、Ollama http://127.0.0.1:11434/v1、Operit 本地反代地址。",
                0xFF7D8590, 10, false);
        epHint.setPadding(0, Theme.dp(host, 3), 0, 0);
        box.addView(epHint);

        box.addView(label("API Key（本地模型 / Operit 反代可留空）"));
        final EditText key = field(config.apiKey, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(key);

        box.addView(label("模型名称"));
        final EditText model = field(config.model, InputType.TYPE_CLASS_TEXT);
        box.addView(model);

        box.addView(label("工作区根目录（留空 = 默认工作区）"));
        final EditText ws = field(workspace == null ? config.effectiveWorkspaceRoot(host) : workspace.rootPath(), InputType.TYPE_CLASS_TEXT);
        box.addView(ws);

        box.addView(label("额外请求头（可选，每行一个 Key: Value）"));
        final EditText headers = field("例如 X-Api-Key: xxx", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        headers.setSingleLine(false);
        headers.setMinLines(2);
        headers.setMaxLines(4);
        headers.setText(config.extraHeaders);
        box.addView(headers);

        TextView note = ReverseUi.tv(host,
                "说明：配置仅保存在本应用私有目录；对话过程中模型会收到你的指令、工作区文件内容与工具结果，并发送到你填写的端点。使用第三方端点时请遵守其隐私政策；不建议在对话中粘贴密钥等敏感信息。",
                0xFF7D8590, 10.5f, false);
        note.setLineSpacing(0, 1.35f);
        note.setPadding(0, Theme.dp(host, 10), 0, 0);
        box.addView(note);

        ScrollView sv = new ScrollView(host);
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(host)
                .setTitle("AI 模型与工作区设置")
                .setView(sv)
                .setPositiveButton("保存", (d, w) -> {
                    config.endpoint = AiConfig.normalizeEndpoint(ep.getText().toString());
                    config.apiKey = key.getText().toString().trim();
                    config.model = model.getText().toString().trim();
                    String rootRaw = ws.getText().toString().trim();
                    config.workspaceRoot = rootRaw;
                    config.extraHeaders = headers.getText().toString().trim();
                    config.save(host);
                    workspace = new AiWorkspace(new File(config.effectiveWorkspaceRoot(host)));
                    refreshHeader();
                    if (welcomeCard != null && messages.isEmpty()) {
                        rebuildChat();
                    }
                    toast("已保存，模型：" + config.model);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private TextView label(String s) {
        TextView t = ReverseUi.tv(host, s, 0xFF8B949E, 11, false);
        t.setPadding(0, Theme.dp(host, 10), 0, Theme.dp(host, 4));
        return t;
    }

    private EditText field(String value, int inputType) {
        EditText e = new EditText(host);
        e.setText(value == null ? "" : value);
        e.setTextSize(12.5f);
        e.setTextColor(0xFFE6EDF3);
        e.setHintTextColor(0xFF6E7681);
        e.setInputType(inputType);
        e.setBackgroundColor(0xFF0D1117);
        e.setPadding(Theme.dp(host, 9), Theme.dp(host, 8), Theme.dp(host, 9), Theme.dp(host, 8));
        return e;
    }

    // ================================================================ 会话持久化

    private void saveSession() {
        try {
            JSONArray arr = new JSONArray();
            synchronized (messages) {
                int from = Math.max(0, messages.size() - 80);
                for (int i = from; i < messages.size(); i++) {
                    arr.put(messages.get(i).toPersistJson());
                }
            }
            byte[] data = arr.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(sessionFile)) {
                out.write(data);
            }
        } catch (Exception ignored) {
        }
    }

    private void loadSession() {
        if (!sessionFile.isFile()) return;
        try {
            byte[] data = readAll(sessionFile);
            JSONArray arr = new JSONArray(new String(data, StandardCharsets.UTF_8));
            messages.clear();
            int from = Math.max(0, arr.length() - 40);
            for (int i = from; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                AiMessage m = AiMessage.fromJson(o);
                if ("user".equals(m.role) || "assistant".equals(m.role) || "tool".equals(m.role)) {
                    messages.add(m);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static byte[] readAll(File f) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    public void onDestroy() {
        AiChatClient.CancelToken t = cancelToken;
        if (t != null) t.cancel();
        if (exec != null) exec.shutdownNow();
    }

    private void toast(String s) {
        Toast.makeText(host, s, Toast.LENGTH_SHORT).show();
    }
}
