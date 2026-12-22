package com.vscodemobile.fs;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** SAF（Storage Access Framework）外部目录工作区 */
public final class SafFs implements Fs {
    private final ContentResolver resolver;
    private final Uri treeUri;
    private final String rootDocId;
    private final String displayName;

    public SafFs(ContentResolver resolver, Uri treeUri) {
        this.resolver = resolver;
        this.treeUri = treeUri;
        this.rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
        String n = "文件夹";
        try (Cursor c = resolver.query(docUri(rootDocId), new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) n = c.getString(0);
        } catch (Exception ignored) {
        }
        this.displayName = n;
    }

    @Override public String name() { return displayName; }
    @Override public String rootId() { return rootDocId; }
    @Override public boolean isLocal() { return false; }
    @Override public String pathOf(String id) { return null; }

    private Uri docUri(String docId) {
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
    }

    @Override
    public List<Entry> list(String dirId) {
        List<Entry> out = new ArrayList<>();
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId);
        String[] proj = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        };
        try (Cursor c = resolver.query(children, proj, null, null, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.isNull(3) ? 0 : c.getLong(3);
                boolean dir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                out.add(new Entry(id, name, dir, size));
            }
        } catch (Exception ignored) {
        }
        Collections.sort(out, (a, b) -> {
            if (a.dir != b.dir) return a.dir ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return out;
    }

    @Override
    public String read(String id) {
        try (InputStream in = resolver.openInputStream(docUri(id))) {
            if (in == null) return null;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            int total = 0;
            while ((r = in.read(buf)) > 0) {
                total += r;
                if (total > 8 * 1024 * 1024) return null; // 8MB 上限，避免 OOM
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
                os = resolver.openOutputStream(docUri(id), "wt");
            } catch (Exception e) {
                os = resolver.openOutputStream(docUri(id), "w");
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

    @Override
    public Entry create(String parentId, String name, boolean dir) {
        try {
            String mime = dir ? DocumentsContract.Document.MIME_TYPE_DIR : "text/plain";
            Uri uri = DocumentsContract.createDocument(resolver, docUri(parentId), mime, name);
            if (uri == null) return null;
            String newId = DocumentsContract.getDocumentId(uri);
            return new Entry(newId, name, dir, 0);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean delete(String id) {
        try {
            return DocumentsContract.deleteDocument(resolver, docUri(id));
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public Entry rename(String id, String newName) {
        try {
            Uri uri = DocumentsContract.renameDocument(resolver, docUri(id), newName);
            if (uri == null) return null;
            return new Entry(DocumentsContract.getDocumentId(uri), newName, false, 0);
        } catch (Exception e) {
            return null;
        }
    }
}
