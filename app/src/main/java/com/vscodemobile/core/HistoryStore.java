package com.vscodemobile.core;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 本地历史快照（类似 VS Code 的 Timeline / Local History）。
 * 每次保存前把旧版本写入应用私有目录，每个文件保留最近 20 份。
 */
public final class HistoryStore {

    public static class Snapshot {
        public final File file;
        public final long time;
        public final long size;

        Snapshot(File file, long time, long size) {
            this.file = file;
            this.time = time;
            this.size = size;
        }
    }

    private static final int MAX_SNAPSHOTS = 20;
    private static final long MAX_BYTES = 1024 * 1024; // 单份快照上限 1 MB

    private final File root;

    public HistoryStore(Context c) {
        root = new File(c.getFilesDir(), "history");
    }

    /** 为「文件系统 + 文件 id」生成稳定的目录键 */
    public static String keyFor(String fsName, String entryId) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest((fsName + "|" + entryId).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString((fsName + "|" + entryId).hashCode());
        }
    }

    /** 保存一份快照；内容与最新快照相同则跳过 */
    public void snapshot(String key, String content) {
        if (key == null || content == null || content.isEmpty()) return;
        try {
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > MAX_BYTES) return;
            File dir = new File(root, key);
            if (!dir.exists() && !dir.mkdirs()) return;
            File[] files = listSnapFiles(dir);
            if (files.length > 0) {
                String newest = readFile(files[0]);
                if (content.equals(newest)) return;
            }
            long now = System.currentTimeMillis();
            File out = new File(dir, String.format("%013d.snap", now));
            while (out.exists()) {
                now++;
                out = new File(dir, String.format("%013d.snap", now));
            }
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes);
                fos.flush();
            }
            File[] after = listSnapFiles(dir);
            for (int i = MAX_SNAPSHOTS; i < after.length; i++) {
                //noinspection ResultOfMethodCallIgnored
                after[i].delete();
            }
        } catch (Exception ignored) {
        }
    }

    /** 按时间从新到旧列出快照 */
    public List<Snapshot> list(String key) {
        List<Snapshot> out = new ArrayList<>();
        if (key == null) return out;
        try {
            File dir = new File(root, key);
            if (!dir.isDirectory()) return out;
            for (File f : listSnapFiles(dir)) {
                long t;
                try {
                    t = Long.parseLong(f.getName().replace(".snap", ""));
                } catch (Exception e) {
                    t = f.lastModified();
                }
                out.add(new Snapshot(f, t, f.length()));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public String read(Snapshot s) {
        if (s == null) return null;
        return readFile(s.file);
    }

    private static File[] listSnapFiles(File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".snap"));
        if (files == null) return new File[0];
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return b.getName().compareTo(a.getName());
            }
        });
        return files;
    }

    private static String readFile(File f) {
        if (f == null || !f.isFile()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
