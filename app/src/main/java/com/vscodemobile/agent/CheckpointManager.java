package com.vscodemobile.agent;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 检查点管理：在 AI 修改文件前保存原文件快照，支持一键回滚本轮或指定检查点。
 * 对应 Operit 的自动备份与回滚能力（这里以工作区检查点形式实现）。
 */
public final class CheckpointManager {
    public static final class FileEntry {
        public String path;
        public boolean existed;
        public String stored; // 快照文件名（在检查点目录下）
    }

    public static final class Checkpoint {
        public String id;
        public String label;
        public long time;
        public final List<FileEntry> files = new ArrayList<FileEntry>();
    }

    private final Context app;
    private final File root;
    private String currentId;
    private String currentLabel;
    private long currentTime;

    public CheckpointManager(Context c) {
        this.app = c.getApplicationContext();
        File dir = new File(app.getFilesDir(), "agent/checkpoints");
        if (!dir.exists()) dir.mkdirs();
        this.root = dir;
    }

    /** 开始一个新的检查点（每轮 AI 任务开始时调用）。 */
    public synchronized void begin(String label) {
        currentId = "cp" + System.currentTimeMillis();
        currentLabel = label == null ? "" : label;
        currentTime = System.currentTimeMillis();
    }

    public synchronized String currentId() {
        return currentId;
    }

    /** 在写入/覆盖/删除文件前调用：保存该文件的原始内容到当前检查点。 */
    public synchronized void capture(File workspaceRoot, String relPath) {
        if (workspaceRoot == null || relPath == null || relPath.isEmpty()) return;
        if (currentId == null) begin("AI 修改");
        try {
            File ws = workspaceRoot.getCanonicalFile();
            File f = new File(ws, relPath).getCanonicalFile();
            if (!f.getPath().startsWith(ws.getPath() + File.separator)) return;
            Checkpoint cp = load(currentId);
            if (cp == null) {
                cp = new Checkpoint();
                cp.id = currentId;
                cp.label = currentLabel;
                cp.time = currentTime;
            }
            for (FileEntry e : cp.files) {
                if (e.path.equals(relPath)) return; // 已保存过原始版本
            }
            FileEntry e = new FileEntry();
            e.path = relPath;
            e.existed = f.isFile();
            if (e.existed) {
                File dir = new File(root, currentId);
                if (!dir.exists()) dir.mkdirs();
                String stored = "f" + cp.files.size() + ".bak";
                copy(f, new File(dir, stored));
                e.stored = stored;
            }
            cp.files.add(e);
            save(cp);
        } catch (Exception ignored) {
        }
    }

    public synchronized List<Checkpoint> list() {
        List<Checkpoint> out = new ArrayList<Checkpoint>();
        File[] ds = root.listFiles();
        if (ds == null) return out;
        for (File d : ds) {
            if (!d.isDirectory()) continue;
            Checkpoint cp = load(d.getName());
            if (cp != null) out.add(cp);
        }
        Collections.sort(out, new Comparator<Checkpoint>() {
            @Override
            public int compare(Checkpoint a, Checkpoint b) {
                return Long.compare(b.time, a.time);
            }
        });
        return out;
    }

    /** 回滚最近的检查点。 */
    public synchronized String restoreLast(File workspaceRoot) {
        List<Checkpoint> all = list();
        if (all.isEmpty()) return "没有可回滚的检查点";
        return restore(workspaceRoot, all.get(0).id);
    }

    /** 回滚指定检查点：恢复被改文件、删除新建文件，并清理更新的检查点记录。 */
    public synchronized String restore(File workspaceRoot, String id) {
        Checkpoint cp = load(id);
        if (cp == null) return "检查点不存在：" + id;
        int restored = 0, deleted = 0;
        try {
            File ws = workspaceRoot.getCanonicalFile();
            for (FileEntry e : cp.files) {
                File target = new File(ws, e.path).getCanonicalFile();
                if (!target.getPath().startsWith(ws.getPath() + File.separator)) continue;
                if (e.existed) {
                    File src = new File(new File(root, id), e.stored);
                    if (!src.isFile()) continue;
                    File parent = target.getParentFile();
                    if (parent != null) parent.mkdirs();
                    copy(src, target);
                    restored++;
                } else if (target.isFile()) {
                    target.delete();
                    deleted++;
                }
            }
            // 清理该检查点及之后（更新）的检查点
            for (Checkpoint c : list()) {
                if (c.time >= cp.time) deleteDir(new File(root, c.id));
            }
            if (id.equals(currentId)) currentId = null;
        } catch (Exception e) {
            return "回滚失败：" + e.getMessage();
        }
        return "已回滚到检查点「" + (cp.label == null || cp.label.isEmpty() ? cp.id : cp.label) + "」：恢复 " + restored + " 个文件，删除 " + deleted + " 个新建文件";
    }

    private Checkpoint load(String id) {
        try {
            File f = new File(new File(root, id), "manifest.json");
            if (!f.isFile()) return null;
            JSONObject o = new JSONObject(MemoryStore.readText(f));
            Checkpoint cp = new Checkpoint();
            cp.id = o.optString("id", id);
            cp.label = o.optString("label", "");
            cp.time = o.optLong("time", 0);
            JSONArray arr = o.optJSONArray("files");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject fo = arr.optJSONObject(i);
                    if (fo == null) continue;
                    FileEntry e = new FileEntry();
                    e.path = fo.optString("path", "");
                    e.existed = fo.optBoolean("existed", false);
                    e.stored = fo.optString("stored", "");
                    cp.files.add(e);
                }
            }
            return cp;
        } catch (Exception e) {
            return null;
        }
    }

    private void save(Checkpoint cp) {
        try {
            File dir = new File(root, cp.id);
            if (!dir.exists()) dir.mkdirs();
            JSONObject o = new JSONObject();
            o.put("id", cp.id);
            o.put("label", cp.label);
            o.put("time", cp.time);
            JSONArray arr = new JSONArray();
            for (FileEntry e : cp.files) {
                JSONObject fo = new JSONObject();
                fo.put("path", e.path);
                fo.put("existed", e.existed);
                fo.put("stored", e.stored);
                arr.put(fo);
            }
            o.put("files", arr);
            MemoryStore.writeText(new File(dir, "manifest.json"), o.toString());
        } catch (Exception ignored) {
        }
    }

    private static void copy(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            try {
                out.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void deleteDir(File f) {
        if (f.isDirectory()) {
            File[] cs = f.listFiles();
            if (cs != null) for (File c : cs) deleteDir(c);
        }
        f.delete();
    }
}
