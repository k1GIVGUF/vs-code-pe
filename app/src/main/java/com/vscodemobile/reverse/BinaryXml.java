package com.vscodemobile.reverse;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Android 二进制 XML（AXML）解析与回编器。
 *
 * 支持解码 AndroidManifest.xml 等资源 XML 为可读文本，并在用户编辑文本后
 * 重新生成二进制 AXML。保留原文档的属性资源 ID 映射（写在注释中），
 * 同时内置 android.R.attr 完整 ID 表作为兜底，支持新增常见 Manifest 属性。
 */
public final class BinaryXml {

    private static final int CHUNK_STRING_POOL = 0x0001;
    private static final int CHUNK_XML = 0x0003;
    private static final int CHUNK_START_NS = 0x0100;
    private static final int CHUNK_END_NS = 0x0101;
    private static final int CHUNK_START_ELEMENT = 0x0102;
    private static final int CHUNK_END_ELEMENT = 0x0103;
    private static final int CHUNK_CDATA = 0x0104;
    private static final int CHUNK_RESOURCE_MAP = 0x0180;

    private static final int TYPE_NULL = 0x00;
    private static final int TYPE_REFERENCE = 0x01;
    private static final int TYPE_ATTRIBUTE = 0x02;
    private static final int TYPE_STRING = 0x03;
    private static final int TYPE_FLOAT = 0x04;
    private static final int TYPE_DIMENSION = 0x05;
    private static final int TYPE_FRACTION = 0x06;
    private static final int TYPE_INT_DEC = 0x10;
    private static final int TYPE_INT_HEX = 0x11;
    private static final int TYPE_INT_BOOLEAN = 0x12;
    private static final int TYPE_FIRST_COLOR_INT = 0x1c;
    private static final int TYPE_LAST_COLOR_INT = 0x1f;

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private BinaryXml() {
    }

    public static final class Attr {
        public String prefix;
        public String local;
        public String value;
        public String nsUri;

        public Attr(String prefix, String local, String value) {
            this.prefix = prefix;
            this.local = local;
            this.value = value;
        }
    }

    public static final class Element {
        public String prefix;
        public String local;
        public String nsUri;
        public final List<Attr> attrs = new ArrayList<>();
        public final List<Element> children = new ArrayList<>();
        public final List<String[]> namespaceDecls = new ArrayList<>();

        public String attr(String localName) {
            for (Attr a : attrs) {
                if (localName.equals(a.local)) return a.value;
            }
            return null;
        }

        public String attr(String prefix, String localName) {
            for (Attr a : attrs) {
                if (localName.equals(a.local)
                        && (prefix == null ? a.prefix == null : prefix.equals(a.prefix))) {
                    return a.value;
                }
            }
            return null;
        }
    }

    public static final class Doc {
        public Element root;
        public final Map<String, String> prefixToUri = new LinkedHashMap<>();
        public final Map<String, String> uriToPrefix = new LinkedHashMap<>();
        public final Map<String, Integer> attrIds = new LinkedHashMap<>();
        public final Map<String, Integer> attrTypes = new LinkedHashMap<>();
    }

    // ================================================================ 解码

    public static String decode(byte[] data) throws Exception {
        return decode(data, false);
    }

    public static String decode(byte[] data, boolean withMetaComment) throws Exception {
        Doc doc = parseBinary(data);
        StringBuilder sb = new StringBuilder(data.length * 2);
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        if (withMetaComment && !doc.attrIds.isEmpty()) {
            sb.append("<!-- vscm-resmap ");
            boolean first = true;
            for (Map.Entry<String, Integer> en : doc.attrIds.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(en.getKey()).append('=').append(Integer.toHexString(en.getValue()));
            }
            sb.append(" -->\n");
        }
        if (withMetaComment && !doc.attrTypes.isEmpty()) {
            sb.append("<!-- vscm-attrtypes ");
            boolean first = true;
            for (Map.Entry<String, Integer> en : doc.attrTypes.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append(en.getKey()).append('=').append(Integer.toHexString(en.getValue()));
            }
            sb.append(" -->\n");
        }
        if (doc.root != null) writeElement(sb, doc.root, doc, 0, true);
        return sb.toString();
    }

    public static Doc parseBinaryDoc(byte[] data) throws Exception {
        return parseBinary(data);
    }

