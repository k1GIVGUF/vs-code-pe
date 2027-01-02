package com.vscodemobile.fullstack;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.MainActivity;
import com.vscodemobile.core.ToolchainManager;
import com.vscodemobile.reverse.ReverseStudioActivity;
import com.vscodemobile.util.Theme;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 全栈工作台（v5.2.0 · 520 Edition）。
 *
 * v5.2.0 修订：从底部“占地方”的面板改为左侧滑出面板，结构参考 Meteor Client ClickGUI：
 *   - 左侧窄分类栏（总览 / 全部 / 15 个分类 / 原则），可竖向滚动；
 *   - 右侧紧凑内容列：顶部搜索 + 单列高密度工具行，不再使用大块 2×2 田字格卡片；
 *   - 点击工具直接执行主操作，长按查看详情/配置路径/一键安装；
 *   - 所有内置下载入口统一指向 GitHub 官方链接 + 加速前缀。
 */
public class FullStackPanelView extends LinearLayout {
    private static final String SP = "fullstack_hub";
    private static final int REQ_PICK_VIDEO = 2001;

    // VS Code Dark+ 色板
    private static final int COLOR_BG = 0xFF1E1E1E;
    private static final int COLOR_PANEL = 0xFF252526;
    private static final int COLOR_BAR = 0xFF2D2D30;
    private static final int COLOR_BORDER = 0xFF3C3C3C;
    private static final int COLOR_BTN = 0xFF3A3D41;
    private static final int COLOR_ACCENT = 0xFF0E639C;
    private static final int COLOR_BLUE = 0xFF3794FF;
    private static final int COLOR_CYAN = 0xFF4EC9B0;
    private static final int COLOR_GREEN = 0xFF89D185;
    private static final int COLOR_YELLOW = 0xFFDCDCAA;
    private static final int COLOR_PURPLE = 0xFFC586C0;
    private static final int COLOR_ORANGE = 0xFFCE9178;
    private static final int COLOR_RED = 0xFFF14C4C;
    private static final int COLOR_PINK = 0xFFFB7299;
    private static final int COLOR_TEXT = 0xFFE7E7E7;
    private static final int COLOR_SUB = 0xFF9D9D9D;
    private static final int COLOR_MUTED = 0xFF8A8A8A;

    private static final String KEY_OVERVIEW = "__overview__";
    private static final String KEY_ALL = "__all__";
    private static final String KEY_PRINCIPLES = "__principles__";

    public interface Callbacks {
        void onAction(String action);

        void onClose();
    }

    /** 工具模型：type = internal / toolchain / bin / app / web */
    private static final class Tool {
        String id;
        String name;
        String category;
        String type;
        String desc;
        String cmd;
        String[] pkgs;
        String url;
        String storeUrl;
        String license;
        String hint;
        int color;

