package com.vscodemobile.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.util.AttributeSet;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.Scroller;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.vscodemobile.core.InternalPluginEngine;
import com.vscodemobile.core.NativeCore;
import com.vscodemobile.core.Prefs;
import com.vscodemobile.util.Fonts;
import com.vscodemobile.util.Theme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * VS Code 风格代码编辑器（自绘 View）。
 * 负责：行号、语法高亮、当前行、选区、括号匹配、查找高亮、缩略图、软键盘输入、
 * 中文输入法组合区、长按选择、复制/剪切/粘贴、撤销/重做、自动缩进、代码补全。
 */
public class CodeEditorView extends View {

    public interface Listener {
        void onContentChanged();
        void onCursorChanged();
        void onStateChanged();

        /** 硬件键盘快捷键（Ctrl+S / Ctrl+F / Ctrl+P 等），返回 true 表示已处理 */
        default boolean onEditorShortcut(KeyEvent event) {
            return false;
        }
    }

    public static class State {
        public String content = "";
        public String lang = "plaintext";
        public boolean dirty = false;
        public int cursor = 0, selStart = 0, selEnd = 0;
        public float scrollX = 0, scrollY = 0;
        public ArrayList<String> undo = new ArrayList<>();
        public int undoPos = 0;
        public ArrayList<Integer> folded = new ArrayList<>();
    }

    private static class Fold {
        int start, end;
        boolean collapsed;
    }

    private static class Snippet {
        String label, detail, body;
        Snippet(String label, String detail, String body) {
            this.label = label;
            this.detail = detail;
            this.body = body;
        }
    }

    /** 静态分析诊断（行/列从 1 开始） */
    private static class Diag {
        int line = 1, col = 1;
        String msg = "", severity = "error", rule = "";
    }

    private static final int MAX_UNDO = 80;
    private static final int TOUCH_SLOP = 12;

    // ---------- 文本与语言 ----------
    private String text = "";
    private String lang = "plaintext";
    private int[] lineStarts = new int[]{0, 0};
    private int[] tokens = new int[0];
    private int lineCount = 1;
    private boolean dirty = false;

    // ---------- 光标 / 选区 ----------
    private int cursor = 0;
    private int selStart = 0, selEnd = 0;
    private int bracketPos = -1, bracketMatch = -1;

    // ---------- 撤销 ----------
    private final ArrayList<String> undoStack = new ArrayList<>();
    private int undoPos = 0;

    // ---------- 设置 ----------
    private int tabSize = 4;
    private boolean insertSpaces = true;
    private boolean minimapEnabled = true;
    private boolean indentGuides = true;
    private boolean autoClosing = true;
    private boolean matchWords = true;
    private float textSizePx;
    private float lineHeightPx;
    private float lineHeightMul = 1.55f;
    private float charWidth;
    /** v5.3.0：空格实际宽度，用于 Tab 停靠位；不再假设 M 与空格的 advance 完全一致 */
    private float spaceWidth;
    private float gutterWidth;
    private final float textTopPad;
    private float minimapWidth;

    // ---------- v5.3.0：内部插件（.vscm）覆盖 + 自定义字体 ----------
    private Prefs prefsRef;
    private InternalPluginEngine.Overlay pluginOverlay;
    private Typeface editorTypeface;
    private float pluginFontSizeDelta = 0f;
    private boolean pluginAutoIndent = true;
    private boolean pluginCompletionSingleChar = false;
    private List<InternalPluginEngine.InputRule> pluginRules = new ArrayList<>();
    private int pluginBg = -1, pluginFg = -1, pluginGutterFg = -1, pluginCursor = -1;
    private int pluginSelection = -1, pluginLineHighlight = -1, pluginAccent = -1;

    // ---------- 滚动 ----------
    private float scrollX = 0, scrollY = 0;
    private final Scroller scroller;
    private float maxScrollX = 0, maxScrollY = 0;
    private float contentWidth = 0;

    // ---------- 绘制 ----------
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pLineNo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint();
    private final Paint pCursor = new Paint();
    private final Paint pMini = new Paint();
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pScroll = new Paint();
    private final Paint pSquiggle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDiagDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tmpPath = new Path();
    private final Rect tmpRect = new Rect();

    // ---------- 诊断（红/黄波浪线与标记） ----------
    private final List<Diag> diags = new ArrayList<>();
    private final Handler heavyHandler = new Handler(Looper.getMainLooper());
    private final Runnable heavyRunnable = new Runnable() {
        @Override
        public void run() {
            runHeavyNow();
        }
    };

    // ---------- 查找 ----------
    private int[] findPositions = new int[0];
    private int findCurrent = -1;
    private String lastFindError = "";

    // ---------- 匹配词高亮 ----------
    private int[] occurrences = new int[0];
    private String occWord = "";

    // ---------- 折叠 ----------
    private final List<Fold> folds = new ArrayList<>();
    private int[] visualToLine = new int[]{0};
    private int[] lineToVisual = new int[]{0};
    private int visualRows = 1;
    private float foldHitWidth = 22 * 2f;

    // ---------- 触摸 ----------
    private float downX, downY, lastX, lastY;
    private boolean dragging = false, selecting = false, miniDragging = false;
    private long lastTapTime = 0;
    private float lastTapX, lastTapY;
    private long longPressAt = 0;
    private float longPressX, longPressY;
    private final VelocityTracker velocityTracker;
    private boolean flinging = false;

    // ---------- 输入法 ----------
    private boolean composing = false;
    private int composingStart = -1, composingEnd = -1;

    // ---------- 补全 ----------
    private PopupWindow compPopup;
    private ListView compList;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable compRunnable = this::showCompletions;
    private int compWordStart = -1;
    private List<SuggestionAdapter.Item> compItems = new ArrayList<>();
    private SuggestionAdapter compAdapter;
    private int compSelected = 0;

    // ---------- 动作模式 ----------
    private ActionMode actionMode;

