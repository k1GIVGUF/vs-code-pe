package com.vscodemobile.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.vscodemobile.R;
import com.vscodemobile.core.GitManager;
import com.vscodemobile.core.HistoryStore;
import com.vscodemobile.core.LanguagePackManager;
import com.vscodemobile.core.NativeCore;
import com.vscodemobile.core.PluginManager;
import com.vscodemobile.fs.Entry;
import com.vscodemobile.fs.Fs;
import com.vscodemobile.util.Theme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 侧边栏：资源管理器（含大纲 / 时间线）/ 搜索 / 源代码管理 / 运行和调试 / 扩展 */
public class SidebarView extends LinearLayout {

    public interface Listener {
        void onOpenFile(Entry e, int line);

        void onNewFile(String parentDirId);

        void onNewFolder(String parentDirId);

        void onRename(Entry e);

        void onDelete(Entry e);

        void onOutlineItem(int line);

        void onRefreshOutline();

        void onSelectTab(int tabIndex);

        void onRestoreSnapshot(HistoryStore.Snapshot snap, String label);

        void onRunInTerminal();

        void onOpenTerminal();

        void onRunBuiltin();

        void onRunPlugin(String path);

        void onDeletePlugin(String path);

        void onEditPlugin(String path);

        void onRefreshPlugins();

        void onCreateSamplePlugins();

        void onDownloadLanguagePack(String id);

        /** v5.4.0：扩展面板顶部按钮 —— 新建插件 / 导入插件 / 插件中心 */
        default void onCreatePlugin() {
        }

        default void onImportPlugin() {
        }

        default void onOpenPluginCenter() {
        }

        default void onRunToolchain() {
        }

        default void onOpenGitDiff(GitManager.Change change) {
        }

        default void onGitRefresh() {
        }

        /** 长按文件 → 编译并运行（v3.0） */
        default void onCompileFile(Entry e) {
        }

        /** 长按文件 → 创建桌面快捷方式（shell 脚本一点即运行，v3.0） */
        default void onCreateShortcut(Entry e) {
        }
    }

    public static class ScmChange {
        public String name;
        public String detail;
        public int tabIndex;
    }

    public static final int MODE_EXPLORER = 0;
    public static final int MODE_SEARCH = 1;
    public static final int MODE_SOURCE = 2;
    public static final int MODE_RUN = 3;
    public static final int MODE_EXTENSIONS = 4;

    private int mode = MODE_EXPLORER;
    private Fs fs;
    private Listener listener;

    private LinearLayout headerBox;
    private int pluginBg = -1;
    private int pluginFg = -1;
    private final TextView title;
    private final LinearLayout actions;
    private final LinearLayout searchBox;
    private final LinearLayout optRow;
    private final EditText searchInput;
    private final TextView searchSummary;
    private final TextView toggleCase;
    private final TextView toggleWord;
    private final TextView workspaceHeader;
    private final ListView list;
    private final TextView emptyView;
    private final LinearLayout runPanel;
    private final LinearLayout footer;
    private final TextView outlineHeader;
    private final TextView timelineHeader;
    private final ListView outlineList;
    private final ListView timelineList;

    private final List<TreeNode> nodes = new ArrayList<>();
    private final Map<String, List<Entry>> childCache = new HashMap<>();
    private final Set<String> expanded = new HashSet<>();
    private final List<SearchResult> results = new ArrayList<>();
    private final List<OutlineItem> outline = new ArrayList<>();
    private final List<HistoryStore.Snapshot> timeline = new ArrayList<>();
    private final List<ScmChange> scmChanges = new ArrayList<>();
    private GitManager.Status gitStatus = new GitManager.Status();
    private final List<RowItem> scmRows = new ArrayList<>();
    private final List<ExtItem> extAll = new ArrayList<>();
    private final List<ExtItem> exts = new ArrayList<>();
    private final List<PluginManager.Plugin> plugins = new ArrayList<>();
    private String[] installedPacks = new String[0];

    private boolean caseSensitive = false;
    private boolean wholeWord = false;
    private int searchGen = 0;
    private boolean searchPending = false;
    private boolean outlineOpen = false;
    private boolean timelineOpen = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final TreeAdapter treeAdapter = new TreeAdapter();
    private final SearchAdapter searchAdapter = new SearchAdapter();
    private final OutlineAdapter outlineAdapter = new OutlineAdapter();
    private final TimelineAdapter timelineAdapter = new TimelineAdapter();
    private final ScmAdapter scmAdapter = new ScmAdapter();
    private final ExtAdapter extAdapter = new ExtAdapter();

    private static class TreeNode {
        Entry e;
        int depth;
        boolean expanded;
    }

    private static class SearchResult {
        Entry e;
        String rel;
        int line;
        int col;
        String preview;
    }

    private static class OutlineItem {
        String name;
        String kind;
        int line;
    }

    private static class ExtItem {
        String name;
        String publisher;
        String desc;
        String detail;
        String glyph;
        int color;
        String pluginPath;
        boolean isPlugin;
        boolean pluginInternal;
        boolean pluginEnabled;
        String packId;
        boolean packInstalled;
    }

    private static class RowItem {
        int type; // 0 header, 1 change, 2 snapshot, 3 hint, 4 git change
        String title;
        String detail;
        String right;
        String file;
        int tabIndex;
        HistoryStore.Snapshot snap;
        GitManager.Change git;
    }

    /** v5.3.1：内部插件模块配色覆盖；传 -1 恢复默认。 */
    public void setPluginStyle(int bg, int fg) {
        pluginBg = bg;
        pluginFg = fg;
        int c = bg == -1 ? Theme.BG_SIDEBAR : bg;
        setBackgroundColor(c);
        if (headerBox != null) headerBox.setBackgroundColor(c);
        if (searchBox != null) searchBox.setBackgroundColor(c);
        if (workspaceHeader != null) workspaceHeader.setBackgroundColor(c);
        if (list != null) list.setBackgroundColor(c);
        if (emptyView != null) emptyView.setBackgroundColor(c);
        if (runPanel != null) runPanel.setBackgroundColor(c);
        if (footer != null) footer.setBackgroundColor(c);
        if (fg != -1) {
            if (title != null) title.setTextColor(fg);
            if (workspaceHeader != null) workspaceHeader.setTextColor(fg);
            if (outlineHeader != null) outlineHeader.setTextColor(fg);
            if (timelineHeader != null) timelineHeader.setTextColor(fg);
        } else {
            if (title != null) title.setTextColor(0xFFBBBBBB);
            if (workspaceHeader != null) workspaceHeader.setTextColor(0xFFBBBBBB);
        }
    }

    public SidebarView(Context c) {
        this(c, null);
    }

    public SidebarView(Context c, AttributeSet attrs) {
        super(c, attrs);
        setOrientation(VERTICAL);
        setBackgroundColor(Theme.BG_SIDEBAR);

        LinearLayout header = new LinearLayout(c);
        headerBox = header;
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Theme.BG_SIDEBAR);
        header.setPadding(Theme.dp(c, 14), 0, Theme.dp(c, 4), 0);

        title = new TextView(c);
        title.setText("资源管理器");
        title.setTextColor(0xFFBBBBBB);
        title.setTextSize(11);
        title.setLetterSpacing(0.06f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        actions = new LinearLayout(c);
        actions.setOrientation(HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(actions);
        addView(header, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 36)));

        searchBox = new LinearLayout(c);
        searchBox.setOrientation(VERTICAL);
        searchBox.setPadding(Theme.dp(c, 8), Theme.dp(c, 2), Theme.dp(c, 8), Theme.dp(c, 6));
        searchBox.setBackgroundColor(Theme.BG_SIDEBAR);

