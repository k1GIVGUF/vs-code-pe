package com.vscodemobile.reverse;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Android resources.arsc 基础解析器。
 * 解析全局字符串池、包名、类型/键名字符串池与简单资源项，输出可读资源表。
 */
public final class ResourceTable {

    public static final class Entry {
        public int id;
        public String packageName;
        public String type;
        public String name;
        public String value;
        public int dataType;

        public String line() {
            return String.format("0x%08x  @%s/%s = %s", id, type, name, value);
        }
    }

    private final List<String> globalStrings = new ArrayList<>();
    private final List<String> packageNames = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();
    private final Map<Integer, Entry> byId = new LinkedHashMap<>();

    private ResourceTable() {
    }

    public List<Entry> entries() {
        return entries;
    }

    public List<String> globalStrings() {
        return globalStrings;
    }

    public List<String> packageNames() {
        return packageNames;
    }

    public Entry resolve(int id) {
        return byId.get(id);
    }

    public static ResourceTable parse(byte[] data) {
        ResourceTable t = new ResourceTable();
        if (data == null || data.length < 12) return t;
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int type = b.getShort(0) & 0xffff;
        int hs = b.getShort(2) & 0xffff;
        int total = b.getInt(4);
        if (type != 0x0002) return t;
        if (total <= 0 || total > data.length) total = data.length;
        int off = hs;
        while (off + 8 <= total) {
            int ct = b.getShort(off) & 0xffff;
            int chs = b.getShort(off + 2) & 0xffff;
            int csz = b.getInt(off + 4);
            if (csz < 8 || off + csz > total) break;
            if (ct == 0x0001) {
                t.globalStrings.addAll(readStringPool(b, off));
            } else if (ct == 0x0200) {
                t.parsePackage(b, off, chs, csz);
            }
            off += csz;
        }
        return t;
    }

    private void parsePackage(ByteBuffer b, int pkgOff, int hs, int size) {
        int pkgId = b.getInt(pkgOff + 8);
        String pkgName = readUtf16Fixed(b, pkgOff + 12, 128);
        packageNames.add(pkgName);
        int p = pkgOff + hs;
        int end = pkgOff + size;
        while (p + 8 <= end) {
            int type = b.getShort(p) & 0xffff;
            int chs = b.getShort(p + 2) & 0xffff;
            int csz = b.getInt(p + 4);
            if (csz < 8 || p + csz > end) break;
            if (type == 0x0201) {
                parseType(b, p, chs, csz, pkgId, pkgName, pkgOff);
            }
            p += csz;
        }
    }

    private void parseType(ByteBuffer b, int off, int hs, int size, int pkgId, String pkgName, int pkgOff) {
        int typeId = b.get(off + 8) & 0xff;
        int entryCount = b.getInt(off + 12);
        int entriesStart = b.getInt(off + 16);
        int typeStringsOff = b.getInt(pkgOff + 268);
        int keyStringsOff = b.getInt(pkgOff + 276);
        List<String> typeStrings = safePool(b, pkgOff + typeStringsOff);
        List<String> keyStrings = safePool(b, pkgOff + keyStringsOff);
        int typeIdx = typeId - 1;
        String typeName = typeIdx >= 0 && typeIdx < typeStrings.size() ? typeStrings.get(typeIdx) : ("type" + typeId);
        int offsetsBase = off + hs;
        int dataBase = off + entriesStart;
        for (int i = 0; i < entryCount; i++) {
            int rel = b.getInt(offsetsBase + i * 4);
            if (rel == 0xffffffff) continue;
            int ep = dataBase + rel;
            if (ep + 8 > off + size) continue;
            int flags = b.getShort(ep + 2) & 0xffff;
            int keyIdx = b.getInt(ep + 4);
            String key = keyIdx >= 0 && keyIdx < keyStrings.size() ? keyStrings.get(keyIdx) : ("entry" + i);
            Entry en = new Entry();
            en.id = (pkgId << 24) | (typeId << 16) | i;
            en.packageName = pkgName;
            en.type = typeName;
            en.name = key;
            if ((flags & 0x0001) != 0) {
                en.value = "<complex resource>";
                en.dataType = -1;
            } else {
                if (ep + 16 > off + size) continue;
                int dtype = b.get(ep + 11) & 0xff;
                int data = b.getInt(ep + 12);
                en.dataType = dtype;
                en.value = formatValue(dtype, data);
            }
            entries.add(en);
            byId.put(en.id, en);
        }
    }