    public static Doc parseText(String xml) throws Exception {
        Doc doc = new Doc();
        if (xml == null) throw new IllegalArgumentException("XML 为空");
        String clean = xml;
        Matcher mm = Pattern.compile("<!--\\s*vscm-resmap\\s+([^>]*?)-->").matcher(xml);
        if (mm.find()) {
            String body = mm.group(1).trim();
            for (String pair : body.split(",")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                try {
                    doc.attrIds.put(pair.substring(0, eq).trim(),
                            (int) Long.parseLong(pair.substring(eq + 1).trim(), 16));
                } catch (Exception ignored) {
                }
            }
        }
        Matcher mt = Pattern.compile("<!--\\s*vscm-attrtypes\\s+([^>]*?)-->").matcher(xml);
        if (mt.find()) {
            String body = mt.group(1).trim();
            for (String pair : body.split(",")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                try {
                    doc.attrTypes.put(pair.substring(0, eq).trim(),
                            (int) Long.parseLong(pair.substring(eq + 1).trim(), 16));
                } catch (Exception ignored) {
                }
            }
        }
        Parser p = new Parser(clean, doc);
        doc.root = p.parse();
        if (doc.root == null) throw new IllegalArgumentException("未找到 XML 根节点");
        resolveNamespaces(doc);
        return doc;
    }

    private static void resolveNamespaces(Doc doc) {
        // parser 已记录 xmlns 声明；同时补齐 android 前缀的默认语义
        if (!doc.prefixToUri.containsKey("android")) {
            doc.prefixToUri.put("android", ANDROID_NS);
            doc.uriToPrefix.put(ANDROID_NS, "android");
        }
        fillNs(doc.root, doc);
    }

    private static void fillNs(Element e, Doc doc) {
        if (e == null) return;
        if (e.prefix != null) e.nsUri = doc.prefixToUri.get(e.prefix);
        for (Attr a : e.attrs) {
            if (a.prefix != null) a.nsUri = doc.prefixToUri.get(a.prefix);
        }
        for (Element c : e.children) fillNs(c, doc);
    }

    private static void writeElement(StringBuilder sb, Element e, Doc doc, int depth, boolean root) {
        indent(sb, depth);
        sb.append('<').append(e.prefix == null ? "" : e.prefix + ":").append(e.local);
        if (root) {
            for (Map.Entry<String, String> en : doc.prefixToUri.entrySet()) {
                sb.append(" xmlns:").append(en.getKey()).append("=\"").append(escape(en.getValue())).append('"');
            }
        }
        for (String[] ns : e.namespaceDecls) {
            sb.append(" xmlns:").append(ns[0]).append("=\"").append(escape(ns[1])).append('"');
        }
        for (Attr a : e.attrs) {
            sb.append(' ').append(a.prefix == null ? "" : a.prefix + ":").append(a.local)
                    .append("=\"").append(escape(a.value == null ? "" : a.value)).append('"');
        }
        if (e.children.isEmpty()) {
            sb.append(" />\n");
        } else {
            sb.append(">\n");
            for (Element c : e.children) writeElement(sb, c, doc, depth + 1, false);
            indent(sb, depth);
            sb.append("</").append(e.prefix == null ? "" : e.prefix + ":").append(e.local).append(">\n");
        }
    }