    private Listener listener;

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (dragging || miniDragging) return;
            int off = offsetAt(longPressX, longPressY);
            if (off < 0) return;
            int[] w = NativeCore.wordAt(text, off);
            if (w.length == 2 && w[1] > 0) {
                selStart = w[0];
                selEnd = w[0] + w[1];
                cursor = selEnd;
            } else {
                selStart = selEnd = cursor = off;
            }
            selecting = true;
            dragging = false;
            dismissCompletions();
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            invalidate();
            showActionMode();
            notifyCursor();
        }
    };

    public CodeEditorView(Context c) {
        this(c, null);
    }

    public CodeEditorView(Context c, AttributeSet attrs) {
        super(c, attrs);
        float density = c.getResources().getDisplayMetrics().density;
        textTopPad = 8 * density;
        minimapWidth = 60 * density;
        pSquiggle.setStyle(Paint.Style.STROKE);
        pSquiggle.setStrokeWidth(Math.max(1f, 1.15f * density));
        pSquiggle.setStrokeCap(Paint.Cap.ROUND);
        scroller = new Scroller(c);
        velocityTracker = VelocityTracker.obtain();

        setFocusable(true);
        setFocusableInTouchMode(true);
        setHorizontalScrollBarEnabled(false);
        setVerticalScrollBarEnabled(false);
        editorTypeface = Fonts.bundledMono(c);
        setBackgroundColor(Theme.BG_EDITOR);
        setTextSize(13);
        updateMetrics();
        undoStack.add("");
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    // ================================================================ 设置

    public void applyPrefs(Prefs p) {
        this.prefsRef = p;
        tabSize = p.tabSize();
        insertSpaces = p.insertSpaces();
        minimapEnabled = p.minimap();
        indentGuides = p.indentGuides();
        autoClosing = p.autoClosing();
        boolean mw = p.matchWords();
        if (matchWords != mw) {
            matchWords = mw;
            if (!matchWords) {
                occurrences = new int[0];
                occWord = "";
            } else {
                updateOccurrences();
            }
        }
        foldHitWidth = 22 * getResources().getDisplayMetrics().density;
        boolean compact = p.compact();
        lineHeightMul = compact ? 1.24f : 1.55f;
        pluginFontSizeDelta = 0f;
        pluginAutoIndent = true;
        pluginCompletionSingleChar = false;
        pluginRules = new ArrayList<>();
        pluginBg = pluginFg = pluginGutterFg = pluginCursor = -1;
        pluginSelection = pluginLineHighlight = pluginAccent = -1;
        String fontSpec = p.editorFontPath();
        float letterSpacing = 0f;

        // 内部插件补丁：界面字段覆盖（后启用的插件已在 Overlay 中合并，最后写入者生效）
        if (pluginOverlay != null && !pluginOverlay.isEmpty()) {
            JSONObject ui = pluginOverlay.ui;
            JSONObject in = pluginOverlay.input;
            if (ui.has("editorBg")) pluginBg = pluginOverlay.uiColor("editorBg", -1);
            if (ui.has("editorFg")) pluginFg = pluginOverlay.uiColor("editorFg", -1);
            if (ui.has("gutterFg")) pluginGutterFg = pluginOverlay.uiColor("gutterFg", -1);
            if (ui.has("cursor")) pluginCursor = pluginOverlay.uiColor("cursor", -1);
            if (ui.has("selection")) pluginSelection = pluginOverlay.uiColor("selection", -1);
            if (ui.has("lineHighlight")) pluginLineHighlight = pluginOverlay.uiColor("lineHighlight", -1);
            if (ui.has("accent")) pluginAccent = pluginOverlay.uiColor("accent", -1);
            if (ui.has("compact")) compact = pluginOverlay.uiBool("compact", compact);
            lineHeightMul = compact ? 1.24f : 1.55f;
            float lh = pluginOverlay.uiFloat("lineHeight", 0f);
            if (lh > 0f) lineHeightMul = Math.max(0.9f, Math.min(2.2f, lh));
            else lineHeightMul = clampFloat(lineHeightMul, 1.05f, 1.9f);
            pluginFontSizeDelta = Math.max(-4f, Math.min(12f, pluginOverlay.uiFloat("fontSizeDelta", 0f)));
            if (pluginOverlay.uiBool("hideMinimap", false)) minimapEnabled = false;
            if (pluginOverlay.uiBool("hideIndentGuides", false)) indentGuides = false;
            if (ui.has("font")) {
                String pf = pluginOverlay.uiString("font", "");
                if (!pf.isEmpty()) fontSpec = pf;
            }
            if (ui.has("letterSpacing")) letterSpacing = Math.max(0f, Math.min(0.3f, pluginOverlay.uiFloat("letterSpacing", 0f)));
            if (in.has("tabSize")) tabSize = Math.max(1, Math.min(8, pluginOverlay.inputInt("tabSize", tabSize)));
            if (in.has("insertSpaces")) insertSpaces = pluginOverlay.inputBool("insertSpaces", insertSpaces);
            if (in.has("autoClosing")) autoClosing = pluginOverlay.inputBool("autoClosing", autoClosing);
            pluginAutoIndent = pluginOverlay.inputBool("autoIndent", true);
            pluginCompletionSingleChar = pluginOverlay.inputBool("completionSingleChar", false);
            if (pluginOverlay.rules != null) pluginRules = pluginOverlay.rules;
            // v5.3.1：modules.editor 覆盖（优先级高于旧版 ui.editorBg / ui.editorFg）
            if (pluginOverlay.moduleHas("editor", "bg")) {
                int mc = pluginOverlay.moduleColor("editor", "bg", -1);
                if (mc != -1) pluginBg = mc;
            }
            if (pluginOverlay.moduleHas("editor", "fg")) {
                int mc = pluginOverlay.moduleColor("editor", "fg", -1);
                if (mc != -1) pluginFg = mc;
            }
            // 启用背景图但插件没显式指定 editorBg 时，自动给编辑区一个半透明底色让背景图透出来
            boolean hasBgImg = !pluginOverlay.uiString("backgroundImage", "").trim().isEmpty();
            if (hasBgImg && !pluginOverlay.moduleHas("editor", "bg") && !pluginOverlay.ui.has("editorBg")) {
                pluginBg = 0xB31E1E1E;
            }
        }

        editorTypeface = Fonts.resolve(getContext(), fontSpec);
        pText.setTypeface(editorTypeface);
        pText.setLetterSpacing(letterSpacing);
        pLineNo.setLetterSpacing(0f);
        setBackgroundColor(pluginBg != -1 ? pluginBg : Theme.BG_EDITOR);
        setTextSize(p.fontSize() + pluginFontSizeDelta);
    }

    private static float clampFloat(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** 内部插件覆盖：设置后立刻重新应用全部编辑器设置。 */
    public void setPluginOverlay(InternalPluginEngine.Overlay ov) {
        this.pluginOverlay = ov;
        if (prefsRef != null) applyPrefs(prefsRef);
    }

    private int bgColor() { return pluginBg != -1 ? pluginBg : Theme.BG_EDITOR; }
    private int fgColor() { return pluginFg != -1 ? pluginFg : Theme.FG; }
    private int tokenColor(int tt) {
        if (tt >= 0 && tt < Theme.TOKEN.length) {
            if (tt == 0 && pluginFg != -1) return pluginFg;
            return Theme.TOKEN[tt];
        }
        return fgColor();
    }
    private int gutterColor(boolean active) {
        if (pluginGutterFg != -1) return pluginGutterFg;
        return active ? Theme.GUTTER_FG_ACTIVE : Theme.GUTTER_FG;
    }

    public void setMinimapDp(float dp) {
        float d = getResources().getDisplayMetrics().density;
        float w = dp * d;
        if (Math.abs(w - minimapWidth) > 0.5f) {
            minimapWidth = w;
            clampScroll();
            invalidate();
        }
    }

    /** 当前生效的缩进宽度 / 空格缩进（含内部插件覆盖），供状态栏与符号栏 Tab 使用。 */
    public int getTabSizeEffective() { return Math.max(1, tabSize); }
    public boolean isInsertSpacesEffective() { return insertSpaces; }

    /** 插入一个 Tab（遵守当前缩进宽度与空格/Tab 设置）。 */
    public void insertTab() {
        if (insertSpaces) {
            int col = cursor - lineStarts[lineOfOffset(cursor)];
            int add = Math.max(1, tabSize - (col % Math.max(1, tabSize)));
            insertText(new String(new char[add]).replace('\0', ' '));
        } else {
            insertText("\t");
        }
    }

    public void setTextSize(float sp) {
        sp = Math.max(8f, Math.min(32f, sp));
        textSizePx = sp * getResources().getDisplayMetrics().scaledDensity;
        pText.setTextSize(textSizePx);
        // v5.3.0：使用已解析的字体（默认内置 JetBrains Mono，真实等宽；也可为导入字体），不再硬编码系统 MONOSPACE。
        pText.setTypeface(editorTypeface != null ? editorTypeface : Fonts.bundledMono(getContext()));
        pLineNo.setTextSize(textSizePx * 0.92f);
        pLineNo.setTypeface(Fonts.bundledMono(getContext()));
        updateMetrics();
        if (lineStarts != null && text != null) {
            computeContentWidth();
            clampScroll();
        }
        invalidate();
    }

    private void computeContentWidth() {
        float maxW = 0;
        int lim = Math.min(lineCount, 20000);
        for (int i = 0; i < lim; i++) {
            int le = lineEnd(i);
            if (le <= lineStarts[i]) continue;
            float w = pText.measureText(text, lineStarts[i], le) + gutterWidth;
            if (w > maxW) maxW = w;
        }
        contentWidth = maxW + 24 * getResources().getDisplayMetrics().density;
    }

    private void updateMetrics() {
        if (pText.getTextSize() <= 0) return;
        charWidth = pText.measureText("M");
        if (charWidth <= 0f) charWidth = Math.max(1f, pText.measureText("0"));
        spaceWidth = pText.measureText(" ");
        if (spaceWidth <= 0f) spaceWidth = charWidth;
        lineHeightPx = Math.round(textSizePx * lineHeightMul);
        pLineNo.setColor(pluginGutterFg != -1 ? pluginGutterFg : Theme.GUTTER_FG);
        pLineNo.setTextAlign(Paint.Align.RIGHT);
        pCursor.setColor(pluginCursor != -1 ? pluginCursor : Theme.CURSOR);
        pFill.setStyle(Paint.Style.FILL);
    }

    private void updateGutter() {
        int digits = Math.max(3, String.valueOf(lineCount).length());
        float d = getResources().getDisplayMetrics().density;
        // 左侧预留折叠箭头，右侧是行号
        gutterWidth = Math.max(52 * d, digits * charWidth + 36 * d);
    }

    private int miniWidthPx() {
        return minimapEnabled ? (int) minimapWidth : 0;
    }

    // ================================================================ 文本装载

    public void setContent(String content, String language) {
        this.text = content == null ? "" : content;
        this.lang = language == null ? "plaintext" : language;
        this.dirty = false;
        this.cursor = this.selStart = this.selEnd = 0;
        this.scrollX = this.scrollY = 0;
        this.bracketPos = this.bracketMatch = -1;
        this.findPositions = new int[0];
        this.findCurrent = -1;
        composing = false;
        undoStack.clear();
        undoStack.add(this.text);
        undoPos = 0;
        folds.clear();
        dismissCompletions();
        reindex(new HashSet<>());
        flushHeavy();
        invalidate();
    }

    public String getText() {
        return text;
    }

    public String getLang() {
        return lang;
    }

    public void setLang(String language) {
        this.lang = language == null ? "plaintext" : language;
        reindex();
        flushHeavy();
        invalidate();
    }

    public boolean isDirty() {
        return dirty;
    }

    public void markSaved() {
        dirty = false;
    }

    public State exportState() {
        State s = new State();
        s.content = text;
        s.lang = lang;
        s.dirty = dirty;
        s.cursor = cursor;
        s.selStart = selStart;
        s.selEnd = selEnd;
        s.scrollX = scrollX;
        s.scrollY = scrollY;
        s.undo = new ArrayList<>(undoStack);
        s.undoPos = undoPos;
        s.folded = new ArrayList<>();
        for (Fold f : folds) if (f.collapsed) s.folded.add(f.start);
        return s;
    }

    public void importState(State s) {
        this.text = s.content == null ? "" : s.content;
        this.lang = s.lang == null ? "plaintext" : s.lang;
        this.dirty = s.dirty;
        this.undoStack.clear();
        if (s.undo != null && !s.undo.isEmpty()) undoStack.addAll(s.undo);
        else undoStack.add(this.text);
        this.undoPos = Math.max(0, Math.min(s.undoPos, undoStack.size() - 1));
        this.cursor = clamp(s.cursor, 0, text.length());
        this.selStart = clamp(s.selStart, 0, text.length());
        this.selEnd = clamp(s.selEnd, 0, text.length());
        this.scrollX = s.scrollX;
        this.scrollY = s.scrollY;
        composing = false;
        dismissCompletions();
        Set<Integer> foldedStarts = new HashSet<>();
        if (s.folded != null) foldedStarts.addAll(s.folded);
        reindex(foldedStarts);
        flushHeavy();
        clampScroll();
        updateBracketMatch();
        invalidate();
    }

    private void reindex() {
        reindex(null);
    }

    private void reindex(Set<Integer> keepFoldedStarts) {
        lineStarts = NativeCore.lineStarts(text);
        lineCount = Math.max(1, lineStarts.length - 1);
        updateGutter();
        tokens = NativeCore.highlight(text, lang);
        computeContentWidth();
        occWord = "";
        // 折叠范围与匹配词搜索较重，放到 110ms 防抖任务里，保证输入跟手
        for (int i = folds.size() - 1; i >= 0; i--) {
            Fold f = folds.get(i);
            if (f.start >= lineCount || f.end >= lineCount || f.end <= f.start) folds.remove(i);
        }
        rebuildVisualMap();
        updateBracketOnly();
        scheduleHeavy();
    }

    private void scheduleHeavy() {
        heavyHandler.removeCallbacks(heavyRunnable);
        heavyHandler.postDelayed(heavyRunnable, 110);
    }

    private void runHeavyNow() {
        if (text.length() > 2 * 1024 * 1024) return;
        Set<Integer> keep = new HashSet<>();
        for (Fold f : folds) if (f.collapsed) keep.add(f.start);
        recalcFolding(keep);
        rebuildVisualMap();
        computeContentWidth();
        updateOccurrences();
        clampScroll();
        invalidate();
    }

    /** 立即完成折叠/匹配词等重计算（切换文件、恢复快照时使用） */
    public void flushHeavy() {
        heavyHandler.removeCallbacks(heavyRunnable);
        runHeavyNow();
    }

    /** 设置静态分析结果（JSON 数组），在编辑器中绘制红色/黄色波浪线与行号标记 */
    public void setDiagnostics(String json) {
        diags.clear();
        if (json != null && !json.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    Diag d = new Diag();
                    d.line = Math.max(1, o.optInt("line", 1));
                    d.col = Math.max(1, o.optInt("col", 1));
                    d.msg = o.optString("msg", "");
                    d.severity = o.optString("severity", "error");
                    d.rule = o.optString("rule", "");
                    diags.add(d);
                }
            } catch (Exception ignored) {
            }
        }
        invalidate();
    }

    public List<String> getDiagnosticMessages() {
        List<String> out = new ArrayList<>();
        for (Diag d : diags) out.add(d.line + ":" + d.col + " " + d.msg);
        return out;
    }

    private void recalcFolding(Set<Integer> keepFoldedStarts) {
        if (keepFoldedStarts == null) {
            keepFoldedStarts = new HashSet<>();
            for (Fold f : folds) if (f.collapsed) keepFoldedStarts.add(f.start);
        }
        folds.clear();
        if (text.length() > 2 * 1024 * 1024) return;
        int[] r = NativeCore.foldingRanges(text, lang);
        for (int i = 0; i + 1 < r.length; i += 2) {
            int st = r[i], en = r[i + 1];
            if (en <= st || st < 0 || en >= lineCount) continue;
            Fold f = new Fold();
            f.start = st;
            f.end = en;
            f.collapsed = keepFoldedStarts.contains(st);
            folds.add(f);
        }
    }

    private void rebuildVisualMap() {
        int n = Math.max(1, lineCount);
        lineToVisual = new int[n];
        Arrays.fill(lineToVisual, -1);
        int[] vmap = new int[n];
        int rows = 0;
        int line = 0;
        while (line < n) {
            vmap[rows] = line;
            lineToVisual[line] = rows;
            rows++;
            Fold f = collapsedFoldAt(line);
            if (f != null && f.end > line) {
                line = Math.min(f.end + 1, n);
            } else {
                line++;
            }
        }
        visualRows = rows;
        visualToLine = Arrays.copyOf(vmap, rows);
    }

    /** 起始于 line 的已折叠范围（取跨度最大者） */
    private Fold collapsedFoldAt(int line) {
        Fold best = null;
        for (Fold f : folds) {
            if (f.collapsed && f.start == line) {
                if (best == null || f.end > best.end) best = f;
            }
        }
        return best;
    }

    public boolean isFolded(int line) {
        return collapsedFoldAt(line) != null;
    }

    public boolean hasFoldAt(int line) {
        for (Fold f : folds) if (f.start == line) return true;
        return false;
    }

    public int visualRowOf(int line) {
        return (line >= 0 && line < lineToVisual.length) ? lineToVisual[line] : -1;
    }

    public void refreshHighlight() {
        tokens = NativeCore.highlight(text, lang);
        invalidate();
    }

    // ================================================================ 光标 / 状态

    public int getCursor() {
        return cursor;
    }

    public int getSelStart() {
        return selStart;
    }

    public int getSelEnd() {
        return selEnd;
    }

    public boolean hasSelection() {
        return selStart != selEnd;
    }

    public int getLineCount() {
        return lineCount;
    }

    public int lineOfOffset(int off) {
        off = clamp(off, 0, text.length());
        int lo = 0, hi = lineCount - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (lineStarts[mid] <= off) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    /** 返回 {行(1基), 列(1基)} */
    public int[] getLineCol() {
        int line = lineOfOffset(cursor);
        return new int[]{line + 1, cursor - lineStarts[line] + 1};
    }

    public int getSelectionLineCount() {
        if (selStart == selEnd) return 0;
        return lineOfOffset(selEnd) - lineOfOffset(selStart) + 1;
    }

    public void setSelection(int s, int e) {
        s = clamp(s, 0, text.length());
        e = clamp(e, 0, text.length());
        selStart = Math.min(s, e);
        selEnd = Math.max(s, e);
        cursor = selEnd;
        updateBracketMatch();
        invalidate();
        notifyCursor();
    }

    public void selectAll() {
        setSelection(0, text.length());
    }

    public void setCursor(int pos, boolean scrollTo) {
        cursor = selStart = selEnd = clamp(pos, 0, text.length());
        updateBracketMatch();
        if (scrollTo) scrollToCursor();
        invalidate();
        notifyCursor();
    }

    public void gotoLine(int line0) {
        line0 = clamp(line0, 0, lineCount - 1);
        if (ensureLineVisible(line0)) clampScroll();
        int off = lineStarts[line0];
        cursor = selStart = selEnd = off;
        int v = lineToVisual[line0] >= 0 ? lineToVisual[line0] : 0;
        scrollY = v * lineHeightPx - getHeight() * 0.3f;
        scrollX = 0;
        clampScroll();
        updateBracketMatch();
        invalidate();
        notifyCursor();
    }

    /** 若某行被折叠隐藏，展开包含它的折叠块 */
    private boolean ensureLineVisible(int line) {
        boolean changed = false;
        boolean again = true;
        while (again) {
            again = false;
            if (line >= 0 && line < lineToVisual.length && lineToVisual[line] >= 0) break;
            for (Fold f : folds) {
                if (f.collapsed && f.start < line && line <= f.end) {
                    f.collapsed = false;
                    changed = true;
                    again = true;
                    break;
                }
            }
            if (again) rebuildVisualMap();
            else break;
        }
        return changed;
    }

    public void focusEditor() {
        requestFocus();
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
    }

    public void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
    }

    private void notifyCursor() {
        if (listener != null) {
            listener.onCursorChanged();
            listener.onStateChanged();
        }
    }

    private void notifyContent() {
        if (listener != null) {
            listener.onContentChanged();
            listener.onCursorChanged();
            listener.onStateChanged();
        }
    }

    // ================================================================ 编辑操作

    private void pushUndo() {
        while (undoStack.size() > undoPos + 1) undoStack.remove(undoStack.size() - 1);
        undoStack.add(text);
        if (undoStack.size() > MAX_UNDO) undoStack.remove(0);
        undoPos = undoStack.size() - 1;
    }

    public boolean canUndo() {
        return undoPos > 0;
    }

    public boolean canRedo() {
        return undoPos < undoStack.size() - 1;
    }

    public void undo() {
        if (!canUndo()) return;
        undoPos--;
        applyUndoSnapshot();
    }

    public void redo() {
        if (!canRedo()) return;
        undoPos++;
        applyUndoSnapshot();
    }

    private void applyUndoSnapshot() {
        text = undoStack.get(undoPos);
        cursor = clamp(cursor, 0, text.length());
        selStart = selEnd = cursor;
        dirty = true;
        reindex();
        clampScroll();
        invalidate();
        notifyContent();
    }

    private void commitEdit(int newCursor) {
        cursor = clamp(newCursor, 0, text.length());
        selStart = selEnd = cursor;
        dirty = true;
        reindex();
        scrollToCursor();
        invalidate();
        notifyContent();
    }

    /** 在当前光标/选区处插入文本（会处理换行自动缩进） */
    public void insertText(String s) {
        insertText(s, false);
    }

    private void insertText(String s, boolean fromIme) {
        if (s == null || s.isEmpty()) return;
        // 输入法回车（部分键盘以 commitText("\n") 提交）同样先确认补全，避免“想选中却换行”。
        if (fromIme && ("\n".equals(s) || "\r".equals(s)) && acceptCompletion(compSelected)) return;
        dismissCompletions();
        // v5.3.0：内部插件输入规则（literal：整段替换；regex：正则整段替换；suffix：连同光标前文本一起替换）
        if (pluginRules != null && !pluginRules.isEmpty() && !hasSelection()
                && s.length() <= 3 && s.indexOf('\n') < 0 && s.indexOf('\r') < 0) {
            for (InternalPluginEngine.InputRule rule : pluginRules) {
                if (rule == null || rule.pattern == null || rule.pattern.isEmpty()) continue;
                if ("suffix".equals(rule.mode)) {
                    int removeBefore = rule.pattern.length() - s.length();
                    if (removeBefore >= 0 && cursor >= removeBefore && rule.pattern.endsWith(s)) {
                        String candidate = text.substring(0, cursor) + s;
                        if (candidate.endsWith(rule.pattern)) {
                            String rep = rule.replace == null ? "" : rule.replace;
                            int oldCursor = cursor;
                            pushUndo();
                            text = text.substring(0, oldCursor - removeBefore) + rep + text.substring(oldCursor);
                            commitEdit(oldCursor - removeBefore + rep.length());
                            if (rep.length() == 1 && isIdentChar(rep.charAt(0))) scheduleCompletions();
                            return;
                        }
                    }
                } else if ("literal".equals(rule.mode)) {
                    if (s.equals(rule.pattern)) {
                        s = rule.replace == null ? "" : rule.replace;
                        break;
                    }
                } else if ("regex".equals(rule.mode)) {
                    try {
                        if (s.matches(rule.pattern)) {
                            s = s.replaceAll(rule.pattern, rule.replace == null ? "" : rule.replace);
                            break;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            if (s == null || s.isEmpty()) return;
        }
        if (s.length() == 1 && !hasSelection() && handleTypeChar(s.charAt(0))) {
            if (isIdentChar(s.charAt(0))) scheduleCompletions();
            return;
        }
        pushUndo();
        if (hasSelection()) {
            if (s.length() == 1) {
                char ch = s.charAt(0);
                if (autoClosing && (isOpenChar(ch) || isQuote(ch))) {
                    // 用括号 / 引号包裹选中文本
                    char close = matchingClose(ch);
                    String sel = text.substring(selStart, selEnd);
                    int oldEnd = selEnd;
                    text = text.substring(0, selStart) + ch + sel + close + text.substring(oldEnd);
                    int ns = selStart + 1;
                    int ne = ns + sel.length();
                    selStart = ns;
                    selEnd = ne;
                    cursor = ne;
                    dirty = true;
                    reindex();
                    scrollToCursor();
                    invalidate();
                    notifyContent();
                    return;
                }
            }
            text = text.substring(0, selStart) + text.substring(selEnd);
            cursor = selStart;
            selStart = selEnd = cursor;
        }
        String ins = s;
        int cursorAfter = -1;
        if (s.equals("\n")) {
            int line = lineOfOffset(cursor);
            char prev = cursor > 0 ? text.charAt(cursor - 1) : 0;
            char next = cursor < text.length() ? text.charAt(cursor) : 0;
            boolean between = autoClosing && isOpenChar(prev) && next == matchingClose(prev);
            String baseIndent = leadingIndent(line);
            // 内部插件可关闭自动缩进（autoIndent: false）
            String auto = pluginAutoIndent ? NativeCore.autoIndent(text, cursor, tabSize, insertSpaces) : "\n";
            ins = auto;
            if (between && pluginAutoIndent) {
                ins = auto + "\n" + baseIndent;
                cursorAfter = cursor + auto.length();
            }
            scrollX = 0; // 换行后回到行首，避免继承上一行的横向滚动
        }
        text = text.substring(0, cursor) + ins + text.substring(cursor);
        if (cursorAfter >= 0) {
            commitEdit(cursorAfter);
        } else {
            cursor += ins.length();
            commitEdit(cursor);
        }
        if (s.length() == 1 && isIdentChar(s.charAt(0))) scheduleCompletions();
    }

    /** 单字符输入：自动闭合括号/引号、跳过闭合符、} 反缩进。返回 true 表示已处理 */
    private boolean handleTypeChar(char ch) {
        int line = lineOfOffset(cursor);
        int ls = lineStarts[line];
        boolean onlyWsBefore = true;
        for (int i = ls; i < cursor; i++) {
            char c = text.charAt(i);
            if (c != ' ' && c != '\t') {
                onlyWsBefore = false;
                break;
            }
        }
        if (autoClosing && cursor < text.length() && text.charAt(cursor) == ch && isSkippableClose(ch)) {
            boolean skip = false;
            if (ch == '}') {
                skip = onlyWsBefore;
            } else if (isOpenChar(text.charAt(Math.max(0, cursor - 1))) && cursor > 0
                    && matchingClose(text.charAt(cursor - 1)) == ch) {
                skip = true;
            } else if (isQuote(ch) && cursor > 0 && text.charAt(cursor - 1) == ch) {
                skip = true;
            }
            if (skip) {
                setCursor(cursor + 1, true);
                return true;
            }
        }
        if (ch == '}') {
            if (onlyWsBefore && cursor > ls) {
                int back = 0;
                if (insertSpaces) {
                    while (back < tabSize && cursor - back > ls && text.charAt(cursor - back - 1) == ' ') back++;
                } else if (cursor - 1 >= ls && text.charAt(cursor - 1) == '\t') {
                    back = 1;
                }
                if (back > 0) {
                    pushUndo();
                    text = text.substring(0, cursor - back) + ch + text.substring(cursor);
                    commitEdit(cursor - back + 1);
                    return true;
                }
            }
            return false;
        }
        if (!autoClosing) return false;
        if (isOpenChar(ch) || isQuote(ch)) {
            if (isQuote(ch)) {
                if (ch == '\'' && cursor > 0 && isIdentChar(text.charAt(cursor - 1))) return false;
                if (cursor > 0 && text.charAt(cursor - 1) == '\\') return false;
                if (cursor < text.length() && isIdentChar(text.charAt(cursor))) return false;
            }
            char close = matchingClose(ch);
            pushUndo();
            text = text.substring(0, cursor) + ch + close + text.substring(cursor);
            commitEdit(cursor + 1);
            return true;
        }
        return false;
    }

    public void replaceSelection(String s) {
        insertText(s);
    }

    private void deleteBefore(int count) {
        deleteBeforeInternal(count);
        rescheduleCompletionAfterEdit();
    }

    private void deleteBeforeInternal(int count) {
        if (hasSelection()) {
            pushUndo();
            text = text.substring(0, selStart) + text.substring(selEnd);
            cursor = selStart;
            commitEdit(cursor);
            return;
        }
        if (cursor <= 0) return;
        if (count == 1 && autoClosing && cursor < text.length()
                && isPairChar(text.charAt(cursor - 1), text.charAt(cursor))) {
            pushUndo();
            text = text.substring(0, cursor - 1) + text.substring(cursor + 1);
            cursor--;
            commitEdit(cursor);
            return;
        }
        pushUndo();
        int start = cursor;
        while (count-- > 0 && start > 0) {
            if (start >= 2 && Character.isLowSurrogate(text.charAt(start - 1)) && Character.isHighSurrogate(text.charAt(start - 2))) start -= 2;
            else start -= 1;
        }
        text = text.substring(0, start) + text.substring(cursor);
        cursor = start;
        commitEdit(cursor);
    }

    private void deleteAfter(int count) {
        deleteAfterInternal(count);
        rescheduleCompletionAfterEdit();
    }

    private void deleteAfterInternal(int count) {
        dismissCompletions();
        if (hasSelection()) {
            deleteBeforeInternal(1);
            return;
        }
        if (cursor >= text.length()) return;
        pushUndo();
        int end = cursor;
        while (count-- > 0 && end < text.length()) {
            if (end + 1 < text.length() && Character.isHighSurrogate(text.charAt(end)) && Character.isLowSurrogate(text.charAt(end + 1))) end += 2;
            else end += 1;
        }
        text = text.substring(0, cursor) + text.substring(end);
        commitEdit(cursor);
    }

    /** 用新文本替换 [start, end) */
    public void replaceRange(int start, int end, String rep) {
        start = clamp(start, 0, text.length());
        end = clamp(end, start, text.length());
        dismissCompletions();
        pushUndo();
        text = text.substring(0, start) + rep + text.substring(end);
        commitEdit(start + rep.length());
    }

    // ================================================================ 查找 / 替换

    public int find(String query, boolean caseSensitive, boolean wholeWord) {
        if (query == null || query.isEmpty()) {
            findPositions = new int[0];
            findCurrent = -1;
            invalidate();
            return 0;
        }
        findPositions = NativeCore.search(text, query, caseSensitive, wholeWord);
        int count = findPositions.length / 2;
        if (count == 0) {
            findCurrent = -1;
            invalidate();
            return 0;
        }
        // 默认定位到光标之后（或当前覆盖光标）的第一个匹配
        findCurrent = 0;
        for (int i = 0; i < count; i++) {
            int s = findPositions[i * 2];
            int e = s + findPositions[i * 2 + 1];
            if (e >= selStart) {
                findCurrent = i;
                break;
            }
        }
        scrollToMatch(findCurrent);
        invalidate();
        return count;
    }

    /** 仅刷新匹配高亮，不移动光标 / 选区（用于编辑内容变化时） */
    public int refreshFind(String query, boolean caseSensitive, boolean wholeWord) {
        if (query == null || query.isEmpty()) {
            findPositions = new int[0];
            findCurrent = -1;
            invalidate();
            return 0;
        }
        int oldStart = (findCurrent >= 0 && findCurrent * 2 < findPositions.length) ? findPositions[findCurrent * 2] : -1;
        findPositions = NativeCore.search(text, query, caseSensitive, wholeWord);
        int count = findPositions.length / 2;
        if (count == 0) {
            findCurrent = -1;
            invalidate();
            return 0;
        }
        findCurrent = 0;
        if (oldStart >= 0) {
            int best = Integer.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                int d = Math.abs(findPositions[i * 2] - oldStart);
                if (d < best) {
                    best = d;
                    findCurrent = i;
                }
            }
        }
        invalidate();
        return count;
    }

    // ---------- 正则查找 / 替换（新增；原有字面量查找接口保持不变） ----------

    public String lastFindError() {
        return lastFindError == null ? "" : lastFindError;
    }

    private int[] regexPositions(String query, boolean caseSensitive, boolean wholeWord) {
        lastFindError = "";
        if (query == null || query.isEmpty()) return new int[0];
        try {
            int flags = caseSensitive ? 0 : Pattern.CASE_INSENSITIVE;
            Pattern pat = Pattern.compile(query, flags);
            Matcher m = pat.matcher(text);
            java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
            int guard = 0;
            while (m.find() && guard++ < 20000) {
                int st = m.start();
                int en = m.end();
                if (en <= st) {
                    m.region(Math.min(st + 1, text.length()), text.length());
                    if (st + 1 >= text.length()) break;
                    continue;
                }
                if (wholeWord) {
                    boolean lb = st > 0 && (Character.isLetterOrDigit(text.charAt(st - 1)) || text.charAt(st - 1) == '_');
                    boolean rb = en < text.length() && (Character.isLetterOrDigit(text.charAt(en)) || text.charAt(en) == '_');
                    if (lb || rb) continue;
                }
                out.add(st);
                out.add(en - st);
                if (out.size() >= 40000) break;
            }
            int[] arr = new int[out.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
            return arr;
        } catch (PatternSyntaxException e) {
            lastFindError = e.getDescription() == null ? "正则表达式错误" : e.getDescription();
            return new int[0];
        } catch (Exception e) {
            lastFindError = e.getMessage() == null ? "正则表达式错误" : e.getMessage();
            return new int[0];
        }
    }

    public int findRegex(String query, boolean caseSensitive, boolean wholeWord) {
        if (query == null || query.isEmpty()) {
            findPositions = new int[0];
            findCurrent = -1;
            invalidate();
            return 0;
        }
        findPositions = regexPositions(query, caseSensitive, wholeWord);
        int count = findPositions.length / 2;
        if (count == 0) {
            findCurrent = -1;
            invalidate();
            return 0;
        }
        findCurrent = 0;
        for (int i = 0; i < count; i++) {
            int s = findPositions[i * 2];
            int e = s + findPositions[i * 2 + 1];
            if (e >= selStart) {
                findCurrent = i;
                break;
            }
        }
        scrollToMatch(findCurrent);
        invalidate();
        return count;
    }

    public int refreshFindRegex(String query, boolean caseSensitive, boolean wholeWord) {
        if (query == null || query.isEmpty()) {
            findPositions = new int[0];
            findCurrent = -1;
            invalidate();
            return 0;
        }
        int oldStart = (findCurrent >= 0 && findCurrent * 2 < findPositions.length) ? findPositions[findCurrent * 2] : -1;
        findPositions = regexPositions(query, caseSensitive, wholeWord);
        int count = findPositions.length / 2;
        if (count == 0) {
            findCurrent = -1;
            invalidate();
            return 0;
        }
        findCurrent = 0;
        if (oldStart >= 0) {
            int best = Integer.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                int d = Math.abs(findPositions[i * 2] - oldStart);
                if (d < best) {
                    best = d;
                    findCurrent = i;
                }
            }
        }
        invalidate();
        return count;
    }

    /** 展开 Java 正则替换串中的 $1 / ${name} / \$ 转义。 */
    private static String expandReplacement(Matcher m, String rep) {
        if (rep == null) return "";
        StringBuilder sb = new StringBuilder();
        int n = rep.length();
        for (int i = 0; i < n; i++) {
            char ch = rep.charAt(i);
            if (ch == '\\' && i + 1 < n) {
                sb.append(rep.charAt(++i));
            } else if (ch == '$' && i + 1 < n) {
                char nx = rep.charAt(i + 1);
                if (nx == '{') {
                    int end = rep.indexOf('}', i + 2);
                    if (end > 0) {
                        String name = rep.substring(i + 2, end);
                        try {
                            String g = m.group(name);
                            if (g != null) sb.append(g);
                        } catch (Exception ignored) {
                        }
                        i = end;
                        continue;
                    }
                } else if (Character.isDigit(nx)) {
                    int gi = nx - '0';
                    int j = i + 2;
                    while (j < n && Character.isDigit(rep.charAt(j)) && gi * 10 + (rep.charAt(j) - '0') <= m.groupCount()) {
                        gi = gi * 10 + (rep.charAt(j) - '0');
                        j++;
                    }
                    if (gi <= m.groupCount()) {
                        String g = m.group(gi);
                        if (g != null) sb.append(g);
                        i = j - 1;
                        continue;
                    }
                }
                sb.append(ch);
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    public int replaceCurrentRegex(String query, String replacement, boolean caseSensitive, boolean wholeWord) {
        int[] pos = regexPositions(query, caseSensitive, wholeWord);
        if (lastFindError != null && !lastFindError.isEmpty()) return 0;
        int n = pos.length / 2;
        if (n == 0) return 0;
        int idx = 0;
        if (findCurrent >= 0 && findCurrent < n) idx = findCurrent;
        int s = pos[idx * 2], e = s + pos[idx * 2 + 1];
        String matched = text.substring(s, e);
        String repOut = replacement == null ? "" : replacement;
        try {
            Matcher m = Pattern.compile(query, caseSensitive ? 0 : Pattern.CASE_INSENSITIVE).matcher(matched);
            if (m.matches()) repOut = expandReplacement(m, replacement == null ? "" : replacement);
        } catch (Exception ignored) {
        }
        replaceRange(s, e, repOut);
        return 1;
    }

    public int replaceAllRegex(String query, String replacement, boolean caseSensitive, boolean wholeWord) {
        if (query == null || query.isEmpty()) return 0;
        lastFindError = "";
        try {
            Pattern pat = Pattern.compile(query, caseSensitive ? 0 : Pattern.CASE_INSENSITIVE);
            Matcher m = pat.matcher(text);
            StringBuilder sb = new StringBuilder(text.length());
            int last = 0, count = 0, guard = 0;
            while (m.find() && guard++ < 50000) {
                int st = m.start(), en = m.end();
                if (en <= st) {
                    if (st + 1 >= text.length()) break;
                    m.region(Math.min(st + 1, text.length()), text.length());
                    continue;
                }
                if (wholeWord) {
                    boolean lb = st > 0 && (Character.isLetterOrDigit(text.charAt(st - 1)) || text.charAt(st - 1) == '_');
                    boolean rb = en < text.length() && (Character.isLetterOrDigit(text.charAt(en)) || text.charAt(en) == '_');
                    if (lb || rb) continue;
                }
                sb.append(text, last, st);
                sb.append(expandReplacement(m, replacement == null ? "" : replacement));
                last = en;
                count++;
            }
            if (count == 0) return 0;
            sb.append(text, last, text.length());
            pushUndo();
            text = sb.toString();
            cursor = selStart = selEnd = Math.min(cursor, text.length());
            commitEdit(cursor);
            findPositions = new int[0];
            findCurrent = -1;
            return count;
        } catch (PatternSyntaxException e) {
            lastFindError = e.getDescription() == null ? "正则表达式错误" : e.getDescription();
            return 0;
        } catch (Exception e) {
            lastFindError = e.getMessage() == null ? "正则表达式错误" : e.getMessage();
            return 0;
        }
    }

    public int findCount() {
        return findPositions.length / 2;
    }

    public int findCurrentIndex() {
        return findCurrent;
    }

    public void findNext() {
        int n = findPositions.length / 2;
        if (n == 0) return;
        findCurrent = (findCurrent + 1) % n;
        scrollToMatch(findCurrent);
        invalidate();
    }

    public void findPrev() {
        int n = findPositions.length / 2;
        if (n == 0) return;
        findCurrent = (findCurrent - 1 + n) % n;
        scrollToMatch(findCurrent);
        invalidate();
    }

    public void clearFind() {
        findPositions = new int[0];
        findCurrent = -1;
        invalidate();
    }

    private void scrollToMatch(int idx) {
        if (idx < 0 || idx * 2 >= findPositions.length) return;
        int s = findPositions[idx * 2];
        int e = s + findPositions[idx * 2 + 1];
        selStart = s;
        selEnd = e;
        cursor = e;
        updateBracketMatch();
        scrollToCursor();
        notifyCursor();
    }

    public int replaceCurrent(String replacement) {
        if (findCurrent < 0 || findCurrent * 2 + 1 >= findPositions.length) return 0;
        int s = findPositions[findCurrent * 2];
        int e = s + findPositions[findCurrent * 2 + 1];
        String q = text.substring(s, e);
        replaceRange(s, e, replacement == null ? "" : replacement);
        return q.length();
    }

    public int replaceAll(String query, String replacement, boolean caseSensitive, boolean wholeWord) {
        if (query == null || query.isEmpty()) return 0;
        int[] pos = NativeCore.search(text, query, caseSensitive, wholeWord);
        int n = pos.length / 2;
        if (n == 0) return 0;
        pushUndo();
        StringBuilder sb = new StringBuilder(text.length());
        int last = 0;
        for (int i = 0; i < n; i++) {
            int s = pos[i * 2], l = pos[i * 2 + 1];
            sb.append(text, last, s).append(replacement == null ? "" : replacement);
            last = s + l;
        }
        sb.append(text, last, text.length());
        text = sb.toString();
        cursor = selStart = selEnd = Math.min(cursor, text.length());
        commitEdit(cursor);
        findPositions = new int[0];
        findCurrent = -1;
        return n;
    }

    /** 清除所有行尾空格与制表符，返回清除的字符数 */
    public int trimTrailingWhitespace() {
        String[] lines = text.split("\n", -1);
        StringBuilder sb = new StringBuilder(text.length());
        int removed = 0;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            int e = l.length();
            while (e > 0 && (l.charAt(e - 1) == ' ' || l.charAt(e - 1) == '\t')) { e--; removed++; }
            sb.append(l, 0, e);
            if (i < lines.length - 1) sb.append('\n');
        }
        if (removed == 0) return 0;
        pushUndo();
        text = sb.toString();
        cursor = selStart = selEnd = Math.min(cursor, text.length());
        commitEdit(cursor);
        return removed;
    }

    // ================================================================ 折叠

    public void toggleFoldAt(int line) {
        Fold target = null;
        for (Fold f : folds) {
            if (f.start == line && (target == null || f.end > target.end)) target = f;
        }
        if (target == null) return;
        boolean collapse = !target.collapsed;
        for (Fold f : folds) if (f.start == line) f.collapsed = collapse;
        rebuildVisualMap();
        if (collapse) fixCursorVisibility();
        clampScroll();
        scrollToCursor();
        updateBracketMatch();
        invalidate();
        notifyCursor();
    }

    public void foldAll() {
        for (Fold f : folds) {
            boolean nested = false;
            for (Fold g : folds) {
                if (g != f && g.start <= f.start && f.end <= g.end
                        && (g.start < f.start || f.end < g.end)) {
                    nested = true;
                    break;
                }
            }
            f.collapsed = !nested;
        }
        rebuildVisualMap();
        fixCursorVisibility();
        clampScroll();
        scrollToCursor();
        updateBracketMatch();
        invalidate();
        notifyCursor();
    }

    public void unfoldAll() {
        boolean any = false;
        for (Fold f : folds) {
            if (f.collapsed) any = true;
            f.collapsed = false;
        }
        if (!any) return;
        rebuildVisualMap();
        clampScroll();
        scrollToCursor();
        updateBracketMatch();
        invalidate();
        notifyCursor();
    }

    private void fixCursorVisibility() {
        int cl = lineOfOffset(cursor);
        if (cl < lineToVisual.length && lineToVisual[cl] < 0) {
            int target = cl;
            for (Fold f : folds) {
                if (f.collapsed && f.start < cl && cl <= f.end) target = Math.min(target, f.start);
            }
            selStart = selEnd = cursor = lineEnd(target);
        }
    }

    // ================================================================ 行操作 / 注释 / 缩进

    private static String repeatChar(char c, int n) {
        char[] arr = new char[Math.max(0, n)];
        Arrays.fill(arr, c);
        return new String(arr);
    }

    private String[] contentsList() {
        String[] arr = new String[lineCount];
        for (int l = 0; l < lineCount; l++) arr[l] = text.substring(lineStarts[l], lineEnd(l));
        return arr;
    }

    private static String buildFrom(List<String> lines, String sep, boolean trailing) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(lines.get(i));
        }
        if (trailing && !lines.isEmpty()) sb.append(sep);
        return sb.toString();
    }

    private int offsetAtLineCol(int line, int col) {
        line = clamp(line, 0, lineCount - 1);
        int len = lineEnd(line) - lineStarts[line];
        return lineStarts[line] + clamp(col, 0, len);
    }

    private int mapOldOffset(int off, int[] newStart, int[] oldLens, int[] newLens) {
        off = clamp(off, 0, text.length());
        int l = lineOfOffset(off);
        int rel = off - lineStarts[l];
        if (rel == 0) return newStart[l];
        int nrel = rel + (newLens[l] - oldLens[l]);
        if (nrel < 0) nrel = 0;
        if (nrel > newLens[l]) nrel = newLens[l];
        return newStart[l] + nrel;
    }

    /** Replace lines without changing structure; remap cursor and selection. */
    private void applyLineEdits(String[] replacement) {
        int n = lineCount;
        StringBuilder out = new StringBuilder(text.length() + 64);
        int[] newStart = new int[n];
        int[] oldLens = new int[n];
        int[] newLens = new int[n];
        for (int l = 0; l < n; l++) {
            newStart[l] = out.length();
            int ls = lineStarts[l];
            int ce = lineEnd(l);
            int le = (l + 1 < lineStarts.length) ? lineStarts[l + 1] : text.length();
            oldLens[l] = ce - ls;
            String content = (replacement != null && replacement[l] != null)
                    ? replacement[l] : text.substring(ls, ce);
            newLens[l] = content.length();
            out.append(content);
            out.append(text, ce, le);
        }
        int oldSelS = selStart, oldSelE = selEnd, oldCursor = cursor;
        boolean hadSel = oldSelS != oldSelE;
        int nSelS = mapOldOffset(oldSelS, newStart, oldLens, newLens);
        int nSelE = mapOldOffset(oldSelE, newStart, oldLens, newLens);
        int nCur = mapOldOffset(oldCursor, newStart, oldLens, newLens);
        pushUndo();
        text = out.toString();
        dirty = true;
        reindex();
        if (hadSel) {
            selStart = Math.min(nSelS, nSelE);
            selEnd = Math.max(nSelS, nSelE);
            cursor = selEnd;
        } else {
            selStart = selEnd = cursor = nCur;
        }
        scrollToCursor();
        invalidate();
        notifyContent();
    }

    private void commitReordered(String newText, int[] lineMap,
                                 int cL, int cC, int sL, int sC, int eL, int eC, boolean hadSel) {
        pushUndo();
        text = newText;
        dirty = true;
        reindex();
        int nc = offsetAtLineCol(lineMap[clamp(cL, 0, lineMap.length - 1)], cC);
        if (hadSel) {
            int ns = offsetAtLineCol(lineMap[clamp(sL, 0, lineMap.length - 1)], sC);
            int ne = offsetAtLineCol(lineMap[clamp(eL, 0, lineMap.length - 1)], eC);
            selStart = Math.min(ns, ne);
            selEnd = Math.max(ns, ne);
            cursor = selEnd;
        } else {
            selStart = selEnd = cursor = nc;
        }
        scrollToCursor();
        invalidate();
        notifyContent();
    }

    private int[] selectedLineRange() {
        int sLine, eLine;
        if (hasSelection()) {
            sLine = lineOfOffset(selStart);
            eLine = lineOfOffset(selEnd);
            if (eLine > sLine && selEnd == lineStarts[eLine]) eLine--;
        } else {
            sLine = eLine = lineOfOffset(cursor);
        }
        return new int[]{sLine, eLine};
    }

    public void moveLine(boolean up) {
        if (lineCount <= 1) return;
        int[] r = selectedLineRange();
        int sLine = r[0], eLine = r[1];
        if (up && sLine == 0) return;
        if (!up && eLine >= lineCount - 1) return;
        int cL = lineOfOffset(cursor), cC = cursor - lineStarts[cL];
        int sL = lineOfOffset(selStart), sC = selStart - lineStarts[sL];
        int eL = lineOfOffset(selEnd), eC = selEnd - lineStarts[eL];
        boolean hadSel = hasSelection();
        String sep = text.contains("\r\n") ? "\r\n" : "\n";
        boolean trailing = text.endsWith("\n");
        String[] old = contentsList();
        List<String> lines = new ArrayList<>();
        int[] lineMap = new int[lineCount];
        if (up) {
            for (int l = 0; l < sLine - 1; l++) { lineMap[l] = lines.size(); lines.add(old[l]); }
            for (int l = sLine; l <= eLine; l++) { lineMap[l] = lines.size(); lines.add(old[l]); }
            lineMap[sLine - 1] = lines.size();
            lines.add(old[sLine - 1]);
            for (int l = eLine + 1; l < lineCount; l++) { lineMap[l] = lines.size(); lines.add(old[l]); }
        } else {
            for (int l = 0; l < sLine; l++) { lineMap[l] = lines.size(); lines.add(old[l]); }
            lineMap[eLine + 1] = lines.size();
            lines.add(old[eLine + 1]);
            for (int l = sLine; l <= eLine; l++) { lineMap[l] = lines.size(); lines.add(old[l]); }
            for (int l = eLine + 2; l < lineCount; l++) { lineMap[l] = lines.size(); lines.add(old[l]); }
        }
        commitReordered(buildFrom(lines, sep, trailing), lineMap, cL, cC, sL, sC, eL, eC, hadSel);
    }

    public void duplicateLine() {
        int[] r = selectedLineRange();
        int sLine = r[0], eLine = r[1];
        int cL = lineOfOffset(cursor), cC = cursor - lineStarts[cL];
        int sL = lineOfOffset(selStart), sC = selStart - lineStarts[sL];
        int eL = lineOfOffset(selEnd), eC = selEnd - lineStarts[eL];
        boolean hadSel = hasSelection();
        String sep = text.contains("\r\n") ? "\r\n" : "\n";
        boolean trailing = text.endsWith("\n");
        String[] old = contentsList();
        List<String> lines = new ArrayList<>(Arrays.asList(old));
        List<String> block = new ArrayList<>();
        for (int l = sLine; l <= eLine; l++) block.add(old[l]);
        int insertAt = eLine + 1;
        int blockLen = block.size();
        lines.addAll(insertAt, block);
        int[] lineMap = new int[lineCount];
        for (int l = 0; l < lineCount; l++) {
            if (l >= insertAt || (l >= sLine && l <= eLine)) lineMap[l] = l + blockLen;
            else lineMap[l] = l;
        }
        commitReordered(buildFrom(lines, sep, trailing), lineMap, cL, cC, sL, sC, eL, eC, hadSel);
    }

    public void deleteLine() {
        int[] r = selectedLineRange();
        int sLine = r[0], eLine = r[1];
        String sep = text.contains("\r\n") ? "\r\n" : "\n";
        boolean trailing = text.endsWith("\n");
        String[] old = contentsList();
        List<String> lines = new ArrayList<>(Arrays.asList(old));
        for (int l = eLine; l >= sLine; l--) lines.remove(l);
        if (lines.isEmpty()) lines.add("");
        pushUndo();
        text = buildFrom(lines, sep, trailing);
        dirty = true;
        selStart = selEnd = cursor = 0;
        reindex();
        if (sLine >= lineCount) {
            selStart = selEnd = cursor = lineEnd(lineCount - 1);
        } else {
            selStart = selEnd = cursor = lineStarts[Math.max(0, sLine)];
        }
        clampScroll();
        scrollToCursor();
        updateBracketMatch();
        invalidate();
        notifyContent();
    }

    public void selectLine() {
        int line = lineOfOffset(cursor);
        int s = lineStarts[line];
        int e = (line + 1 < lineStarts.length) ? lineStarts[line + 1] : lineEnd(line);
        setSelection(s, e);
    }

    private static String commentPrefix(String lang) {
        switch (lang) {
            case "cpp":
            case "java":
            case "javascript":
            case "go":
            case "rust":
            case "php":
            case "csharp":
            case "kotlin":
            case "swift":
            case "dart":
                return "// ";
            case "python":
            case "shell":
            case "properties":
            case "ruby":
            case "r":
                return "# ";
            case "lua":
                return "-- ";
            default:
                return null;
        }
    }

    public boolean toggleLineComment() {
        String prefix = commentPrefix(lang);
        if (prefix == null) {
            Toast.makeText(getContext(), "当前语言模式不支持行注释", Toast.LENGTH_SHORT).show();
            return false;
        }
        int[] r = selectedLineRange();
        int sLine = r[0], eLine = r[1];
        String mark = prefix.trim();
        boolean allCommented = true;
        for (int l = sLine; l <= eLine; l++) {
            String t = text.substring(lineStarts[l], lineEnd(l)).trim();
            if (!t.startsWith(mark)) {
                allCommented = false;
                break;
            }
        }
        String[] rep = new String[lineCount];
        for (int l = sLine; l <= eLine; l++) {
            int ls = lineStarts[l], ce = lineEnd(l);
            String content = text.substring(ls, ce);
            int ind = 0;
            while (ind < content.length() && (content.charAt(ind) == ' ' || content.charAt(ind) == '\t')) ind++;
            String indent = content.substring(0, ind);
            String rest = content.substring(ind);
            if (allCommented) {
                if (rest.startsWith(prefix)) rest = rest.substring(prefix.length());
                else if (rest.startsWith(mark)) rest = rest.substring(mark.length());
                rep[l] = indent + rest;
            } else {
                rep[l] = indent + prefix + rest;
            }
        }
        applyLineEdits(rep);
        return true;
    }

    public void indentSelection(boolean outdent) {
        if (text.isEmpty()) return;
        int[] r = selectedLineRange();
        int sLine = r[0], eLine = r[1];
        String[] rep = new String[lineCount];
        String unit = insertSpaces ? repeatChar(' ', tabSize) : "\t";
        boolean any = false;
        for (int l = sLine; l <= eLine; l++) {
            int ls = lineStarts[l], ce = lineEnd(l);
            String content = text.substring(ls, ce);
            if (!outdent) {
                if (content.isEmpty() && !hasSelection()) continue;
                rep[l] = unit + content;
                any = true;
            } else {
                if (content.startsWith("\t")) {
                    rep[l] = content.substring(1);
                    any = true;
                } else {
                    int k = 0;
                    while (k < tabSize && k < content.length() && content.charAt(k) == ' ') k++;
                    if (k > 0) {
                        rep[l] = content.substring(k);
                        any = true;
                    }
                }
            }
        }
        if (!any) return;
        applyLineEdits(rep);
    }

    public void applyExternalContent(String content) {
        applyExternalContent(content, true);
    }

    /**
     * 用磁盘上的最新内容刷新编辑器（AI 协同修改文件后调用）。
     * 与 applyExternalContent 的区别：不会把标签页标记为未保存。
     */
    public void applyDiskContent(String content) {
        applyExternalContent(content, false);
    }

    private void applyExternalContent(String content, boolean markDirty) {
        if (content == null) return;
        pushUndo();
        text = content;
        cursor = selStart = selEnd = 0;
        scrollX = scrollY = 0;
        composing = false;
        dirty = markDirty;
        reindex();
        flushHeavy();
        clampScroll();
        updateBracketMatch();
        invalidate();
        notifyContent();
    }

    public boolean isCrlf() {
        return text.contains("\r\n");
    }

    public void convertLineEndings(boolean crlf) {
        if (isCrlf() == crlf) return;
        int line = lineOfOffset(cursor);
        int col = cursor - lineStarts[line];
        String nt = crlf ? text.replace("\r\n", "\n").replace("\n", "\r\n")
                : text.replace("\r\n", "\n");
        pushUndo();
        text = nt;
        dirty = true;
        reindex();
        selStart = selEnd = cursor = offsetAtLineCol(line, col);
        clampScroll();
        scrollToCursor();
        updateBracketMatch();
        invalidate();
        notifyContent();
    }

    // ================================================================ 剪贴板 / 动作模式

    public void copySelection() {
        if (!hasSelection()) return;
        copyToClipboard(text.substring(selStart, selEnd));
    }

    public void cutSelection() {
        if (!hasSelection()) return;
        copyToClipboard(text.substring(selStart, selEnd));
        pushUndo();
        text = text.substring(0, selStart) + text.substring(selEnd);
        cursor = selStart;
        commitEdit(cursor);
    }

    public void paste() {
        ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) return;
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence cs = clip.getItemAt(0).coerceToText(getContext());
        if (cs == null) return;
        String s = cs.toString();
        if (s.isEmpty()) return;
        insertText(s);
    }

    private void copyToClipboard(String s) {
        ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("code", s));
        Toast.makeText(getContext(), "已复制 " + s.length() + " 个字符", Toast.LENGTH_SHORT).show();
    }

    private final ActionMode.Callback2 actionCallback = new ActionMode.Callback2() {
        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            menu.add(0, 1, 0, "复制");
            menu.add(0, 2, 1, "剪切");
            menu.add(0, 3, 2, "粘贴");
            menu.add(0, 4, 3, "全选");
            return true;
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            boolean sel = hasSelection();
            menu.findItem(1).setVisible(sel);
            menu.findItem(2).setVisible(sel);
            return true;
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            switch (item.getItemId()) {
                case 1:
                    copySelection();
                    break;
                case 2:
                    cutSelection();
                    break;
                case 3:
                    paste();
                    break;
                case 4:
                    selectAll();
                    break;
            }
            mode.finish();
            return true;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            actionMode = null;
            invalidate();
        }

        @Override
        public void onGetContentRect(ActionMode mode, View view, Rect outRect) {
            int line = lineOfOffset(hasSelection() ? selStart : cursor);
            float top = lineTop(line);
            float x1 = xAtOffset(line, hasSelection() ? selStart : cursor);
            float x2 = hasSelection() ? xAtOffset(lineOfOffset(selEnd), selEnd) : x1 + charWidth;
            outRect.set((int) x1, (int) top, (int) Math.max(x2, x1 + charWidth), (int) (top + lineHeightPx));
        }
    };

    private boolean selBarVisible = false;
    private final java.util.List<float[]> selRects = new java.util.ArrayList<>();
    private final java.util.List<String> selLabels = new java.util.ArrayList<>();
    private final Paint pSelBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSelText = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void dismissSelPopup() {
        if (selBarVisible) {
            selBarVisible = false;
            selRects.clear();
            invalidate();
        }
    }

    /** 自绘浮动操作栏（复制 / 剪切 / 粘贴 / 全选），直接绘制在编辑区内，点击即可执行 */
    private void showActionMode() {
        if (actionMode != null) {
            actionMode.finish();
            actionMode = null;
        }
        layoutSelBar();
        selBarVisible = true;
        invalidate();
    }

    private void layoutSelBar() {
        selRects.clear();
        selLabels.clear();
        float d = getResources().getDisplayMetrics().density;
        boolean sel = hasSelection();
        String[] labels = sel ? new String[]{"复制", "剪切", "粘贴", "全选"} : new String[]{"粘贴", "全选"};
        float ts = 12.5f * getResources().getDisplayMetrics().scaledDensity;
        pSelText.setTextSize(ts);
        pSelText.setTypeface(Typeface.DEFAULT);
        float padH = 11 * d, barH = 32 * d, gap = 2 * d;
        float totalW = 0;
        float[] ws = new float[labels.length];
        for (int i = 0; i < labels.length; i++) {
            ws[i] = pSelText.measureText(labels[i]) + padH * 2;
            totalW += ws[i] + (i > 0 ? gap : 0);
        }
        int line = lineOfOffset(sel ? selStart : cursor);
        float selX = xAtOffset(line, sel ? selStart : cursor);
        float top = lineTop(line);
        float bx = Math.max(4 * d, Math.min(selX, getWidth() - totalW - 4 * d));
        float by = top - barH - 4 * d;
        if (by < 2 * d) by = top + lineHeightPx + 4 * d;
        if (by + barH > getHeight() - 2 * d) by = Math.max(2 * d, getHeight() - barH - 2 * d);
        float x = bx;
        for (int i = 0; i < labels.length; i++) {
            selLabels.add(labels[i]);
            selRects.add(new float[]{x, by, x + ws[i], by + barH});
            x += ws[i] + gap;
        }
    }

    private void drawSelBar(Canvas canvas) {
        if (!selBarVisible || selRects.isEmpty()) return;
        float d = getResources().getDisplayMetrics().density;
        float l = selRects.get(0)[0];
        float t = selRects.get(0)[1];
        float r = selRects.get(selRects.size() - 1)[2];
        float b = selRects.get(0)[3];
        pSelBg.setStyle(Paint.Style.FILL);
        pSelBg.setColor(0xF22D2D30);
        canvas.drawRoundRect(l - 2 * d, t - 2 * d, r + 2 * d, b + 2 * d, 7 * d, 7 * d, pSelBg);
        pSelBg.setStyle(Paint.Style.STROKE);
        pSelBg.setStrokeWidth(Math.max(1f, d));
        pSelBg.setColor(0xFF5A5A5A);
        canvas.drawRoundRect(l - 2 * d, t - 2 * d, r + 2 * d, b + 2 * d, 7 * d, 7 * d, pSelBg);
        pSelText.setColor(0xFFE7E7E7);
        pSelText.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = pSelText.getFontMetrics();
        float ty = (t + b) / 2f - (fm.ascent + fm.descent) / 2f;
        for (int i = 0; i < selRects.size(); i++) {
            float[] rc = selRects.get(i);
            canvas.drawText(selLabels.get(i), (rc[0] + rc[2]) / 2f, ty, pSelText);
        }
    }

    private boolean handleSelBarTouch(float x, float y) {
        if (!selBarVisible) return false;
        for (int i = 0; i < selRects.size(); i++) {
            float[] rc = selRects.get(i);
            if (x >= rc[0] && x <= rc[2] && y >= rc[1] && y <= rc[3]) {
                String label = selLabels.get(i);
                dismissSelPopup();
                if ("复制".equals(label)) copySelection();
                else if ("剪切".equals(label)) cutSelection();
                else if ("粘贴".equals(label)) paste();
                else if ("全选".equals(label)) selectAll();
                return true;
            }
        }
        dismissSelPopup();
        return false;
    }

    // ================================================================ 补全

    private void scheduleCompletions() {
        handler.removeCallbacks(compRunnable);
        // v5.3.0：补全防抖 25ms，输入后几乎即时弹出
        handler.postDelayed(compRunnable, 25);
    }

    private void dismissCompletions() {
        handler.removeCallbacks(compRunnable);
        compItems.clear();
        compSelected = 0;
        compAdapter = null;
        if (compPopup != null) {
            try {
                compPopup.dismiss();
            } catch (Exception ignored) {
            }
            compPopup = null;
            compList = null;
        }
    }

    /** 编辑（删除字符等）后若光标仍在标识符末尾，重新触发补全；修复“删回去补全就消失”的一次性问题。 */
    private void rescheduleCompletionAfterEdit() {
        handler.removeCallbacks(compRunnable);
        if (!isFocused() || hasSelection() || composing) return;
        if (cursor > 0 && cursor <= text.length() && isIdentChar(text.charAt(cursor - 1))) {
            // 删除 / 编辑后立刻重算：补全不会删回去就消失
            handler.postDelayed(compRunnable, 25);
        } else if (isCompletionShowing()) {
            dismissCompletions();
        }
    }

    /** 收藏 / 取消收藏当前补全项（星标点击与长按整行共用）。 */
    private void toggleFavoriteItem(SuggestionAdapter.Item it) {
        if (it == null || it.label == null || it.label.isEmpty()) return;
        Prefs fp = prefsRef != null ? prefsRef : new Prefs(getContext());
        boolean nowFav = fp.toggleFavorite(it.label, (it.snippet && it.body != null) ? it.body : "");
        if (nowFav) {
            String first = it.label.substring(0, 1);
            Toast.makeText(getContext(), "已收藏语法「" + it.label + "」，输入 " + first + " 时优先显示", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(getContext(), "已取消收藏「" + it.label + "」", Toast.LENGTH_SHORT).show();
        }
        handler.removeCallbacks(compRunnable);
        handler.post(this::showCompletions);
    }

    private boolean isCompletionShowing() {
        return compPopup != null && compPopup.isShowing() && compItems != null && !compItems.isEmpty();
    }

    /** 回车 / Tab / 点击列表项统一走这里：确认当前（默认第一个）补全项，而不是插入换行。 */
    private boolean acceptCompletion(int position) {
        if (!isCompletionShowing()) return false;
        if (position < 0 || position >= compItems.size()) position = 0;
        SuggestionAdapter.Item pick = compItems.get(position);
        int start = compWordStart < 0 ? cursor : compWordStart;
        int end = cursor;
        dismissCompletions();
        if (start > end) start = end;
        if (pick.snippet) {
            String body = pick.body == null ? pick.label : pick.body;
            int mark = body.indexOf('|');
            String insert = mark >= 0 ? body.replace("|", "") : body;
            replaceRange(start, end, insert);
            if (mark >= 0) setCursor(start + mark, true);
        } else {
            replaceRange(start, end, pick.label);
        }
        focusEditor();
        return true;
    }

    private boolean moveCompletionSelection(int delta) {
        if (!isCompletionShowing()) return false;
        compSelected = Math.floorMod(compSelected + delta, compItems.size());
        if (compAdapter != null) compAdapter.setSelectedIndex(compSelected);
        if (compList != null) compList.setSelection(compSelected);
        return true;
    }

    private static final Set<String> KEYWORDS = new HashSet<>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "false", "final", "finally",
            "float", "for", "if", "implements", "import", "instanceof", "int", "interface", "long",
            "native", "new", "null", "package", "private", "protected", "public", "return", "short",
            "static", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "true",
            "try", "void", "volatile", "while", "auto", "bool", "constexpr", "include", "define",
            "struct", "namespace", "template", "using", "typename", "virtual", "unsigned", "size_t",
            "std", "string", "vector", "var", "let", "function", "async", "await", "export", "from"
    ));

    private static List<Snippet> snippetsFor(String lang) {
        List<Snippet> out = new ArrayList<>();
        if ("java".equals(lang)) {
            out.add(new Snippet("main", "snippet", "public static void main(String[] args) {\n    |\n}"));
            out.add(new Snippet("sout", "snippet", "System.out.println(|);"));
            out.add(new Snippet("fori", "snippet", "for (int i = 0; i < |; i++) {\n    \n}"));
        } else if ("cpp".equals(lang)) {
            out.add(new Snippet("main", "snippet", "int main() {\n    |\n}"));
            out.add(new Snippet("fori", "snippet", "for (int i = 0; i < |; i++) {\n    \n}"));
            out.add(new Snippet("cout", "snippet", "std::cout << | << std::endl;"));
        } else if ("python".equals(lang)) {
            out.add(new Snippet("main", "snippet", "if __name__ == \"__main__\":\n    |"));
            out.add(new Snippet("def", "snippet", "def |():\n    pass"));
            out.add(new Snippet("class", "snippet", "class |:\n    pass"));
        } else if ("javascript".equals(lang)) {
            out.add(new Snippet("log", "snippet", "console.log(|);"));
            out.add(new Snippet("func", "snippet", "function |() {\n    \n}"));
            out.add(new Snippet("arrow", "snippet", "(|) => {\n    \n}"));
        } else if ("shell".equals(lang)) {
            out.add(new Snippet("if", "snippet", "if [ | ]; then\n    \nfi"));
            out.add(new Snippet("for", "snippet", "for f in |; do\n    \ndone"));
        }
        if ("java".equals(lang) || "cpp".equals(lang) || "javascript".equals(lang)) {
            out.add(new Snippet("if", "snippet", "if (|) {\n    \n}"));
            out.add(new Snippet("for", "snippet", "for (|) {\n    \n}"));
            out.add(new Snippet("while", "snippet", "while (|) {\n    \n}"));
        }
        return out;
    }

    /** 收藏项 → 补全列表项。收藏项永远排在最前面；label 命中前缀（不区分大小写）即可。 */
    private List<SuggestionAdapter.Item> buildFavoriteCompletions(String prefix) {
        List<SuggestionAdapter.Item> favs = new ArrayList<>();
        if (prefsRef == null) return favs;
        String low = prefix == null ? "" : prefix.toLowerCase();
        if (low.isEmpty()) return favs;
        for (Prefs.Favorite f : prefsRef.favoriteCompletions()) {
            if (f == null || f.label == null || f.label.isEmpty()) continue;
            if (!f.label.toLowerCase().startsWith(low)) continue;
            if (f.label.equals(prefix)) continue;
            SuggestionAdapter.Item it = new SuggestionAdapter.Item();
            it.label = f.label;
            it.detail = "★ 收藏";
            it.glyph = "★";
            it.color = 0xFFFFD54F;
            it.favorite = true;
            it.favoriteBody = f.body == null ? "" : f.body;
            String body = it.favoriteBody;
            if (!body.isEmpty() && !body.equals(f.label)) {
                it.snippet = true;
                it.body = body;
            } else {
                it.snippet = false;
                it.body = null;
            }
            favs.add(it);
        }
        return favs;
    }

    private List<SuggestionAdapter.Item> buildCompletions(String prefix) {
        List<SuggestionAdapter.Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // 1) v5.3.0：收藏语法永远置顶（输入首字母 C 就能命中收藏的 cout）
        for (SuggestionAdapter.Item fav : buildFavoriteCompletions(prefix)) {
            if (seen.add(fav.label)) items.add(fav);
        }
        // 2) 语言片段
        for (Snippet sn : snippetsFor(lang)) {
            if (sn.label.startsWith(prefix) && !sn.label.equals(prefix) && seen.add(sn.label)) {
                SuggestionAdapter.Item it = new SuggestionAdapter.Item();
                it.label = sn.label;
                it.detail = "片段";
                it.glyph = "S";
                it.color = 0xFFC586C0;
                it.body = sn.body;
                it.snippet = true;
                it.favorite = prefsRef != null && prefsRef.isFavorite(sn.label);
                items.add(it);
            }
        }
        // 3) C++ 引擎给出的标识符 / 关键字补全
        String[] all = NativeCore.completions(text, cursor, lang, 24);
        for (String w : all) {
            if (w == null || w.isEmpty() || w.equals(prefix) || !seen.add(w)) continue;
            SuggestionAdapter.Item it = new SuggestionAdapter.Item();
            it.label = w;
            if (KEYWORDS.contains(w)) {
                it.glyph = "K";
                it.color = 0xFF569CD6;
                it.detail = "关键字";
            } else if (Character.isUpperCase(w.charAt(0))) {
                it.glyph = "T";
                it.color = 0xFF4EC9B0;
                it.detail = "类型";
            } else if (text.contains(w + "(")) {
                it.glyph = "F";
                it.color = 0xFFDCDCAA;
                it.detail = "函数";
            } else {
                it.glyph = "V";
                it.color = 0xFF9CDCFE;
                it.detail = "变量";
            }
            it.favorite = prefsRef != null && prefsRef.isFavorite(w);
            items.add(it);
            if (items.size() >= 14) break;
        }
        return items;
    }

    private void showCompletions() {
        if (!isFocused() || hasSelection() || composing) return;
        int[] w = NativeCore.wordAt(text, cursor);
        if (w.length != 2 || w[1] < 1) {
            dismissCompletions();
            return;
        }
        compWordStart = w[0];
        String prefix = text.substring(compWordStart, cursor);
        List<SuggestionAdapter.Item> allItems = buildCompletions(prefix);
        boolean hasFavorite = false;
        for (SuggestionAdapter.Item it : allItems) {
            if (it.favorite) { hasFavorite = true; break; }
        }
        // 普通补全仍要求至少输入 2 个字符（避免单字符乱弹）；收藏项支持首字母触发，插件可用 completionSingleChar 打开单字符普通补全。
        if (prefix.length() < 2 && !hasFavorite && !pluginCompletionSingleChar) {
            dismissCompletions();
            return;
        }
        if (allItems.isEmpty()) {
            dismissCompletions();
            return;
        }
        final List<SuggestionAdapter.Item> items = new ArrayList<>(allItems.subList(0, Math.min(allItems.size(), 8)));
        compItems = items;
        compSelected = 0;
        int itemH = Theme.dp(getContext(), 32);
        int popupW = Theme.dp(getContext(), 250);
        int popupH = items.size() * itemH + Theme.dp(getContext(), 2);

        Context c = getContext();
        if (compPopup == null) {
            compList = new ListView(c);
            compList.setDivider(null);
            compList.setDividerHeight(0);
            compList.setBackgroundColor(0xFF252526);
            compList.setVerticalScrollBarEnabled(false);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF252526);
            bg.setStroke(Math.max(1, Theme.dp(c, 1)), 0xFF454545);
            bg.setCornerRadius(Theme.dpf(c, 4));
            compPopup = new PopupWindow(compList, popupW, popupH, false);
            compPopup.setBackgroundDrawable(bg);
            compPopup.setOutsideTouchable(true);
            compPopup.setElevation(Theme.dpf(c, 8));
            compPopup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        }
        compPopup.setWidth(popupW);
        compPopup.setHeight(popupH);
        compAdapter = new SuggestionAdapter(c, items);
        compAdapter.setSelectedIndex(0);
        compAdapter.setOnFavoriteToggleListener(this::toggleFavoriteItem);
        compList.setAdapter(compAdapter);
        compList.setOnItemClickListener((parent, view, position, id) -> acceptCompletion(position));
        compList.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < compItems.size()) {
                toggleFavoriteItem(compItems.get(position));
                return true;
            }
            return false;
        });
        int line = lineOfOffset(cursor);
        float cx = xAtOffset(line, cursor);
        float top = lineTop(line);
        int px = (int) Math.max(Theme.dpf(getContext(), 4), Math.min(cx, getWidth() - popupW - Theme.dpf(getContext(), 4)));
        int py = (int) (top - popupH);
        if (py < Theme.dp(getContext(), 4)) py = (int) (top + lineHeightPx);
        try {
            int[] loc = new int[2];
            getLocationOnScreen(loc);
            if (compPopup.isShowing()) {
                // 已经弹出时只更新内容与位置，不重新 show，避免闪烁和输入卡顿。
                compPopup.update(loc[0] + px, loc[1] + py, popupW, popupH);
            } else {
                compPopup.showAtLocation(this, Gravity.NO_GRAVITY, loc[0] + px, loc[1] + py);
            }
        } catch (Exception ignored) {
        }
    }

    // ================================================================ 坐标换算

    private float lineTop(int line) {
        int v = (line >= 0 && line < lineToVisual.length) ? lineToVisual[line] : -1;
        if (v < 0) return -1;
        return textTopPad + v * lineHeightPx - scrollY;
    }

    private float rowTop(int row) {
        return textTopPad + row * lineHeightPx - scrollY;
    }

    private float xAtOffset(int line, int off) {
        int ls = lineStarts[line];
        off = clamp(off, ls, lineEnd(line));
        float x = gutterWidth - scrollX;
        return advanceX(ls, off, x);
    }

    private int lineEnd(int line) {
        int ls = lineStarts[line];
        int le = line + 1 < lineStarts.length ? lineStarts[line + 1] : text.length();
        if (le > ls && le <= text.length() && text.charAt(le - 1) == '\n') le--;
        if (le > ls && text.charAt(le - 1) == '\r') le--;
        return Math.max(le, ls);
    }

    private float advanceX(int from, int to, float x) {
        int i = from;
        while (i < to) {
            char ch = text.charAt(i);
            if (ch == '\t') {
                float tabW = (spaceWidth > 0f ? spaceWidth : charWidth) * Math.max(1, tabSize);
                float rel = x - (gutterWidth - scrollX);
                if (rel < 0) rel = 0;
                x = gutterWidth - scrollX + ((float) Math.floor(rel / tabW) + 1f) * tabW;
                i++;
            } else if (ch == '\r') {
                i++;
            } else {
                int j = i;
                while (j < to && text.charAt(j) != '\t' && text.charAt(j) != '\r') j++;
                x += pText.measureText(text, i, j);
                i = j;
            }
        }
        return x;
    }

    /** 把触摸点换算为字符偏移；点在文本下方返回 -1 */
    private int offsetAt(float x, float y) {
        int row = (int) Math.floor((y - textTopPad + scrollY) / lineHeightPx);
        if (row < 0) return 0;
        if (row >= visualRows) return text.length();
        int line = visualToLine[row];
        int ls = lineStarts[line];
        int le = lineEnd(line);
        float target = x - (gutterWidth - scrollX);
        if (target <= 0) return ls;
        float cur = 0;
        int i = ls;
        while (i < le) {
            float w;
            int step = 1;
            if (text.charAt(i) == '\t') {
                float tabW = (spaceWidth > 0f ? spaceWidth : charWidth) * Math.max(1, tabSize);
                w = ((float) Math.floor(cur / tabW) + 1f) * tabW - cur;
            } else {
                // v5.3.0：按 Unicode 码点取宽度，emoji / 代理对不再被拆成两个半字符导致点击与光标错位
                step = Character.charCount(Character.codePointAt(text, i));
                if (i + step > le) step = le - i;
                w = pText.measureText(text, i, i + step);
            }
            if (target < cur + w / 2f) return safeOffset(i);
            cur += w;
            i += Math.max(1, step);
        }
        return safeOffset(le);
    }

    /** 避免把光标落在代理对中间（emoji 等） */
    private int safeOffset(int i) {
        if (i > 0 && i < text.length()
                && Character.isLowSurrogate(text.charAt(i))
                && Character.isHighSurrogate(text.charAt(i - 1))) {
            return i - 1;
        }
        return i;
    }

    private void clampScroll() {
        int vw = getWidth() - miniWidthPx();
        int vh = getHeight();
        maxScrollX = Math.max(0, contentWidth - vw);
        maxScrollY = Math.max(0, visualRows * lineHeightPx + textTopPad * 2 - vh);
        if (scrollX < 0) scrollX = 0;
        if (scrollY < 0) scrollY = 0;
        if (scrollX > maxScrollX) scrollX = maxScrollX;
        if (scrollY > maxScrollY) scrollY = maxScrollY;
    }

    private void scrollToCursor() {
        int line = lineOfOffset(cursor);
        if (lineToVisual[line] < 0) {
            ensureLineVisible(line);
            clampScroll();
        }
        float top = lineTop(line);
        float bottom = top + lineHeightPx;
        if (top < textTopPad) scrollY -= (textTopPad - top);
        else if (bottom > getHeight() - textTopPad) scrollY += (bottom - getHeight() + textTopPad);
        float x = xAtOffset(line, cursor);
        float right = getWidth() - miniWidthPx() - 16 * getResources().getDisplayMetrics().density;
        if (x < gutterWidth + 16) scrollX -= (gutterWidth + 16 - x);
        else if (x > right) scrollX += (x - right);
        clampScroll();
    }

    // ================================================================ 绘制

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        int miniW = miniWidthPx();
        int rightLimit = w - miniW;
        float density = getResources().getDisplayMetrics().density;

        int first = Math.max(0, (int) Math.floor((scrollY - textTopPad) / lineHeightPx));
        int last = Math.min(visualRows - 1, first + (int) Math.ceil(h / lineHeightPx) + 1);

        int cursorLine = lineOfOffset(cursor);
        int cursorRow = (cursorLine < lineToVisual.length) ? lineToVisual[cursorLine] : -1;

        canvas.save();
        canvas.clipRect(gutterWidth, 0, rightLimit, h);

        if (!hasSelection() && cursorRow >= first && cursorRow <= last) {
            float top = rowTop(cursorRow);
            pFill.setColor(pluginLineHighlight != -1 ? pluginLineHighlight : Theme.LINE_HIGHLIGHT);
            canvas.drawRect(gutterWidth, top, rightLimit, top + lineHeightPx, pFill);
        }

        if (indentGuides) drawIndentGuides(canvas, first, last);

        // 选中词高亮（同词出现处）
        if (matchWords && occurrences.length > 0) {
            int lim = Math.min(occurrences.length / 2, 300);
            for (int i = 0; i < lim; i++) {
                int s = occurrences[i * 2];
                int e = s + occurrences[i * 2 + 1];
                drawRangeHighlight(canvas, s, e, 0x55575757, rightLimit, first, last);
            }
        }

        // 查找匹配高亮
        for (int i = 0; i < findPositions.length / 2; i++) {
            int s = findPositions[i * 2], e = s + findPositions[i * 2 + 1];
            drawRangeHighlight(canvas, s, e, i == findCurrent ? Theme.FIND_CURRENT : Theme.FIND_MATCH, rightLimit, first, last);
        }

        // 选区
        if (hasSelection()) {
            int sLine = lineOfOffset(selStart), eLine = lineOfOffset(selEnd);
            int sr = (sLine < lineToVisual.length) ? lineToVisual[sLine] : -1;
            int er = (eLine < lineToVisual.length) ? lineToVisual[eLine] : -1;
            if (sr >= 0 && er >= 0) {
                pFill.setColor(pluginSelection != -1 ? pluginSelection : Theme.SELECTION);
                int r0 = Math.max(sr, first), r1 = Math.min(er, last);
                for (int row = r0; row <= r1; row++) {
                    int l = visualToLine[row];
                    int ls = lineStarts[l], le = lineEnd(l);
                    int a = l == sLine ? selStart : ls;
                    int b = l == eLine ? selEnd : (l + 1 < lineStarts.length ? lineStarts[l + 1] - 1 : text.length());
                    b = Math.min(b, le);
                    float x1 = xAtOffset(l, Math.max(a, ls));
                    float x2 = xAtOffset(l, Math.max(b, ls));
                    if (x2 <= x1) x2 = x1 + charWidth * 0.6f;
                    float top = rowTop(row);
                    canvas.drawRect(x1, top, x2, top + lineHeightPx, pFill);
                }
            }
        }

        // 正文
        for (int row = first; row <= last; row++) {
            int l = visualToLine[row];
            int ls = lineStarts[l];
            int le = lineEnd(l);
            if (le <= ls) continue;
            float baseline = rowTop(row) + lineHeightPx * 0.76f;
            drawLineTokens(canvas, ls, le, baseline, rightLimit);
        }

        // 静态分析：红色/黄色波浪线
        drawDiagnostics(canvas, first, last, rightLimit);

        // 括号匹配框
        if (bracketPos >= 0 && bracketMatch >= 0) {
            drawBracketBox(canvas, bracketPos, rightLimit);
            drawBracketBox(canvas, bracketMatch, rightLimit);
        }

        // 输入法组合区下划线
        if (composing && composingStart >= 0 && composingEnd > composingStart) {
            int l = lineOfOffset(composingStart);
            int row = (l < lineToVisual.length) ? lineToVisual[l] : -1;
            if (row >= first && row <= last) {
                float x1 = xAtOffset(l, composingStart);
                float x2 = xAtOffset(l, Math.min(composingEnd, lineEnd(l)));
                float top = rowTop(row) + lineHeightPx - 2;
                pFill.setColor(Theme.ACCENT_LIGHT);
                canvas.drawRect(x1, top, x2, top + 2, pFill);
            }
        }

        // 光标
        boolean focused = isFocused();
        long now = SystemClock.uptimeMillis();
        boolean blink = focused && (now % 1060) < 530;
        if (focused && !hasSelection() && blink && cursorRow >= first && cursorRow <= last) {
            float cx = xAtOffset(cursorLine, cursor);
            float top = rowTop(cursorRow);
            canvas.drawRect(cx, top + 1, cx + Math.max(2f, charWidth * 0.12f), top + lineHeightPx - 1, pCursor);
        }
        canvas.restore();

        // 行号 + 折叠箭头（固定在左侧，不随横向滚动）
        for (int row = first; row <= last; row++) {
            int l = visualToLine[row];
            pLineNo.setColor(gutterColor(l == cursorLine));
            float baseline = rowTop(row) + lineHeightPx * 0.76f;
            canvas.drawText(String.valueOf(l + 1), gutterWidth - 8 * density, baseline, pLineNo);
            if (hasFoldAt(l)) drawFoldArrow(canvas, rowTop(row), l);
            drawGutterDiag(canvas, l, row, density);
        }

        // 缩略图 + 滚动条 + 选区操作栏
        if (minimapEnabled) drawMinimap(canvas, miniW);
        drawScrollbar(canvas, w, h);
        drawSelBar(canvas);

        if (focused) {
            postInvalidateDelayed(530 - (now % 530));
        }
    }

    private void drawLineTokens(Canvas canvas, int ls, int le, float baseline, int rightLimit) {
        int idx = findTokenIndex(ls);
        float x = gutterWidth - scrollX;
        int cur = ls;
        int n = tokens.length / 3;
        while (idx < n) {
            int ts = tokens[idx * 3], tl = tokens[idx * 3 + 1], tt = tokens[idx * 3 + 2];
            if (ts >= le) break;
            int te = ts + tl;
            int segS = Math.max(ts, ls), segE = Math.min(te, le);
            if (segS > cur) x = advanceX(cur, segS, x);
            if (segE > segS) {
                if (x < rightLimit + 50) {
                    pText.setColor(tokenColor(tt));
                    canvas.drawText(text, segS, segE, x, baseline, pText);
                }
                x = advanceX(segS, segE, x);
            }
            cur = segE;
            if (te > le) break;
            idx++;
        }
    }

    private int findTokenIndex(int pos) {
        int n = tokens.length / 3;
        int lo = 0, hi = n - 1, ans = n;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int ts = tokens[mid * 3];
            int te = ts + tokens[mid * 3 + 1];
            if (te > pos) {
                ans = mid;
                hi = mid - 1;
            } else {
                lo = mid + 1;
            }
        }
        return ans;
    }

    private void drawRangeHighlight(Canvas canvas, int s, int e, int color, int rightLimit, int first, int last) {
        int sl = lineOfOffset(s), el = lineOfOffset(e);
        if (sl >= lineToVisual.length || el >= lineToVisual.length) return;
        int sr = lineToVisual[sl], er = lineToVisual[el];
        if (sr < 0 || er < 0) return;
        pFill.setColor(color);
        int r0 = Math.max(sr, first), r1 = Math.min(er, last);
        for (int row = r0; row <= r1; row++) {
            int l = visualToLine[row];
            int ls = lineStarts[l], le = lineEnd(l);
            int a = Math.max(l == sl ? s : ls, ls);
            int b = Math.min(l == el ? e : le, le);
            if (b < a) b = a;
            float x1 = xAtOffset(l, a);
            float x2 = xAtOffset(l, b);
            if (x2 <= x1) x2 = x1 + charWidth * 0.6f;
            float top = rowTop(row);
            canvas.drawRect(x1, top, Math.min(x2, rightLimit), top + lineHeightPx, pFill);
        }
    }

    private void drawBracketBox(Canvas canvas, int off, int rightLimit) {
        int l = lineOfOffset(off);
        float top = lineTop(l);
        if (top < 0) return;
        float x = xAtOffset(l, off);
        if (x < gutterWidth - 2 || x > rightLimit) return;
        pFill.setStyle(Paint.Style.STROKE);
        pFill.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
        pFill.setColor(Theme.BRACKET);
        tmpRect.set((int) x, (int) (top + 1), (int) (x + charWidth), (int) (top + lineHeightPx - 1));
        canvas.drawRect(tmpRect, pFill);
        pFill.setStyle(Paint.Style.FILL);
    }

    private void drawIndentGuides(Canvas canvas, int first, int last) {
        float unit = (spaceWidth > 0f ? spaceWidth : charWidth) * Math.max(1, tabSize);
        if (unit <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        pFill.setColor(0xFF404040);
        float baseX = gutterWidth - scrollX;
        float lineW = Math.max(1f, d * 0.5f);
        for (int row = first; row <= last; row++) {
            int l = visualToLine[row];
            int ls = lineStarts[l], le = lineEnd(l);
            float col = 0;
            int i = ls;
            while (i < le) {
                char c = text.charAt(i);
                if (c == ' ') { col += 1; i++; }
                else if (c == '\t') { col = ((float) Math.floor(col / tabSize) + 1) * tabSize; i++; }
                else break;
            }
            int levels = (int) Math.floor(col / tabSize);
            if (levels <= 0) continue;
            float top = rowTop(row);
            for (int k = 0; k < levels; k++) {
                float x = baseX + k * unit;
                if (x < gutterWidth || x > getWidth()) continue;
                canvas.drawRect(x, top, x + lineW, top + lineHeightPx, pFill);
            }
        }
    }

    private void drawFoldArrow(Canvas canvas, float top, int line) {
        float d = getResources().getDisplayMetrics().density;
        boolean folded = collapsedFoldAt(line) != null;
        float cx = 12 * d;
        float cy = top + lineHeightPx / 2f;
        float s = 3.4f * d;
        tmpPath.reset();
        if (folded) {
            tmpPath.moveTo(cx - s * 0.6f, cy - s);
            tmpPath.lineTo(cx + s * 0.9f, cy);
            tmpPath.lineTo(cx - s * 0.6f, cy + s);
        } else {
            tmpPath.moveTo(cx - s, cy - s * 0.55f);
            tmpPath.lineTo(cx, cy + s * 0.85f);
            tmpPath.lineTo(cx + s, cy - s * 0.55f);
        }
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(1.5f * d);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setStrokeJoin(Paint.Join.ROUND);
        pStroke.setColor(0xFFC5C5C5);
        canvas.drawPath(tmpPath, pStroke);
    }

    private void drawScrollbar(Canvas canvas, int w, int h) {
        if (maxScrollY <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        float docH = visualRows * lineHeightPx + textTopPad * 2;
        float thumbH = Math.max(28 * d, h * Math.min(1f, (float) h / Math.max(1f, docH)));
        float ratio = maxScrollY > 0 ? scrollY / maxScrollY : 0;
        float y = (h - thumbH) * ratio;
        pScroll.setColor(0x66FFFFFF);
        canvas.drawRect(w - 4 * d, y, w - 0.5f * d, y + thumbH, pScroll);
    }

    /** 右侧文件排列：整份文档缩略图 + 语法着色 + 诊断标记 + 视口指示（可拖动） */
    private void drawMinimap(Canvas canvas, int miniW) {
        if (visualRows <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        float left = getWidth() - miniW;
        pFill.setColor(0xFF181818);
        canvas.drawRect(left, 0, getWidth(), getHeight(), pFill);
        pFill.setColor(0xFF2A2A2A);
        canvas.drawRect(left, 0, left + 1, getHeight(), pFill);

        float availH = Math.max(1f, getHeight() - textTopPad * 2);
        float rowH = Math.min(2.2f * density, availH / visualRows);
        float miniRowH = Math.max(rowH, 0.5f);
        int n = tokens.length / 3;
        int maxRows = Math.min(visualRows, 20000);
        float charMini = 0.52f * density;
        float rightEdge = getWidth() - 5 * density;
        for (int row = 0; row < maxRows; row++) {
            int l = visualToLine[row];
            int ls = lineStarts[l], le = lineEnd(l);
            if (le <= ls) continue;
            float miniY = textTopPad + row * miniRowH;
            if (miniY > getHeight()) break;
            int idx = findTokenIndex(ls);
            float x = left + 3 * density;
            int cur = ls;
            int guard = 0;
            while (idx < n && guard++ < 160) {
                int ts = tokens[idx * 3], tl = tokens[idx * 3 + 1], tt = tokens[idx * 3 + 2];
                if (ts < 0 || tl <= 0 || ts + tl > text.length()) { idx++; continue; }
                if (ts >= le) break;
                int te = ts + tl;
                int segS = Math.max(ts, ls), segE = Math.min(te, le);
                if (segS > cur) x += Math.min(rightEdge - x, (segS - cur) * charMini);
                if (segE > segS) {
                    int color = tokenColor(tt);
                    pMini.setColor((color & 0x00FFFFFF) | 0xCC000000);
                    float segW = Math.max(0.8f, (segE - segS) * charMini);
                    float x2 = Math.min(x + segW, rightEdge);
                    if (x2 > x) {
                        canvas.drawRect(x, miniY, x2, miniY + Math.max(1f, miniRowH - 0.25f), pMini);
                        x = x2;
                    }
                }
                cur = segE;
                if (te > le) break;
                idx++;
            }
        }

        // 诊断标记（红/黄）
        for (Diag d : diags) {
            int line = d.line - 1;
            if (line < 0 || line >= lineToVisual.length) continue;
            int row = lineToVisual[line];
            if (row < 0) continue;
            float y = textTopPad + row * miniRowH;
            if (y < 0 || y > getHeight()) continue;
            pFill.setColor("warning".equals(d.severity) ? 0xFFCCA700 : 0xFFF14C4C);
            canvas.drawRect(getWidth() - 3.5f * density, y, getWidth() - 0.5f * density,
                    y + Math.max(2.5f * density, miniRowH * 1.5f), pFill);
        }

        // 当前行标记
        int cl = lineOfOffset(cursor);
        if (cl >= 0 && cl < lineToVisual.length && lineToVisual[cl] >= 0) {
            float cy = textTopPad + lineToVisual[cl] * miniRowH;
            pFill.setColor(0x66FFFFFF);
            canvas.drawRect(left + 1, cy, rightEdge, cy + Math.max(1f, miniRowH), pFill);
        }

        // 视口指示
        float docMiniH = visualRows * miniRowH;
        float viewTop = textTopPad + (scrollY / lineHeightPx) * miniRowH;
        float viewH = Math.max(6 * density, (getHeight() / lineHeightPx) * miniRowH);
        viewTop = Math.min(viewTop, textTopPad + docMiniH - 1);
        float top = Math.max(0, viewTop);
        float bottom = Math.min(getHeight(), viewTop + viewH);
        pFill.setColor(0x22FFFFFF);
        canvas.drawRect(left, top, getWidth(), bottom, pFill);
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeWidth(Math.max(1f, 1f * density));
        pStroke.setColor(0x55FFFFFF);
        canvas.drawRect(left + 0.5f * density, top + 0.5f * density,
                getWidth() - 0.5f * density, bottom - 0.5f * density, pStroke);
    }

    private void drawDiagnostics(Canvas canvas, int first, int last, int rightLimit) {
        if (diags.isEmpty()) return;
        float d = getResources().getDisplayMetrics().density;
        for (Diag dg : diags) {
            int line = dg.line - 1;
            if (line < 0 || line >= lineCount) continue;
            int row = (line < lineToVisual.length) ? lineToVisual[line] : -1;
            if (row < first || row > last) continue;
            int ls = lineStarts[line], le = lineEnd(line);
            if (le <= ls) continue;
            int col = Math.max(0, dg.col - 1);
            int start = ls + Math.min(col, le - ls);
            int end = start;
            while (end < le && end - start < 18) {
                char ch = text.charAt(end);
                if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') break;
                end++;
            }
            if (end <= start) end = Math.min(le, start + 1);
            if (end <= start) continue;
            float x1 = xAtOffset(line, start);
            float x2 = xAtOffset(line, end);
            float clipLeft = gutterWidth;
            if (x2 < clipLeft || x1 > rightLimit) continue;
            x1 = Math.max(x1, clipLeft);
            x2 = Math.min(x2, rightLimit);
            boolean err = !"warning".equals(dg.severity);
            pSquiggle.setColor(err ? 0xFFF14C4C : 0xFFCCA700);
            float y = rowTop(row) + lineHeightPx - 2.5f * d;
            tmpPath.reset();
            float step = Math.max(2.2f * d, 2f);
            tmpPath.moveTo(x1, y);
            boolean up = true;
            for (float x = x1 + step; x <= x2; x += step) {
                tmpPath.lineTo(x, up ? y - 1.5f * d : y + 1.5f * d);
                up = !up;
            }
            if (x2 > x1) tmpPath.lineTo(x2, y);
            canvas.drawPath(tmpPath, pSquiggle);
        }
    }

    private void drawGutterDiag(Canvas canvas, int line, int row, float density) {
        if (diags.isEmpty()) return;
        int sev = 0;
        for (Diag d : diags) {
            if (d.line - 1 != line) continue;
            if ("warning".equals(d.severity)) {
                if (sev == 0) sev = 2;
            } else {
                sev = 1;
                break;
            }
        }
        if (sev == 0) return;
        pDiagDot.setColor(sev == 1 ? 0xFFF14C4C : 0xFFCCA700);
        float cx = 5 * density;
        float cy = rowTop(row) + lineHeightPx * 0.5f;
        canvas.drawCircle(cx, cy, 2.2f * density, pDiagDot);
    }

    // ================================================================ 尺寸 / 滚动

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clampScroll();
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.getCurrX();
            scrollY = scroller.getCurrY();
            clampScroll();
            postInvalidateOnAnimation();
        }
    }

    // ================================================================ 触摸

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int action = e.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                if (selBarVisible && handleSelBarTouch(x, y)) {
                    return true;
                }
                downX = lastX = x;
                downY = lastY = y;
                dragging = false;
                selecting = false;
                flinging = false;
                scroller.forceFinished(true);
                velocityTracker.clear();
                velocityTracker.addMovement(e);
                dismissCompletions();
                if (minimapEnabled && x >= getWidth() - minimapWidth) {
                    miniDragging = true;
                    scrollByMinimap(y);
                    return true;
                }
                longPressX = x;
                longPressY = y;
                longPressAt = SystemClock.uptimeMillis();
                handler.postDelayed(longPressRunnable, 420);
                break;

            case MotionEvent.ACTION_MOVE:
                velocityTracker.addMovement(e);
                if (miniDragging) {
                    scrollByMinimap(y);
                    return true;
                }
                float dx = x - lastX, dy = y - lastY;
                if (selecting) {
                    // 长按后没有明显移动时不改变选区，避免手指轻微抖动误扩展
                    if (Math.abs(x - longPressX) > TOUCH_SLOP || Math.abs(y - longPressY) > TOUCH_SLOP) {
                        int off = offsetAt(x, y);
                        if (off >= 0) {
                            selEnd = off;
                            cursor = off;
                            updateBracketMatch();
                            invalidate();
                            notifyCursor();
                            edgeScroll(x, y);
                        }
                    }
                    lastX = x;
                    lastY = y;
                    return true;
                }
                if (!dragging && (Math.abs(x - downX) > TOUCH_SLOP || Math.abs(y - downY) > TOUCH_SLOP)) {
                    dragging = true;
                    handler.removeCallbacks(longPressRunnable);
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) {
                    scrollX -= dx;
                    scrollY -= dy;
                    clampScroll();
                    invalidate();
                }
                lastX = x;
                lastY = y;
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPressRunnable);
                velocityTracker.addMovement(e);
                if (miniDragging) {
                    miniDragging = false;
                    return true;
                }
                if (selecting) {
                    selecting = false;
                    return true;
                }
                if (dragging) {
                    dragging = false;
                    velocityTracker.computeCurrentVelocity(1000, 6000);
                    int vx = (int) velocityTracker.getXVelocity();
                    int vy = (int) velocityTracker.getYVelocity();
                    if (Math.abs(vx) > 80 || Math.abs(vy) > 80) {
                        flinging = true;
                        scroller.fling((int) scrollX, (int) scrollY, -vx, -vy, 0, (int) maxScrollX, 0, (int) maxScrollY);
                        postInvalidateOnAnimation();
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    int foldRow = (int) Math.floor((y - textTopPad + scrollY) / lineHeightPx);
                    if (x >= 0 && x < foldHitWidth && foldRow >= 0 && foldRow < visualRows) {
                        int fl = visualToLine[foldRow];
                        if (hasFoldAt(fl)) {
                            toggleFoldAt(fl);
                            lastTapTime = 0;
                            return true;
                        }
                    }
                    long now = SystemClock.uptimeMillis();
                    boolean doubleTap = (now - lastTapTime) < 320 && Math.abs(x - lastTapX) < 60 && Math.abs(y - lastTapY) < 60;
                    lastTapTime = now;
                    lastTapX = x;
                    lastTapY = y;
                    int off = offsetAt(x, y);
                    if (doubleTap) {
                        // 双击选词
                        if (off >= 0) {
                            int[] w = NativeCore.wordAt(text, off);
                            if (w.length == 2 && w[1] > 0) {
                                selStart = w[0];
                                selEnd = w[0] + w[1];
                                cursor = selEnd;
                                invalidate();
                                notifyCursor();
                                showActionMode();
                            }
                        }
                    } else if (off >= 0) {
                        cursor = selStart = selEnd = off;
                        updateBracketMatch();
                        requestFocus();
                        showKeyboard();
                        scrollToCursor();
                        invalidate();
                        notifyCursor();
                    }
                }
                break;
        }
        return true;
    }

    private void edgeScroll(float x, float y) {
        float margin = 40 * getResources().getDisplayMetrics().density;
        if (y < margin) scrollY -= (margin - y) * 0.25f;
        else if (y > getHeight() - margin) scrollY += (y - (getHeight() - margin)) * 0.25f;
        if (x < gutterWidth + margin) scrollX -= (gutterWidth + margin - x) * 0.25f;
        else if (x > getWidth() - margin) scrollX += (x - (getWidth() - margin)) * 0.25f;
        clampScroll();
        invalidate();
    }

    private void scrollByMinimap(float y) {
        float d = getResources().getDisplayMetrics().density;
        float availH = Math.max(1f, getHeight() - textTopPad * 2);
        float rowH = Math.min(2.2f * d, availH / Math.max(1, visualRows));
        float miniRowH = Math.max(rowH, 0.5f);
        float row = (y - textTopPad) / miniRowH;
        scrollY = row * lineHeightPx - getHeight() * 0.1f;
        clampScroll();
        invalidate();
    }

    private void showKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
    }

    private void updateBracketMatch() {
        updateBracketOnly();
        updateOccurrences();
    }

    private void updateBracketOnly() {
        bracketPos = bracketMatch = -1;
        if (text.isEmpty()) return;
        int p = -1;
        if (cursor > 0 && isBracket(text.charAt(cursor - 1))) p = cursor - 1;
        else if (cursor < text.length() && isBracket(text.charAt(cursor))) p = cursor;
        if (p >= 0) {
            int m = NativeCore.matchBracket(text, p);
            if (m >= 0) {
                bracketPos = p;
                bracketMatch = m;
            }
        }
    }

    private void updateOccurrences() {
        if (!matchWords || hasSelection() || text.length() > 400000) {
            if (occurrences.length > 0) occurrences = new int[0];
            return;
        }
        int[] w = NativeCore.wordAt(text, cursor);
        if (w.length != 2 || w[1] < 3) {
            occurrences = new int[0];
            occWord = "";
            return;
        }
        String word = text.substring(w[0], w[0] + w[1]);
        if (word.equals(occWord) && occurrences.length > 0) return;
        occWord = word;
        int[] r = NativeCore.search(text, word, true, true);
        int count = Math.min(r.length / 2, 300);
        occurrences = new int[count * 2];
        System.arraycopy(r, 0, occurrences, 0, count * 2);
    }

    private static boolean isBracket(char c) {
        return c == '(' || c == ')' || c == '[' || c == ']' || c == '{' || c == '}';
    }

    private static boolean isOpenChar(char c) {
        return c == '(' || c == '[' || c == '{';
    }

    private static char matchingClose(char c) {
        if (c == '(') return ')';
        if (c == '[') return ']';
        if (c == '{') return '}';
        return c;
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'' || c == '`';
    }

    private static boolean isSkippableClose(char c) {
        return c == ')' || c == ']' || c == '}' || c == '"' || c == '\'' || c == '`';
    }

    private static boolean isPairChar(char a, char b) {
        return (a == '(' && b == ')') || (a == '[' && b == ']') || (a == '{' && b == '}')
                || (isQuote(a) && a == b);
    }

    private String leadingIndent(int line) {
        int ls = lineStarts[line], le = lineEnd(line);
        int i = ls;
        while (i < le && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) i++;
        return text.substring(ls, i);
    }

    private static boolean isIdentChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    // ================================================================ 输入法

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        // 注意：不要使用 TYPE_TEXT_VARIATION_VISIBLE_PASSWORD（会被输入法识别为密码框，
        // 切换到“安全键盘”导致无法粘贴、候选变慢）。NO_SUGGESTIONS 已能关闭自动纠错。
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT
                | EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE
                | EditorInfo.TYPE_TEXT_VARIATION_NORMAL;
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN;
        outAttrs.initialSelStart = selStart;
        outAttrs.initialSelEnd = selEnd;
        return new EditorInputConnection(this);
    }

    private class EditorInputConnection extends BaseInputConnection {
        EditorInputConnection(View target) {
            super(target, true);
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            String s = text.toString();
            if (composing) {
                int st = composingStart;
                int en = composingEnd;
                composing = false;
                composingStart = composingEnd = -1;
                if (s.isEmpty()) {
                    replaceRange(st, en, "");
                } else {
                    replaceRange(st, en, s);
                }
                rescheduleCompletionAfterEdit();
            } else {
                insertText(s, true);
            }
            return true;
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            String s = text.toString();
            if (composing) {
                int st = composingStart;
                int en = composingEnd;
                if (s.isEmpty()) {
                    composing = false;
                    composingStart = composingEnd = -1;
                    replaceRange(st, en, "");
                } else {
                    replaceRange(st, en, s);
                    composingStart = st;
                    composingEnd = st + s.length();
                    composing = true;
                }
            } else if (!s.isEmpty()) {
                int st = hasSelection() ? selStart : cursor;
                if (hasSelection()) {
                    replaceRange(selStart, selEnd, s);
                } else {
                    insertText(s, true);
                }
                composingStart = st;
                composingEnd = st + s.length();
                composing = true;
            }
            return true;
        }

        @Override
        public boolean finishComposingText() {
            if (composing) {
                composing = false;
                composingStart = composingEnd = -1;
                invalidate();
                rescheduleCompletionAfterEdit();
            }
            return true;
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            if (composing) {
                int st = composingStart, en = composingEnd;
                composing = false;
                composingStart = composingEnd = -1;
                replaceRange(st, en, "");
                return true;
            }
            if (beforeLength > 0) deleteBefore(beforeLength);
            if (afterLength > 0) deleteAfter(afterLength);
            return true;
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (handleKeyDown(event)) return true;
                // 硬件键盘 / adb input text 等以 KeyEvent 形式送来的可打印字符
                if (!event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()) {
                    int unicode = event.getUnicodeChar();
                    if (unicode >= 32 && unicode != 127) {
                        insertText(String.valueOf((char) unicode), true);
                        return true;
                    }
                }
            }
            return true;
        }

        @Override
        public boolean performEditorAction(int actionCode) {
            if (acceptCompletion(compSelected)) return true;
            insertText("\n", true);
            return true;
        }

        @Override
        public boolean performContextMenuAction(int id) {
            if (id == android.R.id.paste) {
                paste();
                return true;
            }
            if (id == android.R.id.copy) {
                copySelection();
                return true;
            }
            if (id == android.R.id.cut) {
                cutSelection();
                return true;
            }
            if (id == android.R.id.selectAll) {
                selectAll();
                return true;
            }
            return super.performContextMenuAction(id);
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
            int s = Math.max(0, (hasSelection() ? selStart : cursor) - n);
            int e = hasSelection() ? selStart : cursor;
            return text.substring(s, e);
        }

        @Override
        public CharSequence getTextAfterCursor(int n, int flags) {
            int s = hasSelection() ? selEnd : cursor;
            int e = Math.min(text.length(), s + n);
            return text.substring(s, e);
        }

        @Override
        public CharSequence getSelectedText(int flags) {
            return hasSelection() ? text.substring(selStart, selEnd) : null;
        }

        @Override
        public boolean setSelection(int s, int e) {
            CodeEditorView.this.setSelection(s, e);
            return true;
        }

        @Override
        public int getCursorCapsMode(int reqModes) {
            return 0;
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (handleKeyDown(event)) return true;
        // 硬件键盘 / adb input text 的普通字符
        if (!event.isCtrlPressed() && !event.isAltPressed() && !event.isMetaPressed()) {
            int unicode = event.getUnicodeChar();
            if (unicode >= 32 && unicode != 127) {
                insertText(String.valueOf((char) unicode), true);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean handleKeyDown(KeyEvent event) {
        int kc = event.getKeyCode();
        if ((event.isCtrlPressed() || event.isMetaPressed())
                && listener != null && listener.onEditorShortcut(event)) {
            return true;
        }
        if ((event.isCtrlPressed() || event.isMetaPressed()) && !event.isAltPressed()) {
            switch (kc) {
                case KeyEvent.KEYCODE_C:
                    if (hasSelection()) copySelection();
                    return true;
                case KeyEvent.KEYCODE_X:
                    if (hasSelection()) cutSelection();
                    return true;
                case KeyEvent.KEYCODE_V:
                    paste();
                    return true;
                case KeyEvent.KEYCODE_A:
                    selectAll();
                    return true;
            }
        }
        if (event.isAltPressed() && !event.isCtrlPressed() && !event.isMetaPressed()) {
            if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                moveLine(true);
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.isShiftPressed()) duplicateLine();
                else moveLine(false);
                return true;
            }
        }
        switch (kc) {
            case KeyEvent.KEYCODE_DEL:
                if (event.isCtrlPressed() || event.isMetaPressed()) {
                    deleteWordBefore();
                } else {
                    deleteBefore(1);
                }
                return true;
            case KeyEvent.KEYCODE_FORWARD_DEL:
                deleteAfter(1);
                return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                // 补全列表正在显示时，回车确认当前选中的第一项；否则才是换行。
                if (acceptCompletion(compSelected)) return true;
                insertText("\n", true);
                return true;
            case KeyEvent.KEYCODE_TAB:
                if (event.isShiftPressed()) {
                    indentSelection(true);
                    return true;
                }
                if (hasSelection()) {
                    indentSelection(false);
                    return true;
                }
                if (insertSpaces) {
                    int line = lineOfOffset(cursor);
                    int col = cursor - lineStarts[line];
                    int add = tabSize - (col % tabSize);
                    insertText(new String(new char[add]).replace('\0', ' '), true);
                } else {
                    insertText("\t", true);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (hasSelection()) setCursor(selStart, true);
                else setCursor(Math.max(0, cursor - 1), true);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (hasSelection()) setCursor(selEnd, true);
                else setCursor(Math.min(text.length(), cursor + 1), true);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (moveCompletionSelection(-1)) return true;
                moveCursorLine(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (moveCompletionSelection(1)) return true;
                moveCursorLine(1);
                return true;
            case KeyEvent.KEYCODE_MOVE_HOME:
                setCursor(lineStarts[lineOfOffset(cursor)], true);
                return true;
            case KeyEvent.KEYCODE_MOVE_END:
                setCursor(lineEnd(lineOfOffset(cursor)), true);
                return true;
        }
        return false;
    }

    private void deleteWordBefore() {
        if (hasSelection()) {
            deleteBefore(1);
            return;
        }
        if (cursor <= 0) return;
        pushUndo();
        int start = cursor;
        while (start > 0 && Character.isWhitespace(text.charAt(start - 1))) start--;
        while (start > 0 && !Character.isWhitespace(text.charAt(start - 1))
                && !isBracket(text.charAt(start - 1))) start--;
        text = text.substring(0, start) + text.substring(cursor);
        cursor = start;
        commitEdit(cursor);
    }

    private void moveCursorLine(int delta) {
        int line = lineOfOffset(cursor);
        int col = cursor - lineStarts[line];
        int v = lineToVisual[line];
        if (v < 0) v = 0;
        int tv = clamp(v + delta, 0, Math.max(0, visualRows - 1));
        int target = visualToLine[tv];
        int off = Math.min(lineStarts[target] + col, lineEnd(target));
        setCursor(off, true);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        if (!gainFocus) {
            dismissCompletions();
            dismissSelPopup();
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        handler.removeCallbacks(compRunnable);
        handler.removeCallbacks(longPressRunnable);
        dismissCompletions();
        velocityTracker.recycle();
    }

    private static int clamp(int v, int min, int max) {
        return v < min ? min : Math.min(v, max);
    }
}