    private String formatValue(int dtype, int data) {
        switch (dtype) {
            case 0x03:
                return data >= 0 && data < globalStrings.size() ? globalStrings.get(data) : "string@" + data;
            case 0x01:
                Entry ref = byId.get(data);
                return "@0x" + String.format("%08x", data) + (ref == null ? "" : " (" + ref.type + "/" + ref.name + ")");
            case 0x10: return Integer.toString(data);
            case 0x11: return "0x" + Integer.toHexString(data);
            case 0x12: return data != 0 ? "true" : "false";
            case 0x04: return Float.toString(Float.intBitsToFloat(data));
            default:
                if (dtype >= 0x1c && dtype <= 0x1f) return "#" + String.format("%08x", data);
                return "0x" + Integer.toHexString(data);
        }
    }

    private List<String> safePool(ByteBuffer b, int off) {
        try {
            if (off > 0 && off + 8 <= b.limit()) return readStringPool(b, off);
        } catch (Exception ignored) {
        }
        return new ArrayList<>();
    }

    private static String readUtf16Fixed(ByteBuffer b, int off, int chars) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < chars; i++) {
            char c = b.getChar(off + i * 2);
            if (c == 0) break;
            sb.append(c);
        }
        return sb.toString();
    }

    private static List<String> readStringPool(ByteBuffer b, int off) {
        List<String> out = new ArrayList<>();
        int hs = b.getShort(off + 2) & 0xffff;
        int count = b.getInt(off + 8);
        int flags = b.getInt(off + 16);
        int stringsStart = b.getInt(off + 20);
        boolean utf8 = (flags & 0x100) != 0;
        int offsetsBase = off + hs;
        int dataBase = off + stringsStart;
        for (int i = 0; i < count; i++) {
            int rel = b.getInt(offsetsBase + i * 4);
            int p = dataBase + rel;
            try {
                if (utf8) {
                    int[] cl = readLen8(b, p);
                    p = cl[1];
                    int[] bl = readLen8(b, p);
                    int byteLen = bl[0];
                    p = bl[1];
                    byte[] bytes = new byte[byteLen];
                    for (int k = 0; k < byteLen; k++) bytes[k] = b.get(p + k);
                    out.add(decodeUtf8(bytes));
                } else {
                    int[] lr = readLen16(b, p);
                    int chars = lr[0];
                    p = lr[1];
                    char[] cs = new char[chars];
                    for (int k = 0; k < chars; k++) cs[k] = b.getChar(p + k * 2);
                    out.add(new String(cs));
                }
            } catch (Exception ex) {
                out.add("");
            }
        }
        return out;
    }

    private static int[] readLen8(ByteBuffer b, int p) {
        int c = b.get(p) & 0xff;
        p++;
        if ((c & 0x80) == 0) return new int[]{c, p};
        int lo = b.get(p) & 0xff;
        p++;
        return new int[]{((c & 0x7f) << 8) | lo, p};
    }

    private static int[] readLen16(ByteBuffer b, int p) {
        int c = b.getShort(p) & 0xffff;
        p += 2;
        if ((c & 0x8000) == 0) return new int[]{c, p};
        int lo = b.getShort(p) & 0xffff;
        p += 2;
        return new int[]{((c & 0x7fff) << 16) | lo, p};
    }

    private static String decodeUtf8(byte[] bytes) {
        try {
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public String dumpText(int maxEntries) {
        StringBuilder sb = new StringBuilder();
        sb.append("资源表解析结果\n");
        sb.append("包名：").append(joined(packageNames)).append('\n');
        sb.append("全局字符串池：").append(globalStrings.size()).append(" 项\n");
        sb.append("资源项：").append(entries.size()).append(" 项\n\n");
        int n = 0;
        for (Entry e : entries) {
            if (n >= maxEntries) {
                sb.append("... 已省略 ").append(entries.size() - n).append(" 项\n");
                break;
            }
            sb.append(e.line()).append('\n');
            n++;
        }
        if (entries.isEmpty()) {
            sb.append("（未解析到简单资源，可能使用了复杂格式或混淆资源表）\n");
            if (!globalStrings.isEmpty()) {
                sb.append("\n全局字符串池预览：\n");
                for (int i = 0; i < globalStrings.size() && i < maxEntries; i++) {
                    String s = globalStrings.get(i);
                    if (s != null && !s.trim().isEmpty()) sb.append("  [").append(i).append("] ").append(s).append('\n');
                }
            }
        }
        return sb.toString();
    }

    private static String joined(List<String> list) {
        if (list.isEmpty()) return "-";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}