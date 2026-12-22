package com.vscodemobile.fs;

import android.content.ContentResolver;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

/** 通过 SAF 打开单个文件时的文件系统（只含一个文件） */
public final class UriFileFs implements Fs {
    private final ContentResolver resolver;
    private final Uri uri;
    private final String docId;
    private final String displayName;

    public UriFileFs(ContentResolver resolver, Uri uri, String displayName) {
        this.resolver = resolver;
        this.uri = uri;
        String id;
        try {
            id = DocumentsContract.getDocumentId(uri);
        } catch (Exception e) {
            id = uri.toString();
        }
        this.docId = id;
        this.displayName = displayName;
    }

    @Override public String name() { return displayName; }
    @Override public String rootId() { return docId; }
    @Override public boolean isLocal() { return false; }
    @Override public String pathOf(String id) { return null; }

    @Override
    public List<Entry> list(String dirId) {
        return Collections.singletonList(new Entry(docId, displayName, false, 0));
    }

    @Override
    public String read(String id) {
        try (InputStream in = resolver.openInputStream(uri)) {
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            int total = 0;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > 8 * 1024 * 1024) return null;
                bos.write(buf, 0, r);
            }
            String s = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            if (s.startsWith("\uFEFF")) s = s.substring(1);
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean write(String id, String text) {
        try {
            OutputStream os;
            try {
                os = resolver.openOutputStream(uri, "wt");
            } catch (Exception e) {
                os = resolver.openOutputStream(uri, "w");
            }
            if (os == null) return false;
            try (OutputStream o = os) {
                o.write(text.getBytes(StandardCharsets.UTF_8));
                o.flush();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override public Entry create(String parentId, String name, boolean dir) { return null; }
    @Override public boolean delete(String id) { return false; }
    @Override public Entry rename(String id, String newName) { return null; }
}