        searchInput = new EditText(c);
        searchInput.setBackgroundColor(Theme.BG_INPUT);
        searchInput.setTextColor(0xFFE7E7E7);
        searchInput.setHintTextColor(0xFF8A8A8A);
        searchInput.setHint("在文件中搜索");
        searchInput.setTextSize(12);
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        searchInput.setPadding(Theme.dp(c, 8), Theme.dp(c, 6), Theme.dp(c, 8), Theme.dp(c, 6));
        searchBox.addView(searchInput, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 34)));

        optRow = new LinearLayout(c);
        optRow.setOrientation(HORIZONTAL);
        optRow.setGravity(Gravity.CENTER_VERTICAL);
        optRow.setPadding(0, Theme.dp(c, 6), 0, 0);

        toggleCase = new TextView(c);
        toggleCase.setText("Aa");
        toggleCase.setTextSize(11);
        toggleCase.setTypeface(Typeface.MONOSPACE);
        toggleCase.setPadding(Theme.dp(c, 7), Theme.dp(c, 3), Theme.dp(c, 7), Theme.dp(c, 3));
        optRow.addView(toggleCase);

        toggleWord = new TextView(c);
        toggleWord.setText("ab");
        toggleWord.setTextSize(11);
        toggleWord.setTypeface(Typeface.MONOSPACE);
        toggleWord.setPadding(Theme.dp(c, 7), Theme.dp(c, 3), Theme.dp(c, 7), Theme.dp(c, 3));
        LinearLayout.LayoutParams twlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        twlp.leftMargin = Theme.dp(c, 6);
        optRow.addView(toggleWord, twlp);

        searchSummary = new TextView(c);
        searchSummary.setTextColor(Theme.FG_DIM);
        searchSummary.setTextSize(11);
        searchSummary.setGravity(Gravity.END);
        optRow.addView(searchSummary, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        searchBox.addView(optRow);
        addView(searchBox, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        searchBox.setVisibility(GONE);

        workspaceHeader = new TextView(c);
        workspaceHeader.setTextColor(0xFFBBBBBB);
        workspaceHeader.setTextSize(11);
        workspaceHeader.setTypeface(Typeface.DEFAULT_BOLD);
        workspaceHeader.setLetterSpacing(0.05f);
        workspaceHeader.setGravity(Gravity.CENTER_VERTICAL);
        workspaceHeader.setPadding(Theme.dp(c, 12), 0, Theme.dp(c, 8), 0);
        workspaceHeader.setBackgroundColor(Theme.BG_SIDEBAR);
        addView(workspaceHeader, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 24)));
        workspaceHeader.setVisibility(GONE);

        list = new ListView(c);
        list.setBackgroundColor(Theme.BG_SIDEBAR);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setVerticalScrollBarEnabled(false);
        list.setSelector(android.R.color.transparent);
        addView(list, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        emptyView = new TextView(c);
        emptyView.setTextColor(Theme.FG_DIM);
        emptyView.setTextSize(12);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(Theme.dp(c, 18), Theme.dp(c, 24), Theme.dp(c, 18), Theme.dp(c, 24));
        emptyView.setLineSpacing(0, 1.4f);
        addView(emptyView, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        emptyView.setVisibility(GONE);

        runPanel = new LinearLayout(c);
        runPanel.setOrientation(VERTICAL);
        runPanel.setBackgroundColor(Theme.BG_SIDEBAR);
        addView(runPanel, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        runPanel.setVisibility(GONE);
        buildRunPanel();

        footer = new LinearLayout(c);
        footer.setOrientation(VERTICAL);
        footer.setBackgroundColor(Theme.BG_SIDEBAR);
        footer.setVisibility(GONE);

        View fdiv = new View(c);
        fdiv.setBackgroundColor(Theme.BORDER_LIGHT);
        footer.addView(fdiv, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 1)));

        outlineHeader = new TextView(c);
        outlineHeader.setText("大纲");
        outlineHeader.setTextColor(0xFFBBBBBB);
        outlineHeader.setTextSize(11);
        outlineHeader.setTypeface(Typeface.DEFAULT_BOLD);
        outlineHeader.setGravity(Gravity.CENTER_VERTICAL);
        outlineHeader.setPadding(Theme.dp(c, 12), 0, Theme.dp(c, 8), 0);
        outlineHeader.setOnClickListener(v -> toggleOutline());
        footer.addView(outlineHeader, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 28)));

        outlineList = new ListView(c);
        outlineList.setBackgroundColor(Theme.BG_SIDEBAR);
        outlineList.setDivider(null);
        outlineList.setDividerHeight(0);
        outlineList.setVerticalScrollBarEnabled(false);
        outlineList.setAdapter(outlineAdapter);
        outlineList.setVisibility(GONE);
        footer.addView(outlineList, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0));
        outlineList.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < outline.size() && listener != null) {
                listener.onOutlineItem(outline.get(position).line);
            }
        });

        timelineHeader = new TextView(c);
        timelineHeader.setText("时间线");
        timelineHeader.setTextColor(0xFFBBBBBB);
        timelineHeader.setTextSize(11);
        timelineHeader.setTypeface(Typeface.DEFAULT_BOLD);
        timelineHeader.setGravity(Gravity.CENTER_VERTICAL);
        timelineHeader.setPadding(Theme.dp(c, 12), 0, Theme.dp(c, 8), 0);
        timelineHeader.setOnClickListener(v -> toggleTimeline());
        footer.addView(timelineHeader, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 28)));

        timelineList = new ListView(c);
        timelineList.setBackgroundColor(Theme.BG_SIDEBAR);
        timelineList.setDivider(null);
        timelineList.setDividerHeight(0);
        timelineList.setVerticalScrollBarEnabled(false);
        timelineList.setAdapter(timelineAdapter);
        timelineList.setVisibility(GONE);
        footer.addView(timelineList, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0));
        timelineList.setOnItemClickListener((parent, view, position, id) -> {
            if (!timeline.isEmpty() && position >= 0 && position < timeline.size() && listener != null) {
                HistoryStore.Snapshot s = timeline.get(position);
                listener.onRestoreSnapshot(s, "本地历史 " + formatTime(s.time));
            }
        });

        addView(footer, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        rebuildExtensions();

        list.setOnItemClickListener((AdapterView<?> parent, View view, int position, long id) -> {
            if (mode == MODE_EXPLORER) {
                if (position < 0 || position >= nodes.size()) return;
                TreeNode n = nodes.get(position);
                if (n.e.dir) {
                    if (expanded.contains(n.e.id)) expanded.remove(n.e.id);
                    else expanded.add(n.e.id);
                    flatten();
                    treeAdapter.notifyDataSetChanged();
                } else if (listener != null) {
                    listener.onOpenFile(n.e, -1);
                }
            } else if (mode == MODE_SEARCH) {
                if (position < 0 || position >= results.size()) return;
                SearchResult r = results.get(position);
                if (listener != null) listener.onOpenFile(r.e, r.line);
            } else if (mode == MODE_SOURCE) {
                if (position < 0 || position >= scmRows.size()) return;
                RowItem r = scmRows.get(position);
                if (r.type == 1 && listener != null) {
                    listener.onSelectTab(r.tabIndex);
                } else if (r.type == 2 && listener != null && r.snap != null) {
                    listener.onRestoreSnapshot(r.snap, "本地历史 " + formatTime(r.snap.time));
                } else if (r.type == 4 && listener != null && r.git != null) {
                    listener.onOpenGitDiff(r.git);
                }
            } else if (mode == MODE_EXTENSIONS) {
                if (position >= 0 && position < exts.size()) showExtensionDetail(exts.get(position));
            }
        });

        list.setOnItemLongClickListener((AdapterView<?> parent, View view, int position, long id) -> {
            if (mode == MODE_EXPLORER && position >= 0 && position < nodes.size()) {
                showNodeMenu(nodes.get(position).e);
                return true;
            }
            return false;
        });

        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                if (mode == MODE_EXTENSIONS) filterExtensions();
                else runSearch();
                return true;
            }
            return false;
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (mode == MODE_EXTENSIONS) {
                    filterExtensions();
                } else {
                    handler.removeCallbacks(searchRunnable);
                    handler.postDelayed(searchRunnable, 320);
                }
            }
        });
        toggleCase.setOnClickListener(v -> {
            caseSensitive = !caseSensitive;
            updateSearchToggles();
            runSearch();
        });
        toggleWord.setOnClickListener(v -> {
            wholeWord = !wholeWord;
            updateSearchToggles();
            runSearch();
        });

        setMode(MODE_EXPLORER);
    }

    private final Runnable searchRunnable = this::runSearch;

    public void setListener(Listener l) {
        listener = l;
    }

    public void setWorkspace(Fs fs) {
        this.fs = fs;
        expanded.clear();
        childCache.clear();
        if (mode == MODE_EXPLORER) refreshTree();
        else if (mode == MODE_SEARCH) runSearch();
    }

    public void setMode(int newMode) {
        mode = newMode;
        searchBox.setVisibility(newMode == MODE_SEARCH || newMode == MODE_EXTENSIONS ? VISIBLE : GONE);
        optRow.setVisibility(newMode == MODE_SEARCH ? VISIBLE : GONE);
        workspaceHeader.setVisibility(newMode == MODE_EXPLORER || newMode == MODE_EXTENSIONS ? VISIBLE : GONE);
        footer.setVisibility(newMode == MODE_EXPLORER ? VISIBLE : GONE);
        runPanel.setVisibility(newMode == MODE_RUN ? VISIBLE : GONE);
        list.setVisibility(VISIBLE);
        emptyView.setVisibility(GONE);
        actions.removeAllViews();
        switch (newMode) {
            case MODE_EXPLORER:
                title.setText("资源管理器");
                actions.addView(iconBtn(R.drawable.ic_new_file, () -> {
                    if (listener != null) listener.onNewFile(pickParentDir());
                }));
                actions.addView(iconBtn(R.drawable.ic_new_folder, () -> {
                    if (listener != null) listener.onNewFolder(pickParentDir());
                }));
                actions.addView(iconBtn(R.drawable.ic_refresh, this::refreshTree));
                list.setAdapter(treeAdapter);
                refreshTree();
                break;
            case MODE_SEARCH:
                title.setText("搜索");
                actions.addView(iconBtn(R.drawable.ic_refresh, this::runSearch));
                searchInput.setHint("在文件中搜索");
                list.setAdapter(searchAdapter);
                updateSearchToggles();
                if (!results.isEmpty()) {
                    list.setVisibility(VISIBLE);
                } else {
                    list.setVisibility(GONE);
                    emptyView.setVisibility(VISIBLE);
                    emptyView.setText("输入关键词，在整个工作区中搜索\n\n支持大小写匹配 / 全词匹配");
                }
                break;
            case MODE_SOURCE:
                title.setText("源代码管理");
                actions.addView(iconBtn(R.drawable.ic_refresh, () -> {
                    if (listener != null) {
                        listener.onRefreshOutline();
                        listener.onGitRefresh();
                    }
                }));
                list.setAdapter(scmAdapter);
                rebuildScmRows();
                if (scmRows.isEmpty()) {
                    list.setVisibility(GONE);
                    emptyView.setVisibility(VISIBLE);
                }
                break;
            case MODE_RUN:
                title.setText("运行和调试");
                list.setVisibility(GONE);
                runPanel.setVisibility(VISIBLE);
                break;
            case MODE_EXTENSIONS:
                title.setText("扩展");
                actions.addView(iconBtn(R.drawable.ic_add, () -> {
                    if (listener != null) listener.onCreatePlugin();
                }));
                actions.addView(iconBtn(R.drawable.ic_folder_open, () -> {
                    if (listener != null) listener.onImportPlugin();
                }));
                actions.addView(iconBtn(R.drawable.ic_more, () -> {
                    if (listener != null) listener.onOpenPluginCenter();
                }));
                actions.addView(iconBtn(R.drawable.ic_refresh, () -> {
                    if (listener != null) listener.onRefreshPlugins();
                    filterExtensions();
                }));
                searchInput.setHint("搜索扩展 / 用户插件 / 语言包");
                list.setAdapter(extAdapter);
                filterExtensions();
                break;
        }
    }

    private ImageView iconBtn(int res, Runnable action) {
        ImageView iv = new ImageView(getContext());
        iv.setImageResource(res);
        iv.setColorFilter(0xFFC5C5C5);
        int sz = Theme.dp(getContext(), 28);
        iv.setPadding(Theme.dp(getContext(), 6), Theme.dp(getContext(), 6), Theme.dp(getContext(), 6), Theme.dp(getContext(), 6));
        iv.setOnClickListener(v -> action.run());
        return iv;
    }

    // ================================================================ 资源管理器

    public void refreshTree() {
        childCache.clear();
        if (fs == null) {
            nodes.clear();
            treeAdapter.notifyDataSetChanged();
            workspaceHeader.setText("未打开文件夹");
            return;
        }
        workspaceHeader.setText("⌄  " + fs.name());
        flatten();
        treeAdapter.notifyDataSetChanged();
        if (mode == MODE_EXPLORER) {
            if (nodes.isEmpty()) {
                list.setVisibility(GONE);
                emptyView.setVisibility(VISIBLE);
                emptyView.setText("此文件夹为空\n\n右上角可新建文件 / 文件夹");
            } else {
                list.setVisibility(VISIBLE);
                emptyView.setVisibility(GONE);
            }
        }
    }

    private String pickParentDir() {
        return fs == null ? null : fs.rootId();
    }

    private List<Entry> children(String dirId) {
        List<Entry> cached = childCache.get(dirId);
        if (cached != null) return cached;
        List<Entry> entries = fs == null ? new ArrayList<>() : fs.list(dirId);
        childCache.put(dirId, entries);
        return entries;
    }

    private void flatten() {
        nodes.clear();
        if (fs == null) return;
        addNodes(children(fs.rootId()), 0);
    }

    private void addNodes(List<Entry> entries, int depth) {
        if (depth > 8) return;
        for (Entry e : entries) {
            TreeNode n = new TreeNode();
            n.e = e;
            n.depth = depth;
            n.expanded = e.dir && expanded.contains(e.id);
            nodes.add(n);
            if (n.expanded) addNodes(children(e.id), depth + 1);
        }
    }

    private void showNodeMenu(Entry e) {
        List<String> items = new ArrayList<>();
        if (e.dir) {
            items.add("新建文件");
            items.add("新建文件夹");
        }
        if (!e.dir) {
            items.add(0, "编译并运行");
            items.add(1, "创建桌面快捷方式");
        }
        items.add("重命名");
        items.add("删除");
        String[] arr = items.toArray(new String[0]);
        new AlertDialog.Builder(getContext())
                .setTitle(e.name)
                .setItems(arr, (d, which) -> {
                    String pick = arr[which];
                    if (pick.equals("编译并运行")) {
                        if (listener != null) listener.onCompileFile(e);
                    } else if (pick.startsWith("创建桌面快捷方式")) {
                        if (listener != null) listener.onCreateShortcut(e);
                    } else if (pick.equals("新建文件")) {
                        if (listener != null) listener.onNewFile(e.id);
                    } else if (pick.equals("新建文件夹")) {
                        if (listener != null) listener.onNewFolder(e.id);
                    } else if (pick.equals("重命名")) {
                        if (listener != null) listener.onRename(e);
                    } else if (pick.equals("删除")) {
                        if (listener != null) listener.onDelete(e);
                    }
                })
                .show();
    }

    private class TreeAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return nodes.size();
        }

        @Override
        public Object getItem(int position) {
            return nodes.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = getContext();
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(c);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setLayoutParams(new AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 30)));
                ImageView chevron = new ImageView(c);
                chevron.setTag("chevron");
                row.addView(chevron, new LinearLayout.LayoutParams(Theme.dp(c, 16), Theme.dp(c, 16)));
                ImageView icon = new ImageView(c);
                icon.setTag("icon");
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Theme.dp(c, 16), Theme.dp(c, 16));
                ilp.leftMargin = Theme.dp(c, 2);
                row.addView(icon, ilp);
                TextView name = new TextView(c);
                name.setTag("name");
                name.setTextSize(13);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                nlp.leftMargin = Theme.dp(c, 6);
                row.addView(name, nlp);
            }
            TreeNode n = nodes.get(position);
            row.setPadding(Theme.dp(c, 4) + n.depth * Theme.dp(c, 13), 0, Theme.dp(c, 8), 0);
            ImageView chevron = (ImageView) row.findViewWithTag("chevron");
            ImageView icon = (ImageView) row.findViewWithTag("icon");
            TextView name = (TextView) row.findViewWithTag("name");
            if (n.e.dir) {
                chevron.setImageResource(n.expanded ? R.drawable.ic_chevron_down : R.drawable.ic_chevron_right);
                chevron.setColorFilter(0xFFC5C5C5);
                chevron.setVisibility(VISIBLE);
                icon.setImageResource(n.expanded ? R.drawable.ic_folder_open : R.drawable.ic_folder);
                icon.setColorFilter(0xFFDCB67A);
                name.setTextColor(0xFFCCCCCC);
            } else {
                chevron.setVisibility(INVISIBLE);
                icon.setImageResource(R.drawable.ic_file);
                icon.setColorFilter(Theme.fileColor(n.e.name));
                name.setTextColor(0xFFCCCCCC);
            }
            name.setText(n.e.name);
            return row;
        }
    }

    // ================================================================ 大纲 / 时间线（底部折叠区）

    private void toggleOutline() {
        outlineOpen = !outlineOpen;
        if (outlineOpen && timelineOpen) {
            timelineOpen = false;
            updateTimelineHeight();
            updateTimelineHeader();
        }
        updateOutlineHeight();
        updateOutlineHeader();
        if (outlineOpen && listener != null) listener.onRefreshOutline();
    }

    private void toggleTimeline() {
        timelineOpen = !timelineOpen;
        if (timelineOpen && outlineOpen) {
            outlineOpen = false;
            updateOutlineHeight();
            updateOutlineHeader();
        }
        updateTimelineHeight();
        updateTimelineHeader();
    }

    private void updateOutlineHeight() {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) outlineList.getLayoutParams();
        lp.height = outlineOpen ? Theme.dp(getContext(), 150) : 0;
        outlineList.setLayoutParams(lp);
        outlineList.setVisibility(outlineOpen ? VISIBLE : GONE);
    }

    private void updateTimelineHeight() {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) timelineList.getLayoutParams();
        lp.height = timelineOpen ? Theme.dp(getContext(), 104) : 0;
        timelineList.setLayoutParams(lp);
        timelineList.setVisibility(timelineOpen ? VISIBLE : GONE);
    }

    private void updateOutlineHeader() {
        String t = "大纲";
        outlineHeader.setText(outline.isEmpty() ? t : t + "   " + outline.size());
    }

    private void updateTimelineHeader() {
        String t = "时间线";
        timelineHeader.setText(timeline.isEmpty() ? t : t + "   " + timeline.size());
    }

    public void setOutline(String json) {
        outline.clear();
        try {
            JSONArray arr = new JSONArray(json == null ? "[]" : json);
            for (int i = 0; i < arr.length() && i < 200; i++) {
                JSONObject o = arr.getJSONObject(i);
                OutlineItem it = new OutlineItem();
                it.name = o.optString("name");
                it.kind = o.optString("kind");
                it.line = o.optInt("line");
                outline.add(it);
            }
        } catch (Exception ignored) {
        }
        outlineAdapter.notifyDataSetChanged();
        updateOutlineHeader();
        if (outlineOpen) {
            if (outline.isEmpty()) {
                outlineList.setVisibility(GONE);
            } else {
                outlineList.setVisibility(VISIBLE);
            }
        }
    }

    public void setTimeline(List<HistoryStore.Snapshot> snaps) {
        timeline.clear();
        if (snaps != null) timeline.addAll(snaps);
        timelineAdapter.notifyDataSetChanged();
        updateTimelineHeader();
        if (mode == MODE_SOURCE) rebuildScmRows();
    }

    public void setGitStatus(GitManager.Status st) {
        gitStatus = st == null ? new GitManager.Status() : st;
        if (mode == MODE_SOURCE) rebuildScmRows();
    }

    public void setScmChanges(List<ScmChange> changes) {
        scmChanges.clear();
        if (changes != null) scmChanges.addAll(changes);
        if (mode == MODE_SOURCE) rebuildScmRows();
    }

    private void rebuildScmRows() {
        scmRows.clear();
        RowItem h = new RowItem();
        h.type = 0;
        h.title = "更改   " + scmChanges.size();
        scmRows.add(h);
        if (scmChanges.isEmpty()) {
            RowItem e = new RowItem();
            e.type = 3;
            e.title = "没有未保存的更改。";
            scmRows.add(e);
        } else {
            for (ScmChange c : scmChanges) {
                RowItem r = new RowItem();
                r.type = 1;
                r.title = c.name;
                r.detail = c.detail;
                r.right = "M";
                r.file = c.name;
                r.tabIndex = c.tabIndex;
                scmRows.add(r);
            }
        }
        RowItem hg = new RowItem();
        hg.type = 0;
        hg.title = "Git 更改   " + (gitStatus.isRepo ? gitStatus.changes.size() + "   " + safeBranch(gitStatus.branch) : "0");
        scmRows.add(hg);
        if (!gitStatus.isRepo) {
            RowItem e = new RowItem();
            e.type = 3;
            e.title = (gitStatus.message == null || gitStatus.message.isEmpty()
                    ? "尚未初始化 Git 仓库。可在命令面板运行「Git: 初始化仓库」，或使用内置终端执行 git 命令。"
                    : gitStatus.message + "。在命令面板运行「Git: 初始化仓库」即可创建仓库。");
            scmRows.add(e);
        } else if (gitStatus.changes.isEmpty()) {
            RowItem e = new RowItem();
            e.type = 3;
            e.title = "工作树干净，没有未提交的更改。";
            scmRows.add(e);
        } else {
            for (GitManager.Change c : gitStatus.changes) {
                RowItem r = new RowItem();
                r.type = 4;
                r.title = c.path;
                r.detail = c.detail;
                r.right = c.status;
                r.file = c.path;
                r.git = c;
                scmRows.add(r);
            }
        }

        RowItem h2 = new RowItem();
        h2.type = 0;
        h2.title = "本地历史   " + timeline.size();
        scmRows.add(h2);
        if (timeline.isEmpty()) {
            RowItem e = new RowItem();
            e.type = 3;
            e.title = "暂无快照，保存文件时会自动记录旧版本。";
            scmRows.add(e);
        } else {
            for (HistoryStore.Snapshot s : timeline) {
                RowItem r = new RowItem();
                r.type = 2;
                r.title = formatTime(s.time);
                r.detail = formatSize(s.size);
                r.snap = s;
                scmRows.add(r);
            }
        }
        RowItem tip = new RowItem();
        tip.type = 3;
        tip.title = "Git 已内置（离线可用）：命令面板提供 初始化 / 提交 / 差异 / 日志；本地历史始终可用。";
        scmRows.add(tip);
        scmAdapter.notifyDataSetChanged();
        if (mode == MODE_SOURCE) {
            list.setVisibility(scmRows.isEmpty() ? GONE : VISIBLE);
            emptyView.setVisibility(scmRows.isEmpty() ? VISIBLE : GONE);
        }
    }

    private static String formatTime(long t) {
        return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(t));
    }

    private static String safeBranch(String b) {
        if (b == null || b.isEmpty()) return "";
        return b.length() > 16 ? b.substring(0, 16) + "…" : b;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
        return String.format(Locale.US, "%.1f MB", bytes / 1048576f);
    }

    private class TimelineAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return Math.max(1, timeline.size());
        }

        @Override
        public Object getItem(int position) {
            return position < timeline.size() ? timeline.get(position) : null;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = getContext();
            if (timeline.isEmpty()) {
                TextView tv = new TextView(c);
                tv.setText("  暂无本地历史快照\n  保存文件时自动记录旧版本");
                tv.setTextColor(Theme.FG_DIM);
                tv.setTextSize(11);
                tv.setPadding(Theme.dp(c, 10), Theme.dp(c, 8), Theme.dp(c, 8), Theme.dp(c, 4));
                tv.setLineSpacing(0, 1.25f);
                return tv;
            }
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(c);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Theme.dp(c, 14), 0, Theme.dp(c, 10), 0);
                row.setLayoutParams(new AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 28)));
                TextView glyph = new TextView(c);
                glyph.setTag("glyph");
                glyph.setText("");
                glyph.setTextColor(0xFF75BEFF);
                glyph.setTextSize(12);
                glyph.setTypeface(Typeface.MONOSPACE);
                row.addView(glyph, new LinearLayout.LayoutParams(Theme.dp(c, 18), LayoutParams.WRAP_CONTENT));
                TextView time = new TextView(c);
                time.setTag("time");
                time.setTextColor(0xFFCCCCCC);
                time.setTextSize(11.5f);
                time.setTypeface(Typeface.MONOSPACE);
                row.addView(time, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
                TextView size = new TextView(c);
                size.setTag("size");
                size.setTextColor(Theme.FG_DIM);
                size.setTextSize(10);
                row.addView(size);
            }
            HistoryStore.Snapshot s = timeline.get(position);
            ((TextView) row.findViewWithTag("time")).setText(formatTime(s.time));
            ((TextView) row.findViewWithTag("size")).setText(formatSize(s.size));
            return row;
        }
    }

    private class ScmAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return scmRows.size();
        }

        @Override
        public Object getItem(int position) {
            return scmRows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = getContext();
            RowItem r = scmRows.get(position);
            if (r.type == 0) {
                TextView tv = new TextView(c);
                tv.setText(r.title);
                tv.setTextColor(0xFFBBBBBB);
                tv.setTextSize(11);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
                tv.setPadding(Theme.dp(c, 12), Theme.dp(c, 10), Theme.dp(c, 8), Theme.dp(c, 4));
                tv.setLetterSpacing(0.04f);
                return tv;
            }
            if (r.type == 3) {
                TextView tv = new TextView(c);
                tv.setText(r.title);
                tv.setTextColor(Theme.FG_DIM);
                tv.setTextSize(11);
                tv.setPadding(Theme.dp(c, 14), Theme.dp(c, 4), Theme.dp(c, 10), Theme.dp(c, 6));
                tv.setLineSpacing(0, 1.25f);
                return tv;
            }
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(c);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Theme.dp(c, 14), Theme.dp(c, 4), Theme.dp(c, 10), Theme.dp(c, 4));
                row.setLayoutParams(new AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 36)));
                TextView glyph = new TextView(c);
                glyph.setTag("glyph");
                glyph.setTextSize(13);
                glyph.setTypeface(Typeface.MONOSPACE);
                glyph.setGravity(Gravity.CENTER);
                row.addView(glyph, new LinearLayout.LayoutParams(Theme.dp(c, 20), LayoutParams.WRAP_CONTENT));
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(VERTICAL);
                TextView name = new TextView(c);
                name.setTag("name");
                name.setTextSize(12);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(name);
                TextView detail = new TextView(c);
                detail.setTag("detail");
                detail.setTextSize(10);
                detail.setTextColor(Theme.FG_DIM);
                detail.setSingleLine(true);
                col.addView(detail);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                clp.leftMargin = Theme.dp(c, 6);
                row.addView(col, clp);
                TextView right = new TextView(c);
                right.setTag("right");
                right.setTextSize(10.5f);
                right.setTypeface(Typeface.MONOSPACE);
                row.addView(right);
            }
            TextView glyph = (TextView) row.findViewWithTag("glyph");
            TextView name = (TextView) row.findViewWithTag("name");
            TextView detail = (TextView) row.findViewWithTag("detail");
            TextView right = (TextView) row.findViewWithTag("right");
            if (r.type == 1) {
                glyph.setText("DOC");
                glyph.setTextColor(Theme.fileColor(r.file == null ? "" : r.file));
                name.setText(r.title);
                name.setTextColor(0xFFCCCCCC);
                detail.setText(r.detail == null ? "" : r.detail);
                detail.setVisibility(VISIBLE);
                right.setText("M");
                right.setTextColor(0xFFE2C08D);
            } else if (r.type == 4) {
                glyph.setText("MOD");
                int stColor = 0xFFE2C08D;
                if ("U".equals(r.right)) stColor = 0xFF73C991;
                else if ("D".equals(r.right)) stColor = 0xFFF14C4C;
                else if ("A".equals(r.right)) stColor = 0xFF73C991;
                glyph.setTextColor(stColor);
                name.setText(r.title);
                name.setTextColor(0xFFCCCCCC);
                detail.setText(r.detail == null ? "" : r.detail);
                detail.setVisibility(VISIBLE);
                right.setText(r.right == null ? "M" : r.right);
                right.setTextColor(stColor);
            } else {
                glyph.setText("");
                glyph.setTextColor(0xFF75BEFF);
                name.setText("本地历史  " + r.title);
                name.setTextColor(0xFFCCCCCC);
                detail.setVisibility(GONE);
                right.setText(r.detail == null ? "" : r.detail);
                right.setTextColor(Theme.FG_DIM);
            }
            return row;
        }
    }

    // ================================================================ 运行和调试

    private void buildRunPanel() {
        Context c = getContext();
        TextView h = new TextView(c);
        h.setText("运行和调试");
        h.setTextColor(0xFFBBBBBB);
        h.setTextSize(11);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setLetterSpacing(0.05f);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(Theme.dp(c, 12), Theme.dp(c, 10), Theme.dp(c, 8), Theme.dp(c, 4));
        runPanel.addView(h, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 30)));

        addRunRow("运行当前文件（内置编译器）", "Python / JavaScript / Java / C / C++ 离线编译运行", "RUN", 0xFF89D185, () -> {
            if (listener != null) listener.onRunBuiltin();
        });
        addRunRow("使用内置真实编译器运行", "Clang / OpenJDK / Go / Rust / Python3 / Node.js 等离线工具链", "CC", 0xFFDCB67A, () -> {
            if (listener != null) listener.onRunToolchain();
        });
        addRunRow("在终端中运行当前文件", "在内置 Bash + 工具链中编译并运行当前文件", "TTY", 0xFF4FC1FF, () -> {
            if (listener != null) listener.onRunInTerminal();
        });
        addRunRow("打开集成终端", "在本地工作区目录启动交互式 Shell", "SH", 0xFFCCCCCC, () -> {
            if (listener != null) listener.onOpenTerminal();
        });
        addRunRow("启动调试", "尚未接入 DAP 调试器", "DBG", 0xFF9A9A9A, () -> {
            new AlertDialog.Builder(getContext())
                    .setTitle("启动调试")
                    .setMessage("当前版本未接入 DAP 调试器，无法设置断点或单步执行。\n\n可通过「在终端中运行当前文件」执行 Shell 脚本，或在终端里运行任意 /system/bin/sh 命令。")
                    .setPositiveButton("确定", null)
                    .show();
        });

        TextView hint = new TextView(c);
        hint.setText("离线工具链包含 Clang/LLVM、Python 3、Node.js、OpenJDK 21、Kotlin、Gradle、Maven、Go、Rust、Ruby、PHP、Lua、Git、CMake，并内置轻量解释器 PocketPy / QuickJS。首次使用编译功能时按需下载并解压一次，完成后即可离线使用。");
        hint.setTextColor(Theme.FG_DIM);
        hint.setTextSize(11);
        hint.setLineSpacing(0, 1.35f);
        hint.setPadding(Theme.dp(c, 14), Theme.dp(c, 12), Theme.dp(c, 14), Theme.dp(c, 8));
        runPanel.addView(hint, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    private void addRunRow(String title, String desc, String glyph, int color, Runnable action) {
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(c, 14), Theme.dp(c, 7), Theme.dp(c, 10), Theme.dp(c, 7));
        row.setClickable(true);
        row.setOnClickListener(v -> action.run());
        TextView g = new TextView(c);
        g.setText(glyph);
        g.setTextColor(color);
        g.setTextSize(10);
        g.setTypeface(Typeface.MONOSPACE);
        g.setGravity(Gravity.CENTER);
        row.addView(g, new LinearLayout.LayoutParams(Theme.dp(c, 22), LayoutParams.WRAP_CONTENT));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(VERTICAL);
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextColor(0xFFE7E7E7);
        t.setTextSize(12.5f);
        col.addView(t);
        TextView d = new TextView(c);
        d.setText(desc);
        d.setTextColor(Theme.FG_DIM);
        d.setTextSize(10.5f);
        col.addView(d);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Theme.dp(c, 6);
        row.addView(col, clp);
        runPanel.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }

    // ================================================================ 扩展

    public void setPlugins(List<PluginManager.Plugin> list, String[] installedPackIds) {
        plugins.clear();
        if (list != null) plugins.addAll(list);
        installedPacks = installedPackIds == null ? new String[0] : installedPackIds;
        rebuildExtensions();
        if (mode == MODE_EXTENSIONS) filterExtensions();
    }

    private void rebuildExtensions() {
        extAll.clear();
        for (PluginManager.Plugin p : plugins) {
            ExtItem e = new ExtItem();
            e.name = (p.internal ? (p.enabled ? "● " : "○ ") : "") + p.name;
            e.publisher = p.internal ? "内部插件（可改 UI / 输入方式）"
                    : (p.packaged ? "插件包（ZIP / 目录）" : "用户插件");
            e.desc = p.desc;
            e.detail = "文件：" + p.path + "\n类型：" + PluginManager.langDisplay(p.lang)
                    + (p.packaged && p.packageDir != null ? "\n插件包目录：" + p.packageDir : "")
                    + (p.version.isEmpty() ? "" : "\n版本：" + p.version)
                    + (p.author.isEmpty() ? "" : "\n作者：" + p.author)
                    + (p.tags.isEmpty() ? "" : "\n标签：" + p.tags)
                    + "\n状态：" + (p.internal
                    ? (p.enabled ? "已启用（正在修改界面 / 输入规则；点击按钮可停用）" : "未启用（点击按钮立即启用）")
                    : (p.runnable ? "可直接运行（内置运行时）" : "已识别；运行时需通过终端或下载语言包"));
            e.glyph = p.internal ? (p.enabled ? "ON" : "OFF") : (p.packaged ? "ZIP" : "PLG");
            e.color = p.internal ? (p.enabled ? 0xFF89D185 : 0xFFB0B0B0) : (p.packaged ? 0xFFC586C0 : 0xFF007ACC);
            e.pluginPath = p.path;
            e.isPlugin = true;
            e.pluginInternal = p.internal;
            e.pluginEnabled = p.enabled;
            extAll.add(e);
        }
        for (LanguagePackManager.Pack p : LanguagePackManager.PACKS) {
            boolean installed = false;
            for (String id : installedPacks) if (id.equals(p.id)) { installed = true; break; }
            ExtItem e = new ExtItem();
            e.name = "语言包：" + p.name + (installed ? "（已安装）" : "");
            e.publisher = "microsoft/vscode";
            e.desc = installed ? "已下载并启用 · " + p.note : "按需下载 · 点击下载并启用语法高亮";
            e.detail = p.note + "\n\n下载地址：" + p.url
                    + (installed ? "\n\n状态：已安装（离线可用）" : "\n\n状态：未安装，点击后将询问是否下载（约 1–3 KB）");
            e.glyph = installed ? "OK" : "GET";
            e.color = installed ? 0xFF89D185 : 0xFF4FC1FF;
            e.packId = p.id;
            e.packInstalled = installed;
            extAll.add(e);
        }
        addExt("Dark+ 主题", "Microsoft", "VS Code 默认深色配色与语法高亮色板",
                "• 完整的 Dark+ 编辑器配色\n• C++ 引擎提供 17 类 token 着色\n• 深色标题栏、侧边栏、状态栏与面板\n• 支持字体大小调整", "D", 0xFF007ACC);
        addExt("C/C++ 语言支持", "内置语言服务", "语法高亮、大纲、补全与括号匹配",
                "• 关键字 / 类型 / 预处理指令高亮\n• 函数与类大纲（支持初始化列表分割）\n• 基于文档单词与关键字的补全\n• 代码片段：main / fori / cout / if / for / while\n• 括号匹配与括号诊断", "C++", 0xFF6495ED);
        addExt("Java 语言支持", "内置语言服务", "语法高亮、大纲、补全与代码片段",
                "• 类、方法、注解、字符串高亮\n• 大纲提取 class / interface / 方法\n• 代码片段：main / sout / fori / if\n• 自动缩进、括号匹配与诊断", "J", 0xFFCC7832);
        addExt("Python 语言支持", "内置语言服务", "缩进块折叠、语法高亮与代码片段",
                "• def / class / 控制流高亮\n• 按缩进的代码折叠\n• 代码片段：main / def / class\n• 行注释切换（#）", "Py", 0xFF3776AB);
        addExt("JavaScript / TypeScript", "内置语言服务", "现代 JS 语法高亮与代码片段",
                "• 关键字、模板字符串、正则、注释高亮\n• 代码片段：log / func / arrow / if / for\n• 括号匹配与诊断", "JS", 0xFFF1E05A);
        addExt("JSON", "内置语言服务", "键、值、数字、布尔值高亮与括号诊断", "• JSON 键 / 字符串 / 数字 / 常量高亮\n• 括号诊断（问题面板）\n• 括号块折叠", "{}", 0xFFCBCB41);
        addExt("HTML / CSS", "内置语言服务", "标签、属性、样式高亮", "• HTML 标签 / 属性 / 文本 / 注释高亮\n• CSS 选择器 / 属性 / 颜色值高亮\n• 括号块折叠", "<>", 0xFFE44D26);
        addExt("Markdown", "内置语言服务", "标题、列表、代码块高亮与标题折叠",
                "• 标题、粗体、斜体、链接、代码块高亮\n• 按标题层级折叠\n• 实时缩略图", "MD", 0xFF519ABA);
        addExt("Shell 脚本", "内置语言服务", "高亮、缩进折叠与终端集成",
                "• 变量、命令、字符串、注释高亮\n• 代码片段：if / for\n• 可在终端中直接运行 .sh 文件", "SH", 0xFF89E051);
        addExt("集成终端", "Microsoft", "真实执行 /system/bin/sh 命令",
                "• 支持 ls / pwd / cat / echo / date 等系统命令\n• cd 切换工作目录（限本地工作区）\n• 命令历史（↑ / ↓）与快捷命令\n• 执行结果写入输出通道", "SH", 0xFF1E9CF0);
        addExt("本地历史", "内置", "保存时自动记录旧版本，可随时恢复",
                "• 每次保存前自动快照上一版本\n• 每文件保留最近 20 份\n• 可在源代码管理与时间线中查看并恢复\n• 替代未接入的 Git 版本管理", "HIST", 0xFF75BEFF);
    }

    private void addExt(String name, String publisher, String desc, String detail, String glyph, int color) {
        ExtItem e = new ExtItem();
        e.name = name;
        e.publisher = publisher;
        e.desc = desc;
        e.detail = detail;
        e.glyph = glyph;
        e.color = color;
        extAll.add(e);
    }

    private void filterExtensions() {
        exts.clear();
        String q = searchInput.getText().toString().trim().toLowerCase(Locale.getDefault());
        for (ExtItem e : extAll) {
            if (q.isEmpty() || (e.name + " " + e.desc + " " + e.publisher).toLowerCase(Locale.getDefault()).contains(q)) {
                exts.add(e);
            }
        }
        extAdapter.notifyDataSetChanged();
        int installedCount = 0;
        for (ExtItem e : extAll) {
            if (!e.isPlugin && e.packId == null) installedCount++;
            if (e.isPlugin) installedCount++;
            if (e.packInstalled) installedCount++;
        }
        workspaceHeader.setText("用户插件 " + plugins.size() + "  ·  扩展 " + installedCount + "  ·  语言包 " + installedPacks.length);
        if (mode == MODE_EXTENSIONS) {
            if (exts.isEmpty()) {
                list.setVisibility(GONE);
                emptyView.setVisibility(VISIBLE);
                emptyView.setText("未找到扩展\n\n右上角 ＋ 新建插件，文件夹图标导入 ZIP 插件包");
            } else {
                list.setVisibility(VISIBLE);
                emptyView.setVisibility(GONE);
            }
        }
    }

    private void showExtensionDetail(final ExtItem e) {
        AlertDialog.Builder b = new AlertDialog.Builder(getContext())
                .setTitle(e.name)
                .setMessage("发布者：" + e.publisher
                        + "\n" + e.desc
                        + "\n\n" + e.detail
                        + (e.isPlugin || e.packId != null ? "" : "\n\n状态：已内置并启用（离线可用）"));
        if (e.isPlugin) {
            b.setPositiveButton(e.pluginInternal ? (e.pluginEnabled ? "停用" : "启用") : "运行", (d, w) -> {
                if (listener != null) listener.onRunPlugin(e.pluginPath);
            });
            b.setNeutralButton("编辑", (d, w) -> {
                if (listener != null) listener.onEditPlugin(e.pluginPath);
            });
            b.setNegativeButton("删除", (d, w) -> {
                if (listener != null) listener.onDeletePlugin(e.pluginPath);
            });
        } else if (e.packId != null && !e.packInstalled) {
            b.setPositiveButton("下载", (d, w) -> {
                if (listener != null) listener.onDownloadLanguagePack(e.packId);
            });
            b.setNegativeButton("关闭", null);
        } else {
            b.setPositiveButton("确定", null);
        }
        b.show();
    }

    private class ExtAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return exts.size();
        }

        @Override
        public Object getItem(int position) {
            return exts.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = getContext();
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(c);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setLayoutParams(new AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 52)));
                row.setPadding(Theme.dp(c, 10), Theme.dp(c, 6), Theme.dp(c, 10), Theme.dp(c, 6));
                TextView icon = new TextView(c);
                icon.setTag("icon");
                icon.setGravity(Gravity.CENTER);
                icon.setTextColor(0xFFFFFFFF);
                icon.setTypeface(Typeface.DEFAULT_BOLD);
                icon.setTextSize(12);
                row.addView(icon, new LinearLayout.LayoutParams(Theme.dp(c, 32), Theme.dp(c, 32)));
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(VERTICAL);
                TextView name = new TextView(c);
                name.setTag("name");
                name.setTextSize(12.5f);
                name.setTextColor(0xFFE7E7E7);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(name);
                TextView desc = new TextView(c);
                desc.setTag("desc");
                desc.setTextSize(10.5f);
                desc.setTextColor(0xFF9A9A9A);
                desc.setSingleLine(true);
                desc.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(desc);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                clp.leftMargin = Theme.dp(c, 10);
                row.addView(col, clp);
                TextView state = new TextView(c);
                state.setTag("state");
                state.setText("已安装");
                state.setTextColor(0xFF89D185);
                state.setTextSize(13);
                row.addView(state);
            }
            ExtItem e = exts.get(position);
            TextView icon = (TextView) row.findViewWithTag("icon");
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(e.color);
            bg.setCornerRadius(Theme.dpf(c, 5));
            icon.setBackground(bg);
            icon.setText(e.glyph);
            ((TextView) row.findViewWithTag("name")).setText(e.name);
            ((TextView) row.findViewWithTag("desc")).setText(e.desc);
            TextView state = (TextView) row.findViewWithTag("state");
            if (state != null) {
                if (e.isPlugin) {
                    state.setText("运行");
                    state.setTextColor(0xFF89D185);
                } else if (e.packId != null) {
                    state.setText(e.packInstalled ? "已安装" : "下载");
                    state.setTextColor(e.packInstalled ? 0xFF89D185 : 0xFF4FC1FF);
                } else {
                    state.setText("已安装");
                    state.setTextColor(0xFF89D185);
                }
            }
            return row;
        }
    }

    // ================================================================ 搜索

    private void updateSearchToggles() {
        toggleCase.setTextColor(caseSensitive ? 0xFFFFFFFF : 0xFF8A8A8A);
        toggleCase.setBackgroundColor(caseSensitive ? 0xFF0E639C : 0x00000000);
        toggleWord.setTextColor(wholeWord ? 0xFFFFFFFF : 0xFF8A8A8A);
        toggleWord.setBackgroundColor(wholeWord ? 0xFF0E639C : 0x00000000);
    }

    private void runSearch() {
        handler.removeCallbacks(searchRunnable);
        final String query = searchInput.getText().toString();
        final Fs curFs = fs;
        final int gen = ++searchGen;
        if (curFs == null || query.isEmpty()) {
            results.clear();
            searchAdapter.notifyDataSetChanged();
            searchSummary.setText("");
            if (mode == MODE_SEARCH) {
                list.setVisibility(GONE);
                emptyView.setVisibility(VISIBLE);
                emptyView.setText("输入关键词，在整个工作区中搜索\n\n支持大小写匹配 / 全词匹配");
            }
            return;
        }
        if (searchPending) return;
        searchPending = true;
        searchSummary.setText("搜索中…");
        final boolean cs = caseSensitive, ww = wholeWord;
        new Thread(() -> {
            final List<SearchResult> found = new ArrayList<>();
            int[] budget = new int[]{260};
            try {
                walk(curFs, curFs.rootId(), "", query, cs, ww, found, budget, 0);
            } catch (Exception ignored) {
            }
            handler.post(() -> {
                searchPending = false;
                if (gen != searchGen) {
                    runSearch();
                    return;
                }
                results.clear();
                results.addAll(found);
                searchAdapter.notifyDataSetChanged();
                searchSummary.setText(found.size() + (found.size() >= 200 ? "+ 个结果" : " 个结果"));
                if (mode == MODE_SEARCH) {
                    if (found.isEmpty()) {
                        list.setVisibility(GONE);
                        emptyView.setVisibility(VISIBLE);
                        emptyView.setText("未找到 “" + query + "”");
                    } else {
                        list.setVisibility(VISIBLE);
                        emptyView.setVisibility(GONE);
                    }
                }
            });
        }, "vscm-search").start();
    }

    private static boolean searchable(String name) {
        String n = name.toLowerCase();
        int dot = n.lastIndexOf('.');
        if (dot < 0) return false;
        String ext = n.substring(dot + 1);
        switch (ext) {
            case "png": case "jpg": case "jpeg": case "gif": case "webp": case "bmp": case "ico":
            case "zip": case "gz": case "tar": case "rar": case "7z": case "apk": case "jar": case "so":
            case "mp3": case "mp4": case "wav": case "ogg": case "pdf": case "class": case "o": case "a":
                return false;
            default:
                return true;
        }
    }

    private void walk(Fs curFs, String dirId, String rel, String query, boolean cs, boolean ww,
                      List<SearchResult> out, int[] budget, int depth) {
        if (depth > 6 || out.size() >= 200 || budget[0] <= 0) return;
        List<Entry> entries = curFs.list(dirId);
        for (Entry e : entries) {
            if (out.size() >= 200 || budget[0] <= 0) return;
            String r = rel.isEmpty() ? e.name : rel + "/" + e.name;
            if (e.dir) {
                walk(curFs, e.id, r, query, cs, ww, out, budget, depth + 1);
            } else {
                if (!searchable(e.name) || e.size > 700 * 1024) continue;
                budget[0]--;
                String content = curFs.read(e.id);
                if (content == null || content.length() > 700 * 1024) continue;
                int[] pos = NativeCore.search(content, query, cs, ww);
                int n = Math.min(pos.length / 2, 60);
                for (int i = 0; i < n && out.size() < 200; i++) {
                    int s = pos[i * 2], l = pos[i * 2 + 1];
                    SearchResult sr = new SearchResult();
                    sr.e = e;
                    sr.rel = r;
                    sr.line = countLines(content, s);
                    int ls = content.lastIndexOf('\n', s) + 1;
                    int le = content.indexOf('\n', s);
                    if (le < 0) le = content.length();
                    String line = content.substring(ls, le).replace("\t", "  ").trim();
                    if (line.length() > 90) {
                        int relCol = s - ls;
                        int start = Math.max(0, relCol - 35);
                        int end = Math.min(line.length(), start + 90);
                        line = (start > 0 ? "…" : "") + line.substring(start, end) + (end < line.length() ? "…" : "");
                    }
                    sr.col = s - ls;
                    sr.preview = line;
                    out.add(sr);
                }
            }
        }
    }

    private static int countLines(String s, int pos) {
        int line = 0;
        for (int i = 0; i < pos && i < s.length(); i++) {
            if (s.charAt(i) == '\n') line++;
        }
        return line;
    }

    private class SearchAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return results.size();
        }

        @Override
        public Object getItem(int position) {
            return results.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = getContext();
            LinearLayout box;
            if (convertView instanceof LinearLayout) {
                box = (LinearLayout) convertView;
            } else {
                box = new LinearLayout(c);
                box.setOrientation(VERTICAL);
                box.setPadding(Theme.dp(c, 12), Theme.dp(c, 6), Theme.dp(c, 8), Theme.dp(c, 6));
                TextView file = new TextView(c);
                file.setTag("file");
                file.setTextSize(12);
                file.setSingleLine(true);
                file.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                file.setTextColor(0xFFE7E7E7);
                box.addView(file);
                TextView preview = new TextView(c);
                preview.setTag("preview");
                preview.setTextSize(11);
                preview.setTypeface(Typeface.MONOSPACE);
                preview.setSingleLine(true);
                preview.setEllipsize(TextUtils.TruncateAt.END);
                preview.setTextColor(0xFF9A9A9A);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                plp.topMargin = Theme.dp(c, 2);
                box.addView(preview, plp);
            }
            SearchResult r = results.get(position);
            ((TextView) box.findViewWithTag("file")).setText(r.rel + ":" + (r.line + 1));
            ((TextView) box.findViewWithTag("preview")).setText(r.preview);
            return box;
        }
    }

    // ================================================================ 大纲列表

    private class OutlineAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return outline.size();
        }

        @Override
        public Object getItem(int position) {
            return outline.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Context c = getContext();
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(c);
                row.setOrientation(HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Theme.dp(c, 14), 0, Theme.dp(c, 10), 0);
                row.setLayoutParams(new AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(c, 28)));
                TextView glyph = new TextView(c);
                glyph.setTag("glyph");
                glyph.setTypeface(Typeface.MONOSPACE);
                glyph.setTextSize(13);
                glyph.setGravity(Gravity.CENTER);
                row.addView(glyph, new LinearLayout.LayoutParams(Theme.dp(c, 20), LayoutParams.WRAP_CONTENT));
                TextView name = new TextView(c);
                name.setTag("name");
                name.setTextSize(12);
                name.setTextColor(0xFFCCCCCC);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
                nlp.leftMargin = Theme.dp(c, 4);
                row.addView(name, nlp);
                TextView line = new TextView(c);
                line.setTag("line");
                line.setTextSize(10);
                line.setTextColor(Theme.FG_DIM);
                line.setTypeface(Typeface.MONOSPACE);
                row.addView(line);
            }
            OutlineItem it = outline.get(position);
            TextView glyph = (TextView) row.findViewWithTag("glyph");
            TextView name = (TextView) row.findViewWithTag("name");
            TextView line = (TextView) row.findViewWithTag("line");
            String g;
            int color;
            switch (it.kind) {
                case "class":
                    g = "C";
                    color = 0xFF4EC9B0;
                    break;
                case "method":
                case "function":
                    g = "F";
                    color = 0xFFDCDCAA;
                    break;
                case "macro":
                    g = "#";
                    color = 0xFFC586C0;
                    break;
                default:
                    g = "V";
                    color = 0xFF9CDCFE;
            }
            glyph.setText(g);
            glyph.setTextColor(color);
            name.setText(it.name);
            line.setText(":" + (it.line + 1));
            return row;
        }
    }
}
