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
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 内嵌式全栈工作台面板：仿桌面 VS Code 底部面板，直接展开在主界面下方，
 * 不再启动单独的 Activity。所有能力仍通过统一入口与适配层调用，不重写专业工具。
 */
public class FullStackPanelView extends LinearLayout {
    private static final String SP = "fullstack_hub";
    private static final int REQ_PICK_VIDEO = 2001;

    private static final int COLOR_BLUE = 0xFF3794FF;
    private static final int COLOR_CYAN = 0xFF4EC9B0;
    private static final int COLOR_GREEN = 0xFF89D185;
    private static final int COLOR_YELLOW = 0xFFDCDCAA;
    private static final int COLOR_PURPLE = 0xFFC586C0;
    private static final int COLOR_ORANGE = 0xFFCE9178;
    private static final int COLOR_RED = 0xFFF14C4C;
    private static final int COLOR_PINK = 0xFFFB7299;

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
    private ExecutorService exec;
    private final Map<String, String> probe = new LinkedHashMap<>();
    private boolean probing;
    private boolean toolchainReady;

    private final List<Tool> tools = new ArrayList<>();
    private final List<String> learningUrls = new ArrayList<>();

    private TextView summaryView;
    private ScrollView scroll;
    private LinearLayout contentBox;
    private final TextView[] tabTitles = new TextView[3];
    private final View[] tabUnderlines = new View[3];
    private int activeTab = 0;
    private int scrollY = 0;

    public FullStackPanelView(Activity host, Callbacks callbacks) {
        super(host);
        this.host = host;
        this.callbacks = callbacks;
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF1E1E1E);
        setClickable(true);
        setElevation(dp(6));
        exec = Executors.newSingleThreadExecutor();
        buildTools();
        buildPanelUi();
        renderTab();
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

    public void selectTab(int tab) {
        if (tab < 0 || tab > 2) tab = 0;
        activeTab = tab;
        if (scroll != null) scroll.scrollTo(0, 0);
        renderTab();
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

    private GradientDrawable bg(int fill, int radiusDp, int strokeColor, int strokeDp) {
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

    // ================================================================ 面板骨架

    private void buildPanelUi() {
        // 与编辑区之间的 VS Code 风格横向分隔线
        View topLine = new View(host);
        topLine.setBackgroundColor(0xFF3C3C3C);
        addView(topLine, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));

        // 面板标签栏：全栈流水线 / 专业工具 / 接入原则
        LinearLayout tabBar = new LinearLayout(host);
        tabBar.setOrientation(HORIZONTAL);
        tabBar.setGravity(Gravity.CENTER_VERTICAL);
        tabBar.setBackgroundColor(0xFF252526);
        tabBar.setPadding(dp(4), 0, dp(4), 0);

        String[] names = {"全栈流水线", "专业工具", "接入原则"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            LinearLayout tab = new LinearLayout(host);
            tab.setOrientation(VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(9), 0, dp(9), 0);
            tab.setOnClickListener(v -> selectTab(idx));
            TextView title = tv(names[i], 11.5f, 0xFF9D9D9D);
            title.setSingleLine(true);
            tab.addView(title, new LayoutParams(LayoutParams.WRAP_CONTENT, 0, 1f));
            View underline = new View(host);
            underline.setBackgroundColor(0xFF007ACC);
            tab.addView(underline, new LayoutParams(LayoutParams.MATCH_PARENT, dp(2)));
            tabTitles[i] = title;
            tabUnderlines[i] = underline;
            tabBar.addView(tab, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        }

        View spacer = new View(host);
        tabBar.addView(spacer, new LayoutParams(0, 1, 1f));

        TextView refresh = tv("刷新", 10.5f, 0xFFCCCCCC);
        refresh.setPadding(dp(8), dp(5), dp(8), dp(5));
        refresh.setBackground(bg(0xFF3A3D41, 2, 0, 0));
        refresh.setOnClickListener(v -> startProbe());
        LinearLayout.LayoutParams rlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rlp.rightMargin = dp(4);
        tabBar.addView(refresh, rlp);

        TextView close = tv("×", 17, 0xFFCCCCCC);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(8), 0, dp(8), dp(4));
        close.setContentDescription("收起全栈工作台");
        close.setOnClickListener(v -> {
            if (callbacks != null) callbacks.onClose();
        });
        tabBar.addView(close, new LayoutParams(dp(30), LayoutParams.MATCH_PARENT));
        addView(tabBar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(34)));

        View tabLine = new View(host);
        tabLine.setBackgroundColor(0xFF3C3C3C);
        addView(tabLine, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));

