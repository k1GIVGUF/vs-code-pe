package com.vscodemobile.ai;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * AI 工具使用的工作区文件系统：路径限制在根目录内，提供读取 / 写入 / 替换 / 搜索与 diff / 撤销。
 * 所有修改都会记录旧内容，支持单步撤销与整轮还原。
 */
public final class AiWorkspace {

    private static final long MAX_READ_BYTES = 2L * 1024 * 1024;
    private static final long MAX_WRITE_CHARS = 1200_000;
    private static final Set<String> SKIP_DIRS = new HashSet<>(Arrays.asList(
            ".git", ".gradle", ".idea", "build", "node_modules", "__pycache__", ".cache", "dist", ".vscode-pe"));

    public static final class FileItem {
        public String path;
        public boolean dir;
        public long size;
    }

    public static final class Change {
        public String id;
        public String tool;
        public String path;
        public String before;
        public String after;
        public boolean existedBefore;
        public long time;
        public int added;
        public int removed;
    }

    public static final class DiffRow {
        public char type; // ' ', '+', '-', '@'
        public int oldNo;
        public int newNo;
        public String text;
    }

    private final File root;
    private final List<Change> changes = new ArrayList<>();
    private int changeSeq = 0;

    public AiWorkspace(File root) {
        try {
            this.root = root.getCanonicalFile();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        if (!this.root.exists()) this.root.mkdirs();
    }

    public File root() {
        return root;
    }

    public String rootPath() {
        return root.getAbsolutePath();
    }

    public List<Change> changes() {
        return new ArrayList<>(changes);
    }

    public Change changeById(String id) {
        for (Change c : changes) if (c.id.equals(id)) return c;
        return null;
    }

    public File resolve(String rel) throws IOException {
        String p = rel == null ? "" : rel.trim();
        if (p.isEmpty() || ".".equals(p) || "./".equals(p)) return root;
        p = p.replace('\\', '/');
        File target;
        if (p.startsWith("/")) {
            String rootAbs = root.getAbsolutePath();
            if (p.equals(rootAbs)) return root;
            if (p.startsWith(rootAbs + "/")) {
                target = new File(p);
            } else {
                throw new IOException("路径超出工作区根目录：" + rel + "（仅允许相对路径或工作区内路径）");
            }
        } else {
            while (p.startsWith("./")) p = p.substring(2);
            target = new File(root, p);
        }
        File canon = target.getCanonicalFile();
        String rootAbs = root.getAbsolutePath();
        String prefix = rootAbs.endsWith(File.separator) ? rootAbs : rootAbs + File.separator;
        String ca = canon.getAbsolutePath();
        if (!ca.equals(rootAbs) && !ca.startsWith(prefix)) {
            throw new IOException("路径超出工作区根目录：" + rel);
        }
        return canon;
    }

    public String relative(File f) {
        String r = root.getAbsolutePath();
        String p = f.getAbsolutePath();
        if (p.equals(r)) return ".";
        if (p.startsWith(r + File.separator)) return p.substring(r.length() + 1).replace(File.separatorChar, '/');
        return p;
    }

    // ================================================================ 列表 / 读取 / 搜索

    public List<FileItem> listFiles(int max) {
        List<FileItem> out = new ArrayList<>();
        walk(root, "", 0, out, Math.max(10, max));
        return out;
    }

    public String listFilesText(String relPath) throws IOException {
        File dir = resolve(relPath);
        if (!dir.isDirectory()) throw new IOException("不是目录：" + relPath);
        List<FileItem> items = new ArrayList<>();
        walk(dir, relative(dir).equals(".") ? "" : relative(dir) + "/", 0, items, 400);
        if (items.isEmpty()) return "（空目录）";
        StringBuilder sb = new StringBuilder();
        int files = 0, dirs = 0;
        for (FileItem it : items) {
            if (it.dir) {
                dirs++;
                sb.append("[目录] ").append(it.path).append("\n");
            } else {
                files++;
                sb.append(it.path).append("  (").append(it.size).append(" B)\n");
            }
        }
        sb.append("\n共 ").append(dirs).append(" 个目录，").append(files).append(" 个文件");
        return sb.toString();
    }

    private void walk(File dir, String prefix, int depth, List<FileItem> out, int max) {
        if (out.size() >= max || depth > 5) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });
        for (File f : files) {
            if (out.size() >= max) return;
            String name = f.getName();
            if (name.startsWith(".") && !name.equals(".well-known")) continue;
            if (f.isDirectory() && SKIP_DIRS.contains(name)) continue;
            String rel = prefix.isEmpty() ? name : prefix + name;
            FileItem it = new FileItem();
            it.path = rel;
            it.dir = f.isDirectory();
            it.size = f.isDirectory() ? 0 : f.length();
            out.add(it);
            if (f.isDirectory()) walk(f, rel + "/", depth + 1, out, max);
        }
    }

    public String readText(String relPath) throws IOException {
        File f = resolve(relPath);
        if (!f.exists()) throw new IOException("文件不存在：" + relPath + "（先用 list_files 确认路径）");
        if (f.isDirectory()) throw new IOException("这是目录，不是文件：" + relPath);
        long len = f.length();
        if (len > MAX_READ_BYTES) return "（文件过大 " + len + " 字节，超过 2MB 限制，未读取）";
        byte[] data = readAll(f);
        return decodeText(data, 32000);
    }

    public String readTextRange(String relPath, int startLine, int endLine) throws IOException {
        String full = readText(relPath);
        if (startLine <= 0 && endLine <= 0) return full;
        String[] lines = full.split("\n", -1);
        int s = Math.max(1, startLine <= 0 ? 1 : startLine);
        int e = endLine <= 0 ? lines.length : Math.min(lines.length, endLine);
        if (s > e) throw new IOException("行号范围无效");
        StringBuilder sb = new StringBuilder();
        for (int i = s; i <= e; i++) {
            sb.append(i).append(" | ").append(lines[i - 1]).append('\n');
        }
        return sb.toString();
    }

    private static String decodeText(byte[] data, int maxChars) throws IOException {
        int scan = Math.min(data.length, 8192);
        for (int i = 0; i < scan; i++) {
            if (data[i] == 0) throw new IOException("这是二进制文件，无法按文本读取");
        }
        String s = new String(data, StandardCharsets.UTF_8);
        if (s.length() > maxChars) {
            return s.substring(0, maxChars) + "\n…（已截断，共 " + s.length() + " 字符，可用 start_line / end_line 分段读取）";
        }
        return s;
    }

    public String searchText(String query, String relPath, int maxHits) throws IOException {
        if (query == null || query.trim().isEmpty()) throw new IOException("搜索关键词不能为空");
        String q = query.toLowerCase(Locale.US);
        File start = resolve(relPath == null || relPath.trim().isEmpty() ? "." : relPath);
        List<File> files = new ArrayList<>();
        if (start.isFile()) files.add(start);
        else collectSearchFiles(start, 0, files);
        StringBuilder sb = new StringBuilder();
        int hits = 0;
        for (File f : files) {
            if (hits >= maxHits) break;
            if (f.length() > 600_000) continue;
            try {
                String text = decodeText(readAll(f), 500_000);
                String[] lines = text.split("\n", -1);
                String rel = relative(f);
                for (int i = 0; i < lines.length && hits < maxHits; i++) {
                    if (lines[i].toLowerCase(Locale.US).contains(q)) {
                        hits++;
                        String l = lines[i].trim();
                        if (l.length() > 240) l = l.substring(0, 240) + "…";
                        sb.append(rel).append(':').append(i + 1).append(": ").append(l).append('\n');
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (hits == 0) return "未找到包含“" + query + "”的内容";
        if (hits >= maxHits) sb.append("…（仅显示前 ").append(maxHits).append(" 条结果）");
        return sb.toString();
    }

    private void collectSearchFiles(File dir, int depth, List<File> out) {
        if (depth > 5 || out.size() > 800) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (out.size() > 800) return;
            String name = f.getName();
            if (f.isDirectory()) {
                if (name.startsWith(".") || SKIP_DIRS.contains(name)) continue;
                collectSearchFiles(f, depth + 1, out);
            } else {
                if (name.startsWith(".") && !name.startsWith(".env")) continue;
                out.add(f);
            }
        }
    }

    // ================================================================ 修改与撤销

    public Change writeText(String relPath, String content, String tool) throws IOException {
        if (content == null) content = "";
        if (content.length() > MAX_WRITE_CHARS) throw new IOException("写入内容过大（超过 1.2M 字符）");
        File f = resolve(relPath);
        if (f.isDirectory()) throw new IOException("目标路径是目录：" + relPath);
        String rel = relative(f);
        boolean existed = f.exists();
        String before = "";
        if (existed) {
            if (f.length() > MAX_READ_BYTES) throw new IOException("目标文件过大，拒绝覆盖：" + rel);
            byte[] oldData = readAll(f);
            for (int i = 0; i < Math.min(oldData.length, 8192); i++) {
                if (oldData[i] == 0) throw new IOException("目标文件是二进制，拒绝覆盖：" + rel);
            }
            before = new String(oldData, StandardCharsets.UTF_8);
        }
        File parent = f.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("无法创建目录：" + parent);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        Change c = new Change();
        c.id = "c" + (++changeSeq);
        c.tool = tool == null ? "write_file" : tool;
        c.path = rel;
        c.before = before;
        c.after = content;
        c.existedBefore = existed;
        c.time = System.currentTimeMillis();
        int[] st = countStat(before, content);
        c.added = st[0];
        c.removed = st[1];
        changes.add(c);
        return c;
    }

    public Change replaceInFile(String relPath, String oldStr, String newStr, boolean replaceAll, String tool) throws IOException {
        if (oldStr == null || oldStr.isEmpty()) throw new IOException("old_string 不能为空；整文件重写请用 write_file");
        if (newStr == null) newStr = "";
        File f = resolve(relPath);
        if (!f.exists()) throw new IOException("文件不存在：" + relPath);
        if (f.length() > MAX_READ_BYTES) throw new IOException("文件过大，无法替换：" + relPath);
        String before = new String(readAll(f), StandardCharsets.UTF_8);
        int first = before.indexOf(oldStr);
        if (first < 0) {
            throw new IOException("未在 " + relPath + " 中找到 old_string。请先 read_file 确认原文（注意空格、缩进、换行与大小写）。");
        }
        String after;
        if (replaceAll) {
            after = before.replace(oldStr, newStr);
        } else {
            int count = 0, idx = 0;
            while ((idx = before.indexOf(oldStr, idx)) >= 0) {
                count++;
                idx += oldStr.length();
            }
            if (count > 1) {
                throw new IOException("old_string 在文件中出现 " + count + " 次，请提供更长上下文使其唯一，或设置 replace_all=true。");
            }
            after = before.substring(0, first) + newStr + before.substring(first + oldStr.length());
        }
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(after.getBytes(StandardCharsets.UTF_8));
        }
        Change c = new Change();
        c.id = "c" + (++changeSeq);
        c.tool = tool == null ? "replace_in_file" : tool;
        c.path = relative(f);
        c.before = before;
        c.after = after;
        c.existedBefore = true;
        c.time = System.currentTimeMillis();
        int[] st = countStat(before, after);
        c.added = st[0];
        c.removed = st[1];
        changes.add(c);
        return c;
    }

    public Change undoLast() throws IOException {
        if (changes.isEmpty()) return null;
        Change c = changes.remove(changes.size() - 1);
        restore(c);
        return c;
    }

    public int revertAll() throws IOException {
        int n = 0;
        for (int i = changes.size() - 1; i >= 0; i--) {
            Change c = changes.get(i);
            try {
                restore(c);
                n++;
            } catch (Exception ignored) {
            }
        }
        changes.clear();
        return n;
    }

    private void restore(Change c) throws IOException {
        File f = resolve(c.path);
        if (!c.existedBefore) {
            if (f.exists()) f.delete();
            removeEmptyParents(f.getParentFile());
        } else {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write((c.before == null ? "" : c.before).getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private void removeEmptyParents(File dir) {
        try {
            while (dir != null && !dir.equals(root)) {
                File[] kids = dir.listFiles();
                if (kids != null && kids.length == 0) {
                    if (!dir.delete()) break;
                    dir = dir.getParentFile();
                } else {
                    break;
                }
            }
        } catch (Exception ignored) {
        }
    }

    // ================================================================ Diff

    public static List<DiffRow> buildDiff(String before, String after, int context) {
        String[] a = splitLines(before);
        String[] b = splitLines(after);
        List<DiffRow> ops = new ArrayList<>();
        if ((long) a.length * (long) b.length <= 600_000L) {
            int n = a.length, m = b.length;
            int[][] dp = new int[n + 1][m + 1];
            for (int i = n - 1; i >= 0; i--) {
                for (int j = m - 1; j >= 0; j--) {
                    if (a[i].equals(b[j])) dp[i][j] = dp[i + 1][j + 1] + 1;
                    else dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
            int i = 0, j = 0;
            while (i < n && j < m) {
                if (a[i].equals(b[j])) {
                    ops.add(row(' ', i + 1, j + 1, a[i]));
                    i++;
                    j++;
                } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                    ops.add(row('-', i + 1, -1, a[i]));
                    i++;
                } else {
                    ops.add(row('+', -1, j + 1, b[j]));
                    j++;
                }
            }
            while (i < n) ops.add(row('-', ++i, -1, a[i - 1]));
            while (j < m) ops.add(row('+', -1, ++j, b[j - 1]));
        } else {
            // 大文件：公共前缀/后缀 + 中间全部替换
            int pre = 0;
            while (pre < a.length && pre < b.length && a[pre].equals(b[pre])) pre++;
            int suf = 0;
            while (suf < a.length - pre && suf < b.length - pre && a[a.length - 1 - suf].equals(b[b.length - 1 - suf])) suf++;
            for (int i = 0; i < pre; i++) ops.add(row(' ', i + 1, i + 1, a[i]));
            for (int i = pre; i < a.length - suf; i++) ops.add(row('-', i + 1, -1, a[i]));
            for (int j = pre; j < b.length - suf; j++) ops.add(row('+', -1, j + 1, b[j]));
            for (int k = 0; k < suf; k++) {
                int ai = a.length - suf + k, bi = b.length - suf + k;
                ops.add(row(' ', ai + 1, bi + 1, a[ai]));
            }
        }
        int ctx = Math.max(0, context);
        boolean[] keep = new boolean[ops.size()];
        for (int i = 0; i < ops.size(); i++) {
            if (ops.get(i).type != ' ') {
                int from = Math.max(0, i - ctx), to = Math.min(ops.size() - 1, i + ctx);
                for (int k = from; k <= to; k++) keep[k] = true;
            }
        }
        List<DiffRow> out = new ArrayList<>();
        int i = 0;
        while (i < ops.size()) {
            if (!keep[i]) {
                i++;
                continue;
            }
            int start = i;
            while (i < ops.size() && keep[i]) i++;
            int end = i - 1;
            int oldStart = -1, oldCount = 0, newStart = -1, newCount = 0;
            for (int k = start; k <= end; k++) {
                DiffRow r = ops.get(k);
                if (r.type == ' ' || r.type == '-') {
                    if (oldStart < 0) oldStart = r.oldNo;
                    oldCount++;
                }
                if (r.type == ' ' || r.type == '+') {
                    if (newStart < 0) newStart = r.newNo;
                    newCount++;
                }
            }
            DiffRow h = new DiffRow();
            h.type = '@';
            h.text = "@@ -" + Math.max(1, oldStart) + "," + oldCount + " +" + Math.max(1, newStart) + "," + newCount + " @@";
            out.add(h);
            for (int k = start; k <= end; k++) out.add(ops.get(k));
        }
        return out;
    }

    private static DiffRow row(char type, int oldNo, int newNo, String text) {
        DiffRow r = new DiffRow();
        r.type = type;
        r.oldNo = oldNo;
        r.newNo = newNo;
        r.text = text;
        return r;
    }

    private static String[] splitLines(String s) {
        if (s == null) s = "";
        if (s.isEmpty()) return new String[0];
        String[] parts = s.split("\n", -1);
        if (parts.length > 0 && parts[parts.length - 1].isEmpty()) {
            parts = Arrays.copyOf(parts, parts.length - 1);
        }
        return parts;
    }

    private static int[] countStat(String before, String after) {
        List<DiffRow> rows = buildDiff(before, after, 0);
        int add = 0, del = 0;
        for (DiffRow r : rows) {
            if (r.type == '+') add++;
            else if (r.type == '-') del++;
        }
        return new int[]{add, del};
    }

    public static String diffToText(Change c, int maxLines) {
        if (c == null) return "";
        List<DiffRow> rows = buildDiff(c.before, c.after, 2);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (DiffRow r : rows) {
            if (n >= maxLines) {
                sb.append("…（共 ").append(rows.size()).append(" 行 diff，点击查看完整内容）\n");
                break;
            }
            if (r.type == '@') sb.append(r.text).append('\n');
            else sb.append(r.type).append(' ').append(r.text).append('\n');
            n++;
        }
        return sb.toString();
    }

    public static String timeLabel(long t) {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(t));
    }

    // ================================================================ 工具定义与执行

    public static org.json.JSONArray toolDefinitions() {
        org.json.JSONArray tools = new org.json.JSONArray();
        try {
            tools.put(fn("list_files", "列出工作区文件与目录（相对路径）。新建或修改前先用它了解项目结构。",
                    props("path", "string", "可选，相对目录路径，默认 ."), new String[]{}));
            tools.put(fn("read_file", "读取工作区内的文本文件。大文件可用 start_line / end_line 分段读取。",
                    props("path", "string", "相对路径",
                            "start_line", "integer", "可选起始行，1 开始",
                            "end_line", "integer", "可选结束行"),
                    new String[]{"path"}));
            tools.put(fn("search_code", "在工作区文本文件中搜索关键词（不区分大小写），返回 文件:行号: 内容。",
                    props("query", "string", "搜索词",
                            "path", "string", "可选，限定目录或文件，默认 ."),
                    new String[]{"query"}));
            tools.put(fn("write_file", "新建或用完整内容覆盖一个文本文件。修改已有文件优先用 replace_in_file；新文件或整文件重写用本工具。",
                    props("path", "string", "相对路径",
                            "content", "string", "完整的新文件内容"),
                    new String[]{"path", "content"}));
            tools.put(fn("replace_in_file", "在已有文件中把 old_string 精确替换为 new_string。old_string 必须与原文完全一致并在文件中唯一。",
                    props("path", "string", "相对路径",
                            "old_string", "string", "要替换的原文（含空白与换行）",
                            "new_string", "string", "替换后的文本",
                            "replace_all", "boolean", "可选，是否替换所有匹配，默认 false"),
                    new String[]{"path", "old_string", "new_string"}));
        } catch (Exception ignored) {
        }
        return tools;
    }

    private static org.json.JSONObject props(String... triples) {
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            for (int i = 0; i + 2 < triples.length; i += 3) {
                org.json.JSONObject p = new org.json.JSONObject();
                p.put("type", triples[i + 1]);
                p.put("description", triples[i + 2]);
                o.put(triples[i], p);
            }
        } catch (Exception ignored) {
        }
        return o;
    }

    private static org.json.JSONObject fn(String name, String desc, org.json.JSONObject props, String[] required) {
        try {
            org.json.JSONObject schema = new org.json.JSONObject();
            schema.put("type", "object");
            schema.put("properties", props);
            if (required != null && required.length > 0) {
                org.json.JSONArray req = new org.json.JSONArray();
                for (String r : required) req.put(r);
                schema.put("required", req);
            }
            org.json.JSONObject f = new org.json.JSONObject();
            f.put("name", name);
            f.put("description", desc);
            f.put("parameters", schema);
            org.json.JSONObject t = new org.json.JSONObject();
            t.put("type", "function");
            t.put("function", f);
            return t;
        } catch (Exception e) {
            return new org.json.JSONObject();
        }
    }

    /** 执行单个工具调用；返回给模型的文本结果。changesOut 用于回传本次修改记录。 */
    public String executeTool(String toolName, String argsJson, List<Change> changesOut) {
        try {
            org.json.JSONObject a = new org.json.JSONObject(argsJson == null || argsJson.trim().isEmpty() ? "{}" : argsJson);
            switch (toolName == null ? "" : toolName) {
                case "list_files": {
                    String p = a.optString("path", ".");
                    return listFilesText(p);
                }
                case "read_file": {
                    String p = a.optString("path", "");
                    if (p.isEmpty()) return "错误：缺少 path 参数";
                    int sl = a.optInt("start_line", 0);
                    int el = a.optInt("end_line", 0);
                    if (sl > 0 || el > 0) return readTextRange(p, sl, el);
                    return readText(p);
                }
                case "search_code": {
                    String q = a.optString("query", "");
                    String p = a.optString("path", ".");
                    return searchText(q, p, 80);
                }
                case "write_file": {
                    String p = a.optString("path", "");
                    if (p.isEmpty()) return "错误：缺少 path 参数";
                    String content = a.optString("content", "");
                    Change c = writeText(p, content, "write_file");
                    if (changesOut != null) changesOut.add(c);
                    return "已写入 " + c.path + "（" + c.after.length() + " 字符，+" + c.added + " -" + c.removed + "），改动已实时显示在界面，用户可撤销。";
                }
                case "replace_in_file": {
                    String p = a.optString("path", "");
                    if (p.isEmpty()) return "错误：缺少 path 参数";
                    String oldS = a.optString("old_string", "");
                    String newS = a.optString("new_string", "");
                    boolean all = a.optBoolean("replace_all", false);
                    Change c = replaceInFile(p, oldS, newS, all, "replace_in_file");
                    if (changesOut != null) changesOut.add(c);
                    return "已替换 " + c.path + "（+" + c.added + " -" + c.removed + "），改动已实时显示在界面，用户可撤销。";
                }
                default:
                    return "错误：未知工具 " + toolName + "，可用工具：list_files / read_file / search_code / write_file / replace_in_file";
            }
        } catch (Exception e) {
            return "错误：" + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private static byte[] readAll(File f) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
