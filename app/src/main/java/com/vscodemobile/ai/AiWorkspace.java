/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.json.JSONArray
 *  org.json.JSONObject
 */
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
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AiWorkspace {
    private static final long MAX_READ_BYTES = 0x200000L;
    private static final long MAX_WRITE_CHARS = 1200000L;
    private static final Set<String> SKIP_DIRS = new HashSet<String>(Arrays.asList(".git", ".gradle", ".idea", "build", "node_modules", "__pycache__", ".cache", "dist", ".vscode-pe"));
    private final File root;
    private final List<Change> changes = new ArrayList<Change>();
    private int changeSeq = 0;

    public AiWorkspace(File root) {
        try {
            this.root = root.getCanonicalFile();
        }
        catch (Exception e) {
            throw new RuntimeException(e);
        }
        if (!this.root.exists()) {
            this.root.mkdirs();
        }
    }

    public File root() {
        return this.root;
    }

    public String rootPath() {
        return this.root.getAbsolutePath();
    }

    public List<Change> changes() {
        return new ArrayList<Change>(this.changes);
    }

    public Change changeById(String id) {
        for (Change c : this.changes) {
            if (!c.id.equals(id)) continue;
            return c;
        }
        return null;
    }

    /*
     * Enabled force condition propagation
     * Lifted jumps to return sites
     */
    public File resolve(String rel) throws IOException {
        File target;
        String p;
        String string = p = rel == null ? "" : rel.trim();
        if (p.isEmpty() || ".".equals(p) || "./".equals(p)) {
            return this.root;
        }
        if ((p = p.replace('\\', '/')).startsWith("/")) {
            String rootAbs = this.root.getAbsolutePath();
            if (p.equals(rootAbs)) {
                return this.root;
            }
            if (!p.startsWith(rootAbs + "/")) throw new IOException("\u8def\u5f84\u8d85\u51fa\u5de5\u4f5c\u533a\u6839\u76ee\u5f55\uff1a" + rel + "\uff08\u4ec5\u5141\u8bb8\u76f8\u5bf9\u8def\u5f84\u6216\u5de5\u4f5c\u533a\u5185\u8def\u5f84\uff09");
            target = new File(p);
        } else {
            while (p.startsWith("./")) {
                p = p.substring(2);
            }
            target = new File(this.root, p);
        }
        File canon = target.getCanonicalFile();
        String rootAbs = this.root.getAbsolutePath();
        String prefix = rootAbs.endsWith(File.separator) ? rootAbs : rootAbs + File.separator;
        String ca = canon.getAbsolutePath();
        if (ca.equals(rootAbs) || ca.startsWith(prefix)) return canon;
        throw new IOException("\u8def\u5f84\u8d85\u51fa\u5de5\u4f5c\u533a\u6839\u76ee\u5f55\uff1a" + rel);
    }

    public String relative(File f) {
        String r = this.root.getAbsolutePath();
        String p = f.getAbsolutePath();
        if (p.equals(r)) {
            return ".";
        }
        if (p.startsWith(r + File.separator)) {
            return p.substring(r.length() + 1).replace(File.separatorChar, '/');
        }
        return p;
    }

    public List<FileItem> listFiles(int max) {
        ArrayList<FileItem> out = new ArrayList<FileItem>();
        this.walk(this.root, "", 0, out, Math.max(10, max));
        return out;
    }

    public String listFilesText(String relPath) throws IOException {
        File dir = this.resolve(relPath);
        if (!dir.isDirectory()) {
            throw new IOException("\u4e0d\u662f\u76ee\u5f55\uff1a" + relPath);
        }
        ArrayList<FileItem> items = new ArrayList<FileItem>();
        this.walk(dir, this.relative(dir).equals(".") ? "" : this.relative(dir) + "/", 0, items, 400);
        if (items.isEmpty()) {
            return "\uff08\u7a7a\u76ee\u5f55\uff09";
        }
        StringBuilder sb = new StringBuilder();
        int files = 0;
        int dirs = 0;
        for (FileItem it : items) {
            if (it.dir) {
                ++dirs;
                sb.append("[\u76ee\u5f55] ").append(it.path).append("\n");
                continue;
            }
            ++files;
            sb.append(it.path).append("  (").append(it.size).append(" B)\n");
        }
        sb.append("\n\u5171 ").append(dirs).append(" \u4e2a\u76ee\u5f55\uff0c").append(files).append(" \u4e2a\u6587\u4ef6");
        return sb.toString();
    }

    private void walk(File dir, String prefix, int depth, List<FileItem> out, int max) {
        if (out.size() >= max || depth > 5) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        Arrays.sort(files, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? -1 : 1;
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });
        for (File f : files) {
            if (out.size() >= max) {
                return;
            }
            String name = f.getName();
            if (name.startsWith(".") && !name.equals(".well-known") || f.isDirectory() && SKIP_DIRS.contains(name)) continue;
            String rel = prefix.isEmpty() ? name : prefix + name;
            FileItem it = new FileItem();
            it.path = rel;
            it.dir = f.isDirectory();
            it.size = f.isDirectory() ? 0L : f.length();
            out.add(it);
            if (!f.isDirectory()) continue;
            this.walk(f, rel + "/", depth + 1, out, max);
        }
    }

    public String readText(String relPath) throws IOException {
        File f = this.resolve(relPath);
        if (!f.exists()) {
            throw new IOException("\u6587\u4ef6\u4e0d\u5b58\u5728\uff1a" + relPath + "\uff08\u5148\u7528 list_files \u786e\u8ba4\u8def\u5f84\uff09");
        }
        if (f.isDirectory()) {
            throw new IOException("\u8fd9\u662f\u76ee\u5f55\uff0c\u4e0d\u662f\u6587\u4ef6\uff1a" + relPath);
        }
        long len = f.length();
        if (len > 0x200000L) {
            return "\uff08\u6587\u4ef6\u8fc7\u5927 " + len + " \u5b57\u8282\uff0c\u8d85\u8fc7 2MB \u9650\u5236\uff0c\u672a\u8bfb\u53d6\uff09";
        }
        byte[] data = AiWorkspace.readAll(f);
        return AiWorkspace.decodeText(data, 32000);
    }

    public String readTextRange(String relPath, int startLine, int endLine) throws IOException {
        int e;
        String full = this.readText(relPath);
        if (startLine <= 0 && endLine <= 0) {
            return full;
        }
        String[] lines = full.split("\n", -1);
        int s = Math.max(1, startLine <= 0 ? 1 : startLine);
        int n = e = endLine <= 0 ? lines.length : Math.min(lines.length, endLine);
        if (s > e) {
            throw new IOException("\u884c\u53f7\u8303\u56f4\u65e0\u6548");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = s; i <= e; ++i) {
            sb.append(i).append(" | ").append(lines[i - 1]).append('\n');
        }
        return sb.toString();
    }

    private static String decodeText(byte[] data, int maxChars) throws IOException {
        int scan = Math.min(data.length, 8192);
        for (int i = 0; i < scan; ++i) {
            if (data[i] != 0) continue;
            throw new IOException("\u8fd9\u662f\u4e8c\u8fdb\u5236\u6587\u4ef6\uff0c\u65e0\u6cd5\u6309\u6587\u672c\u8bfb\u53d6");
        }
        String s = new String(data, StandardCharsets.UTF_8);
        if (s.length() > maxChars) {
            return s.substring(0, maxChars) + "\n\u2026\uff08\u5df2\u622a\u65ad\uff0c\u5171 " + s.length() + " \u5b57\u7b26\uff0c\u53ef\u7528 start_line / end_line \u5206\u6bb5\u8bfb\u53d6\uff09";
        }
        return s;
    }

    public String searchText(String query, String relPath, int maxHits) throws IOException {
        if (query == null || query.trim().isEmpty()) {
            throw new IOException("\u641c\u7d22\u5173\u952e\u8bcd\u4e0d\u80fd\u4e3a\u7a7a");
        }
        String q = query.toLowerCase(Locale.US);
        File start = this.resolve(relPath == null || relPath.trim().isEmpty() ? "." : relPath);
        ArrayList<File> files = new ArrayList<File>();
        if (start.isFile()) {
            files.add(start);
        } else {
            this.collectSearchFiles(start, 0, files);
        }
        StringBuilder sb = new StringBuilder();
        int hits = 0;
        for (File f : files) {
            if (hits >= maxHits) break;
            if (f.length() > 600000L) continue;
            try {
                String text = AiWorkspace.decodeText(AiWorkspace.readAll(f), 500000);
                String[] lines = text.split("\n", -1);
                String rel = this.relative(f);
                for (int i = 0; i < lines.length && hits < maxHits; ++i) {
                    if (!lines[i].toLowerCase(Locale.US).contains(q)) continue;
                    ++hits;
                    String l = lines[i].trim();
                    if (l.length() > 240) {
                        l = l.substring(0, 240) + "\u2026";
                    }
                    sb.append(rel).append(':').append(i + 1).append(": ").append(l).append('\n');
                }
            }
            catch (Exception exception) {
            }
        }
        if (hits == 0) {
            return "\u672a\u627e\u5230\u5305\u542b\u201c" + query + "\u201d\u7684\u5185\u5bb9";
        }
        if (hits >= maxHits) {
            sb.append("\u2026\uff08\u4ec5\u663e\u793a\u524d ").append(maxHits).append(" \u6761\u7ed3\u679c\uff09");
        }
        return sb.toString();
    }

    private void collectSearchFiles(File dir, int depth, List<File> out) {
        if (depth > 5 || out.size() > 800) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (out.size() > 800) {
                return;
            }
            String name = f.getName();
            if (f.isDirectory()) {
                if (name.startsWith(".") || SKIP_DIRS.contains(name)) continue;
                this.collectSearchFiles(f, depth + 1, out);
                continue;
            }
            if (name.startsWith(".") && !name.startsWith(".env")) continue;
            out.add(f);
        }
    }

    public Change writeText(String relPath, String content, String tool) throws IOException {
        File parent;
        if (content == null) {
            content = "";
        }
        if ((long)content.length() > 1200000L) {
            throw new IOException("\u5199\u5165\u5185\u5bb9\u8fc7\u5927\uff08\u8d85\u8fc7 1.2M \u5b57\u7b26\uff09");
        }
        File f = this.resolve(relPath);
        if (f.isDirectory()) {
            throw new IOException("\u76ee\u6807\u8def\u5f84\u662f\u76ee\u5f55\uff1a" + relPath);
        }
        String rel = this.relative(f);
        boolean existed = f.exists();
        String before = "";
        if (existed) {
            if (f.length() > 0x200000L) {
                throw new IOException("\u76ee\u6807\u6587\u4ef6\u8fc7\u5927\uff0c\u62d2\u7edd\u8986\u76d6\uff1a" + rel);
            }
            byte[] oldData = AiWorkspace.readAll(f);
            for (int i = 0; i < Math.min(oldData.length, 8192); ++i) {
                if (oldData[i] != 0) continue;
                throw new IOException("\u76ee\u6807\u6587\u4ef6\u662f\u4e8c\u8fdb\u5236\uff0c\u62d2\u7edd\u8986\u76d6\uff1a" + rel);
            }
            before = new String(oldData, StandardCharsets.UTF_8);
        }
        if ((parent = f.getParentFile()) != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("\u65e0\u6cd5\u521b\u5efa\u76ee\u5f55\uff1a" + parent);
        }
        try (FileOutputStream out = new FileOutputStream(f);){
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        Change c = new Change();
        c.id = "c" + ++this.changeSeq;
        c.tool = tool == null ? "write_file" : tool;
        c.path = rel;
        c.before = before;
        c.after = content;
        c.existedBefore = existed;
        c.time = System.currentTimeMillis();
        int[] st = AiWorkspace.countStat(before, content);
        c.added = st[0];
        c.removed = st[1];
        this.changes.add(c);
        return c;
    }

    public Change replaceInFile(String relPath, String oldStr, String newStr, boolean replaceAll, String tool) throws IOException {
        String after;
        File f;
        if (oldStr == null || oldStr.isEmpty()) {
            throw new IOException("old_string \u4e0d\u80fd\u4e3a\u7a7a\uff1b\u6574\u6587\u4ef6\u91cd\u5199\u8bf7\u7528 write_file");
        }
        if (newStr == null) {
            newStr = "";
        }
        if (!(f = this.resolve(relPath)).exists()) {
            throw new IOException("\u6587\u4ef6\u4e0d\u5b58\u5728\uff1a" + relPath);
        }
        if (f.length() > 0x200000L) {
            throw new IOException("\u6587\u4ef6\u8fc7\u5927\uff0c\u65e0\u6cd5\u66ff\u6362\uff1a" + relPath);
        }
        String before = new String(AiWorkspace.readAll(f), StandardCharsets.UTF_8);
        int first = before.indexOf(oldStr);
        if (first < 0) {
            throw new IOException("\u672a\u5728 " + relPath + " \u4e2d\u627e\u5230 old_string\u3002\u8bf7\u5148 read_file \u786e\u8ba4\u539f\u6587\uff08\u6ce8\u610f\u7a7a\u683c\u3001\u7f29\u8fdb\u3001\u6362\u884c\u4e0e\u5927\u5c0f\u5199\uff09\u3002");
        }
        if (replaceAll) {
            after = before.replace(oldStr, newStr);
        } else {
            int count = 0;
            int idx = 0;
            while ((idx = before.indexOf(oldStr, idx)) >= 0) {
                ++count;
                idx += oldStr.length();
            }
            if (count > 1) {
                throw new IOException("old_string \u5728\u6587\u4ef6\u4e2d\u51fa\u73b0 " + count + " \u6b21\uff0c\u8bf7\u63d0\u4f9b\u66f4\u957f\u4e0a\u4e0b\u6587\u4f7f\u5176\u552f\u4e00\uff0c\u6216\u8bbe\u7f6e replace_all=true\u3002");
            }
            after = before.substring(0, first) + newStr + before.substring(first + oldStr.length());
        }
        try (FileOutputStream out = new FileOutputStream(f);){
            out.write(after.getBytes(StandardCharsets.UTF_8));
        }
        Change c = new Change();
        c.id = "c" + ++this.changeSeq;
        c.tool = tool == null ? "replace_in_file" : tool;
        c.path = this.relative(f);
        c.before = before;
        c.after = after;
        c.existedBefore = true;
        c.time = System.currentTimeMillis();
        int[] st = AiWorkspace.countStat(before, after);
        c.added = st[0];
        c.removed = st[1];
        this.changes.add(c);
        return c;
    }

    public Change undoLast() throws IOException {
        if (this.changes.isEmpty()) {
            return null;
        }
        Change c = this.changes.remove(this.changes.size() - 1);
        this.restore(c);
        return c;
    }

    public int revertAll() throws IOException {
        int n = 0;
        for (int i = this.changes.size() - 1; i >= 0; --i) {
            Change c = this.changes.get(i);
            try {
                this.restore(c);
                ++n;
                continue;
            }
            catch (Exception exception) {
                // empty catch block
            }
        }
        this.changes.clear();
        return n;
    }

    private void restore(Change c) throws IOException {
        File f = this.resolve(c.path);
        if (!c.existedBefore) {
            if (f.exists()) {
                f.delete();
            }
            this.removeEmptyParents(f.getParentFile());
        } else {
            File parent = f.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            try (FileOutputStream out = new FileOutputStream(f);){
                out.write((c.before == null ? "" : c.before).getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private void removeEmptyParents(File dir) {
        try {
            File[] kids;
            while (dir != null && !dir.equals(this.root) && (kids = dir.listFiles()) != null && kids.length == 0 && dir.delete()) {
                dir = dir.getParentFile();
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
    }

    public static List<DiffRow> buildDiff(String before, String after, int context) {
        int i;
        String[] a = AiWorkspace.splitLines(before);
        String[] b = AiWorkspace.splitLines(after);
        ArrayList<DiffRow> ops = new ArrayList<DiffRow>();
        if ((long)a.length * (long)b.length <= 600000L) {
            int j;
            int n = a.length;
            int m = b.length;
            int[][] dp = new int[n + 1][m + 1];
            for (i = n - 1; i >= 0; --i) {
                for (j = m - 1; j >= 0; --j) {
                    dp[i][j] = a[i].equals(b[j]) ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
            i = 0;
            j = 0;
            while (i < n && j < m) {
                if (a[i].equals(b[j])) {
                    ops.add(AiWorkspace.row(' ', i + 1, j + 1, a[i]));
                    ++i;
                    ++j;
                    continue;
                }
                if (dp[i + 1][j] >= dp[i][j + 1]) {
                    ops.add(AiWorkspace.row('-', i + 1, -1, a[i]));
                    ++i;
                    continue;
                }
                ops.add(AiWorkspace.row('+', -1, j + 1, b[j]));
                ++j;
            }
            while (i < n) {
                ops.add(AiWorkspace.row('-', ++i, -1, a[i - 1]));
            }
            while (j < m) {
                ops.add(AiWorkspace.row('+', -1, ++j, b[j - 1]));
            }
        } else {
            int i2;
            int suf;
            int pre;
            for (pre = 0; pre < a.length && pre < b.length && a[pre].equals(b[pre]); ++pre) {
            }
            for (suf = 0; suf < a.length - pre && suf < b.length - pre && a[a.length - 1 - suf].equals(b[b.length - 1 - suf]); ++suf) {
            }
            for (i2 = 0; i2 < pre; ++i2) {
                ops.add(AiWorkspace.row(' ', i2 + 1, i2 + 1, a[i2]));
            }
            for (i2 = pre; i2 < a.length - suf; ++i2) {
                ops.add(AiWorkspace.row('-', i2 + 1, -1, a[i2]));
            }
            for (int j = pre; j < b.length - suf; ++j) {
                ops.add(AiWorkspace.row('+', -1, j + 1, b[j]));
            }
            for (int k = 0; k < suf; ++k) {
                int ai = a.length - suf + k;
                int bi = b.length - suf + k;
                ops.add(AiWorkspace.row(' ', ai + 1, bi + 1, a[ai]));
            }
        }
        int ctx = Math.max(0, context);
        boolean[] keep = new boolean[ops.size()];
        for (int i3 = 0; i3 < ops.size(); ++i3) {
            if (((DiffRow)ops.get((int)i3)).type == ' ') continue;
            int from = Math.max(0, i3 - ctx);
            int to = Math.min(ops.size() - 1, i3 + ctx);
            for (int k = from; k <= to; ++k) {
                keep[k] = true;
            }
        }
        ArrayList<DiffRow> out = new ArrayList<DiffRow>();
        i = 0;
        while (i < ops.size()) {
            if (!keep[i]) {
                ++i;
                continue;
            }
            int start = i;
            while (i < ops.size() && keep[i]) {
                ++i;
            }
            int end = i - 1;
            int oldStart = -1;
            int oldCount = 0;
            int newStart = -1;
            int newCount = 0;
            for (int k = start; k <= end; ++k) {
                DiffRow r = (DiffRow)ops.get(k);
                if (r.type == ' ' || r.type == '-') {
                    if (oldStart < 0) {
                        oldStart = r.oldNo;
                    }
                    ++oldCount;
                }
                if (r.type != ' ' && r.type != '+') continue;
                if (newStart < 0) {
                    newStart = r.newNo;
                }
                ++newCount;
            }
            DiffRow h = new DiffRow();
            h.type = (char)64;
            h.text = "@@ -" + Math.max(1, oldStart) + "," + oldCount + " +" + Math.max(1, newStart) + "," + newCount + " @@";
            out.add(h);
            for (int k = start; k <= end; ++k) {
                out.add((DiffRow)ops.get(k));
            }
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
        if (s == null) {
            s = "";
        }
        if (s.isEmpty()) {
            return new String[0];
        }
        String[] parts = s.split("\n", -1);
        if (parts.length > 0 && parts[parts.length - 1].isEmpty()) {
            parts = Arrays.copyOf(parts, parts.length - 1);
        }
        return parts;
    }

    private static int[] countStat(String before, String after) {
        List<DiffRow> rows = AiWorkspace.buildDiff(before, after, 0);
        int add = 0;
        int del = 0;
        for (DiffRow r : rows) {
            if (r.type == '+') {
                ++add;
                continue;
            }
            if (r.type != '-') continue;
            ++del;
        }
        return new int[]{add, del};
    }

    public static String diffToText(Change c, int maxLines) {
        if (c == null) {
            return "";
        }
        List<DiffRow> rows = AiWorkspace.buildDiff(c.before, c.after, 2);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (DiffRow r : rows) {
            if (n >= maxLines) {
                sb.append("\u2026\uff08\u5171 ").append(rows.size()).append(" \u884c diff\uff0c\u70b9\u51fb\u67e5\u770b\u5b8c\u6574\u5185\u5bb9\uff09\n");
                break;
            }
            if (r.type == '@') {
                sb.append(r.text).append('\n');
            } else {
                sb.append(r.type).append(' ').append(r.text).append('\n');
            }
            ++n;
        }
        return sb.toString();
    }

    public static String timeLabel(long t) {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(t));
    }

    public static JSONArray toolDefinitions() {
        JSONArray tools = new JSONArray();
        try {
            tools.put((Object)AiWorkspace.fn("list_files", "\u5217\u51fa\u5de5\u4f5c\u533a\u6587\u4ef6\u4e0e\u76ee\u5f55\uff08\u76f8\u5bf9\u8def\u5f84\uff09\u3002\u65b0\u5efa\u6216\u4fee\u6539\u524d\u5148\u7528\u5b83\u4e86\u89e3\u9879\u76ee\u7ed3\u6784\u3002", AiWorkspace.props("path", "string", "\u53ef\u9009\uff0c\u76f8\u5bf9\u76ee\u5f55\u8def\u5f84\uff0c\u9ed8\u8ba4 ."), new String[0]));
            tools.put((Object)AiWorkspace.fn("read_file", "\u8bfb\u53d6\u5de5\u4f5c\u533a\u5185\u7684\u6587\u672c\u6587\u4ef6\u3002\u5927\u6587\u4ef6\u53ef\u7528 start_line / end_line \u5206\u6bb5\u8bfb\u53d6\u3002", AiWorkspace.props("path", "string", "\u76f8\u5bf9\u8def\u5f84", "start_line", "integer", "\u53ef\u9009\u8d77\u59cb\u884c\uff0c1 \u5f00\u59cb", "end_line", "integer", "\u53ef\u9009\u7ed3\u675f\u884c"), new String[]{"path"}));
            tools.put((Object)AiWorkspace.fn("search_code", "\u5728\u5de5\u4f5c\u533a\u6587\u672c\u6587\u4ef6\u4e2d\u641c\u7d22\u5173\u952e\u8bcd\uff08\u4e0d\u533a\u5206\u5927\u5c0f\u5199\uff09\uff0c\u8fd4\u56de \u6587\u4ef6:\u884c\u53f7: \u5185\u5bb9\u3002", AiWorkspace.props("query", "string", "\u641c\u7d22\u8bcd", "path", "string", "\u53ef\u9009\uff0c\u9650\u5b9a\u76ee\u5f55\u6216\u6587\u4ef6\uff0c\u9ed8\u8ba4 ."), new String[]{"query"}));
            tools.put((Object)AiWorkspace.fn("write_file", "\u65b0\u5efa\u6216\u7528\u5b8c\u6574\u5185\u5bb9\u8986\u76d6\u4e00\u4e2a\u6587\u672c\u6587\u4ef6\u3002\u4fee\u6539\u5df2\u6709\u6587\u4ef6\u4f18\u5148\u7528 replace_in_file\uff1b\u65b0\u6587\u4ef6\u6216\u6574\u6587\u4ef6\u91cd\u5199\u7528\u672c\u5de5\u5177\u3002", AiWorkspace.props("path", "string", "\u76f8\u5bf9\u8def\u5f84", "content", "string", "\u5b8c\u6574\u7684\u65b0\u6587\u4ef6\u5185\u5bb9"), new String[]{"path", "content"}));
            tools.put((Object)AiWorkspace.fn("replace_in_file", "\u5728\u5df2\u6709\u6587\u4ef6\u4e2d\u628a old_string \u7cbe\u786e\u66ff\u6362\u4e3a new_string\u3002old_string \u5fc5\u987b\u4e0e\u539f\u6587\u5b8c\u5168\u4e00\u81f4\u5e76\u5728\u6587\u4ef6\u4e2d\u552f\u4e00\u3002", AiWorkspace.props("path", "string", "\u76f8\u5bf9\u8def\u5f84", "old_string", "string", "\u8981\u66ff\u6362\u7684\u539f\u6587\uff08\u542b\u7a7a\u767d\u4e0e\u6362\u884c\uff09", "new_string", "string", "\u66ff\u6362\u540e\u7684\u6587\u672c", "replace_all", "boolean", "\u53ef\u9009\uff0c\u662f\u5426\u66ff\u6362\u6240\u6709\u5339\u914d\uff0c\u9ed8\u8ba4 false"), new String[]{"path", "old_string", "new_string"}));
        }
        catch (Exception exception) {
            // empty catch block
        }
        return tools;
    }

    private static JSONObject props(String ... triples) {
        JSONObject o = new JSONObject();
        try {
            int i = 0;
            while (i + 2 < triples.length) {
                JSONObject p = new JSONObject();
                p.put("type", (Object)triples[i + 1]);
                p.put("description", (Object)triples[i + 2]);
                o.put(triples[i], (Object)p);
                i += 3;
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        return o;
    }

    private static JSONObject fn(String name, String desc, JSONObject props, String[] required) {
        try {
            JSONObject schema = new JSONObject();
            schema.put("type", (Object)"object");
            schema.put("properties", (Object)props);
            if (required != null && required.length > 0) {
                JSONArray req = new JSONArray();
                for (String r : required) {
                    req.put((Object)r);
                }
                schema.put("required", (Object)req);
            }
            JSONObject f = new JSONObject();
            f.put("name", (Object)name);
            f.put("description", (Object)desc);
            f.put("parameters", (Object)schema);
            JSONObject t = new JSONObject();
            t.put("type", (Object)"function");
            t.put("function", (Object)f);
            return t;
        }
        catch (Exception e) {
            return new JSONObject();
        }
    }

    public String executeTool(String toolName, String argsJson, List<Change> changesOut) {
        try {
            JSONObject a = new JSONObject(argsJson == null || argsJson.trim().isEmpty() ? "{}" : argsJson);
            switch (toolName == null ? "" : toolName) {
                case "list_files": {
                    String p = a.optString("path", ".");
                    return this.listFilesText(p);
                }
                case "read_file": {
                    String p = a.optString("path", "");
                    if (p.isEmpty()) {
                        return "\u9519\u8bef\uff1a\u7f3a\u5c11 path \u53c2\u6570";
                    }
                    int sl = a.optInt("start_line", 0);
                    int el = a.optInt("end_line", 0);
                    if (sl > 0 || el > 0) {
                        return this.readTextRange(p, sl, el);
                    }
                    return this.readText(p);
                }
                case "search_code": {
                    String q = a.optString("query", "");
                    String p = a.optString("path", ".");
                    return this.searchText(q, p, 80);
                }
                case "write_file": {
                    String p = a.optString("path", "");
                    if (p.isEmpty()) {
                        return "\u9519\u8bef\uff1a\u7f3a\u5c11 path \u53c2\u6570";
                    }
                    String content = a.optString("content", "");
                    Change c = this.writeText(p, content, "write_file");
                    if (changesOut != null) {
                        changesOut.add(c);
                    }
                    return "\u5df2\u5199\u5165 " + c.path + "\uff08" + c.after.length() + " \u5b57\u7b26\uff0c+" + c.added + " -" + c.removed + "\uff09\uff0c\u6539\u52a8\u5df2\u5b9e\u65f6\u663e\u793a\u5728\u754c\u9762\uff0c\u7528\u6237\u53ef\u64a4\u9500\u3002";
                }
                case "replace_in_file": {
                    String p = a.optString("path", "");
                    if (p.isEmpty()) {
                        return "\u9519\u8bef\uff1a\u7f3a\u5c11 path \u53c2\u6570";
                    }
                    String oldS = a.optString("old_string", "");
                    String newS = a.optString("new_string", "");
                    boolean all = a.optBoolean("replace_all", false);
                    Change c = this.replaceInFile(p, oldS, newS, all, "replace_in_file");
                    if (changesOut != null) {
                        changesOut.add(c);
                    }
                    return "\u5df2\u66ff\u6362 " + c.path + "\uff08+" + c.added + " -" + c.removed + "\uff09\uff0c\u6539\u52a8\u5df2\u5b9e\u65f6\u663e\u793a\u5728\u754c\u9762\uff0c\u7528\u6237\u53ef\u64a4\u9500\u3002";
                }
            }
            return "\u9519\u8bef\uff1a\u672a\u77e5\u5de5\u5177 " + toolName + "\uff0c\u53ef\u7528\u5de5\u5177\uff1alist_files / read_file / search_code / write_file / replace_in_file";
        }
        catch (Exception e) {
            return "\u9519\u8bef\uff1a" + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private static byte[] readAll(File f) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (FileInputStream in = new FileInputStream(f);){
            int n;
            byte[] buf = new byte[16384];
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
        }
        return bos.toByteArray();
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

    public static final class FileItem {
        public String path;
        public boolean dir;
        public long size;
    }

    public static final class DiffRow {
        public char type;
        public int oldNo;
        public int newNo;
        public String text;
    }
}