        // 状态摘要 + 快捷按钮（对应 VS Code 面板工具条）
        LinearLayout toolbar = new LinearLayout(host);
        toolbar.setOrientation(HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(0xFF1E1E1E);
        toolbar.setPadding(dp(10), dp(4), dp(6), dp(4));

        summaryView = tv("", 10.5f, 0xFF9CDCFE);
        summaryView.setSingleLine(true);
        summaryView.setEllipsize(TextUtils.TruncateAt.END);
        toolbar.addView(summaryView, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView check = tv("检查", 10, 0xFFE7E7E7);
        check.setPadding(dp(7), dp(4), dp(7), dp(4));
        check.setBackground(bg(0xFF3A3D41, 2, 0, 0));
        check.setOnClickListener(v -> startProbe());
        LinearLayout.LayoutParams clp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(4);
        toolbar.addView(check, clp);

        TextView env = tv("配置环境", 10, 0xFFFFFFFF);
        env.setPadding(dp(7), dp(4), dp(7), dp(4));
        env.setBackground(bg(0xFF0E639C, 2, 0, 0));
        env.setOnClickListener(v -> openMain("open_toolchain"));
        LinearLayout.LayoutParams elp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        elp.leftMargin = dp(4);
        toolbar.addView(env, elp);
        addView(toolbar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(32)));

        scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xFF1E1E1E);
        contentBox = new LinearLayout(host);
        contentBox.setOrientation(VERTICAL);
        scroll.addView(contentBox, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void renderTab() {
        if (contentBox == null) return;
        contentBox.removeAllViews();
        for (int i = 0; i < 3; i++) {
            boolean active = (i == activeTab);
            tabTitles[i].setTextColor(active ? 0xFFFFFFFF : 0xFF9D9D9D);
            tabTitles[i].setTypeface(Typeface.create(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL));
            tabUnderlines[i].setBackgroundColor(active ? 0xFF007ACC : 0x00000000);
        }
        if (activeTab == 0) renderPipelineTab();
        else if (activeTab == 1) renderToolsTab();
        else renderPrinciplesTab();
        if (scroll != null) scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    private void addSeparator() {
        View line = new View(host);
        line.setBackgroundColor(0xFF2D2D30);
        contentBox.addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, dp(1)));
    }