    private static void indent(StringBuilder sb, int depth) {
        for (int i = 0; i < depth; i++) sb.append("    ");
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&apos;"); break;
                case '\n': out.append("&#10;"); break;
                case '\r': out.append("&#13;"); break;
                case '\t': out.append("&#9;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    private static String unescape(String s) {
        if (s == null || s.indexOf('&') < 0) return s;
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '&') {
                out.append(c);
                continue;
            }
            int semi = s.indexOf(';', i + 1);
            if (semi < 0) {
                out.append(c);
                continue;
            }
            String ent = s.substring(i + 1, semi);
            if ("amp".equals(ent)) out.append('&');
            else if ("lt".equals(ent)) out.append('<');
            else if ("gt".equals(ent)) out.append('>');
            else if ("quot".equals(ent)) out.append('"');
            else if ("apos".equals(ent)) out.append('\'');
            else if (ent.startsWith("#x") || ent.startsWith("#X")) {
                try { out.append((char) Integer.parseInt(ent.substring(2), 16)); }
                catch (Exception ex) { out.append('&').append(ent).append(';'); }
            } else if (ent.startsWith("#")) {
                try { out.append((char) Integer.parseInt(ent.substring(1))); }
                catch (Exception ex) { out.append('&').append(ent).append(';'); }
            } else {
                out.append('&').append(ent).append(';');
            }
            i = semi;
        }
        return out.toString();
    }

    // ================================================================ 二进制解析

    private static Doc parseBinary(byte[] data) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length < 8) throw new IllegalArgumentException("AXML 数据过短");
        int rootType = b.getShort(0) & 0xffff;
        int rootHeader = b.getShort(2) & 0xffff;
        int rootSize = b.getInt(4);
        if (rootType != CHUNK_XML) throw new IllegalArgumentException("不是 Android 二进制 XML");
        if (rootSize <= 0 || rootSize > data.length) rootSize = data.length;

        List<String> strings = new ArrayList<>();
        int[] resourceMap = new int[0];
        Doc doc = new Doc();
        Map<String, String> activeNs = new LinkedHashMap<>();
        List<Element> stack = new ArrayList<>();

        int off = rootHeader;
        while (off + 8 <= rootSize) {
            int type = b.getShort(off) & 0xffff;
            int hs = b.getShort(off + 2) & 0xffff;
            int size = b.getInt(off + 4);
            if (size < 8 || off + size > rootSize) break;
            switch (type) {
                case CHUNK_STRING_POOL:
                    strings = readStringPool(b, off);
                    break;
                case CHUNK_RESOURCE_MAP: {
                    int n = (size - hs) / 4;
                    resourceMap = new int[Math.max(0, n)];
                    for (int i = 0; i < n; i++) resourceMap[i] = b.getInt(off + hs + i * 4);
                    break;
                }
                case CHUNK_START_NS: {
                    int prefixIdx = b.getInt(off + 16);
                    int uriIdx = b.getInt(off + 20);
                    String prefix = str(strings, prefixIdx);
                    String uri = str(strings, uriIdx);
                    if (prefix != null && uri != null) {
                        activeNs.put(prefix, uri);
                        doc.prefixToUri.put(prefix, uri);
                        doc.uriToPrefix.put(uri, prefix);
                    }
                    break;
                }
                case CHUNK_END_NS:
                    break;
                case CHUNK_START_ELEMENT: {
                    int nsIdx = b.getInt(off + 16);
                    int nameIdx = b.getInt(off + 20);
                    int attrStart = b.getShort(off + 24) & 0xffff;
                    int attrSize = b.getShort(off + 26) & 0xffff;
                    int attrCount = b.getShort(off + 28) & 0xffff;
                    Element e = new Element();
                    e.nsUri = nsIdx == 0xffffffff ? null : str(strings, nsIdx);
                    e.local = str(strings, nameIdx);
                    if (e.local == null) e.local = "";
                    if (e.nsUri != null) e.prefix = findPrefix(activeNs, e.nsUri);
                    int attrsBase = off + 16 + attrStart;
                    for (int i = 0; i < attrCount; i++) {
                        int p = attrsBase + i * attrSize;
                        if (p + 20 > off + size) break;
                        int ans = b.getInt(p);
                        int aname = b.getInt(p + 4);
                        int raw = b.getInt(p + 8);
                        int dataType = b.get(p + 15) & 0xff;
                        int val = b.getInt(p + 16);
                        String uri = ans == 0xffffffff ? null : str(strings, ans);
                        String local = str(strings, aname);
                        String prefix = uri == null ? null : findPrefix(activeNs, uri);
                        if (prefix == null && uri != null) {
                            prefix = doc.uriToPrefix.get(uri);
                            if (prefix == null) {
                                prefix = "ns" + (doc.prefixToUri.size() + 1);
                                doc.prefixToUri.put(prefix, uri);
                                doc.uriToPrefix.put(uri, prefix);
                            }
                        }
                        String value = decodeAttrValue(strings, raw, dataType, val);
                        Attr a = new Attr(prefix, local == null ? "" : local, value);
                        e.attrs.add(a);
                        if (aname >= 0 && aname < resourceMap.length && resourceMap[aname] != 0 && local != null) {
                            doc.attrIds.put(local, resourceMap[aname]);
                        }
                        if (local != null && !local.isEmpty()) doc.attrTypes.put(local, dataType);
                    }
                    if (!stack.isEmpty()) stack.get(stack.size() - 1).children.add(e);
                    else if (doc.root == null) doc.root = e;
                    stack.add(e);
                    break;
                }
                case CHUNK_END_ELEMENT:
                    if (!stack.isEmpty()) stack.remove(stack.size() - 1);
                    break;
                case CHUNK_CDATA:
                    break;
                default:
                    break;
            }
            off += size;
        }
        return doc;
    }

    private static String findPrefix(Map<String, String> activeNs, String uri) {
        for (Map.Entry<String, String> en : activeNs.entrySet()) {
            if (uri.equals(en.getValue())) return en.getKey();
        }
        return null;
    }

    private static String decodeAttrValue(List<String> strings, int raw, int dataType, int data) {
        if (raw != 0xffffffff) {
            String s = str(strings, raw);
            if (s != null) return s;
        }
        switch (dataType) {
            case TYPE_STRING: return str(strings, data) == null ? "" : str(strings, data);
            case TYPE_REFERENCE: return "@0x" + String.format("%08x", data);
            case TYPE_ATTRIBUTE: return "?0x" + String.format("%08x", data);
            case TYPE_INT_DEC: return Integer.toString(data);
            case TYPE_INT_HEX: return "0x" + Integer.toHexString(data);
            case TYPE_INT_BOOLEAN: return data != 0 ? "true" : "false";
            case TYPE_FLOAT: return Float.toString(Float.intBitsToFloat(data));
            case TYPE_NULL: return data == 1 ? "" : "@null";
            default:
                if (dataType >= TYPE_FIRST_COLOR_INT && dataType <= TYPE_LAST_COLOR_INT) {
                    return "#" + String.format("%08x", data);
                }
                return "raw:0x" + String.format("%08x", data);
        }
    }

    private static String str(List<String> strings, int idx) {
        if (idx < 0 || idx >= strings.size()) return null;
        return strings.get(idx);
    }

    private static List<String> readStringPool(ByteBuffer b, int off) throws Exception {
        int hs = b.getShort(off + 2) & 0xffff;
        int size = b.getInt(off + 4);
        int count = b.getInt(off + 8);
        int styleCount = b.getInt(off + 12);
        int flags = b.getInt(off + 16);
        int stringsStart = b.getInt(off + 20);
        boolean utf8 = (flags & 0x100) != 0;
        List<String> out = new ArrayList<>(count);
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
                    out.add(decodeMutf8(bytes));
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

    private static int skipUtf8Len(ByteBuffer b, int p, boolean twoLen) {
        int c = b.get(p) & 0xff;
        p += 1;
        if ((c & 0x80) != 0) p += 1;
        if (twoLen) {
            int bc = b.get(p) & 0xff;
            p += 1;
            if ((bc & 0x80) != 0) p += 1;
        }
        return p;
    }

    private static int skipUtf16Len(ByteBuffer b, int p, boolean ignored) {
        int c = b.getShort(p) & 0xffff;
        p += 2;
        if ((c & 0x8000) != 0) p += 2;
        return p;
    }

    private static int[] readLen8(ByteBuffer b, int p) {
        int c = b.get(p) & 0xff;
        p += 1;
        if ((c & 0x80) == 0) return new int[]{c, p};
        int lo = b.get(p) & 0xff;
        p += 1;
        return new int[]{((c & 0x7f) << 8) | lo, p};
    }

    private static int[] readLen16(ByteBuffer b, int p) {
        int c = b.getShort(p) & 0xffff;
        p += 2;
        if ((c & 0x8000) == 0) return new int[]{c, p};
        int lo = b.getShort(p) & 0xffff;
        p += 2;
        int len = ((c & 0x7fff) << 16) | lo;
        return new int[]{len, p};
    }

    private static String decodeMutf8(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length);
        int i = 0;
        while (i < bytes.length) {
            int a = bytes[i++] & 0xff;
            if (a == 0) break;
            if (a < 0x80) {
                sb.append((char) a);
            } else if ((a & 0xe0) == 0xc0 && i < bytes.length) {
                int b2 = bytes[i++] & 0xff;
                sb.append((char) (((a & 0x1f) << 6) | (b2 & 0x3f)));
            } else if ((a & 0xf0) == 0xe0 && i + 1 < bytes.length) {
                int b2 = bytes[i++] & 0xff;
                int b3 = bytes[i++] & 0xff;
                sb.append((char) (((a & 0x0f) << 12) | ((b2 & 0x3f) << 6) | (b3 & 0x3f)));
            } else {
                sb.append('?');
            }
        }
        return sb.toString();
    }

    // ================================================================ 文本 XML 解析

    private static final class Parser {
        final String s;
        int pos;
        final Doc doc;

        Parser(String s, Doc doc) {
            this.s = s;
            this.doc = doc;
        }

        Element parse() throws Exception {
            skipMisc();
            if (pos >= s.length() || s.charAt(pos) != '<') return null;
            Element root = parseElement();
            return root;
        }

        void skipMisc() {
            while (true) {
                skipWs();
                if (startsWith("<!--")) {
                    int end = s.indexOf("-->", pos + 4);
                    pos = end < 0 ? s.length() : end + 3;
                } else if (startsWith("<?")) {
                    int end = s.indexOf("?>", pos + 2);
                    pos = end < 0 ? s.length() : end + 2;
                } else if (startsWith("<!DOCTYPE")) {
                    int end = s.indexOf('>', pos + 9);
                    pos = end < 0 ? s.length() : end + 1;
                } else {
                    break;
                }
            }
        }

        void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }

        boolean startsWith(String p) {
            return s.regionMatches(pos, p, 0, p.length());
        }

        String readName() {
            int st = pos;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (Character.isWhitespace(c) || c == '=' || c == '/' || c == '>' || c == '<') break;
                pos++;
            }
            return s.substring(st, pos);
        }

        String readQuoted() {
            if (pos >= s.length()) return "";
            char q = s.charAt(pos);
            if (q != '"' && q != '\'') return "";
            pos++;
            int st = pos;
            while (pos < s.length() && s.charAt(pos) != q) pos++;
            String raw = s.substring(st, pos);
            if (pos < s.length()) pos++;
            return unescape(raw);
        }

        Element parseElement() throws Exception {
            if (pos >= s.length() || s.charAt(pos) != '<') return null;
            pos++;
            String qname = readName();
            Element e = new Element();
            int colon = qname.indexOf(':');
            if (colon > 0) {
                e.prefix = qname.substring(0, colon);
                e.local = qname.substring(colon + 1);
            } else {
                e.local = qname;
            }
            while (true) {
                skipWs();
                if (pos >= s.length()) break;
                if (startsWith("/>")) {
                    pos += 2;
                    applyNs(e, false);
                    return e;
                }
                if (s.charAt(pos) == '>') {
                    pos++;
                    break;
                }
                String an = readName();
                if (an.isEmpty()) {
                    pos++;
                    continue;
                }
                skipWs();
                if (pos < s.length() && s.charAt(pos) == '=') {
                    pos++;
                    skipWs();
                }
                String av = readQuoted();
                int ac = an.indexOf(':');
                if (an.equals("xmlns") || an.startsWith("xmlns:")) {
                    String pfx = an.startsWith("xmlns:") ? an.substring(6) : "";
                    e.namespaceDecls.add(new String[]{pfx, av});
                } else if (ac > 0) {
                    e.attrs.add(new Attr(an.substring(0, ac), an.substring(ac + 1), av));
                } else {
                    e.attrs.add(new Attr(null, an, av));
                }
            }
            int savedPos = pos;
            boolean empty = true;
            while (true) {
                skipMisc();
                if (pos >= s.length()) break;
                if (startsWith("</")) {
                    pos += 2;
                    String close = readName();
                    int gt = s.indexOf('>', pos);
                    pos = gt < 0 ? s.length() : gt + 1;
                    break;
                }
                if (s.charAt(pos) == '<') {
                    Element child = parseElement();
                    if (child != null) {
                        e.children.add(child);
                        empty = false;
                    } else {
                        pos++;
                    }
                } else {
                    int next = s.indexOf('<', pos);
                    pos = next < 0 ? s.length() : next;
                }
            }
            applyNs(e, false);
            return e;
        }

        void applyNs(Element e, boolean ignored) {
            for (String[] ns : e.namespaceDecls) {
                if (ns[0] != null && !ns[0].isEmpty()) {
                    doc.prefixToUri.put(ns[0], ns[1]);
                    doc.uriToPrefix.put(ns[1], ns[0]);
                }
            }
        }
    }

    // ================================================================ 编码

    private static final class AttrValue {
        int type;
        int data;
        int raw;
        String str;
    }

    public static byte[] encode(String xml) throws Exception {
        Doc doc = parseText(xml);
        if (doc.root == null) throw new IllegalArgumentException("缺少根节点");
        return encode(doc);
    }

    public static byte[] encode(Doc doc) throws Exception {
        // 1. 收集需要放进资源映射表的属性名（保留原映射 + android.R.attr 完整表）
        LinkedHashMap<String, Integer> resIds = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> en : doc.attrIds.entrySet()) resIds.put(en.getKey(), en.getValue());
        List<Element> all = new ArrayList<>();
        collect(doc.root, all);
        for (Element e : all) {
            for (Attr a : e.attrs) {
                String name = a.local;
                if (name == null || name.isEmpty()) continue;
                int id = resIds.containsKey(name) ? resIds.get(name) : AndroidAttrs.id(name);
                // 资源映射只对 android: 命名空间或原本带资源 ID 的属性有意义
                boolean androidAttr = ANDROID_NS.equals(a.nsUri) || "android".equals(a.prefix);
                if (id != 0 && (androidAttr || resIds.containsKey(name))) {
                    resIds.put(name, id);
                }
            }
        }

        // 2. 建立字符串池：先放带资源 ID 的属性名，再放其余字符串
        LinkedHashMap<String, Integer> pool = new LinkedHashMap<>();
        List<Integer> resourceMap = new ArrayList<>();
        for (Map.Entry<String, Integer> en : resIds.entrySet()) {
            pool.put(en.getKey(), pool.size());
            resourceMap.add(en.getValue());
        }
        // 触发所有字符串入池
        collectPool(doc, pool);
        // 重新确认资源映射长度等于前置属性名数量
        int front = resIds.size();
        if (resourceMap.size() > front) resourceMap = new ArrayList<>(resourceMap.subList(0, front));

        // 3. 序列化字符串池
        List<String> strings = new ArrayList<>(pool.keySet());
        byte[] stringPool = buildStringPool(strings);

        // 4. 构建 XML 块
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        // 命名空间开始块
        for (Map.Entry<String, String> en : doc.prefixToUri.entrySet()) {
            writeNsChunk(body, CHUNK_START_NS, idx(pool, en.getKey()), idx(pool, en.getValue()));
        }
        writeElementBinary(body, doc.root, doc, pool);
        // 命名空间结束块（逆序）
        List<Map.Entry<String, String>> nsList = new ArrayList<>(doc.prefixToUri.entrySet());
        for (int i = nsList.size() - 1; i >= 0; i--) {
            Map.Entry<String, String> en = nsList.get(i);
            writeNsChunk(body, CHUNK_END_NS, idx(pool, en.getKey()), idx(pool, en.getValue()));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // 根块头
        int resMapSize = 8 + resourceMap.size() * 4;
        int total = 8 + stringPool.length + resMapSize + body.size();
        writeShort(out, CHUNK_XML);
        writeShort(out, 8);
        writeInt(out, total);
        out.write(stringPool);
        if (!resourceMap.isEmpty()) {
            writeShort(out, CHUNK_RESOURCE_MAP);
            writeShort(out, 8);
            writeInt(out, resMapSize);
            for (Integer id : resourceMap) writeInt(out, id);
        }
        out.write(body.toByteArray());
        return out.toByteArray();
    }

    private static void collect(Element e, List<Element> out) {
        if (e == null) return;
        out.add(e);
        for (Element c : e.children) collect(c, out);
    }

    private static void collectPool(Doc doc, LinkedHashMap<String, Integer> pool) {
        for (Map.Entry<String, String> ns : doc.prefixToUri.entrySet()) {
            addPool(pool, ns.getKey());
            addPool(pool, ns.getValue());
        }
        collectPoolElement(doc.root, doc, pool);
    }

    private static void collectPoolElement(Element e, Doc doc, LinkedHashMap<String, Integer> pool) {
        if (e == null) return;
        if (e.prefix != null && e.nsUri != null) {
            addPool(pool, e.prefix);
            addPool(pool, e.nsUri);
        }
        addPool(pool, e.local);
        for (Attr a : e.attrs) {
            if (a.prefix != null && a.nsUri != null) {
                addPool(pool, a.prefix);
                addPool(pool, a.nsUri);
            }
            addPool(pool, a.local);
            AttrValue av = makeAttrValue(a.value == null ? "" : a.value, attrTypeHint(doc, a));
            if (av.str != null) addPool(pool, av.str);
        }
        for (Element c : e.children) collectPoolElement(c, doc, pool);
    }

    private static void addPool(Map<String, Integer> pool, String s) {
        if (s == null) return;
        if (!pool.containsKey(s)) pool.put(s, pool.size());
    }

    private static int idx(Map<String, Integer> pool, String s) {
        Integer v = pool.get(s);
        if (v == null) {
            v = pool.size();
            pool.put(s, v);
        }
        return v;
    }

    private static int attrTypeHint(Doc doc, Attr a) {
        if (doc == null || a == null || a.local == null) return -1;
        Integer v = doc.attrTypes.get(a.local);
        return v == null ? -1 : v;
    }

    private static AttrValue makeAttrValue(String val, int hint) {
        AttrValue av = new AttrValue();
        if (val == null) val = "";
        if (hint == TYPE_STRING) {
            av.type = TYPE_STRING;
            av.str = val;
            av.raw = -1;
            return av;
        }
        if (hint == TYPE_INT_BOOLEAN) {
            av.type = TYPE_INT_BOOLEAN;
            av.data = ("true".equalsIgnoreCase(val) || "1".equals(val.trim())) ? 0xffffffff : 0;
            av.raw = -1;
            return av;
        }
        if (hint == TYPE_REFERENCE) {
            av.type = TYPE_REFERENCE;
            av.data = parseNum(val.startsWith("@") ? val.substring(1) : val);
            av.raw = -1;
            return av;
        }
        if (hint == TYPE_ATTRIBUTE) {
            av.type = TYPE_ATTRIBUTE;
            av.data = parseNum(val.startsWith("?") ? val.substring(1) : val);
            av.raw = -1;
            return av;
        }
        if (hint == TYPE_FLOAT) {
            av.type = TYPE_FLOAT;
            try { av.data = Float.floatToIntBits(Float.parseFloat(val.trim())); } catch (Exception e) { av.data = 0; }
            av.raw = -1;
            return av;
        }
        if (hint == TYPE_INT_DEC || hint == TYPE_INT_HEX || (hint >= TYPE_FIRST_COLOR_INT && hint <= TYPE_LAST_COLOR_INT)) {
            av.type = hint;
            String t = val.trim();
            try {
                if (hint >= TYPE_FIRST_COLOR_INT && hint <= TYPE_LAST_COLOR_INT) {
                    String h = t.startsWith("#") ? t.substring(1) : t;
                    long n = Long.parseLong(h, 16);
                    if (h.length() == 6) n |= 0xff000000L;
                    else if (h.length() == 8) { /* same */ }
                    else if (h.length() == 4) {
                        int a = Integer.parseInt(h.substring(0, 1), 16);
                        int r = Integer.parseInt(h.substring(1, 2), 16);
                        int g = Integer.parseInt(h.substring(2, 3), 16);
                        int b = Integer.parseInt(h.substring(3, 4), 16);
                        n = ((long) (a * 17) << 24) | ((long) r * 17 << 16) | ((long) g * 17 << 8) | ((long) b * 17);
                    } else if (h.length() == 3) {
                        int r = Integer.parseInt(h.substring(0, 1), 16);
                        int g = Integer.parseInt(h.substring(1, 2), 16);
                        int b = Integer.parseInt(h.substring(2, 3), 16);
                        n = 0xff000000L | ((long) r * 17 << 16) | ((long) g * 17 << 8) | ((long) b * 17);
                    }
                    av.data = (int) n;
                } else if (hint == TYPE_INT_HEX) {
                    av.data = (int) Long.parseLong(t.startsWith("0x") || t.startsWith("0X") ? t.substring(2) : t, 16);
                } else {
                    av.data = (int) Long.parseLong(t);
                }
            } catch (Exception e) { av.data = 0; }
            av.raw = -1;
            return av;
        }
        if (hint == TYPE_NULL) {
            av.type = TYPE_NULL;
            av.data = val.isEmpty() ? 1 : 0;
            av.raw = -1;
            return av;
        }
        if ("true".equalsIgnoreCase(val) || "false".equalsIgnoreCase(val)) {
            av.type = TYPE_INT_BOOLEAN;
            av.data = "true".equalsIgnoreCase(val) ? 0xffffffff : 0;
            av.raw = -1;
        } else if (val.startsWith("@")) {
            av.type = TYPE_REFERENCE;
            av.data = parseNum(val.substring(1));
            av.raw = -1;
        } else if (val.startsWith("?")) {
            av.type = TYPE_ATTRIBUTE;
            av.data = parseNum(val.substring(1));
            av.raw = -1;
        } else if (val.startsWith("#")) {
            String h = val.substring(1);
            try {
                av.data = (int) Long.parseLong(h, 16);
            } catch (Exception e) {
                av.data = 0;
            }
            if (h.length() == 3 || h.length() == 4) {
                int r = Integer.parseInt(h.substring(0, 1), 16);
                int g = Integer.parseInt(h.substring(1, 2), 16);
                int b = Integer.parseInt(h.substring(2, 3), 16);
                int alpha = h.length() == 4 ? Integer.parseInt(h.substring(3, 4), 16) : 0xf;
                av.data = (alpha << 28) | (r << 20) | (g << 12) | (b << 8);
            } else if (h.length() == 6) {
                av.data = 0xff000000 | (int) Long.parseLong(h, 16);
            }
            av.type = h.length() <= 4 ? 0x1e : (h.length() == 6 ? 0x1d : 0x1c);
            av.raw = -1;
        } else if (val.startsWith("raw:0x")) {
            av.type = TYPE_INT_HEX;
            av.data = (int) Long.parseLong(val.substring(6), 16);
            av.raw = -1;
        } else if (val.startsWith("0x") || val.startsWith("0X")) {
            av.type = TYPE_INT_HEX;
            try { av.data = (int) Long.parseLong(val.substring(2), 16); } catch (Exception e) { av.data = 0; }
            av.raw = -1;
        } else if (val.matches("[-+]?\\d+")) {
            av.type = TYPE_INT_DEC;
            try { av.data = (int) Long.parseLong(val); } catch (Exception e) { av.data = 0; }
            av.raw = -1;
        } else if (val.matches("[-+]?(\\d+\\.\\d*|\\.\\d+)([eE][-+]?\\d+)?")) {
            av.type = TYPE_FLOAT;
            try { av.data = Float.floatToIntBits(Float.parseFloat(val)); } catch (Exception e) { av.data = 0; }
            av.raw = -1;
        } else {
            av.type = TYPE_STRING;
            av.str = val;
            av.raw = -1;
        }
        return av;
    }

    private static int parseNum(String s) {
        try {
            String t = s.trim();
            if (t.startsWith("0x") || t.startsWith("0X")) return (int) Long.parseLong(t.substring(2), 16);
            return (int) Long.parseLong(t);
        } catch (Exception e) {
            return 0;
        }
    }

    private static void writeElementBinary(ByteArrayOutputStream out, Element e, Doc doc,
                                           Map<String, Integer> pool) throws Exception {
        // 起始标签
        int attrCount = e.attrs.size();
        int chunkSize = 16 + 20 + attrCount * 20;
        writeShort(out, CHUNK_START_ELEMENT);
        writeShort(out, 16);
        writeInt(out, chunkSize);
        writeInt(out, 1);       // lineNumber
        writeInt(out, -1);      // comment
        writeInt(out, -1);      // ns
        writeInt(out, idx(pool, e.local));
        writeShort(out, 20);    // attributeStart（相对 attrExt 起点）
        writeShort(out, 20);    // attributeSize
        writeShort(out, attrCount);
        writeShort(out, 0);     // idIndex
        writeShort(out, 0);     // classIndex
        writeShort(out, 0);     // styleIndex
        for (Attr a : e.attrs) {
            AttrValue av = makeAttrValue(a.value == null ? "" : a.value, attrTypeHint(doc, a));
            int ns = a.nsUri == null ? -1 : idx(pool, a.nsUri);
            int nameIdx = idx(pool, a.local);
            int rawIdx = -1;
            if (av.type == TYPE_STRING) rawIdx = idx(pool, av.str);
            writeInt(out, ns);
            writeInt(out, nameIdx);
            writeInt(out, rawIdx);
            writeShort(out, 8); // typedValue.size
            out.write(0);       // res0
            out.write(av.type);
            writeInt(out, av.type == TYPE_STRING ? idx(pool, av.str) : av.data);
        }
        for (Element c : e.children) writeElementBinary(out, c, doc, pool);
        // 结束标签
        writeShort(out, CHUNK_END_ELEMENT);
        writeShort(out, 16);
        writeInt(out, 24);
        writeInt(out, 1);
        writeInt(out, -1);
        writeInt(out, -1);
        writeInt(out, idx(pool, e.local));
    }

    private static void writeNsChunk(ByteArrayOutputStream out, int type, int prefixIdx, int uriIdx) throws Exception {
        writeShort(out, type);
        writeShort(out, 16);
        writeInt(out, 24);
        writeInt(out, 1);
        writeInt(out, -1);
        writeInt(out, prefixIdx);
        writeInt(out, uriIdx);
    }

    private static byte[] buildStringPool(List<String> strings) throws Exception {
        int count = strings.size();
        int headerSize = 28;
        int offsetsSize = count * 4;
        int stringsStart = headerSize + offsetsSize;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int[] offsets = new int[count];
        for (int i = 0; i < count; i++) {
            offsets[i] = data.size();
            String str = strings.get(i);
            if (str == null) str = "";
            int len = str.length();
            if (len > 0x7fff) {
                writeShort(data, 0x8000 | (len & 0x7fff));
                writeShort(data, (len >>> 15) & 0xffff);
            } else {
                writeShort(data, len);
            }
            for (int k = 0; k < len; k++) writeShort(data, str.charAt(k));
            writeShort(data, 0);
            while ((data.size() & 3) != 0) data.write(0);
        }
        int total = stringsStart + data.size();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeShort(out, CHUNK_STRING_POOL);
        writeShort(out, headerSize);
        writeInt(out, total);
        writeInt(out, count);
        writeInt(out, 0);
        writeInt(out, 0);
        writeInt(out, stringsStart);
        writeInt(out, 0);
        for (int o : offsets) writeInt(out, o);
        out.write(data.toByteArray());
        return out.toByteArray();
    }

    private static void writeShort(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >>> 8) & 0xff);
    }

    private static void writeInt(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >>> 8) & 0xff);
        out.write((v >>> 16) & 0xff);
        out.write((v >>> 24) & 0xff);
    }
}