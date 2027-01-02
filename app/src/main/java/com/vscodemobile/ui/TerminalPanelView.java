package com.vscodemobile.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.vscodemobile.R;
import com.vscodemobile.core.ToolchainManager;
import com.vscodemobile.util.Theme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 底部面板：问题 / 输出 / 调试控制台 / 终端（真实执行 /system/bin/sh 命令） */
public class TerminalPanelView extends LinearLayout {

    public static final int TAB_PROBLEMS = 0;
    public static final int TAB_OUTPUT = 1;
    public static final int TAB_DEBUG = 2;
    public static final int TAB_TERMINAL = 3;

    private static final Pattern ANSI = Pattern.compile("\u001B\\[[;\\d]*[ -/]*[@-~]");

    private final TextView[] tabViews = new TextView[4];
    private final TextView output;
    private final ScrollView scroll;
    private final LinearLayout inputRow;
    private final HorizontalScrollView chipsRow;
    private EditText input;
    private final TextView prompt;
    private LinearLayout headerBar;
    private int pluginBg = -1;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<String> history = new ArrayList<>();
    private int histPos = 0;
    private int tab = TAB_TERMINAL;
    private String cwd;
    private String baseCwd;
    private String statsText = "未打开文件";
    private String diagJson = "[]";
    private int problemCount = 0;
    private int errorCount = 0;
    private int warningCount = 0;
    private Runnable onClose;
    private final StringBuilder terminalBuf = new StringBuilder();
    private String problemsText = "";
    private String debugText = "调试控制台\n\n未启动调试会话。\n\n当前版本未接入 DAP 调试器，无法设置断点或单步执行。\n可在「运行和调试」中通过终端运行 Shell 脚本。\n";
    private String outputText = "VS Code PE · 输出\n";

    /** v5.3.1：内部插件模块背景色覆盖；传 -1 恢复默认。 */
    public void setPluginStyle(int bg) {
        pluginBg = bg;
        int c = bg == -1 ? 0xFF1E1E1E : bg;
        setBackgroundColor(c);
        if (scroll != null) scroll.setBackgroundColor(c);
        if (chipsRow != null) chipsRow.setBackgroundColor(c);
        if (headerBar != null) headerBar.setBackgroundColor(bg == -1 ? 0xFF252526 : bg);
        if (inputRow != null) inputRow.setBackgroundColor(bg == -1 ? 0xFF252526 : bg);
    }

    public TerminalPanelView(Context c) {
        this(c, null);
    }

    public TerminalPanelView(Context c, AttributeSet attrs) {
        super(c, attrs);
        setOrientation(VERTICAL);
        setBackgroundColor(0xFF1E1E1E);

        LinearLayout header = new LinearLayout(c);
        headerBar = header;
        header.setOrientation(HORIZONTAL);
        header.setBackgroundColor(0xFF252526);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Theme.dp(c, 8), 0, 0, 0);

        String[] names = {"问题", "输出", "调试控制台", "终端"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tv = new TextView(c);
            tv.setText(names[i]);
            tv.setTextSize(11);
            tv.setPadding(Theme.dp(c, 8), Theme.dp(c, 7), Theme.dp(c, 8), Theme.dp(c, 7));
            tv.setOnClickListener(v -> showTab(idx));
            header.addView(tv);
            tabViews[i] = tv;
        }
        View spacer = new View(c);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        ImageView clearBtn = new ImageView(c);
        clearBtn.setImageResource(R.drawable.ic_trash);
        clearBtn.setColorFilter(0xFFC5C5C5);
        int csz = Theme.dp(c, 28);
        clearBtn.setPadding(Theme.dp(c, 6), Theme.dp(c, 6), Theme.dp(c, 6), Theme.dp(c, 6));
        clearBtn.setOnClickListener(v -> clearCurrent());
        header.addView(clearBtn, new LinearLayout.LayoutParams(csz, csz));

        ImageView close = new ImageView(c);
        close.setImageResource(R.drawable.ic_close);
        close.setColorFilter(0xFFC5C5C5);
        close.setPadding(Theme.dp(c, 7), Theme.dp(c, 7), Theme.dp(c, 7), Theme.dp(c, 7));
        close.setOnClickListener(v -> {
            if (onClose != null) onClose.run();
        });
        header.addView(close, new LinearLayout.LayoutParams(csz, csz));