        Tool(String id, String name, String category, String type, String desc, int color) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.type = type;
            this.desc = desc;
            this.color = color;
        }
    }

    private final Activity host;
    private final Callbacks callbacks;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService exec;
    private final Map<String, String> probe = new LinkedHashMap<>();
    private boolean probing;
    private boolean toolchainReady;

    private final List<Tool> tools = new ArrayList<>();
    private final List<String> learningUrls = new ArrayList<>();

    // 左侧分类栏（Meteor ClickGUI 风格）
    private final List<String> railKeys = new ArrayList<>();
    private final List<LinearLayout> railItems = new ArrayList<>();
    private final List<TextView> railTitleViews = new ArrayList<>();
    private final List<TextView> railCountViews = new ArrayList<>();
    private final List<View> railBars = new ArrayList<>();
    private final List<Integer> railColors = new ArrayList<>();
    private String currentKey = KEY_OVERVIEW;

    private TextView summaryView;
    private TextView headerStatus;
    private EditText toolSearch;
    private ScrollView contentScroll;
    private LinearLayout contentBox;
    private int scrollY = 0;
    private String toolQuery = "";
    private int activeTab = 0; // 0 总览 / 1 工具 / 2 原则（兼容外部 selectTab 调用）
    private boolean suppressSearch;

    public FullStackPanelView(Activity host, Callbacks callbacks) {
        super(host);
        this.host = host;
        this.callbacks = callbacks;
        setOrientation(VERTICAL);
        setBackgroundColor(COLOR_BG);
        setClickable(true);
        setElevation(dp(8));
        exec = Executors.newSingleThreadExecutor();
        buildTools();
        buildPanelUi();
        selectRail(KEY_OVERVIEW);
        updateSummary();
        startProbe();
    }

    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_PICK_VIDEO) return false;
        if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            new AlertDialog.Builder(host)
                    .setTitle("用哪个工具处理这个视频？")
                    .setItems(new String[]{"分享到剪映 / CapCut / 其他剪辑应用", "分享到 B站 / 抖音 / 其他平台", "只复制视频地址"},
                            (d, w) -> {
                                if (w == 0 || w == 1) sharePickedVideo(uri, w == 0);
                                else {
                                    try {
                                        ClipboardManager cm = (ClipboardManager) host.getSystemService(Context.CLIPBOARD_SERVICE);
                                        cm.setPrimaryClip(ClipData.newPlainText("video", uri.toString()));
                                        toast("视频地址已复制");
                                    } catch (Throwable e) {
                                        toast("复制失败：" + msg(e));
                                    }
                                }
                            })
                    .setNegativeButton("取消", null)
                    .show();
        }
        return true;
    }

    /** 兼容旧入口：0 总览，1 全部工具，2 接入原则。 */
    public void selectTab(int tab) {
        if (tab == 0) selectRail(KEY_OVERVIEW);
        else if (tab == 2) selectRail(KEY_PRINCIPLES);
        else selectRail(KEY_ALL);
    }

    private int dp(float v) {
        return Theme.dp(host, v);
    }

    private TextView tv(String s, float sp, int color) {
        TextView t = new TextView(host);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    private GradientDrawable bg(int fill, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        if (radiusDp > 0) g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }

    private String msg(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private void toast(String s) {
        Toast.makeText(host, s, Toast.LENGTH_SHORT).show();
    }

    // ================================================================ 左侧面板骨架

    private void buildPanelUi() {
        // ---------- 标题栏：田字标 + 标题 + 520 徽章 + 状态 + 关闭 ----------
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(COLOR_PANEL);
        header.setPadding(dp(8), 0, dp(2), 0);

        TextView mark = tv("田", 15, COLOR_BLUE);
        mark.setTypeface(Typeface.DEFAULT_BOLD);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(bg(0xFF1E1E1E, 2, COLOR_BORDER, 1));
        header.addView(mark, new LayoutParams(dp(26), dp(26)));

        LinearLayout titles = new LinearLayout(host);
        titles.setOrientation(VERTICAL);
        titles.setPadding(dp(7), 0, 0, 0);
        TextView title = tv("全栈工作台", 12.5f, COLOR_TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        titles.addView(title);
        TextView sub = tv("5.4.1 · 插件系统增强", 8f, COLOR_PINK);
        sub.setLetterSpacing(0.08f);
        sub.setSingleLine(true);
        titles.addView(sub);
        header.addView(titles, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        // 520 特别徽章：点一下有彩蛋
        TextView badge520 = tv("520", 9.5f, COLOR_PINK);
        badge520.setTypeface(Typeface.DEFAULT_BOLD);
        badge520.setGravity(Gravity.CENTER);
        badge520.setSingleLine(true);
        badge520.setPadding(dp(6), dp(3), dp(6), dp(3));
        badge520.setBackground(bg(0xFF2B1E23, 10, COLOR_PINK, 1));
        badge520.setContentDescription("520 版本彩蛋");
        badge520.setOnClickListener(v -> show520EasterEgg());
        LinearLayout.LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        blp.rightMargin = dp(4);
        header.addView(badge520, blp);

        headerStatus = tv("● 检测中", 9f, COLOR_SUB);
        headerStatus.setSingleLine(true);
        headerStatus.setPadding(dp(5), dp(2), dp(5), dp(2));
        headerStatus.setBackground(bg(0xFF1E1E1E, 2, COLOR_BORDER, 1));
        LinearLayout.LayoutParams slp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        slp.rightMargin = dp(2);
        header.addView(headerStatus, slp);

        TextView close = tv("×", 18, 0xFFCCCCCC);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("收起全栈工作台");
        close.setOnClickListener(v -> {
            if (callbacks != null) callbacks.onClose();
        });
        header.addView(close, new LayoutParams(dp(28), dp(36)));
        addView(header, new LayoutParams(LayoutParams.MATCH_PARENT, dp(40)));

        View headerLine = new View(host);
        headerLine.setBackgroundColor(COLOR_BORDER);
        addView(headerLine, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));

        // ---------- 主体：左侧分类栏 + 右侧内容列 ----------
        LinearLayout body = new LinearLayout(host);
        body.setOrientation(HORIZONTAL);

        ScrollView railScroll = new ScrollView(host);
        railScroll.setBackgroundColor(0xFF202020);
        railScroll.setVerticalScrollBarEnabled(false);
        LinearLayout railBox = new LinearLayout(host);
        railBox.setOrientation(VERTICAL);
        railBox.setPadding(0, dp(3), 0, dp(3));
        railScroll.addView(railBox, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        buildRail(railBox);
        body.addView(railScroll, new LinearLayout.LayoutParams(dp(62), LayoutParams.MATCH_PARENT));

        View railLine = new View(host);
        railLine.setBackgroundColor(0xFF303030);
        body.addView(railLine, new LinearLayout.LayoutParams(dp(1), LayoutParams.MATCH_PARENT));

        LinearLayout right = new LinearLayout(host);
        right.setOrientation(VERTICAL);
        right.setBackgroundColor(COLOR_BG);

        // 搜索框：始终显示在右侧顶部；一旦输入自动切到“全部”并实时过滤
        LinearLayout searchBox = new LinearLayout(host);
        searchBox.setOrientation(HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackgroundColor(COLOR_PANEL);
        searchBox.setPadding(dp(6), dp(4), dp(6), dp(4));
        toolSearch = new EditText(host);
        toolSearch.setSingleLine(true);
        toolSearch.setHint("搜索 127 项工具 / 命令 / 分类…");
        toolSearch.setHintTextColor(COLOR_MUTED);
        toolSearch.setTextColor(COLOR_TEXT);
        toolSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        toolSearch.setPadding(dp(8), dp(4), dp(8), dp(4));
        toolSearch.setBackground(bg(0xFF3C3C3C, 2, 0xFF464646, 1));
        toolSearch.setInputType(InputType.TYPE_CLASS_TEXT);
        toolSearch.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        toolSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (suppressSearch) return;
                toolQuery = s == null ? "" : s.toString().trim();
                if (!isToolKey(currentKey)) {
                    currentKey = KEY_ALL;
                    activeTab = 1;
                    updateRailStyles();
                }
                scrollY = 0;
                renderCurrent();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        searchBox.addView(toolSearch, new LayoutParams(LayoutParams.MATCH_PARENT, dp(28)));
        right.addView(searchBox, new LayoutParams(LayoutParams.MATCH_PARENT, dp(36)));

        View searchLine = new View(host);
        searchLine.setBackgroundColor(COLOR_BORDER);
        right.addView(searchLine, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));

        contentScroll = new ScrollView(host);
        contentScroll.setFillViewport(true);
        contentScroll.setBackgroundColor(COLOR_BG);
        contentScroll.setVerticalScrollBarEnabled(false);
        contentScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            FullStackPanelView.this.scrollY = scrollY;
        });
        contentBox = new LinearLayout(host);
        contentBox.setOrientation(VERTICAL);
        contentScroll.addView(contentBox, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        right.addView(contentScroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        body.addView(right, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        addView(body, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void buildRail(LinearLayout railBox) {
        railKeys.clear();
        railItems.clear();
        railTitleViews.clear();
        railCountViews.clear();
        railBars.clear();
        railColors.clear();

        railKeys.add(KEY_OVERVIEW);
        railKeys.add(KEY_ALL);
        for (Tool t : tools) {
            if (!railKeys.contains(t.category)) railKeys.add(t.category);
        }
        railKeys.add(KEY_PRINCIPLES);

        for (int i = 0; i < railKeys.size(); i++) {
            final String key = railKeys.get(i);
            LinearLayout item = new LinearLayout(host);
            item.setOrientation(HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setMinimumHeight(dp(34));
            item.setPadding(0, 0, 0, 0);
            item.setOnClickListener(v -> selectRail(key));

            View bar = new View(host);
            bar.setBackgroundColor(0x00000000);
            item.addView(bar, new LayoutParams(dp(2), LayoutParams.MATCH_PARENT));

            LinearLayout texts = new LinearLayout(host);
            texts.setOrientation(VERTICAL);
            texts.setGravity(Gravity.CENTER_HORIZONTAL);
            texts.setPadding(0, dp(4), 0, dp(4));
            TextView label = tv(railLabel(key), 10.5f, COLOR_SUB);
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER);
            texts.addView(label);
            TextView count = tv(railCount(key), 8f, COLOR_MUTED);
            count.setSingleLine(true);
            count.setGravity(Gravity.CENTER);
            texts.addView(count);
            item.addView(texts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

            railBox.addView(item, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            railItems.add(item);
            railTitleViews.add(label);
            railCountViews.add(count);
            railBars.add(bar);
            railColors.add(railColor(key));
        }
        updateRailStyles();
    }

    private String railLabel(String key) {
        if (KEY_OVERVIEW.equals(key)) return "总览";
        if (KEY_ALL.equals(key)) return "全部";
        if (KEY_PRINCIPLES.equals(key)) return "原则";
        return key;
    }

    private String railCount(String key) {
        if (KEY_OVERVIEW.equals(key)) return "8 步";
        if (KEY_ALL.equals(key)) return String.valueOf(tools.size());
        if (KEY_PRINCIPLES.equals(key)) return "说明";
        return String.valueOf(countInCategory(key));
    }

    private int countInCategory(String cat) {
        int n = 0;
        for (Tool t : tools) if (cat.equals(t.category)) n++;
        return n;
    }

    private int railColor(String key) {
        if (KEY_OVERVIEW.equals(key)) return COLOR_BLUE;
        if (KEY_ALL.equals(key)) return COLOR_CYAN;
        if (KEY_PRINCIPLES.equals(key)) return COLOR_PINK;
        for (Tool t : tools) if (key.equals(t.category)) return t.color;
        return COLOR_BLUE;
    }

    private boolean isToolKey(String key) {
        return KEY_ALL.equals(key) || (!KEY_OVERVIEW.equals(key) && !KEY_PRINCIPLES.equals(key) && railKeys.contains(key));
    }

    private void updateRailStyles() {
        for (int i = 0; i < railKeys.size(); i++) {
            boolean selected = railKeys.get(i).equals(currentKey);
            LinearLayout item = railItems.get(i);
            TextView label = railTitleViews.get(i);
            TextView count = railCountViews.get(i);
            View bar = railBars.get(i);
            int accent = railColors.get(i);
            item.setBackgroundColor(selected ? 0xFF2D2D30 : 0x00000000);
            label.setTextColor(selected ? 0xFFFFFFFF : COLOR_SUB);
            label.setTypeface(Typeface.create(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL));
            count.setTextColor(selected ? accent : 0xFF6F6F6F);
            bar.setBackgroundColor(selected ? accent : 0x00000000);
        }
    }

    private void selectRail(String key) {
        if (key == null) key = KEY_OVERVIEW;
        currentKey = key;
        activeTab = KEY_OVERVIEW.equals(key) ? 0 : (KEY_PRINCIPLES.equals(key) ? 2 : 1);
        // 切换分类时清空搜索框，避免“搜索条件把分类里的工具全部过滤掉”的困惑。
        if (!toolQuery.isEmpty()) {
            suppressSearch = true;
            if (toolSearch != null) toolSearch.setText("");
            suppressSearch = false;
            toolQuery = "";
        }
        scrollY = 0;
        updateRailStyles();
        renderCurrent();
        if (contentScroll != null) contentScroll.post(() -> contentScroll.scrollTo(0, 0));
    }

    private void renderCurrent() {
        if (contentBox == null) return;
        contentBox.removeAllViews();
        if (KEY_OVERVIEW.equals(currentKey)) renderOverview();
        else if (KEY_PRINCIPLES.equals(currentKey)) renderPrinciples();
        else renderToolsList();
    }

    private void addDivider() {
        View line = new View(host);
        line.setBackgroundColor(0xFF2D2D30);
        contentBox.addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));
    }

    private TextView flatButton(String text, boolean primary, Runnable action) {
        TextView b = tv(text, 10f, primary ? 0xFFFFFFFF : COLOR_TEXT);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(8), dp(4), dp(8), dp(4));
        b.setBackground(primary ? bg(COLOR_ACCENT, 2, 0, 0) : bg(COLOR_BTN, 2, 0, 0));
        b.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Throwable e) {
                toast("操作失败：" + msg(e));
            }
        });
        return b;
    }

    private void addSectionTitle(String title, String trailing) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(7), dp(8), dp(3));
        TextView left = tv(title, 10.5f, COLOR_SUB);
        left.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(left, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        if (trailing != null) {
            TextView right = tv(trailing, 8.5f, COLOR_MUTED);
            right.setSingleLine(true);
            row.addView(right);
        }
        contentBox.addView(row);
    }

    // ================================================================ 总览（紧凑版）

    private void renderOverview() {
        // 单行指标条，代替原来的 2×2 大卡片
        LinearLayout kpi = new LinearLayout(host);
        kpi.setOrientation(HORIZONTAL);
        kpi.setPadding(dp(6), dp(6), dp(6), dp(2));
        kpi.addView(compactStat(String.valueOf(tools.size()), "工具", COLOR_CYAN));
        kpi.addView(compactStat("8", "步骤", COLOR_BLUE));
        kpi.addView(compactStat(String.valueOf(readyExternalCount()), "外部就绪", COLOR_GREEN));
        kpi.addView(compactStat(String.valueOf(installedAppCount()), "应用", COLOR_ORANGE));
        contentBox.addView(kpi, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        summaryView = tv(summaryText(), 8.5f, COLOR_MUTED);
        summaryView.setSingleLine(true);
        summaryView.setEllipsize(TextUtils.TruncateAt.END);
        summaryView.setPadding(dp(9), dp(1), dp(8), dp(4));
        contentBox.addView(summaryView);
        addDivider();

        // 快捷入口：横向滚动药丸，替代占空间的 2×2 田字格
        addSectionTitle("快捷入口", "横向滑动");
        HorizontalScrollView hsv = new HorizontalScrollView(host);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout quickRow = new LinearLayout(host);
        quickRow.setOrientation(HORIZONTAL);
        quickRow.setPadding(dp(6), dp(2), dp(6), dp(5));
        addQuickPill(quickRow, "AI 工作区", COLOR_PURPLE, () -> openMain("open_ai"));
        addQuickPill(quickRow, "逆向工作室", COLOR_ORANGE, this::openReverse);
        addQuickPill(quickRow, "语言环境", COLOR_CYAN, () -> openMain("open_toolchain"));
        addQuickPill(quickRow, "终端", COLOR_GREEN, () -> openMain("open_terminal"));
        addQuickPill(quickRow, "Git 状态", COLOR_GREEN, () -> openMain("open_git_status"));
        addQuickPill(quickRow, "B站投稿", COLOR_PINK, () -> openWeb("https://member.bilibili.com/platform/upload/video/frame"));
        hsv.addView(quickRow, new HorizontalScrollView.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        contentBox.addView(hsv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addDivider();

        addSectionTitle("全栈流水线", "点按钮直达");
        addFlowRow("01", "学习与认知", "学习路线、示例工作区、Git 入门与安全基础", COLOR_BLUE,
                new String[]{"学习路线", "示例工作区", "Git 中文书"},
                new Runnable[]{this::showLearningDialog, () -> openMain("open_sample"),
                        () -> openWeb("https://git-scm.com/book/zh/v2")});
        addFlowRow("02", "编码与编译", "编辑器、终端与 Clang/Python/Node/Java/Go/Rust 工具链", COLOR_CYAN,
                new String[]{"打开编辑器", "打开终端", "配置语言环境"},
                new Runnable[]{this::closeSelf, () -> openMain("open_terminal"), () -> openMain("open_toolchain")});
        addFlowRow("03", "Git 协作", "真实 git：状态、差异、暂存提交、推送 GitHub", COLOR_GREEN,
                new String[]{"Git 状态", "提交全部", "打开 GitHub"},
                new Runnable[]{() -> openMain("open_git_status"), () -> openMain("open_git_commit"),
                        () -> openWeb("https://github.com/k1GIVGUF/vs-code-pe")});
        addFlowRow("04", "逆向与安全", "APK 逆向工作室；JADX/Apktool/Ghidra/radare2/Frida/IDA Pro 适配", COLOR_ORANGE,
                new String[]{"逆向工作室", "专业反编译器", "安全靶场"},
                new Runnable[]{this::openReverse, this::showReverseToolsDialog,
                        () -> openWeb("https://ctf-wiki.org/")});
        addFlowRow("05", "录制与音频", "系统录音机、相机录像、视频库，素材直接进相册", COLOR_YELLOW,
                new String[]{"录音", "相机录像", "系统视频库"},
                new Runnable[]{this::openRecorder, this::openCameraVideo, this::openGallery});
        addFlowRow("06", "剪辑与音频处理", "内置 FFmpeg 一键安装、选片分享、剪辑应用直连", COLOR_GREEN,
                new String[]{"FFmpeg 一键装", "选片分享/剪辑", "打开剪映"},
                new Runnable[]{() -> installTool(findTool("ffmpeg")), this::pickVideoThenShare,
                        () -> openAppByTool(findTool("jianying"))});
        addFlowRow("07", "AI 模型与 Agent", "内置 AI 工作区；OpenAI 兼容端点与 Ollama / llama.cpp / Whisper 适配", COLOR_PURPLE,
                new String[]{"AI 工作区", "配置模型", "模型说明"},
                new Runnable[]{() -> openMain("open_ai"), () -> openMain("open_ai_config"), this::showModelHelp});
        addFlowRow("08", "发布与运营", "成片直达 B站、抖音、YouTube、知乎、掘金等创作平台", COLOR_PINK,
                new String[]{"B站投稿", "抖音上传", "选片分享"},
                new Runnable[]{() -> openWeb("https://member.bilibili.com/platform/upload/video/frame"),
                        () -> openWeb("https://creator.douyin.com/creator-micro/content/upload"),
                        this::pickVideoThenShare});
    }

    private LinearLayout compactStat(String number, String label, int color) {
        LinearLayout cell = new LinearLayout(host);
        cell.setOrientation(HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(5), dp(4), dp(4), dp(4));
        cell.setBackground(bg(COLOR_PANEL, 2, COLOR_BORDER, 1));
        TextView n = tv(number, 12.5f, color);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        cell.addView(n);
        TextView l = tv(label, 8.5f, COLOR_MUTED);
        l.setSingleLine(true);
        LayoutParams llp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        llp.leftMargin = dp(3);
        cell.addView(l, llp);
        LinearLayout.LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), dp(1), dp(2), dp(1));
        cell.setLayoutParams(lp);
        return cell;
    }

    private void addQuickPill(LinearLayout row, String text, int color, Runnable action) {
        TextView pill = tv(text, 10f, COLOR_TEXT);
        pill.setSingleLine(true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(9), dp(5), dp(9), dp(5));
        pill.setBackground(bg(COLOR_PANEL, 12, color, 1));
        pill.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Throwable e) {
                toast("操作失败：" + msg(e));
            }
        });
        LinearLayout.LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        row.addView(pill, lp);
    }

    private void addFlowRow(String no, String title, String desc, int color,
                            String[] btnTexts, Runnable[] actions) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(VERTICAL);
        row.setPadding(dp(8), dp(5), dp(8), dp(6));

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView num = tv(no, 9.5f, color);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setGravity(Gravity.CENTER);
        num.setPadding(dp(4), dp(1), dp(4), dp(1));
        num.setBackground(bg(0xFF2D2D30, 2, 0, 0));
        head.addView(num);
        TextView tt = tv(title, 12f, COLOR_TEXT);
        tt.setTypeface(Typeface.DEFAULT_BOLD);
        tt.setSingleLine(true);
        LayoutParams tlp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(6);
        head.addView(tt, tlp);
        if (btnTexts.length > 0 && actions.length > 0) {
            head.addView(flatButton(btnTexts[0], true, actions[0]));
        }
        row.addView(head);

        TextView d = tv(desc, 9.5f, COLOR_SUB);
        d.setMaxLines(1);
        d.setEllipsize(TextUtils.TruncateAt.END);
        d.setPadding(dp(1), dp(3), 0, 0);
        row.addView(d);

        if (btnTexts.length > 1) {
            LinearLayout btns = new LinearLayout(host);
            btns.setOrientation(HORIZONTAL);
            btns.setPadding(0, dp(3), 0, 0);
            for (int i = 1; i < btnTexts.length && i < actions.length; i++) {
                TextView b = flatButton(btnTexts[i], false, actions[i]);
                LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                if (i > 1) blp.leftMargin = dp(5);
                btns.addView(b, blp);
            }
            row.addView(btns);
        }
        contentBox.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addDivider();
    }

    // ================================================================ 工具库（单列高密度）

    private List<Tool> filteredTools() {
        List<Tool> list = new ArrayList<>();
        String q = toolQuery == null ? "" : toolQuery.toLowerCase();
        boolean catFilter = isToolKey(currentKey) && !KEY_ALL.equals(currentKey);
        for (Tool t : tools) {
            if (catFilter && !t.category.equals(currentKey)) continue;
            if (!q.isEmpty()) {
                StringBuilder hay = new StringBuilder();
                hay.append(t.name).append(' ').append(t.id).append(' ').append(t.category).append(' ')
                        .append(t.desc).append(' ').append(t.cmd == null ? "" : t.cmd).append(' ')
                        .append(t.license == null ? "" : t.license);
                if (!hay.toString().toLowerCase().contains(q)) continue;
            }
            list.add(t);
        }
        return list;
    }

    private void renderToolsList() {
        if (contentBox == null) return;
        List<Tool> list = filteredTools();
        int ready = 0;
        for (Tool t : list) if (isToolReady(t)) ready++;
        String head = (KEY_ALL.equals(currentKey) ? "全部工具" : currentKey) + " · " + list.size() + " 项"
                + (toolQuery == null || toolQuery.isEmpty() ? "" : " · 搜索“" + toolQuery + "”")
                + " · 就绪 " + ready;
        TextView hint = tv(head + "\n点击直接运行 · 长按查看详情 / 配置 / 一键安装", 9f, COLOR_MUTED);
        hint.setLineSpacing(dp(1), 1.0f);
        hint.setPadding(dp(8), dp(5), dp(8), dp(4));
        contentBox.addView(hint);
        addDivider();
        if (list.isEmpty()) {
            TextView empty = tv("没有匹配的工具，试试清空搜索或切换左侧分类。", 11f, COLOR_SUB);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(26), dp(16), dp(26));
            contentBox.addView(empty);
            return;
        }
        for (Tool t : list) {
            contentBox.addView(compactToolRow(t));
            addDivider();
        }
        View bottom = new View(host);
        contentBox.addView(bottom, new LayoutParams(LayoutParams.MATCH_PARENT, dp(8)));
    }

    private LinearLayout compactToolRow(Tool t) {
        boolean ready = isToolReady(t);
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(36));
        row.setPadding(dp(8), 0, dp(6), 0);

        View bar = new View(host);
        bar.setBackgroundColor(t.color);
        row.addView(bar, new LayoutParams(dp(2), dp(14)));

        TextView name = tv(t.name, 11.5f, COLOR_TEXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams nlp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(6);
        row.addView(name, nlp);

        String st = rowStatus(t);
        TextView status = tv(st, 8.5f, ready ? COLOR_GREEN : COLOR_MUTED);
        status.setSingleLine(true);
        status.setMaxWidth(dp(92));
        status.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams stlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        stlp.leftMargin = dp(4);
        row.addView(status, stlp);

        TextView arrow = tv("›", 13, 0xFF6A6A6A);
        arrow.setPadding(dp(5), 0, 0, 0);
        row.addView(arrow);

        row.setOnClickListener(v -> onToolPrimaryClick(t));
        row.setOnLongClickListener(v -> {
            showToolDialog(t);
            return true;
        });
        return row;
    }

    private String rowStatus(Tool t) {
        if ("internal".equals(t.type)) return "内置";
        if ("web".equals(t.type)) return "打开";
        if ("app".equals(t.type)) return isToolReady(t) ? "已安装" : "未安装";
        if (isToolReady(t)) return "已就绪";
        String st;
        if ("toolchain".equals(t.type)) st = toolchainReady ? "未安装" : "待解压";
        else st = "未配置";
        return KEY_ALL.equals(currentKey) ? t.category + " · " + st : st;
    }

    /** 点击工具行：能直接干的就直接干，不再每次都弹“提示链接”。 */
    private void onToolPrimaryClick(Tool t) {
        if (t == null) return;
        if ("internal".equals(t.type) || "web".equals(t.type)) {
            performTool(t);
        } else if ("app".equals(t.type)) {
            if (isToolReady(t)) performTool(t);
            else showToolDialog(t);
        } else {
            if (isToolReady(t)) performTool(t);
            else showToolDialog(t);
        }
    }

    // ================================================================ 接入原则（紧凑版）

    private void renderPrinciples() {
        TextView intro = tv("统一入口，不重复造轮子；尊重授权，不捆绑未授权软件。", 11.5f, COLOR_TEXT);
        intro.setTypeface(Typeface.DEFAULT_BOLD);
        intro.setPadding(dp(9), dp(8), dp(9), dp(3));
        contentBox.addView(intro);
        TextView introSub = tv("内置能力直接调用；外部 CLI 可在应用内一键安装或配置路径；下载源统一走 GitHub 官方链接 + 加速镜像。", 9.5f, COLOR_SUB);
        introSub.setLineSpacing(dp(2), 1.0f);
        introSub.setPadding(dp(9), 0, dp(9), dp(6));
        contentBox.addView(introSub);
        addDivider();

        String[] lines = {
                "v5.4.1：插件系统增强——背景图模糊与液态玻璃主题支持；ZIP 插件包任意导入、JS / Shell / C++ 全语言兼容、插件中心新建 / 导入 / 修改插件本体；内部插件可改背景图与模块尺寸配色。",
                "点击工具直接执行主操作；长按查看详情、配置路径或一键安装，不把用户甩到外部网站。",
                "CLI 工具优先在应用内调用内置工具链；缺失时提供“一键安装”（pkg / pip / npm）并在应用内显示结果。",
                "所有内置下载源统一指向 GitHub 官方链接并拼接加速前缀（ghproxy / gh-proxy 等），失效自动切换。",
                "FFmpeg、yt-dlp、JADX、Apktool、Ghidra、radare2、Frida、Audacity、OBS 等只做入口适配，不打包其本体。",
                "IDA Pro 为商业桌面软件，Android 无官方版；仅提供可执行路径与远程入口配置。",
                "剪映、CapCut、VLC、NewPipe、系统录音机、相机、视频库等通过 Android 标准 Intent 直接拉起。",
                "所有环境探测均为只读检查，不会在后台自动上传任何文件。"
        };
        for (String line : lines) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(HORIZONTAL);
            row.setPadding(dp(8), dp(5), dp(8), dp(5));
            TextView dot = tv("•", 10.5f, COLOR_BLUE);
            dot.setPadding(0, 0, dp(5), 0);
            row.addView(dot);
            TextView t = tv(line, 9.5f, 0xFFB5B5B5);
            t.setLineSpacing(dp(2), 1.0f);
            row.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            contentBox.addView(row);
            addDivider();
        }

        TextView footer = tv("VS Code PE · 全栈工作台 · 左侧面板 · v5.4.1", 8.5f, 0xFF6A6A6A);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(6), dp(10), dp(6), dp(14));
        contentBox.addView(footer);
    }

    private void show520EasterEgg() {
        new AlertDialog.Builder(host)
                .setTitle("520 · 版本彩蛋")
                .setMessage("VS Code PE v5.2.0 · 520 特别版（v5.3.0 仍保留此彩蛋）\n\n"
                        + "从初学到发布，从编辑器到全栈工作台。\n"
                        + "愿你的每一行代码，都有人读懂；每一次提交，都被世界看见。\n\n"
                        + "工具库 " + tools.size() + " 项 · 流水线 8 步 · 左侧面板\n"
                        + "—— 520，写代码也要有点浪漫。")
                .setPositiveButton("回到编辑器", (d, w) -> closeSelf())
                .setNegativeButton("继续逛工作台", null)
                .show();
    }


    // ================================================================ 工具目录（127 项）

    private Tool addTool(String id, String name, String category, String type, String desc, int color,
                         String cmd, String license, String hint) {
        Tool t = new Tool(id, name, category, type, desc, color);
        t.cmd = cmd;
        t.license = license;
        t.hint = hint;
        tools.add(t);
        return t;
    }

    private Tool addWeb(String id, String name, String category, String desc, int color, String url) {
        Tool t = new Tool(id, name, category, "web", desc, color);
        t.url = url;
        t.license = "网页入口";
        tools.add(t);
        return t;
    }

    private Tool addApp(String id, String name, String category, String desc, int color,
                        String[] pkgs, String storeUrl, String license) {
        Tool t = new Tool(id, name, category, "app", desc, color);
        t.pkgs = pkgs;
        t.storeUrl = storeUrl;
        t.license = license;
        tools.add(t);
        return t;
    }

    private void buildTools() {
        // ---------------- 内置 ----------------
        addTool("ide", "VS Code PE 编辑器", "编码", "internal",
                "代码编辑、语法高亮、首字母补全、分屏与内置终端。", COLOR_BLUE, null, "内置", null);
        addTool("ai", "AI 模型工作区", "模型", "internal",
                "内置 Agent 与 OpenAI 兼容协议，可接 DeepSeek、OpenAI、通义、Ollama 等模型端点。", COLOR_PURPLE, null, "内置", null);
        addTool("reverse", "APK 逆向工作室", "逆向", "internal",
                "内置 APK 解析、Manifest/DEX/资源查看、条目编辑、重打包与签名。", COLOR_ORANGE, null, "内置", null);
        addTool("toolchain", "Termux 工具链", "构建", "internal",
                "Clang/LLVM、Python、Node.js、OpenJDK、Go、Rust、Git、CMake 等真实编译器与运行时。", COLOR_CYAN, null, "内置", null);

        // ---------------- 编码 ----------------
        addTool("vim", "Vim", "编码", "bin",
                "经典模态文本编辑器，适合终端内快速修改代码与配置。", COLOR_CYAN, "vim", "Vim License",
                "在 Termux 工具链执行 pkg install vim，或把 vim 可执行路径填入配置。").storeUrl = "https://github.com/vim/vim";
        addTool("nvim", "Neovim", "编码", "bin",
                "现代 Vim 分支，支持 Lua 配置与异步插件。", COLOR_CYAN, "nvim", "Apache-2.0",
                "执行 pkg install neovim，或配置 nvim 可执行路径。").storeUrl = "https://github.com/neovim/neovim";
        addTool("micro", "Micro", "编码", "bin",
                "终端里的现代易用文本编辑器，支持鼠标与常用快捷键。", COLOR_CYAN, "micro", "MIT",
                "下载 micro 二进制放入工具链 PATH，或填入可执行路径。").storeUrl = "https://github.com/zyedidia/micro";
        addTool("helix", "Helix", "编码", "bin",
                "内置 LSP 与 tree-sitter 的 Kakoune 风格模态编辑器。", COLOR_CYAN, "hx", "MPL-2.0",
                "下载 Helix 发行版并配置 hx 可执行路径。").storeUrl = "https://github.com/helix-editor/helix";
        addTool("ripgrep", "ripgrep", "编码", "toolchain",
                "高速递归文本搜索工具 rg，适合大工作区全文检索。", COLOR_CYAN, "rg", "MIT",
                "在 Termux 工具链执行 pkg install ripgrep。").storeUrl = "https://github.com/BurntSushi/ripgrep";
        addTool("jq", "jq", "编码", "toolchain",
                "命令行 JSON 处理器，格式化、筛选与转换 JSON。", COLOR_CYAN, "jq", "MIT",
                "在 Termux 工具链执行 pkg install jq。").storeUrl = "https://github.com/jqlang/jq";
        addTool("fd", "fd", "编码", "bin",
                "简单快速的 find 替代品，按名称、扩展名查找文件。", COLOR_CYAN, "fd", "MIT",
                "执行 pkg install fd，或配置 fd 可执行路径。").storeUrl = "https://github.com/sharkdp/fd";
        addTool("tmux", "tmux", "编码", "bin",
                "终端复用器，分屏、会话保持与后台任务管理。", COLOR_CYAN, "tmux", "ISC",
                "在 Termux 工具链执行 pkg install tmux。").storeUrl = "https://github.com/tmux/tmux";

        // ---------------- 构建 ----------------
        addTool("clang", "Clang / LLVM", "构建", "toolchain",
                "C/C++/Objective-C 编译器，支持现代 C++17/20。", COLOR_CYAN, "clang", "Apache-2.0 with LLVM",
                "使用内置 Termux 工具链或执行 pkg install clang。").storeUrl = "https://llvm.org/";
        addTool("cmake", "CMake", "构建", "toolchain",
                "跨平台构建系统生成器，管理 C/C++ 工程。", COLOR_CYAN, "cmake", "BSD-3-Clause",
                "使用内置工具链或执行 pkg install cmake。").storeUrl = "https://cmake.org/";
        addTool("ninja", "Ninja", "构建", "toolchain",
                "高性能小型构建工具，常与 CMake 搭配。", COLOR_CYAN, "ninja", "Apache-2.0",
                "执行 pkg install ninja。").storeUrl = "https://github.com/ninja-build/ninja";
        addTool("make", "GNU Make", "构建", "toolchain",
                "经典 Makefile 构建工具。", COLOR_CYAN, "make", "GPL-3.0",
                "执行 pkg install make。").storeUrl = "https://www.gnu.org/software/make/";
        addTool("java", "OpenJDK", "构建", "toolchain",
                "Java 运行时与 javac 编译器，运行 Java/Kotlin/Gradle 工具。", COLOR_CYAN, "java", "GPL-2.0 with CE",
                "使用内置工具链，或执行 pkg install openjdk-17。").storeUrl = "https://openjdk.org/";
        addTool("kotlinc", "Kotlin 编译器", "构建", "toolchain",
                "Kotlin/JVM 编译器 kotlinc。", COLOR_CYAN, "kotlinc", "Apache-2.0",
                "使用内置工具链，或执行 pkg install kotlin。").storeUrl = "https://kotlinlang.org/";
        addTool("gradle", "Gradle", "构建", "toolchain",
                "JVM 项目构建与 Android 构建工具。", COLOR_CYAN, "gradle", "Apache-2.0",
                "执行 pkg install gradle，或使用项目自带 gradlew。").storeUrl = "https://gradle.org/";
        addTool("maven", "Apache Maven", "构建", "toolchain",
                "Java 项目依赖管理与构建工具 mvn。", COLOR_CYAN, "mvn", "Apache-2.0",
                "执行 pkg install maven。").storeUrl = "https://maven.apache.org/";
        addTool("python", "Python 3", "构建", "toolchain",
                "Python 3 解释器与标准库，可运行脚本和 pip 包。", COLOR_CYAN, "python3", "PSF-2.0",
                "使用内置工具链，或执行 pkg install python。").storeUrl = "https://www.python.org/";
        addTool("pip", "pip", "构建", "toolchain",
                "Python 包管理器，安装 numpy/pandas/yt-dlp 等。", COLOR_CYAN, "pip3", "MIT",
                "随 Python 工具链提供。").storeUrl = "https://pip.pypa.io/";
        addTool("node", "Node.js", "构建", "toolchain",
                "JavaScript 运行时，用于脚本、VSIX 扩展与前端构建。", COLOR_CYAN, "node", "MIT",
                "使用内置工具链，或执行 pkg install nodejs-lts。").storeUrl = "https://nodejs.org/";
        addTool("npm", "npm", "构建", "toolchain",
                "Node.js 包管理器。", COLOR_CYAN, "npm", "Artistic-2.0",
                "随 Node.js 工具链提供。").storeUrl = "https://www.npmjs.com/";
        addTool("esbuild", "esbuild", "构建", "toolchain",
                "极速 JS/TS/JSX 打包与转译器。", COLOR_CYAN, "esbuild", "MIT",
                "执行 npm install -g esbuild 或 pkg install esbuild。").storeUrl = "https://github.com/evanw/esbuild";
        addTool("go", "Go", "构建", "toolchain",
                "Go 编译器与工具链。", COLOR_CYAN, "go", "BSD-3-Clause",
                "使用内置工具链，或执行 pkg install golang。").storeUrl = "https://go.dev/";
        addTool("rustc", "rustc", "构建", "toolchain",
                "Rust 编译器。", COLOR_CYAN, "rustc", "MIT / Apache-2.0",
                "使用内置工具链，或执行 pkg install rust。").storeUrl = "https://www.rust-lang.org/";
        addTool("cargo", "Cargo", "构建", "toolchain",
                "Rust 包管理与构建工具。", COLOR_CYAN, "cargo", "MIT / Apache-2.0",
                "随 Rust 工具链提供。").storeUrl = "https://doc.rust-lang.org/cargo/";
        addTool("ruby", "Ruby", "构建", "toolchain",
                "Ruby 解释器。", COLOR_CYAN, "ruby", "Ruby License",
                "执行 pkg install ruby。").storeUrl = "https://www.ruby-lang.org/";
        addTool("php", "PHP", "构建", "toolchain",
                "PHP 解释器。", COLOR_CYAN, "php", "PHP-3.01",
                "执行 pkg install php。").storeUrl = "https://www.php.net/";
        addTool("lua", "Lua 5.4", "构建", "toolchain",
                "轻量嵌入式脚本语言解释器。", COLOR_CYAN, "lua", "MIT",
                "执行 pkg install lua54 或使用内置工具链。").storeUrl = "https://www.lua.org/";

        // ---------------- Git ----------------
        addTool("git", "Git", "Git", "toolchain",
                "分布式版本控制，状态、差异、提交、日志与推送。", COLOR_GREEN, "git", "GPL-2.0",
                "使用内置工具链，或执行 pkg install git。").storeUrl = "https://git-scm.com/";
        addTool("git-lfs", "Git LFS", "Git", "bin",
                "Git 大文件存储扩展。", COLOR_GREEN, "git-lfs", "MIT",
                "执行 pkg install git-lfs 后配置 git lfs install。").storeUrl = "https://git-lfs.com/";
        addTool("gh", "GitHub CLI", "Git", "bin",
                "命令行管理 GitHub 仓库、Issue、PR 与 Release。", COLOR_GREEN, "gh", "MIT",
                "执行 pkg install gh，或下载 gh 二进制并配置路径。").storeUrl = "https://github.com/cli/cli";

        // ---------------- 调试 ----------------
        addTool("gdb", "GDB", "调试", "bin",
                "GNU 调试器，断点、单步、内存与寄存器查看。", COLOR_YELLOW, "gdb", "GPL-3.0",
                "执行 pkg install gdb，或配置 gdb 可执行路径。").storeUrl = "https://www.sourceware.org/gdb/";
        addTool("lldb", "LLDB", "调试", "bin",
                "LLVM 调试器，支持 C/C++/Rust/Go 等。", COLOR_YELLOW, "lldb", "Apache-2.0",
                "执行 pkg install lldb，或配置 lldb 可执行路径。").storeUrl = "https://lldb.llvm.org/";
        addTool("strace", "strace", "调试", "bin",
                "跟踪系统调用与信号，排查进程行为。", COLOR_YELLOW, "strace", "LGPL-2.1",
                "执行 pkg install strace（部分受限制环境可能无法 ptrace）。").storeUrl = "https://strace.io/";

        // ---------------- 逆向 ----------------
        addTool("binutils", "binutils 二进制分析", "逆向", "toolchain",
                "objdump / readelf / nm / strings，用于 ELF、SO 与二进制文件静态分析。", COLOR_ORANGE, "objdump", "GPL-3.0",
                "使用内置工具链，或执行 pkg install binutils。").storeUrl = "https://www.gnu.org/software/binutils/";
        addTool("strings", "strings", "逆向", "toolchain",
                "提取二进制与资源文件中的可读字符串。", COLOR_ORANGE, "strings", "GPL-3.0",
                "随 binutils 提供。").storeUrl = "https://www.gnu.org/software/binutils/";
        addTool("jadx", "JADX", "逆向", "bin",
                "将 APK/DEX 反编译为可读 Java 源码，支持命令行与桌面端。", COLOR_ORANGE, "jadx", "Apache-2.0",
                "下载 jadx 发行版并把 bin/jadx 路径填到“配置路径”，或安装到 Termux 工具链。").storeUrl = "https://github.com/skylot/jadx";
        addTool("apktool", "Apktool", "逆向", "bin",
                "APK 资源反编译与回编译，配合签名工具完成二次打包。", COLOR_ORANGE, "apktool", "Apache-2.0",
                "下载 apktool 可执行 jar/wrapper 并配置路径，或安装到 Termux 工具链。").storeUrl = "https://github.com/iBotPeaches/Apktool";
        addTool("ghidra", "Ghidra", "逆向", "bin",
                "NSA 开源逆向工程套件，支持反汇编、反编译与 Headless 批量分析。", COLOR_ORANGE, "ghidra", "Apache-2.0",
                "将 Ghidra 的 analyzeHeadless 或启动脚本路径填入“配置路径”，需 JDK 17+。").storeUrl = "https://github.com/NationalSecurityAgency/ghidra";
        Tool idaTool = addTool("ida", "IDA Pro", "逆向", "bin",
                "商业交互式反汇编/反编译工具。Android 端通过外部路径或远程桌面/远程分析机接入，不捆绑授权软件。", COLOR_ORANGE, "ida", "商业软件适配",
                "IDA Pro 为商业软件，不随应用分发。请点击“配置路径”填写你电脑上的 IDA 路径或远程桌面地址。");
        idaTool.storeUrl = "https://hex-rays.com/ida-pro/";
        addTool("radare2", "radare2", "逆向", "bin",
                "开源逆向分析框架，提供反汇编、调试、补丁与二进制解析。", COLOR_ORANGE, "radare2", "LGPL-3.0",
                "在 Termux 工具链安装 radare2，或把 r2 可执行文件路径填入“配置路径”。").storeUrl = "https://github.com/radareorg/radare2";
        addTool("rizin", "Rizin", "逆向", "bin",
                "radare2 的活跃分支，现代化逆向工程框架。", COLOR_ORANGE, "rizin", "LGPL-3.0",
                "执行 pkg install rizin，或配置 rizin 可执行路径。").storeUrl = "https://github.com/rizinorg/rizin";
        addTool("cutter", "Cutter", "逆向", "bin",
                "基于 Rizin 的图形化逆向工程界面。", COLOR_ORANGE, "cutter", "GPL-3.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置 cutter 启动脚本路径。").storeUrl = "https://github.com/rizinorg/cutter";

        // ---------------- 安全 ----------------
        addTool("frida", "Frida", "安全", "bin",
                "动态插桩与运行时分析框架，用于自有应用安全测试与协议研究。", COLOR_RED, "frida", "LGPL-2.1",
                "在 Termux 工具链安装 frida-tools，或把 frida 可执行文件路径填入“配置路径”。").storeUrl = "https://github.com/frida/frida";
        addTool("objection", "objection", "安全", "bin",
                "基于 Frida 的移动安全测试工具集。", COLOR_RED, "objection", "GPL-3.0",
                "执行 pip install objection，或配置 objection 可执行路径。").storeUrl = "https://github.com/sensepost/objection";
        addTool("apksigner", "apksigner", "安全", "toolchain",
                "Android APK 签名与签名校验工具（V1/V2/V3/V4）。", COLOR_RED, "apksigner", "Apache-2.0",
                "随 Android build-tools 或内置工具链提供。").storeUrl = "https://developer.android.com/tools/apksigner";
        addTool("zipalign", "zipalign", "安全", "toolchain",
                "APK 条目对齐工具，配合 apksigner 使用。", COLOR_RED, "zipalign", "Apache-2.0",
                "随 Android build-tools 或内置工具链提供。").storeUrl = "https://developer.android.com/tools/zipalign";
        addTool("keytool", "keytool", "安全", "toolchain",
                "JDK 密钥与证书管理工具，生成签名证书与查看指纹。", COLOR_RED, "keytool", "GPL-2.0 with CE",
                "随 JDK 工具链提供。").storeUrl = "https://openjdk.org/";
        addTool("mobsfscan", "mobsfscan", "安全", "bin",
                "移动应用与源码静态安全扫描 CLI，检测常见安全风险。", COLOR_RED, "mobsfscan", "LGPL-3.0",
                "执行 pip install mobsfscan，或配置 mobsfscan 可执行路径。").storeUrl = "https://github.com/MobSF/mobsfscan";
        addTool("androguard", "Androguard", "安全", "bin",
                "Python APK/DEX 分析库与命令行工具。", COLOR_RED, "androguard", "Apache-2.0",
                "执行 pip install androguard，或配置 androguard 命令路径。").storeUrl = "https://github.com/androguard/androguard";

        // ---------------- 网络 ----------------
        addTool("curl", "curl", "网络", "bin",
                "命令行 HTTP/HTTPS 请求与下载工具，接口调试必备。", COLOR_BLUE, "curl", "curl License",
                "执行 pkg install curl。").storeUrl = "https://curl.se/";
        addTool("wget", "wget", "网络", "toolchain",
                "命令行文件下载工具，支持断点续传。", COLOR_BLUE, "wget", "GPL-3.0",
                "随内置工具链提供，或执行 pkg install wget。").storeUrl = "https://www.gnu.org/software/wget/";
        addTool("ssh", "OpenSSH", "网络", "bin",
                "ssh/scp/sftp 远程登录与安全文件传输。", COLOR_BLUE, "ssh", "BSD-2-Clause",
                "执行 pkg install openssh。").storeUrl = "https://www.openssh.com/";
        addTool("rsync", "rsync", "网络", "bin",
                "增量同步本地与远程文件。", COLOR_BLUE, "rsync", "GPL-3.0",
                "执行 pkg install rsync。").storeUrl = "https://rsync.samba.org/";
        addTool("nmap", "Nmap", "网络", "bin",
                "网络发现与端口扫描工具，用于自有网络授权检测。", COLOR_BLUE, "nmap", "GPL-2.0",
                "执行 pkg install nmap（部分功能需 root）。").storeUrl = "https://nmap.org/";

        // ---------------- 数据库 ----------------
        addTool("sqlite3", "SQLite 3", "数据库", "toolchain",
                "嵌入式关系数据库命令行与引擎。", COLOR_CYAN, "sqlite3", "Public Domain",
                "随内置工具链提供，或执行 pkg install sqlite。").storeUrl = "https://sqlite.org/";
        addTool("psql", "PostgreSQL CLI", "数据库", "bin",
                "PostgreSQL 客户端 psql，连接远程或本机数据库。", COLOR_CYAN, "psql", "PostgreSQL License",
                "执行 pkg install postgresql 并配置 psql 路径。").storeUrl = "https://www.postgresql.org/";
        addTool("mysql", "MySQL / MariaDB CLI", "数据库", "bin",
                "MySQL/MariaDB 命令行客户端。", COLOR_CYAN, "mysql", "GPL-2.0",
                "执行 pkg install mariadb，或配置 mysql 客户端路径。").storeUrl = "https://mariadb.org/";
        addTool("redis-cli", "Redis CLI", "数据库", "bin",
                "Redis 命令行客户端，调试缓存与键值数据。", COLOR_CYAN, "redis-cli", "RSALv2 / SSPLv1",
                "执行 pkg install redis，或配置 redis-cli 路径。").storeUrl = "https://redis.io/";

        // ---------------- 剪辑 ----------------
        Tool ffmpegTool = addTool("ffmpeg", "FFmpeg / FFprobe", "剪辑", "bin",
                "专业音视频转码、裁剪、拼接、压制、提取音轨与字幕封装。只做适配，不重写。", COLOR_GREEN, "ffmpeg", "LGPL/GPL",
                "在 Termux / 工具链安装 ffmpeg（pkg install ffmpeg），或在“配置路径”里指定 ffmpeg 可执行文件。");
        ffmpegTool.storeUrl = "https://ffmpeg.org/";
        addTool("ffprobe", "FFprobe", "剪辑", "bin",
                "分析视频/音频媒体信息、编码参数与流信息。", COLOR_GREEN, "ffprobe", "LGPL/GPL",
                "通常随 FFmpeg 一起安装。").storeUrl = "https://ffmpeg.org/";
        addTool("ytdlp", "yt-dlp", "剪辑", "bin",
                "开源视频下载器，支持 B 站、YouTube 等站点视频与音频下载。", COLOR_GREEN, "yt-dlp", "Unlicense",
                "在工具链里执行 pip install -U yt-dlp，或在“配置路径”里指定可执行文件。").storeUrl = "https://github.com/yt-dlp/yt-dlp";
        addTool("handbrake", "HandBrake", "剪辑", "bin",
                "开源视频转码压缩工具 HandBrakeCLI。", COLOR_GREEN, "HandBrakeCLI", "GPL-2.0",
                "桌面工具，可在 Termux X11/远程桌面部署后配置 HandBrakeCLI 路径。").storeUrl = "https://github.com/HandBrake/HandBrake";
        addTool("mkvmerge", "MKVToolNix", "剪辑", "bin",
                "MKV 封装、拆封与字幕音轨合并工具 mkvmerge。", COLOR_GREEN, "mkvmerge", "GPL-2.0",
                "执行 pkg install mkvtoolnix，或配置 mkvmerge 路径。").storeUrl = "https://mkvtoolnix.download/";
        addTool("shotcut", "Shotcut", "剪辑", "bin",
                "开源跨平台非线性视频编辑器，支持多轨与滤镜。", COLOR_GREEN, "shotcut", "GPL-3.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置启动脚本路径；成片可直接用本机剪映/CapCut。").storeUrl = "https://github.com/mltframework/shotcut";
        addTool("kdenlive", "Kdenlive", "剪辑", "bin",
                "KDE 开源非线性视频编辑器。", COLOR_GREEN, "kdenlive", "GPL-2.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置启动脚本路径。").storeUrl = "https://github.com/KDE/kdenlive";
        addTool("openshot", "OpenShot", "剪辑", "bin",
                "开源视频编辑器，支持关键帧与特效。", COLOR_GREEN, "openshot-qt", "GPL-3.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置启动脚本路径。").storeUrl = "https://github.com/OpenShot/openshot-qt";
        addWeb("losslesscut", "LosslessCut", "剪辑",
                "开源无损视频/音频剪切与合并工具，支持浏览器版与桌面版。", COLOR_GREEN,
                "https://github.com/mifi/lossless-cut");

        // ---------------- 音频 ----------------
        addTool("audacity", "Audacity", "音频", "bin",
                "开源音频录制与后期处理软件，降噪、剪辑、混音。", COLOR_YELLOW, "audacity", "GPL-2.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置 audacity 启动脚本路径。").storeUrl = "https://github.com/audacity/audacity";
        addTool("sox", "SoX", "音频", "bin",
                "命令行音频处理 Swiss Army knife：格式转换、增益、降噪、拼接。", COLOR_YELLOW, "sox", "GPL-2.0 / LGPL-2.1",
                "执行 pkg install sox，或配置 sox 可执行路径。").storeUrl = "https://sox.sourceforge.net/";
        addTool("lame", "LAME", "音频", "bin",
                "MP3 编码器，配合 FFmpeg/SoX 导出 MP3。", COLOR_YELLOW, "lame", "LGPL-2.0",
                "执行 pkg install lame。").storeUrl = "https://lame.sourceforge.io/";

        // ---------------- 图像 ----------------
        addTool("gimp", "GIMP", "图像", "bin",
                "开源图像编辑与合成软件，修图、抠图、图层与滤镜。", COLOR_PURPLE, "gimp", "GPL-3.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置 gimp 启动脚本路径。").storeUrl = "https://github.com/GNOME/gimp";
        addTool("inkscape", "Inkscape", "图像", "bin",
                "开源矢量图形编辑软件，制作 SVG、图标与海报。", COLOR_PURPLE, "inkscape", "GPL-2.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置 inkscape 路径。").storeUrl = "https://github.com/inkscape/inkscape";
        addTool("imagemagick", "ImageMagick", "图像", "bin",
                "命令行图像处理工具 convert，批量缩放、裁剪、格式转换。", COLOR_PURPLE, "convert", "ImageMagick-6.9",
                "执行 pkg install imagemagick，或配置 convert 路径。").storeUrl = "https://github.com/ImageMagick/ImageMagick";
        addTool("krita", "Krita", "图像", "bin",
                "开源数字绘画与概念设计软件。", COLOR_PURPLE, "krita", "GPL-3.0",
                "桌面 GUI 工具，可在 Termux X11/远程桌面部署后配置 krita 路径。").storeUrl = "https://github.com/KDE/krita";
        addTool("blender", "Blender", "图像", "bin",
                "开源三维创作套件，建模、动画、合成与视频序列编辑。", COLOR_PURPLE, "blender", "GPL-3.0",
                "桌面工具，可在远程桌面/服务器部署后配置 blender 路径，也可调用 Headless 渲染。").storeUrl = "https://github.com/blender/blender";

        // ---------------- 模型 ----------------
        addTool("ollama", "Ollama", "模型", "bin",
                "本地大模型运行时，一条命令拉取并运行开源模型，提供 OpenAI 兼容端点。", COLOR_PURPLE, "ollama", "MIT",
                "在可运行环境部署 Ollama 后，把 ollama 可执行路径填入配置，或直接在 AI 配置页填写其 OpenAI 兼容端点。").storeUrl = "https://github.com/ollama/ollama";
        addTool("llama-cli", "llama.cpp", "模型", "bin",
                "高效 C/C++ 大模型推理引擎，支持 GGUF 量化模型。", COLOR_PURPLE, "llama-cli", "MIT",
                "在远程/本地环境部署 llama.cpp，把 llama-cli 路径填入配置。").storeUrl = "https://github.com/ggml-org/llama.cpp";
        addTool("whisper", "OpenAI Whisper", "模型", "bin",
                "开源语音识别模型与 CLI，可用于视频字幕转写。", COLOR_PURPLE, "whisper", "MIT",
                "执行 pip install -U openai-whisper，或配置 whisper 可执行路径。").storeUrl = "https://github.com/openai/whisper";
        addTool("whisper-cli", "whisper.cpp", "模型", "bin",
                "Whisper 的 C/C++ 高性能移植，支持离线字幕转写。", COLOR_PURPLE, "whisper-cli", "MIT",
                "在远程/本地环境部署 whisper.cpp，配置 whisper-cli 路径。").storeUrl = "https://github.com/ggml-org/whisper.cpp";
        addTool("comfyui", "ComfyUI", "模型", "bin",
                "开源节点式 Stable Diffusion / 视频生成工作流界面。", COLOR_PURPLE, "comfyui", "GPL-3.0",
                "在远程/本地环境启动 ComfyUI 后，在浏览器访问其地址；也可把启动脚本路径填入配置。").storeUrl = "https://github.com/comfyanonymous/ComfyUI";
        addTool("open-webui", "Open WebUI", "模型", "bin",
                "开源自托管 AI 对话界面，兼容 Ollama 与 OpenAI API。", COLOR_PURPLE, "open-webui", "BSD-3-Clause",
                "部署 Open WebUI 后把启动命令配置到路径，或直接在浏览器访问其地址。").storeUrl = "https://github.com/open-webui/open-webui";

        // ---------------- 应用 ----------------
        addApp("jianying", "剪映", "应用", "专业移动端剪辑工具，一键打开或把选中的视频分享过去。", COLOR_GREEN,
                new String[]{"com.lemon.lv", "com.lemon.lvoverseas"}, "https://www.capcut.cn/", "免费应用");
        addApp("capcut", "CapCut", "应用", "剪映国际版，适合字幕、调色、转场与竖屏短视频剪辑。", COLOR_GREEN,
                new String[]{"com.lemon.lvoverseas", "com.lemon.lv"}, "https://www.capcut.com/", "免费应用");
        addApp("vlc", "VLC", "应用", "开源全能播放器，支持几乎全部音视频格式与字幕。", COLOR_GREEN,
                new String[]{"org.videolan.vlc", "org.videolan.vlc.debug"}, "https://www.videolan.org/vlc/", "GPL-2.0");
        addApp("newpipe", "NewPipe", "应用", "开源轻量视频客户端，支持订阅、下载与后台播放。", COLOR_GREEN,
                new String[]{"org.schabi.newpipe", "org.schabi.newpipe.debug"}, "https://github.com/TeamNewPipe/NewPipe", "GPL-3.0");
        addApp("seal", "Seal", "应用", "开源音视频下载器，基于 yt-dlp，支持 B 站等站点。", COLOR_GREEN,
                new String[]{"com.junkfood.seal", "com.junkfood.seal.debug"}, "https://github.com/JunkFood02/Seal", "GPL-3.0");
        addApp("recorder", "系统录音机", "应用", "调用系统专业录音机录制人声、旁白与环境音。", COLOR_YELLOW,
                new String[]{"com.android.soundrecorder", "com.google.android.soundrecorder",
                        "com.coloros.soundrecorder", "com.huawei.soundrecorder", "com.sec.android.app.soundrecorder",
                        "com.miui.soundrecorder", "com.android.recorder"}, "", "系统应用");
        addApp("camera", "相机录像", "应用", "调用系统相机视频模式录制素材，直接保存到相册。", COLOR_YELLOW,
                new String[]{"com.android.camera", "com.android.camera2", "com.huawei.camera",
                        "com.oplus.camera", "com.xiaomi.camera"}, "", "系统应用");
        addApp("gallery", "系统视频库", "应用", "打开系统视频库查看、挑选本次要剪辑或发布的成片。", COLOR_YELLOW,
                new String[]{"com.android.gallery3d", "com.miui.gallery", "com.coloros.gallery3d",
                        "com.huawei.photos", "com.google.android.apps.photos"}, "", "系统应用");
        addApp("termux", "Termux", "应用", "开源 Android 终端与 Linux 环境，安装后可扩展大量 CLI 工具。", COLOR_CYAN,
                new String[]{"com.termux", "com.termux.debug"}, "https://github.com/termux/termux-app", "GPL-3.0");
        addApp("fdroid", "F-Droid", "应用", "开源 Android 应用商店，获取开源移动工具。", COLOR_CYAN,
                new String[]{"org.fdroid.fdroid", "org.fdroid.fdroid.privileged"}, "https://f-droid.org/", "GPL-3.0");
        addApp("markor", "Markor", "应用", "开源 Markdown 笔记与文本编辑器，适合随时记录灵感。", COLOR_CYAN,
                new String[]{"net.gsantner.markor"}, "https://github.com/gsantner/markor", "GPL-3.0");
        addApp("kiwix", "Kiwix", "应用", "离线维基百科与知识库阅读器，断网也能学习。", COLOR_CYAN,
                new String[]{"org.kiwix.kiwixmobile", "org.kiwix.kiwixmobile.zim"}, "https://www.kiwix.org/", "GPL-3.0");

        // ---------------- 发布 ----------------
        addWeb("bilibili", "B 站创作中心", "发布",
                "一键进入 B 站投稿页，直接上传成片并填写标题、简介、封面与标签。", COLOR_PINK,
                "https://member.bilibili.com/platform/upload/video/frame");
        addWeb("douyin", "抖音创作者中心", "发布",
                "进入抖音创作者中心上传视频，发布到抖音与西瓜视频。", COLOR_PINK,
                "https://creator.douyin.com/creator-micro/content/upload");
        addWeb("youtube", "YouTube Studio", "发布",
                "进入 YouTube Studio 上传并管理视频。", COLOR_PINK,
                "https://studio.youtube.com/");
        addWeb("github", "GitHub 仓库", "发布",
                "查看 VS Code PE 仓库、提交代码、发布 Release 与 Issues。", COLOR_TEXT,
                "https://github.com/k1GIVGUF/vs-code-pe");
        addWeb("gitlab", "GitLab", "发布", "代码托管与 CI/CD 平台。", COLOR_TEXT, "https://gitlab.com/");
        addWeb("gitee", "Gitee 码云", "发布", "国内代码托管与开源协作平台。", COLOR_RED, "https://gitee.com/");
        addWeb("codeberg", "Codeberg", "发布", "非营利开源代码托管平台。", COLOR_TEXT, "https://codeberg.org/");
        addWeb("zhihu", "知乎", "发布", "技术文章与问答社区，发布开发经验与项目介绍。", COLOR_BLUE,
                "https://www.zhihu.com/");
        addWeb("juejin", "稀土掘金", "发布", "开发者技术社区，发布文章与项目动态。", COLOR_BLUE,
                "https://juejin.cn/");
        addWeb("csdn", "CSDN", "发布", "中文开发者博客与社区。", COLOR_RED, "https://www.csdn.net/");
        addWeb("xiaohongshu", "小红书创作中心", "发布", "发布图文/视频笔记与项目展示。", COLOR_PINK,
                "https://creator.xiaohongshu.com/");
        addWeb("devto", "DEV Community", "发布", "国际开发者社区，分享技术文章。", COLOR_TEXT, "https://dev.to/");
        addWeb("hashnode", "Hashnode", "发布", "开发者博客发布平台。", COLOR_BLUE, "https://hashnode.com/");
        addWeb("medium", "Medium", "发布", "英文技术博客与长文发布平台。", COLOR_TEXT, "https://medium.com/");

        // ---------------- 学习 ----------------
        addWeb("freecodecamp", "freeCodeCamp", "学习", "免费开源编程学习平台，交互式课程与认证。", COLOR_YELLOW,
                "https://www.freecodecamp.org/");
        addWeb("runoob", "菜鸟教程", "学习", "中文编程基础教程，覆盖常见语言与工具。", COLOR_YELLOW,
                "https://www.runoob.com/");
        addWeb("hello-algo", "Hello 算法", "学习", "开源动画图解数据结构与算法教程。", COLOR_YELLOW,
                "https://www.hello-algo.com/");
        addWeb("mdn", "MDN Web Docs", "学习", "Web 开发权威文档：HTML、CSS、JavaScript 与 API。", COLOR_YELLOW,
                "https://developer.mozilla.org/zh-CN/");
        addWeb("csdiy", "CS 自学指南", "学习", "计算机科学自学路线与课程地图。", COLOR_YELLOW,
                "https://csdiy.wiki/");
        addWeb("gitbook", "Pro Git 中文版", "学习", "免费 Git 入门到进阶电子书。", COLOR_YELLOW,
                "https://git-scm.com/book/zh/v2");
        addWeb("ctfwiki", "CTF Wiki", "学习", "网络安全与逆向工程知识库。", COLOR_YELLOW,
                "https://ctf-wiki.org/");
        addWeb("owasp", "OWASP Top 10", "学习", "Web 应用安全风险与防护指南。", COLOR_YELLOW,
                "https://owasp.org/www-project-top-ten/");
        addWeb("portswigger", "PortSwigger Academy", "学习", "免费 Web 安全实验与学习路径。", COLOR_YELLOW,
                "https://portswigger.net/web-security");
        addWeb("tryhackme", "TryHackMe", "学习", "交互式网络安全实训平台。", COLOR_YELLOW,
                "https://tryhackme.com/");
        addWeb("hackthebox", "Hack The Box", "学习", "在线渗透测试与靶场平台。", COLOR_YELLOW,
                "https://www.hackthebox.com/");
        addWeb("picoctf", "picoCTF", "学习", "面向初学者的 CTF 学习与竞赛平台。", COLOR_YELLOW,
                "https://picoctf.org/");
        addWeb("leetcode", "LeetCode", "学习", "算法题题库与在线编程练习。", COLOR_YELLOW,
                "https://leetcode.cn/");
        addWeb("roadmap", "roadmap.sh", "学习", "开发者技能路线图，规划学习路径。", COLOR_YELLOW,
                "https://roadmap.sh/");
        addWeb("ossu", "OSSU", "学习", "开源计算机科学自学课程体系。", COLOR_YELLOW,
                "https://github.com/ossu/computer-science");
        addWeb("linuxjourney", "Linux Journey", "学习", "免费 Linux 入门互动课程。", COLOR_YELLOW,
                "https://linuxjourney.com/");

        // 兼容旧版学习路线弹窗
        learningUrls.add("https://www.runoob.com/");
        learningUrls.add("https://www.hello-algo.com/");
        learningUrls.add("https://developer.mozilla.org/zh-CN/");
        learningUrls.add("https://csdiy.wiki/");
        learningUrls.add("https://git-scm.com/book/zh/v2");
        learningUrls.add("https://ctf-wiki.org/");
        learningUrls.add("https://owasp.org/www-project-top-ten/");
    }


    // ================================================================ 探测与状态

    private int readyExternalCount() {
        int n = 0;
        for (Tool t : tools) {
            if ("web".equals(t.type) || "internal".equals(t.type)) continue;
            if (isToolReady(t)) n++;
        }
        return n;
    }

    private int installedAppCount() {
        int n = 0;
        for (Tool t : tools) {
            if ("app".equals(t.type) && isToolReady(t)) n++;
        }
        return n;
    }

    private void updateSummary() {
        if (summaryView != null) summaryView.setText(summaryText());
        if (headerStatus != null) {
            if (probing) {
                headerStatus.setText("● 检测中");
                headerStatus.setTextColor(COLOR_SUB);
            } else if (toolchainReady) {
                headerStatus.setText("● 就绪");
                headerStatus.setTextColor(COLOR_GREEN);
            } else if (ToolchainManager.isInstalling()) {
                headerStatus.setText("● 安装中");
                headerStatus.setTextColor(COLOR_YELLOW);
            } else {
                headerStatus.setText("● 未就绪");
                headerStatus.setTextColor(COLOR_ORANGE);
            }
        }
    }

    private String summaryText() {
        if (probing) return "正在探测本机环境…";
        int ready = 0, total = 0, apps = 0;
        for (Tool t : tools) {
            if ("web".equals(t.type) || "internal".equals(t.type)) continue;
            total++;
            if (isToolReady(t)) ready++;
            if ("app".equals(t.type) && isToolReady(t)) apps++;
        }
        String tc = toolchainReady ? "工具链已就绪" : (ToolchainManager.isInstalling() ? "工具链安装中" : "工具链未解压");
        return tc + " · 外部就绪 " + ready + "/" + total + " · 应用 " + apps + " · 工具库 " + tools.size();
    }

    private boolean isToolReady(Tool t) {
        if ("internal".equals(t.type)) {
            if ("toolchain".equals(t.id)) return toolchainReady;
            return true;
        }
        if ("web".equals(t.type)) return true;
        if ("app".equals(t.type)) {
            if ("recorder".equals(t.id) || "camera".equals(t.id) || "gallery".equals(t.id)) {
                return hasSystemIntent(t) || isAppInstalled(t.pkgs);
            }
            return isAppInstalled(t.pkgs);
        }
        if ("toolchain".equals(t.type)) return toolchainReady && probeHas(t.cmd);
        if ("bin".equals(t.type)) {
            String cp = sp().getString(pathKey(t.id), "").trim();
            if (!cp.isEmpty()) {
                if (cp.contains("/")) {
                    if (new File(cp).exists()) return true;
                } else if (probeHas(cp)) {
                    return true;
                }
            }
            if (toolchainReady && probeHas(t.cmd)) return true;
            if ("ffmpeg".equals(t.id) && (probeHas("ffprobe") || probeHas("ffmpeg"))) return true;
            if ("radare2".equals(t.id) && probeHas("r2")) return true;
            return false;
        }
        return false;
    }

    private boolean probeHas(String key) {
        if (key == null) return false;
        String v = probe.get(key);
        return v != null && !v.trim().isEmpty();
    }

    private String statusOf(Tool t) {
        if ("internal".equals(t.type)) {
            if ("toolchain".equals(t.id)) return toolchainReady ? "已就绪" : "可下载";
            return "内置可用";
        }
        if ("web".equals(t.type)) return "一键打开";
        if ("app".equals(t.type)) {
            if ("recorder".equals(t.id) || "camera".equals(t.id) || "gallery".equals(t.id)) {
                return isToolReady(t) ? "系统可用" : "点击打开";
            }
            return isAppInstalled(t.pkgs) ? "已安装" : "未安装";
        }
        if (isToolReady(t)) {
            String v = probe.get(t.cmd);
            if (v != null && v.length() > 18) v = v.substring(0, 18) + "…";
            if (v != null && !v.trim().isEmpty()) return v;
            String cp = sp().getString(pathKey(t.id), "").trim();
            if (!cp.isEmpty()) return "已配置";
            if (toolchainReady) return "工具链可用";
            return "已配置";
        }
        String cp = sp().getString(pathKey(t.id), "").trim();
        if (!cp.isEmpty()) return cp.contains("/") ? "路径无效" : "命令未检测到";
        if ("toolchain".equals(t.type)) return toolchainReady ? "未检测到" : "工具链未就绪";
        return "未检测到";
    }

    private void startProbe() {
        if (probing) return;
        probing = true;
        updateSummary();
        final Context app = host.getApplicationContext();
        exec.execute(() -> {
            Map<String, String> found = new LinkedHashMap<>();
            boolean ready = ToolchainManager.isReady(app);
            if (ready) {
                Set<String> cmdSet = new LinkedHashSet<>();
                for (Tool t : tools) {
                    if (t.cmd != null && !t.cmd.isEmpty()
                            && ("toolchain".equals(t.type) || "bin".equals(t.type))) {
                        cmdSet.add(t.cmd);
                    }
                }
                cmdSet.add("r2");
                cmdSet.add("ida");
                cmdSet.add("idat");
                StringBuilder script = new StringBuilder();
                script.append("for t in");
                for (String c : cmdSet) script.append(' ').append(c);
                script.append("; do ");
                script.append("p=$(command -v \"$t\" 2>/dev/null | head -1); ");
                script.append("if [ -n \"$p\" ]; then ");
                script.append("v=$(\"$t\" --version 2>&1 | head -1); ");
                script.append("[ -z \"$v\" ] && v=$(\"$t\" -version 2>&1 | head -1); ");
                script.append("[ -z \"$v\" ] && v=$(\"$t\" -V 2>&1 | head -1); ");
                script.append("echo \"$t|$v\"; fi; done");
                ToolchainManager.CmdResult r = ToolchainManager.runSync(app, script.toString(),
                        ToolchainManager.homeDir(app), 20000);
                if (r != null && r.output != null) {
                    for (String line : r.output.split("\n")) {
                        int p = line.indexOf('|');
                        if (p > 0) {
                            String k = line.substring(0, p).trim();
                            String v = line.substring(p + 1).trim();
                            if (!k.isEmpty() && !v.isEmpty()) found.put(k, v);
                        }
                    }
                }
            }
            final boolean fr = ready;
            final Map<String, String> ff = found;
            ui.post(() -> {
                probe.clear();
                probe.putAll(ff);
                toolchainReady = fr;
                probing = false;
                updateSummary();
                int sy = scrollY;
                renderCurrent();
                if (contentScroll != null) contentScroll.post(() -> contentScroll.scrollTo(0, sy));
            });
        });
    }


    // ================================================================ 配置与路径适配

    private SharedPreferences sp() {
        return host.getSharedPreferences(SP, Activity.MODE_PRIVATE);
    }

    private String pathKey(String id) {
        return "path_" + id;
    }

    private File configuredFile(String id) {
        String p = sp().getString(pathKey(id), "");
        if (p == null || p.trim().isEmpty()) return null;
        return new File(p.trim());
    }

    private void showToolDialog(Tool t) {
        if (t == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append(t.desc).append("\n\n");
        sb.append("分类：").append(t.category).append(" · ").append(typeLabel(t.type)).append("\n");
        if (t.license != null && !t.license.isEmpty()) sb.append("协议 / 来源：").append(t.license).append("\n");
        sb.append("当前状态：").append(statusOf(t)).append("\n");
        if (t.cmd != null) {
            sb.append("探测命令：").append(t.cmd).append("\n");
            String p = sp().getString(pathKey(t.id), "");
            if (!p.isEmpty()) sb.append("自定义路径：").append(p).append("\n");
        }
        if (t.pkgs != null && t.pkgs.length > 0) {
            sb.append("目标应用：").append(t.pkgs[0]).append(t.pkgs.length > 1 ? " 等" : "").append("\n");
        }
        if (t.url != null) sb.append("目标地址：").append(t.url).append("\n");
        if (t.storeUrl != null && !t.storeUrl.isEmpty()) sb.append("项目 / 获取地址：").append(t.storeUrl).append("\n");
        if (t.hint != null && !t.hint.isEmpty()) sb.append("\n接入说明：").append(t.hint).append("\n");
        if ("ida".equals(t.id)) {
            sb.append("\n说明：IDA Pro 为商业桌面软件，Android 无官方版本；这里提供可执行路径与远程地址两种适配，连接你电脑上的 IDA 或远程分析机。\n");
        }
        if ("ghidra".equals(t.id)) {
            sb.append("\n说明：可将 Ghidra 的 analyzeHeadless 脚本或启动器路径填入自定义路径，由 Termux 工具链调用。\n");
        }

        boolean cli = "bin".equals(t.type) || "toolchain".equals(t.type);
        boolean needInstall = cli && !isToolReady(t) && !"ida".equals(t.id);
        String positive;
        if (needInstall) positive = "一键安装";
        else if ("internal".equals(t.type)) positive = "打开";
        else if ("web".equals(t.type)) positive = "直接打开";
        else if ("app".equals(t.type)) positive = "打开应用";
        else positive = "打开/运行";

        AlertDialog.Builder b = new AlertDialog.Builder(host)
                .setTitle(t.name + " · " + t.category)
                .setMessage(sb.toString())
                .setPositiveButton(positive, (d, w) -> {
                    if (needInstall) installTool(t);
                    else performTool(t);
                })
                .setNegativeButton("关闭", null);
        if ("ida".equals(t.id)) {
            b.setNeutralButton("配置远程/路径", (d, w) -> showConfigDialog(t));
        } else if (cli) {
            b.setNeutralButton("配置路径", (d, w) -> showConfigDialog(t));
        } else if ("app".equals(t.type) && t.storeUrl != null && !t.storeUrl.isEmpty()) {
            b.setNeutralButton("获取应用", (d, w) -> openMarketOrWeb(t));
        }
        AlertDialog dialog = b.show();
        if ("bin".equals(t.type) && isToolReady(t)) {
            dialog.setButton(AlertDialog.BUTTON_NEUTRAL, "配置/测试", (d, w) -> showConfigDialog(t));
        }
    }

    /** 应用内一键安装 CLI 工具：优先解析接入说明里的 pkg / pip / npm 命令，在内置工具链执行并把结果显示在应用内。 */
    private String installCommandFor(Tool t) {
        String hint = t.hint == null ? "" : t.hint;
        Matcher m = Pattern.compile("pkg install(?: -y)? ([A-Za-z0-9._+\\-]+)").matcher(hint);
        if (m.find()) return "pkg install -y " + m.group(1);
        m = Pattern.compile("pip install(?: -U)? ([A-Za-z0-9._+\\-]+)").matcher(hint);
        if (m.find()) return "python3 -m pip install -U " + m.group(1);
        m = Pattern.compile("npm install -g ([A-Za-z0-9._+\\-]+)").matcher(hint);
        if (m.find()) return "npm install -g " + m.group(1);
        return "pkg install -y " + (t.cmd == null || t.cmd.isEmpty() ? t.id : t.cmd);
    }

    private void installTool(Tool t) {
        if (t == null) return;
        if (!ToolchainManager.isReady(host)) {
            new AlertDialog.Builder(host)
                    .setTitle("先准备内置工具链")
                    .setMessage("一键安装依赖内置工具链。当前工具链尚未解压，先前往“语言环境”完成一次性安装，再回来安装 " + t.name + "。")
                    .setPositiveButton("去配置环境", (d, w) -> openMain("open_toolchain"))
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        final String cmd = installCommandFor(t);
        new AlertDialog.Builder(host)
                .setTitle("一键安装 · " + t.name)
                .setMessage("将在应用内置工具链后台执行：\n\n" + cmd + "\n\n下载源由工具链自身配置决定；完成后自动重新探测，并在这里显示输出。")
                .setPositiveButton("开始安装", (d, w) -> {
                    toast("正在安装 " + t.name + "…");
                    final Context app = host.getApplicationContext();
                    exec.execute(() -> {
                        ToolchainManager.CmdResult r = ToolchainManager.runSync(app,
                                cmd + " 2>&1 | tail -30", ToolchainManager.homeDir(app), 180000);
                        final String out = r == null ? "无输出" : (r.output == null ? "" : r.output.trim());
                        final int code = r == null ? -1 : r.code;
                        ui.post(() -> {
                            new AlertDialog.Builder(host)
                                    .setTitle(t.name + " · 安装结果")
                                    .setMessage((out.isEmpty() ? "命令已执行，但没有输出。" : out)
                                            + (code == 0 ? "\n\n退出码 0：安装完成。" : "\n\n退出码 " + code + "：未成功，可长按工具配置已有路径。"))
                                    .setPositiveButton("确定", null)
                                    .show();
                            startProbe();
                        });
                    });
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String typeLabel(String type) {
        if ("internal".equals(type)) return "内置能力";
        if ("toolchain".equals(type)) return "内置工具链（Termux 前缀）";
        if ("bin".equals(type)) return "外部可执行（工具链 PATH / 自定义路径）";
        if ("app".equals(type)) return "Android 外部应用（Intent 拉起）";
        if ("web".equals(type)) return "网页入口";
        return type;
    }

    private void showConfigDialog(Tool t) {
        LinearLayout box = new LinearLayout(host);
        box.setOrientation(VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(4));
        boolean remote = "ida".equals(t.id);
        TextView tip = tv(remote
                ? "填写电脑上 IDA 的远程入口（如 rdp://192.168.1.10 或 http://192.168.1.10:8080），或填写本机可执行路径。"
                : "填写可执行文件的绝对路径，或工具链中已安装的命令名（如 ffmpeg、jadx）。留空表示自动检测 PATH。", 12, COLOR_SUB);
        box.addView(tip);
        EditText ed = new EditText(host);
        ed.setSingleLine(true);
        ed.setTextColor(COLOR_TEXT);
        ed.setHintTextColor(COLOR_MUTED);
        ed.setHint(remote ? "rdp://192.168.1.10 或 /path/to/ida" : "/data/.../bin/ffmpeg 或 ffmpeg");
        ed.setInputType(InputType.TYPE_CLASS_TEXT);
        ed.setText(sp().getString(pathKey(t.id), ""));
        LayoutParams elp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        elp.setMargins(0, dp(8), 0, dp(4));
        box.addView(ed, elp);

        new AlertDialog.Builder(host)
                .setTitle("配置 " + t.name)
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    String v = ed.getText().toString().trim();
                    sp().edit().putString(pathKey(t.id), v).apply();
                    toast(v.isEmpty() ? "已清空自定义配置" : "已保存配置");
                    startProbe();
                })
                .setNeutralButton("测试", (d, w) -> {
                    String v = ed.getText().toString().trim();
                    sp().edit().putString(pathKey(t.id), v).apply();
                    testConfiguredTool(t, v);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void testConfiguredTool(Tool t, String path) {
        if (path == null || path.trim().isEmpty()) {
            toast("请先填写路径或命令");
            return;
        }
        if (!ToolchainManager.isReady(host)) {
            toast("工具链未就绪，已保存配置但无法立即测试");
            startProbe();
            return;
        }
        final String p = path.trim();
        exec.execute(() -> {
            ToolchainManager.CmdResult r = ToolchainManager.runSync(host.getApplicationContext(),
                    ToolchainManager.shq(p) + " --version 2>&1 | head -5",
                    ToolchainManager.homeDir(host.getApplicationContext()), 10000);
            final String out = r == null ? "无输出" : (r.output == null ? "" : r.output.trim());
            ui.post(() -> new AlertDialog.Builder(host)
                    .setTitle(t.name + " · 版本测试")
                    .setMessage(out.isEmpty() ? "命令已执行，但没有输出（退出码 " + (r == null ? -1 : r.code) + "）" : out)
                    .setPositiveButton("确定", null)
                    .show());
        });
    }

    private void performTool(Tool t) {
        if (t == null) return;
        if ("internal".equals(t.type)) {
            if ("ide".equals(t.id)) {
                closeSelf();
            } else if ("ai".equals(t.id)) {
                openMain("open_ai");
            } else if ("reverse".equals(t.id)) {
                openReverse();
            } else if ("toolchain".equals(t.id)) {
                openMain("open_toolchain");
            } else {
                closeSelf();
            }
            return;
        }
        if ("web".equals(t.type)) {
            if (t.url != null) openWeb(t.url);
            return;
        }
        if ("app".equals(t.type)) {
            openAppByTool(t);
            return;
        }
        // bin / toolchain 外部命令行工具统一适配
        if ("ida".equals(t.id)) {
            String v = sp().getString(pathKey("ida"), "");
            if (v.startsWith("http://") || v.startsWith("https://") || v.startsWith("rdp://")) {
                openWeb(v);
            } else if (isToolReady(t)) {
                openMain("open_terminal");
            } else {
                showInstallHint(t, "配置 IDA 路径或远程地址",
                        t.hint == null ? "IDA Pro 为商业软件，不随应用分发。" : t.hint);
            }
            return;
        }
        if (isToolReady(t)) {
            openMain("open_terminal");
            toast(t.name + " 已就绪，已在终端入口打开");
        } else {
            showToolDialog(t);
        }
    }

    private void showInstallHint(Tool t, String command, String hint) {
        StringBuilder msg = new StringBuilder();
        msg.append(hint).append("\n\n参考命令 / 标识：").append(command);
        if (t.storeUrl != null && !t.storeUrl.isEmpty()) {
            msg.append("\n项目主页：").append(t.storeUrl);
        }
        msg.append("\n\n可在详情弹窗里点“一键安装”直接在内置工具链安装；也可以配置已有可执行路径。");
        AlertDialog.Builder b = new AlertDialog.Builder(host)
                .setTitle(t.name + " · 接入说明")
                .setMessage(msg.toString())
                .setPositiveButton("配置路径", (d, w) -> showConfigDialog(t))
                .setNegativeButton("关闭", null);
        if (t.storeUrl != null && !t.storeUrl.isEmpty()) {
            b.setNeutralButton("项目主页", (d, w) -> openWeb(t.storeUrl));
        } else {
            b.setNeutralButton("打开终端", (d, w) -> openMain("open_terminal"));
        }
        b.show();
    }

    private Tool findTool(String id) {
        for (Tool t : tools) if (t.id.equals(id)) return t;
        return null;
    }

    // ================================================================ 外部应用 / 网页

    private boolean isAppInstalled(String[] pkgs) {
        if (pkgs == null) return false;
        PackageManager pm = host.getPackageManager();
        for (String p : pkgs) {
            try {
                pm.getPackageInfo(p, 0);
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private boolean hasSystemIntent(Tool t) {
        try {
            if ("recorder".equals(t.id)) {
                Intent i = new Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION);
                return i.resolveActivity(host.getPackageManager()) != null;
            }
            if ("camera".equals(t.id)) {
                Intent i = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
                return i.resolveActivity(host.getPackageManager()) != null;
            }
            if ("gallery".equals(t.id)) {
                Intent i = new Intent(Intent.ACTION_VIEW, MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
                return i.resolveActivity(host.getPackageManager()) != null;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void openAppByTool(Tool t) {
        if (t == null) return;
        if ("recorder".equals(t.id)) {
            openRecorder();
            return;
        }
        if ("camera".equals(t.id)) {
            openCameraVideo();
            return;
        }
        if ("gallery".equals(t.id)) {
            openGallery();
            return;
        }
        PackageManager pm = host.getPackageManager();
        if (t.pkgs != null) {
            for (String p : t.pkgs) {
                try {
                    Intent launch = pm.getLaunchIntentForPackage(p);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        host.startActivity(launch);
                        return;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        new AlertDialog.Builder(host)
                .setTitle(t.name + " 未安装")
                .setMessage("没有检测到可启动的应用。可直接前往应用商店搜索安装；如果是剪辑类应用，也可先把选中的视频分享给其他已安装工具。")
                .setPositiveButton("去应用商店", (d, w) -> openMarketOrWeb(t))
                .setNeutralButton("选片分享", (d, w) -> pickVideoThenShare())
                .setNegativeButton("关闭", null)
                .show();
    }

    private void openMarketOrWeb(Tool t) {
        if (t == null) return;
        if (t.pkgs != null && t.pkgs.length > 0) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + t.pkgs[0]));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (i.resolveActivity(host.getPackageManager()) != null) {
                    host.startActivity(i);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        if (t.storeUrl != null && !t.storeUrl.isEmpty()) {
            openWeb(t.storeUrl);
        } else {
            toast("没有可用的应用商店入口");
        }
    }

    private void openRecorder() {
        try {
            Intent i = new Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION);
            if (i.resolveActivity(host.getPackageManager()) == null) {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=录音机"));
            }
            host.startActivity(i);
        } catch (Throwable e) {
            try {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("audio/*");
                host.startActivity(Intent.createChooser(send, "选择录音应用"));
            } catch (Throwable e2) {
                toast("未找到可用的录音应用：" + msg(e2));
            }
        }
    }

    private void openCameraVideo() {
        try {
            Intent i = new Intent(MediaStore.ACTION_VIDEO_CAPTURE);
            i.putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1);
            if (i.resolveActivity(host.getPackageManager()) == null) {
                toast("未找到可用的相机应用");
                return;
            }
            host.startActivity(i);
        } catch (Throwable e) {
            toast("打开相机失败：" + msg(e));
        }
    }

    private void openGallery() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
            i.setType("video/*");
            if (i.resolveActivity(host.getPackageManager()) == null) {
                pickVideoThenShare();
                return;
            }
            host.startActivity(i);
        } catch (Throwable e) {
            pickVideoThenShare();
        }
    }

    private void pickVideoThenShare() {
        try {
            Intent pick = new Intent(Intent.ACTION_PICK, MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
            pick.setType("video/*");
            if (pick.resolveActivity(host.getPackageManager()) == null) {
                Intent get = new Intent(Intent.ACTION_GET_CONTENT);
                get.setType("video/*");
                get.addCategory(Intent.CATEGORY_OPENABLE);
                host.startActivityForResult(Intent.createChooser(get, "选择视频"), REQ_PICK_VIDEO);
                return;
            }
            host.startActivityForResult(pick, REQ_PICK_VIDEO);
        } catch (Throwable e) {
            toast("打开视频选择器失败：" + msg(e));
        }
    }

    private void sharePickedVideo(Uri uri, boolean preferEditor) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("video/*");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            host.startActivity(Intent.createChooser(send, preferEditor ? "发送到剪辑应用" : "发送到发布平台"));
        } catch (Throwable e) {
            toast("分享失败：" + msg(e));
        }
    }

    private void openWeb(String url) {
        if (url == null || url.trim().isEmpty()) {
            toast("地址为空");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            host.startActivity(i);
        } catch (Throwable e) {
            toast("无法打开浏览器：" + msg(e));
        }
    }

    // ================================================================ 内部入口

    private void openMain(String action) {
        closeSelf();
        if (host instanceof MainActivity) {
            ((MainActivity) host).handleFullStackAction(action);
        } else if (callbacks != null) {
            callbacks.onAction(action);
        }
    }

    private void closeSelf() {
        if (callbacks != null) callbacks.onClose();
    }

    private void openReverse() {
        try {
            closeSelf();
            host.startActivity(new Intent(host, ReverseStudioActivity.class));
        } catch (Throwable e) {
            toast("打开逆向工作室失败：" + msg(e));
        }
    }

    private void showLearningDialog() {
        final String[] names = {"菜鸟教程 · 编程基础", "Hello 算法 · 数据结构与算法", "MDN Web Docs · 前端与 Web",
                "CS 自学指南 · 计算机学习路线", "Pro Git 中文版 · Git 入门到进阶",
                "CTF Wiki · 网络安全与逆向基础", "OWASP Top 10 · Web 安全"};
        new AlertDialog.Builder(host)
                .setTitle("学习路线")
                .setItems(names, (d, w) -> openWeb(learningUrls.get(w)))
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showReverseToolsDialog() {
        final List<Tool> list = new ArrayList<>();
        for (Tool t : tools) {
            if ("逆向".equals(t.category) || "安全".equals(t.category) || "调试".equals(t.category)) {
                list.add(t);
            }
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Tool t = list.get(i);
            names[i] = t.name + "    · " + statusOf(t);
        }
        new AlertDialog.Builder(host)
                .setTitle("专业逆向与安全工具（" + list.size() + " 项）")
                .setItems(names, (d, w) -> {
                    Tool t = list.get(w);
                    if ("reverse".equals(t.id)) openReverse();
                    else showToolDialog(t);
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showModelHelp() {
        new AlertDialog.Builder(host)
                .setTitle("AI 模型与 Agent")
                .setMessage("VS Code PE 内置 AI 工作区，采用 OpenAI 兼容协议：\n\n"
                        + "• 可配置任意兼容端点（DeepSeek、OpenAI、通义千问、Kimi、硅基流动、Ollama/LM Studio 网关等）；\n"
                        + "• 支持多模型切换、API Key 本地保存与 Agent 工具调用；\n"
                        + "• 模型负责阅读、修改当前工作区文件，不替代外部专业工具。\n\n"
                        + "点击“配置模型”进入 AI 配置页；点击“AI 工作区”打开对话与文件编辑面板。")
                .setPositiveButton("配置模型", (d, w) -> openMain("open_ai_config"))
                .setNegativeButton("关闭", null)
                .show();
    }

    public void dispose() {
        if (exec != null) exec.shutdownNow();
    }
}
