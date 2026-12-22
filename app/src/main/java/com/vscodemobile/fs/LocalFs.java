package com.vscodemobile.fs;

import com.vscodemobile.core.NativeCore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** 应用私有目录工作区：列表扫描与文件读写全部走 C++ 核心 */
public final class LocalFs implements Fs {
    private final String root;
    private final String displayName;

    public LocalFs(String root) {
        File f = new File(root);
        this.root = f.getAbsolutePath();
        String n = f.getName();
        this.displayName = n.isEmpty() ? "workspace" : n;
    }

    @Override public String name() { return displayName; }
    @Override public String rootId() { return root; }
    @Override public boolean isLocal() { return true; }
    @Override public String pathOf(String id) { return id; }

    @Override
    public List<Entry> list(String dirId) {
        List<Entry> out = new ArrayList<>();
        try {
            // maxDepth = 0 表示只列出直接子项（C++ 侧深度从 0 开始）
            JSONArray arr = new JSONArray(NativeCore.scanTree(dirId, 0));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String rel = o.getString("path");
                out.add(new Entry(dirId + "/" + rel, o.getString("name"), o.getBoolean("dir"), o.optLong("size")));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    @Override
    public String read(String id) {
        return NativeCore.readFile(id);
    }

    @Override
    public boolean write(String id, String text) {
        return NativeCore.writeFile(id, text);
    }

    @Override
    public Entry create(String parentId, String name, boolean dir) {
        File f = new File(parentId, name);
        try {
            if (dir) {
                if (!f.mkdirs() && !f.isDirectory()) return null;
            } else {
                File p = f.getParentFile();
                if (p != null && !p.exists()) p.mkdirs();
                if (!f.createNewFile() && !f.exists()) return null;
            }
        } catch (Exception e) {
            return null;
        }
        return new Entry(f.getAbsolutePath(), name, dir, dir ? 0 : f.length());
    }

    @Override
    public boolean delete(String id) {
        return deleteRec(new File(id));
    }

    private boolean deleteRec(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRec(k);
        }
        return f.delete();
    }

    @Override
    public Entry rename(String id, String newName) {
        File src = new File(id);
        File dst = new File(src.getParentFile(), newName);
        if (!src.renameTo(dst)) return null;
        return new Entry(dst.getAbsolutePath(), newName, dst.isDirectory(), dst.length());
    }
}