    private TextView flatButton(String text, boolean primary, Runnable action) {
        TextView b = tv(text, 11f, primary ? 0xFFFFFFFF : 0xFFE7E7E7);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setPadding(dp(10), dp(5), dp(10), dp(5));
        b.setBackground(primary ? bg(0xFF0E639C, 2, 0, 0) : bg(0xFF3A3D41, 2, 0, 0));
        b.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Throwable e) {
                toast("操作失败：" + msg(e));
            }
        });
        return b;
    }

    // ================================================================ 标签页：流水线

    private void renderPipelineTab() {
        // 田字形快捷入口：2×2 等宽网格
        LinearLayout quick = new LinearLayout(host);
        quick.setOrientation(VERTICAL);
        quick.setPadding(dp(10), dp(8), dp(10), dp(6));
        LinearLayout row1 = new LinearLayout(host);
        row1.setOrientation(HORIZONTAL);
        addQuickTile(row1, "AI 工作区", "内置 Agent · 模型配置", () -> openMain("open_ai"));
        addQuickTile(row1, "逆向工作室", "APK 解析 · 重打包签名", this::openReverse);
        quick.addView(row1, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        LinearLayout row2 = new LinearLayout(host);
        row2.setOrientation(HORIZONTAL);
        addQuickTile(row2, "语言环境", "Clang / Python / Node / JDK", () -> openMain("open_toolchain"));
        addQuickTile(row2, "B站投稿", "打开创作中心上传成片", () -> openWeb("https://member.bilibili.com/platform/upload/video/frame"));
        quick.addView(row2, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        contentBox.addView(quick, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addSeparator();

        addFlowRow("01", "学习与认知", "学习路线、Git 入门、算法与安全基础", COLOR_BLUE,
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
        addFlowRow("04", "逆向与安全", "APK 逆向工作室；jadx、apktool、Ghidra、radare2、Frida 与 IDA Pro 适配接入", COLOR_ORANGE,
                new String[]{"逆向工作室", "专业反编译器", "安全靶场"},
                new Runnable[]{this::openReverse, this::showReverseToolsDialog,
                        () -> openWeb("https://ctf-wiki.org/")});
        addFlowRow("05", "录制与音频", "系统录音机、相机录像、视频库，素材直接进相册", COLOR_YELLOW,
                new String[]{"录音", "相机录像", "系统视频库"},
                new Runnable[]{this::openRecorder, this::openCameraVideo, this::openGallery});
        addFlowRow("06", "剪辑与音频处理", "剪映/CapCut 直达，选中的视频可分享到剪辑软件或平台", COLOR_GREEN,
                new String[]{"打开剪映", "选片分享/剪辑", "FFmpeg 适配"},
                new Runnable[]{() -> openAppByTool(findTool("jianying")), this::pickVideoThenShare,
                        () -> showToolDialog(findTool("ffmpeg"))});
        addFlowRow("07", "AI 模型与 Agent", "内置 AI 工作区，OpenAI 兼容协议接 DeepSeek、OpenAI、通义、Ollama", COLOR_PURPLE,
                new String[]{"AI 工作区", "配置模型", "模型说明"},
                new Runnable[]{() -> openMain("open_ai"), () -> openMain("open_ai_config"), this::showModelHelp});
        addFlowRow("08", "发布与运营", "成片直达 B站、抖音、YouTube 创作中心，也可分享到已安装的平台应用", COLOR_PINK,
                new String[]{"B站投稿", "抖音上传", "选片分享"},
                new Runnable[]{() -> openWeb("https://member.bilibili.com/platform/upload/video/frame"),
                        () -> openWeb("https://creator.douyin.com/creator-micro/content/upload"),
                        this::pickVideoThenShare});
    }

    private void addQuickTile(LinearLayout row, String title, String sub, Runnable action) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(VERTICAL);
        tile.setPadding(dp(10), dp(6), dp(10), dp(6));
        tile.setBackground(bg(0xFF252526, 2, 0xFF333333, 1));
        tile.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Throwable e) {
                toast("操作失败：" + msg(e));
            }
        });
        TextView t = tv(title, 12, 0xFFE7E7E7);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        tile.addView(t);
        TextView s = tv(sub, 10, 0xFF8A8A8A);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(s);
        LinearLayout.LayoutParams lp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        row.addView(tile, lp);
    }

    private void addFlowRow(String no, String title, String desc, int color,
                            String[] btnTexts, Runnable[] actions) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView num = tv(no, 11.5f, color);
        num.setTypeface(Typeface.DEFAULT_BOLD);
        num.setGravity(Gravity.CENTER);
        num.setPadding(dp(4), dp(1), dp(4), dp(1));
        num.setBackground(bg(0xFF2D2D30, 2, 0, 0));
        head.addView(num);
        TextView tt = tv(title, 13, 0xFFE7E7E7);
        tt.setTypeface(Typeface.DEFAULT_BOLD);
        LayoutParams tlp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(8);
        head.addView(tt, tlp);
        row.addView(head);

        TextView d = tv(desc, 11f, 0xFF9D9D9D);
        d.setMaxLines(1);
        d.setEllipsize(TextUtils.TruncateAt.END);
        d.setPadding(dp(2), dp(3), 0, dp(5));
        row.addView(d);

        LinearLayout btns = new LinearLayout(host);
        btns.setOrientation(HORIZONTAL);
        for (int i = 0; i < btnTexts.length && i < actions.length; i++) {
            TextView b = flatButton(btnTexts[i], i == 0, actions[i]);
            LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            if (i > 0) blp.leftMargin = dp(6);
            btns.addView(b, blp);
        }
        row.addView(btns);
        contentBox.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addSeparator();
    }

    // ================================================================ 标签页：工具矩阵

    private void renderToolsTab() {
        TextView hint = tv("点击工具查看适配方式与配置；状态来自本机只读探测，不会自动安装或上传文件。", 10.5f, 0xFF8A8A8A);
        hint.setPadding(dp(10), dp(7), dp(10), dp(5));
        contentBox.addView(hint);
        addSeparator();
        for (Tool t : tools) {
            contentBox.addView(toolRow(t));
            addSeparator();
        }
    }

    private LinearLayout toolRow(Tool t) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(7), dp(10), dp(7));
        row.setBackgroundColor(0xFF1E1E1E);
        row.setOnClickListener(v -> showToolDialog(t));

        View bar = new View(host);
        bar.setBackgroundColor(t.color);
        row.addView(bar, new LayoutParams(dp(2), dp(26)));

        LinearLayout mid = new LinearLayout(host);
        mid.setOrientation(VERTICAL);
        mid.setPadding(dp(8), 0, dp(6), 0);
        TextView name = tv(t.name, 12.5f, 0xFFE7E7E7);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(name);
        TextView cat = tv(t.category + " · " + typeShort(t.type), 10f, 0xFF8A8A8A);
        cat.setSingleLine(true);
        cat.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(cat);
        row.addView(mid, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView status = tv(statusOf(t), 10.5f, statusColor(t));
        status.setSingleLine(true);
        status.setMaxWidth(dp(96));
        status.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(status);
        return row;
    }

    private String typeShort(String type) {
        if ("internal".equals(type)) return "内置";
        if ("toolchain".equals(type)) return "工具链";
        if ("bin".equals(type)) return "外部 CLI";
        if ("app".equals(type)) return "应用";
        if ("web".equals(type)) return "网页";
        return type;
    }

    // ================================================================ 标签页：接入原则

    private void renderPrinciplesTab() {
        String[] lines = {
                "开源与商业工具都尊重授权，不捆绑、不分发未授权软件。",
                "内置工具直接调用，不重复实现同功能。",
                "外部 CLI 通过工具链 PATH 或自定义可执行路径接入，可随时替换版本。",
                "剪映、CapCut、系统录音机、相机、视频库通过 Android 标准 Intent 拉起。",
                "IDA Pro 为商业桌面软件，Android 无官方版；仅提供路径与远程入口配置。",
                "所有探测均为只读检查，不会在后台自动安装或上传任何文件。"
        };
        for (String line : lines) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(HORIZONTAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            TextView dot = tv("•", 11.5f, 0xFF3794FF);
            dot.setPadding(0, 0, dp(6), 0);
            row.addView(dot);
            TextView t = tv(line, 11.5f, 0xFFB5B5B5);
            t.setLineSpacing(dp(3), 1.0f);
            row.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            contentBox.addView(row);
            addSeparator();
        }
        TextView footer = tv("VS Code PE · 全栈工作台 · 内嵌式面板", 10f, 0xFF6A6A6A);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(8), dp(12), dp(8), dp(18));
        contentBox.addView(footer);
    }

    // ================================================================ 工具目录

    private void buildTools() {
        Tool t;

        t = new Tool("ide", "VS Code PE 编辑器", "编码", "internal",
                "代码编辑、语法高亮、首字母补全、分屏与内置终端。", COLOR_BLUE);
        tools.add(t);

        t = new Tool("ai", "AI 模型工作区", "模型", "internal",
                "内置 Agent 与 OpenAI 兼容协议，可接 DeepSeek、OpenAI、通义、Ollama 等模型端点。", COLOR_PURPLE);
        tools.add(t);

        t = new Tool("reverse", "APK 逆向工作室", "逆向", "internal",
                "内置 APK 解析、Manifest/DEX/资源查看、条目编辑、重打包与签名。", COLOR_ORANGE);
        tools.add(t);

        t = new Tool("toolchain", "Termux 工具链", "编译", "internal",
                "Clang/LLVM、Python、Node.js、OpenJDK、Go、Rust、Git、CMake 等真实编译器与运行时。", COLOR_CYAN);
        tools.add(t);

        t = new Tool("binutils", "binutils 二进制分析", "安全", "toolchain",
                "objdump / readelf / nm / strings，用于 ELF、SO 与二进制文件静态分析。", COLOR_CYAN);
        t.cmd = "objdump"; tools.add(t);

        t = new Tool("ffmpeg", "FFmpeg / FFprobe", "剪辑", "bin",
                "专业音视频转码、裁剪、拼接、压制、提取音轨与字幕封装。只做适配，不重写。", COLOR_GREEN);
        t.cmd = "ffmpeg"; tools.add(t);

        t = new Tool("ytdlp", "yt-dlp", "剪辑", "bin",
                "开源视频下载器，支持 B 站、YouTube 等站点视频与音频下载。", COLOR_GREEN);
        t.cmd = "yt-dlp"; tools.add(t);

        t = new Tool("jadx", "JADX", "逆向", "bin",
                "将 APK/DEX 反编译为可读 Java 源码，支持命令行与桌面端。", COLOR_ORANGE);
        t.cmd = "jadx"; tools.add(t);

        t = new Tool("apktool", "Apktool", "逆向", "bin",
                "APK 资源反编译与回编译，配合签名工具完成二次打包。", COLOR_ORANGE);
        t.cmd = "apktool"; tools.add(t);

        t = new Tool("ghidra", "Ghidra", "逆向", "bin",
                "NSA 开源逆向工程套件，支持反汇编、反编译与 Headless 批量分析。", COLOR_ORANGE);
        t.cmd = "ghidra"; tools.add(t);

        t = new Tool("ida", "IDA Pro", "逆向", "bin",
                "商业交互式反汇编/反编译工具。Android 端通过外部路径或远程桌面/远程分析机接入，不捆绑授权软件。", COLOR_ORANGE);
        t.cmd = "ida"; tools.add(t);

        t = new Tool("radare2", "radare2", "逆向", "bin",
                "开源逆向分析框架，提供反汇编、调试、补丁与二进制解析。", COLOR_ORANGE);
        t.cmd = "radare2"; tools.add(t);

        t = new Tool("frida", "Frida", "安全", "bin",
                "动态插桩与运行时分析框架，用于自有应用安全测试与协议研究。", COLOR_RED);
        t.cmd = "frida"; tools.add(t);

        t = new Tool("jianying", "剪映", "剪辑", "app",
                "专业移动端剪辑工具，一键打开或把选中的视频分享过去。", COLOR_GREEN);
        t.pkgs = new String[]{"com.lemon.lv", "com.lemon.lvoverseas"};
        t.storeUrl = "https://www.capcut.cn/"; tools.add(t);

        t = new Tool("capcut", "CapCut", "剪辑", "app",
                "剪映国际版，适合字幕、调色、转场与竖屏短视频剪辑。", COLOR_GREEN);
        t.pkgs = new String[]{"com.lemon.lvoverseas", "com.lemon.lv"};
        t.storeUrl = "https://www.capcut.com/"; tools.add(t);

        t = new Tool("recorder", "系统录音机", "音频", "app",
                "调用系统专业录音机录制人声、旁白与环境音。", COLOR_YELLOW);
        t.pkgs = new String[]{"com.android.soundrecorder", "com.google.android.soundrecorder",
                "com.coloros.soundrecorder", "com.huawei.soundrecorder", "com.sec.android.app.soundrecorder",
                "com.miui.soundrecorder", "com.android.recorder"};
        t.storeUrl = ""; tools.add(t);

        t = new Tool("camera", "相机录像", "录制", "app",
                "调用系统相机视频模式录制素材，直接保存到相册。", COLOR_YELLOW);
        t.pkgs = new String[]{"com.android.camera", "com.android.camera2", "com.huawei.camera",
                "com.oplus.camera", "com.xiaomi.camera"};
        t.storeUrl = ""; tools.add(t);

        t = new Tool("gallery", "系统视频库", "素材", "app",
                "打开系统视频库查看、挑选本次要剪辑或发布的成片。", COLOR_YELLOW);
        t.pkgs = new String[]{"com.android.gallery3d", "com.miui.gallery", "com.coloros.gallery3d",
                "com.huawei.photos", "com.google.android.apps.photos"};
        t.storeUrl = ""; tools.add(t);

        t = new Tool("bilibili", "B 站创作中心", "发布", "web",
                "一键进入 B 站投稿页，直接上传成片并填写标题、简介、封面与标签。", COLOR_PINK);
        t.url = "https://member.bilibili.com/platform/upload/video/frame"; tools.add(t);

        t = new Tool("douyin", "抖音创作者中心", "发布", "web",
                "进入抖音创作者中心上传视频，发布到抖音与西瓜视频。", COLOR_PINK);
        t.url = "https://creator.douyin.com/creator-micro/content/upload"; tools.add(t);

        t = new Tool("youtube", "YouTube Studio", "发布", "web",
                "进入 YouTube Studio 上传并管理视频。", COLOR_PINK);
        t.url = "https://studio.youtube.com/"; tools.add(t);

        t = new Tool("github", "GitHub", "协作", "web",
                "查看仓库、提交代码、发布 Release 与 Issues。", 0xFFCCCCCC);
        t.url = "https://github.com/k1GIVGUF/vs-code-pe"; tools.add(t);

        learningUrls.add("https://www.runoob.com/");
        learningUrls.add("https://www.hello-algo.com/");
        learningUrls.add("https://developer.mozilla.org/zh-CN/");
        learningUrls.add("https://csdiy.wiki/");
        learningUrls.add("https://git-scm.com/book/zh/v2");
        learningUrls.add("https://ctf-wiki.org/");
        learningUrls.add("https://owasp.org/www-project-top-ten/");
    }

    // ================================================================ 探测与状态

    private void updateSummary() {
        if (summaryView == null) return;
        summaryView.setText(summaryText());
    }

    private String summaryText() {
        if (probing) return "正在探测本机环境…";
        int ready = 0, total = 0, apps = 0;
        for (Tool t : tools) {
            if ("web".equals(t.type)) continue;
            total++;
            if (isToolReady(t)) ready++;
            if ("app".equals(t.type) && isAppInstalled(t.pkgs)) apps++;
        }
        String tc = toolchainReady ? "工具链已就绪" : (ToolchainManager.isInstalling() ? "工具链安装中" : "工具链未解压");
        return tc + " · 就绪 " + ready + "/" + total + " · 应用 " + apps;
    }

    private boolean isToolReady(Tool t) {
        if ("internal".equals(t.type) || "web".equals(t.type)) return true;
        if ("app".equals(t.type)) return isAppInstalled(t.pkgs);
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
                return hasSystemIntent(t) || isAppInstalled(t.pkgs) ? "系统可用" : "点击打开";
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

    private int statusColor(Tool t) {
        if ("web".equals(t.type)) return Theme.ACCENT_LIGHT;
        return isToolReady(t) ? COLOR_GREEN : 0xFF8A8A8A;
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
                String script = "for t in git python3 node npm java javac cc cmake ninja objdump readelf nm strings ffmpeg ffprobe yt-dlp jadx apktool ghidra radare2 r2 frida ida idat; do "
                        + "p=$(command -v $t 2>/dev/null | head -1); "
                        + "if [ -n \"$p\" ]; then v=$($t --version 2>&1 | head -1); [ -z \"$v\" ] && v=$($t -version 2>&1 | head -1); echo \"$t|$v\"; fi; done";
                ToolchainManager.CmdResult r = ToolchainManager.runSync(app, script,
                        ToolchainManager.homeDir(app), 12000);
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
                int sy = scroll == null ? 0 : scroll.getScrollY();
                activeTab = activeTab;
                renderTab();
                if (scroll != null) scroll.post(() -> scroll.scrollTo(0, sy));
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
        sb.append("接入方式：").append(typeLabel(t.type)).append("\n");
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
        if ("ida".equals(t.id)) {
            sb.append("\n说明：IDA Pro 为商业桌面软件，Android 无官方版本；这里提供可执行路径与远程地址两种适配，连接你电脑上的 IDA 或远程分析机。\n");
        }
        if ("ghidra".equals(t.id)) {
            sb.append("\n说明：可将 Ghidra 的 analyzeHeadless 脚本或启动器路径填入自定义路径，由 Termux 工具链调用。\n");
        }

        String positive;
        if ("internal".equals(t.type)) positive = "打开";
        else if ("web".equals(t.type)) positive = "打开网页";
        else if ("app".equals(t.type)) positive = "打开应用";
        else positive = "打开/运行";

        AlertDialog.Builder b = new AlertDialog.Builder(host)
                .setTitle(t.name + " · " + t.category)
                .setMessage(sb.toString())
                .setPositiveButton(positive, (d, w) -> performTool(t))
                .setNegativeButton("关闭", null);
        if ("bin".equals(t.type)) {
            b.setNeutralButton("配置路径", (d, w) -> showConfigDialog(t));
        } else if ("ida".equals(t.id)) {
            b.setNeutralButton("配置远程地址", (d, w) -> showConfigDialog(t));
        } else if ("app".equals(t.type) && t.storeUrl != null && !t.storeUrl.isEmpty()) {
            b.setNeutralButton("获取应用", (d, w) -> openWeb(t.storeUrl));
        }
        AlertDialog dialog = b.show();
        if ("bin".equals(t.type) && isToolReady(t)) {
            dialog.setButton(AlertDialog.BUTTON_NEUTRAL, "配置/测试", (d, w) -> showConfigDialog(t));
        }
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
                : "填写可执行文件的绝对路径，或工具链中已安装的命令名（如 ffmpeg、jadx）。留空表示自动检测 PATH。", 12, 0xFF9D9D9D);
        box.addView(tip);
        EditText ed = new EditText(host);
        ed.setSingleLine(true);
        ed.setTextColor(0xFFE7E7E7);
        ed.setHintTextColor(0xFF8A8A8A);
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
                    ToolchainManager.shq(p) + " --version 2>&1 | head -5", ToolchainManager.homeDir(host.getApplicationContext()), 10000);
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
        if ("ide".equals(t.id)) {
            closeSelf();
        } else if ("ai".equals(t.id)) {
            openMain("open_ai");
        } else if ("reverse".equals(t.id)) {
            openReverse();
        } else if ("toolchain".equals(t.id) || "binutils".equals(t.id)) {
            openMain("open_terminal");
        } else if ("ffmpeg".equals(t.id)) {
            File f = configuredFile(t.id);
            if (f == null && !probeHas("ffmpeg")) {
                showInstallHint(t, "pkg install ffmpeg", "在 Termux / 工具链安装 ffmpeg，或在“配置路径”里指定 ffmpeg 可执行文件。");
            } else {
                openMain("open_terminal");
            }
        } else if ("ytdlp".equals(t.id)) {
            File f = configuredFile(t.id);
            if (f == null && !probeHas("yt-dlp")) {
                showInstallHint(t, "pip install -U yt-dlp", "在工具链里执行 pip install -U yt-dlp，或在“配置路径”里指定可执行文件。");
            } else {
                openMain("open_terminal");
            }
        } else if ("jadx".equals(t.id) || "apktool".equals(t.id) || "ghidra".equals(t.id)
                || "ida".equals(t.id) || "radare2".equals(t.id) || "frida".equals(t.id)) {
            File f = configuredFile(t.id);
            if ("ida".equals(t.id)) {
                String v = sp().getString(pathKey("ida"), "");
                if (v.startsWith("http://") || v.startsWith("https://") || v.startsWith("rdp://")) {
                    openWeb(v);
                } else if (f != null && f.exists()) {
                    openMain("open_terminal");
                } else {
                    showInstallHint(t, "配置 IDA 路径或远程地址", "IDA Pro 为商业软件，不随应用分发。请点击“配置路径”填写你电脑上的 IDA 路径或远程桌面地址。");
                }
                return;
            }
            if (f == null && !probeHas(t.cmd)) {
                String hint = "jadx".equals(t.id) ? "下载 jadx 发行版并把 bin/jadx 路径填到“配置路径”，或安装到 Termux 工具链。"
                        : "apktool".equals(t.id) ? "下载 apktool 可执行 jar/wrapper 并配置路径，或安装到 Termux 工具链。"
                        : "ghidra".equals(t.id) ? "将 Ghidra 的 analyzeHeadless 或启动脚本路径填入“配置路径”，需 JDK 17+。"
                        : "radare2".equals(t.id) ? "在 Termux 工具链安装 radare2，或把 r2 可执行文件路径填入“配置路径”。"
                        : "在 Termux 工具链安装 frida-tools，或把 frida 可执行文件路径填入“配置路径”。";
                showInstallHint(t, t.cmd, hint);
            } else {
                openMain("open_terminal");
            }
        } else if ("jianying".equals(t.id) || "capcut".equals(t.id)) {
            openAppByTool(t);
        } else if ("recorder".equals(t.id)) {
            openRecorder();
        } else if ("camera".equals(t.id)) {
            openCameraVideo();
        } else if ("gallery".equals(t.id)) {
            openGallery();
        } else if ("bilibili".equals(t.id) || "douyin".equals(t.id)
                || "youtube".equals(t.id) || "github".equals(t.id)) {
            openWeb(t.url);
        }
    }

    private void showInstallHint(Tool t, String command, String hint) {
        new AlertDialog.Builder(host)
                .setTitle(t.name + " · 接入说明")
                .setMessage(hint + "\n\n参考命令：\n" + command
                        + "\n\n本工作台只做统一入口与适配，不重写专业工具，也不自动下载未授权软件。")
                .setPositiveButton("配置路径", (d, w) -> showConfigDialog(t))
                .setNeutralButton("打开终端", (d, w) -> openMain("open_terminal"))
                .setNegativeButton("关闭", null)
                .show();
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
                .setMessage("没有检测到可启动的应用。可以安装后再从工作台一键打开，或先选择视频分享给其他剪辑工具。")
                .setPositiveButton(t.storeUrl != null && !t.storeUrl.isEmpty() ? "打开官网" : "选片分享",
                        (d, w) -> {
                            if (t.storeUrl != null && !t.storeUrl.isEmpty()) openWeb(t.storeUrl);
                            else pickVideoThenShare();
                        })
                .setNegativeButton("关闭", null)
                .show();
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
            if ("reverse".equals(t.id) || "ida".equals(t.id) || "ghidra".equals(t.id)
                    || "jadx".equals(t.id) || "apktool".equals(t.id) || "radare2".equals(t.id)
                    || "frida".equals(t.id) || "binutils".equals(t.id)) {
                list.add(t);
            }
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Tool t = list.get(i);
            names[i] = t.name + "    · " + statusOf(t);
        }
        new AlertDialog.Builder(host)
                .setTitle("专业逆向与安全工具")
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