        addView(header, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 32)));

        View divider = new View(c);
        divider.setBackgroundColor(Theme.BORDER);
        addView(divider, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 1)));

        scroll = new ScrollView(c);
        scroll.setBackgroundColor(0xFF1E1E1E);
        scroll.setFillViewport(true);
        output = new TextView(c);
        output.setTypeface(Typeface.MONOSPACE);
        output.setTextSize(11.5f);
        output.setTextColor(0xFFCCCCCC);
        output.setLineSpacing(0, 1.12f);
        output.setPadding(Theme.dp(c, 10), Theme.dp(c, 8), Theme.dp(c, 10), Theme.dp(c, 8));
        output.setTextIsSelectable(false);
        output.setOnLongClickListener(v -> {
            String txt = output.getText() == null ? "" : output.getText().toString();
            if (txt.trim().isEmpty()) return true;
            android.widget.PopupMenu pm = new android.widget.PopupMenu(c, v);
            pm.getMenu().add("复制全部内容");
            pm.getMenu().add("清空面板");
            pm.setOnMenuItemClickListener(it -> {
                if (it.getTitle().toString().startsWith("复制")) {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) c.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("vscode-mobile", txt));
                    android.widget.Toast.makeText(c, "已复制 " + txt.length() + " 个字符", android.widget.Toast.LENGTH_SHORT).show();
                } else {
                    clearPanel();
                }
                return true;
            });
            pm.show();
            return true;
        });
        scroll.addView(output, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        // 终端快捷命令芯片
        chipsRow = new HorizontalScrollView(c);
        chipsRow.setHorizontalScrollBarEnabled(false);
        chipsRow.setBackgroundColor(0xFF1E1E1E);
        LinearLayout chips = new LinearLayout(c);
        chips.setOrientation(HORIZONTAL);
        chips.setPadding(Theme.dp(c, 6), Theme.dp(c, 4), Theme.dp(c, 6), Theme.dp(c, 2));
        String[] quick = {"ls", "ls -la", "pwd", "date", "whoami", "cat README.md", "clang --version", "python3 --version", "node -v", "go version", "rustc --version", "git status", "clear"};
        for (String q : quick) {
            TextView chip = new TextView(c);
            chip.setText(q);
            chip.setTextColor(0xFFB8D7FF);
            chip.setTextSize(10.5f);
            chip.setTypeface(Typeface.MONOSPACE);
            chip.setPadding(Theme.dp(c, 8), Theme.dp(c, 4), Theme.dp(c, 8), Theme.dp(c, 4));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xFF2D2D30);
            bg.setStroke(1, 0xFF3C3C3C);
            bg.setCornerRadius(Theme.dpf(c, 10));
            chip.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Theme.dp(c, 6);
            chip.setOnClickListener(v -> {
                input.setText(q);
                submit();
            });
            chips.addView(chip, lp);
        }
        chipsRow.addView(chips);
        addView(chipsRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 34)));

        inputRow = new LinearLayout(c);
        inputRow.setOrientation(HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setBackgroundColor(0xFF252526);
        inputRow.setPadding(Theme.dp(c, 10), Theme.dp(c, 2), Theme.dp(c, 6), Theme.dp(c, 2));

        prompt = new TextView(c);
        prompt.setText("›");
        prompt.setTextColor(Theme.ACCENT_LIGHT);
        prompt.setTextSize(16);
        prompt.setTypeface(Typeface.MONOSPACE);
        inputRow.addView(prompt);

        input = new EditText(c);
        input.setBackgroundColor(0x00000000);
        input.setTextColor(0xFFE7E7E7);
        input.setHintTextColor(0xFF7A7A7A);
        input.setHint("输入 shell 命令，回车执行（↑↓ 历史）");
        input.setTypeface(Typeface.MONOSPACE);
        input.setTextSize(12);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setPadding(Theme.dp(c, 8), Theme.dp(c, 6), Theme.dp(c, 8), Theme.dp(c, 6));
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit();
                return true;
            }
            return false;
        });
        input.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_ENTER) {
                    submit();
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (histPos > 0) {
                        histPos--;
                        input.setText(history.get(histPos));
                        input.setSelection(input.getText().length());
                    }
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (histPos < history.size() - 1) {
                        histPos++;
                        input.setText(history.get(histPos));
                    } else {
                        histPos = history.size();
                        input.setText("");
                    }
                    input.setSelection(input.getText().length());
                    return true;
                }
            }
            return false;
        });
        inputRow.addView(input, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        ImageView run = new ImageView(c);
        run.setImageResource(R.drawable.ic_play);
        run.setColorFilter(0xFF89D185);
        int rsz = Theme.dp(c, 30);
        run.setPadding(Theme.dp(c, 7), Theme.dp(c, 7), Theme.dp(c, 7), Theme.dp(c, 7));
        run.setOnClickListener(v -> submit());
        inputRow.addView(run, new LinearLayout.LayoutParams(rsz, rsz));

        addView(inputRow, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 38)));

        showTab(TAB_TERMINAL);
    }

    public void setOnClose(Runnable r) {
        onClose = r;
    }

    public void setCwd(String dir) {
        baseCwd = dir;
        cwd = dir;
        if (terminalBuf.indexOf("\n$ ") < 0) {
            terminalBuf.setLength(0);
            terminalBuf.append("终端（内置 Bash 工具链 / 系统 sh 回退）\n工作目录：")
                    .append(cwd == null ? "（应用私有目录）" : cwd).append("\n");
            if (tab == TAB_TERMINAL) output.setText(terminalBuf);
        }
    }

    public void setStats(String text) {
        statsText = text;
        refreshProblems();
    }

    public void setDiagnostics(String json) {
        diagJson = json == null ? "[]" : json;
        refreshProblems();
    }

    public int getProblemCount() {
        return problemCount;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public int getWarningCount() {
        return warningCount;
    }

    public int getTab() {
        return tab;
    }

    public void focusInput() {
        input.requestFocus();
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    public void showTab(int idx) {
        tab = idx;
        for (int i = 0; i < tabViews.length; i++) {
            tabViews[i].setTextColor(i == idx ? 0xFFFFFFFF : 0xFF8A8A8A);
            tabViews[i].setTypeface(i == idx ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        inputRow.setVisibility(idx == TAB_TERMINAL ? VISIBLE : GONE);
        chipsRow.setVisibility(idx == TAB_TERMINAL ? VISIBLE : GONE);
        if (idx == TAB_PROBLEMS) {
            refreshProblems();
        } else if (idx == TAB_OUTPUT) {
            output.setText(outputText);
            scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
        } else if (idx == TAB_DEBUG) {
            output.setText(debugText);
            scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
        } else {
            if (terminalBuf.length() == 0) {
                terminalBuf.append("终端（内置 Bash 工具链 / 系统 sh 回退）\n工作目录：")
                        .append(cwd == null ? "（应用私有目录）" : cwd).append("\n");
            }
            output.setText(terminalBuf);
            scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
        }
    }

    private void clearCurrent() {
        if (tab == TAB_TERMINAL) {
            clear();
        } else if (tab == TAB_OUTPUT) {
            outputText = "VS Code PE · 输出\n";
            output.setText(outputText);
        } else if (tab == TAB_DEBUG) {
            debugText = "调试控制台\n\n未启动调试会话。\n";
            output.setText(debugText);
        }
    }

    private void refreshProblems() {
        StringBuilder sb = new StringBuilder();
        problemCount = 0;
        errorCount = 0;
        warningCount = 0;
        try {
            JSONArray arr = new JSONArray(diagJson);
            problemCount = arr.length();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if ("warning".equals(o.optString("severity", "error"))) warningCount++;
                else errorCount++;
            }
            if (problemCount == 0) {
                sb.append("未发现问题\n");
            } else {
                sb.append("错误 ").append(errorCount).append(" 个   警告 ").append(warningCount).append(" 个\n\n");
                for (int i = 0; i < Math.min(problemCount, 60); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    boolean warn = "warning".equals(o.optString("severity", "error"));
                    String rule = o.optString("rule", "");
                    sb.append(warn ? "  [警告] " : "  [错误] ")
                            .append("第 ").append(o.optInt("line")).append(" 行 第 ").append(o.optInt("col"))
                            .append(" 列：").append(o.optString("msg"));
                    if (!rule.isEmpty()) sb.append("  [").append(rule).append("]");
                    sb.append("\n");
                }
                if (problemCount > 60) sb.append("  … 其余 ").append(problemCount - 60).append(" 个问题已省略\n");
            }
        } catch (Exception e) {
            sb.append("未发现问题\n");
        }
        sb.append("\n当前文件统计：").append(statsText)
                .append("\n\n提示：C++ 引擎实时执行括号配对、C/C++ 内存泄漏 / 空指针 / 重复释放 / 释放后使用、")
                .append("Java 空指针、Python 语法与缩进、JS 严格相等等检查，并在编辑器中以红色/黄色波浪线标出。");
        problemsText = sb.toString();
        if (tab == TAB_PROBLEMS) {
            output.setText(problemsText);
            scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
        }
    }

    private void submit() {
        String cmd = input.getText().toString().trim();
        if (cmd.isEmpty()) return;
        input.setText("");
        runCommand(cmd);
    }

    public void logOutput(String line) {
        outputText += line + "\n";
        if (outputText.length() > 20000) outputText = outputText.substring(outputText.length() - 10000);
        if (tab == TAB_OUTPUT) {
            output.setText(outputText);
            scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
        }
    }

    public void runCommand(String cmd) {
        if (cmd == null) return;
        cmd = cmd.trim();
        if (cmd.isEmpty()) return;
        if (cmd.equals("clear")) {
            clear();
            return;
        }
        if (history.isEmpty() || !history.get(history.size() - 1).equals(cmd)) {
            history.add(cmd);
        }
        histPos = history.size();
        append("\n$ " + cmd + "\n");
        logOutput("[终端] $ " + cmd);

        // 内置 cd：限制在本地工作区根目录内（"cd xxx && 命令" 复合命令交给内置 bash 处理）
        if (cmd.equals("cd") || (cmd.startsWith("cd ") && !cmd.contains("&&") && !cmd.contains(";"))) {
            handleCd(cmd.length() > 2 ? cmd.substring(2).trim() : "");
            return;
        }

        final String command = cmd;
        final Context ctx = getContext().getApplicationContext();
        new Thread(() -> {
            try {
                File dir = null;
                if (cwd != null) {
                    File d = new File(cwd);
                    if (d.isDirectory()) dir = d;
                }
                ProcessBuilder pb = null;
                // 优先使用内置工具链（Bash + Clang / Python / Node / JDK / Go / Rust / Git …）；
                // 若工具链尚未解压完成则等待；失败时回退到系统 /system/bin/sh，保证原有终端功能不丢失。
                if (!ToolchainManager.isReady(ctx)) {
                    if (ToolchainManager.isInstalling()) {
                        main.post(() -> append("[工具链] 正在准备内置工具链，命令将在解压完成后自动执行…\n"));
                    }
                    if (ToolchainManager.isInstalling() && ToolchainManager.awaitReady(ctx, 300_000)) {
                        pb = ToolchainManager.process(ctx, command, dir);
                    }
                } else {
                    pb = ToolchainManager.process(ctx, command, dir);
                }
                if (pb == null) {
                    pb = new ProcessBuilder("/system/bin/sh", "-c", command);
                    if (dir != null) pb.directory(dir);
                    pb.redirectErrorStream(true);
                }
                Process p = pb.start();
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(ANSI.matcher(line).replaceAll("")).append('\n');
                        if (sb.length() > 4096) {
                            final String chunk = sb.toString();
                            sb.setLength(0);
                            main.post(() -> append(chunk));
                        }
                    }
                }
                int code = p.waitFor();
                if (sb.length() > 0) {
                    final String chunk = sb.toString();
                    main.post(() -> append(chunk));
                }
                if (code != 0) {
                    main.post(() -> append("[退出码 " + code + "]\n"));
                }
            } catch (Exception ex) {
                main.post(() -> append("[错误] " + (ex.getMessage() == null ? ex.toString() : ex.getMessage()) + "\n"));
            }
        }, "vscm-term").start();
    }

    private void handleCd(String arg) {
        try {
            if (arg.isEmpty() || arg.equals("~")) {
                cwd = baseCwd;
                append("工作目录 -> " + (cwd == null ? "（应用私有目录）" : cwd) + "\n");
                return;
            }
            String path = arg;
            if ((path.startsWith("\"") && path.endsWith("\"")) || (path.startsWith("'") && path.endsWith("'"))) {
                path = path.substring(1, path.length() - 1);
            }
            File target = new File(path);
            if (!target.isAbsolute()) {
                if (cwd == null) {
                    append("cd: 当前没有本地工作目录\n");
                    return;
                }
                target = new File(cwd, path);
            }
            String canonical = target.getCanonicalPath();
            if (baseCwd != null) {
                String base = new File(baseCwd).getCanonicalPath();
                if (!canonical.equals(base) && !canonical.startsWith(base + File.separator)) {
                    append("cd: 只能进入当前工作区内的目录\n");
                    return;
                }
            }
            if (!target.isDirectory()) {
                append("cd: 目录不存在: " + arg + "\n");
                return;
            }
            cwd = canonical;
            append("工作目录 -> " + cwd + "\n");
        } catch (Exception e) {
            append("cd: " + e.getMessage() + "\n");
        }
    }

    public void append(String s) {
        terminalBuf.append(s);
        if (terminalBuf.length() > 80000) {
            terminalBuf.delete(0, terminalBuf.length() - 40000);
        }
        if (tab == TAB_TERMINAL) {
            output.setText(terminalBuf);
            scroll.post(() -> scroll.fullScroll(FOCUS_DOWN));
        }
    }

    public void clear() {
        terminalBuf.setLength(0);
        if (tab == TAB_TERMINAL) output.setText("");
    }

    public void clearPanel() {
        if (tab == TAB_TERMINAL) {
            terminalBuf.setLength(0);
            output.setText("");
        } else if (tab == TAB_OUTPUT) {
            outputText = "";
            output.setText("");
        } else if (tab == TAB_PROBLEMS) {
            problemsText = "";
            output.setText("");
        } else {
            debugText = "";
            output.setText("");
        }
    }
}
