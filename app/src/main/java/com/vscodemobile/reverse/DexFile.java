package com.vscodemobile.reverse;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 纯 Java 的 DEX 解析器与 Smali 反汇编器（无外部依赖）。
 * 支持读取 classes*.dex 的类、字段、方法、代码区，输出可读 Smali 文件，
 * 并提供类名 / 方法名 / 字符串搜索，用于 APK 逆向工坊的离线反编译管理器。
 */
public final class DexFile {

    private static final String[] OP = new String[256];
    private static final char[] FMT = new char[256];

    private static void op(int code, String name, String fmt) {
        OP[code] = name;
        FMT[code] = fmt.charAt(0);
    }

    private static void seq(int start, String fmt, String... names) {
        for (int i = 0; i < names.length; i++) op(start + i, names[i], fmt);
    }

    static {
        Arrays.fill(OP, "unused");
        Arrays.fill(FMT, '0');
        op(0x00, "nop", "10x");
        op(0x01, "move", "12x");
        op(0x02, "move/from16", "22x");
        op(0x03, "move/16", "32x");
        op(0x04, "move-wide", "12x");
        op(0x05, "move-wide/from16", "22x");
        op(0x06, "move-wide/16", "32x");
        op(0x07, "move-object", "12x");
        op(0x08, "move-object/from16", "22x");
        op(0x09, "move-object/16", "32x");
        op(0x0a, "move-result", "11x");
        op(0x0b, "move-result-wide", "11x");
        op(0x0c, "move-result-object", "11x");
        op(0x0d, "move-exception", "11x");
        op(0x0e, "return-void", "10x");
        op(0x0f, "return", "11x");
        op(0x10, "return-wide", "11x");
        op(0x11, "return-object", "11x");
        op(0x12, "const/4", "11n");
        op(0x13, "const/16", "21s");
        op(0x14, "const", "31i");
        op(0x15, "const/high16", "21h");
        op(0x16, "const-wide/16", "21s");
        op(0x17, "const-wide/32", "31i");
        op(0x18, "const-wide", "51l");
        op(0x19, "const-wide/high16", "21h");
        op(0x1a, "const-string", "21c");
        op(0x1b, "const-string/jumbo", "31c");
        op(0x1c, "const-class", "21c");
        op(0x1d, "monitor-enter", "11x");
        op(0x1e, "monitor-exit", "11x");
        op(0x1f, "check-cast", "21c");
        op(0x20, "instance-of", "22c");
        op(0x21, "array-length", "12x");
        op(0x22, "new-instance", "21c");
        op(0x23, "new-array", "22c");
        op(0x24, "filled-new-array", "35c");
        op(0x25, "filled-new-array/range", "3rc");
        op(0x26, "fill-array-data", "31t");
        op(0x27, "throw", "11x");
        op(0x28, "goto", "10t");
        op(0x29, "goto/16", "20t");
        op(0x2a, "goto/32", "30t");
        op(0x2b, "packed-switch", "31t");
        op(0x2c, "sparse-switch", "31t");
        seq(0x2d, "23x", "cmpl-float", "cmpg-float", "cmpl-double", "cmpg-double", "cmp-long");
        seq(0x32, "22t", "if-eq", "if-ne", "if-lt", "if-ge", "if-gt", "if-le");
        seq(0x38, "21t", "if-eqz", "if-nez", "if-ltz", "if-gez", "if-gtz", "if-lez");
        seq(0x44, "23x", "aget", "aget-wide", "aget-object", "aget-boolean", "aget-byte",
                "aget-char", "aget-short", "aput", "aput-wide", "aput-object", "aput-boolean",
                "aput-byte", "aput-char", "aput-short");
        seq(0x52, "22c", "iget", "iget-wide", "iget-object", "iget-boolean", "iget-byte",
                "iget-char", "iget-short", "iput", "iput-wide", "iput-object", "iput-boolean",
                "iput-byte", "iput-char", "iput-short");
        seq(0x60, "21c", "sget", "sget-wide", "sget-object", "sget-boolean", "sget-byte",
                "sget-char", "sget-short", "sput", "sput-wide", "sput-object", "sput-boolean",
                "sput-byte", "sput-char", "sput-short");
        seq(0x6e, "35c", "invoke-virtual", "invoke-super", "invoke-direct", "invoke-static", "invoke-interface");
        seq(0x74, "3rc", "invoke-virtual/range", "invoke-super/range", "invoke-direct/range",
                "invoke-static/range", "invoke-interface/range");
        seq(0x7b, "12x", "neg-int", "not-int", "neg-long", "not-long", "neg-float", "neg-double",
                "int-to-long", "int-to-float", "int-to-double", "long-to-int", "long-to-float",
                "long-to-double", "float-to-int", "float-to-long", "float-to-double",
                "double-to-int", "double-to-long", "double-to-float", "int-to-byte", "int-to-char", "int-to-short");
        seq(0x90, "23x", "add-int", "sub-int", "mul-int", "div-int", "rem-int", "and-int",
                "or-int", "xor-int", "shl-int", "shr-int", "ushr-int", "add-long", "sub-long",
                "mul-long", "div-long", "rem-long", "and-long", "or-long", "xor-long", "shl-long",
                "shr-long", "ushr-long", "add-float", "sub-float", "mul-float", "div-float",
                "rem-float", "add-double", "sub-double", "mul-double", "div-double", "rem-double");
        seq(0xb0, "12x", "add-int/2addr", "sub-int/2addr", "mul-int/2addr", "div-int/2addr",
                "rem-int/2addr", "and-int/2addr", "or-int/2addr", "xor-int/2addr", "shl-int/2addr",
                "shr-int/2addr", "ushr-int/2addr", "add-long/2addr", "sub-long/2addr", "mul-long/2addr",
                "div-long/2addr", "rem-long/2addr", "and-long/2addr", "or-long/2addr", "xor-long/2addr",
                "shl-long/2addr", "shr-long/2addr", "ushr-long/2addr", "add-float/2addr", "sub-float/2addr",
                "mul-float/2addr", "div-float/2addr", "rem-float/2addr", "add-double/2addr",
                "sub-double/2addr", "mul-double/2addr", "div-double/2addr", "rem-double/2addr");
        seq(0xd0, "22s", "add-int/lit16", "rsub-int", "mul-int/lit16", "div-int/lit16", "rem-int/lit16",
                "and-int/lit16", "or-int/lit16", "xor-int/lit16");
        seq(0xd8, "22b", "add-int/lit8", "rsub-int/lit8", "mul-int/lit8", "div-int/lit8", "rem-int/lit8",
                "and-int/lit8", "or-int/lit8", "xor-int/lit8", "shl-int/lit8", "shr-int/lit8", "ushr-int/lit8");
        op(0xfa, "invoke-polymorphic", "45c");
        op(0xfb, "invoke-polymorphic/range", "4rc");
        op(0xfc, "invoke-custom", "35c");
        op(0xfd, "invoke-custom/range", "3rc");
        op(0xfe, "const-method-handle", "21c");
        op(0xff, "const-method-type", "21c");
    }

    // ================================================================ 数据结构

    public static final class MethodInfo {
        public String classDesc;
        public String name;
        public String descriptor;
        public int access;
        public int codeOff;
        public String smaliLine() {
            return classDesc + "->" + name + descriptor;
        }
    }

    public static final class FieldInfo {
        public String classDesc;
        public String name;
        public String typeDesc;
        public int access;
        public String ref() {
            return classDesc + "->" + name + ":" + typeDesc;
        }
    }

    public static final class ClassInfo {
        public String descriptor;
        public String superDesc;
        public String sourceFile;
        public int access;
        public final List<FieldInfo> fields = new ArrayList<>();
        public final List<MethodInfo> methods = new ArrayList<>();
    }

    public interface Progress {
        void onStep(String message);
    }

    private final byte[] data;
    private final ByteBuffer buf;
    private final int stringIdsSize, stringIdsOff;
    private final int typeIdsSize, typeIdsOff;
    private final int protoIdsSize, protoIdsOff;
    private final int fieldIdsSize, fieldIdsOff;
    private final int methodIdsSize, methodIdsOff;
    private final int classDefsSize, classDefsOff;
    private final String[] strings;
    private final String[] types;
    private final String[] protos;
    private final String[] fieldRefs;
    private final String[] methodRefs;

    private ClassInfo[] cachedClasses;

    public DexFile(byte[] data) {
        if (data == null || data.length < 0x70) throw new IllegalArgumentException("DEX 数据过短");
        this.data = data;
        this.buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.get(0) != 'd' || buf.get(1) != 'e' || buf.get(2) != 'x' || buf.get(3) != '\n') {
            throw new IllegalArgumentException("不是合法的 DEX 文件");
        }
        int endian = buf.getInt(0x28);
        if (endian != 0x12345678) throw new IllegalArgumentException("仅支持小端 DEX");
        stringIdsSize = buf.getInt(0x38);
        stringIdsOff = buf.getInt(0x3c);
        typeIdsSize = buf.getInt(0x40);
        typeIdsOff = buf.getInt(0x44);
        protoIdsSize = buf.getInt(0x48);
        protoIdsOff = buf.getInt(0x4c);
        fieldIdsSize = buf.getInt(0x50);
        fieldIdsOff = buf.getInt(0x54);
        methodIdsSize = buf.getInt(0x58);
        methodIdsOff = buf.getInt(0x5c);
        classDefsSize = buf.getInt(0x60);
        classDefsOff = buf.getInt(0x64);

        strings = new String[stringIdsSize];
        for (int i = 0; i < stringIdsSize; i++) {
            int off = buf.getInt(stringIdsOff + i * 4);
            strings[i] = readString(off);
        }
        types = new String[typeIdsSize];
        for (int i = 0; i < typeIdsSize; i++) {
            int idx = buf.getInt(typeIdsOff + i * 4);
            types[i] = str(idx);
        }
        protos = new String[protoIdsSize];
        for (int i = 0; i < protoIdsSize; i++) {
            int base = protoIdsOff + i * 12;
            int retType = buf.getInt(base + 4);
            int paramsOff = buf.getInt(base + 8);
            StringBuilder sb = new StringBuilder("(");
            if (paramsOff != 0) {
                int n = buf.getInt(paramsOff);
                for (int k = 0; k < n; k++) {
                    int tid = buf.getShort(paramsOff + 4 + k * 2) & 0xffff;
                    sb.append(type(tid));
                }
            }
            sb.append(')').append(type(retType));
            protos[i] = sb.toString();
        }
        fieldRefs = new String[fieldIdsSize];
        for (int i = 0; i < fieldIdsSize; i++) {
            int base = fieldIdsOff + i * 8;
            int cls = buf.getShort(base) & 0xffff;
            int typ = buf.getShort(base + 2) & 0xffff;
            int nameIdx = buf.getInt(base + 4);
            fieldRefs[i] = type(cls) + "->" + str(nameIdx) + ":" + type(typ);
        }
        methodRefs = new String[methodIdsSize];
        for (int i = 0; i < methodIdsSize; i++) {
            int base = methodIdsOff + i * 8;
            int cls = buf.getShort(base) & 0xffff;
            int proto = buf.getShort(base + 2) & 0xffff;
            int nameIdx = buf.getInt(base + 4);
            methodRefs[i] = type(cls) + "->" + str(nameIdx) + proto(proto);
        }
    }

    public int classCount() {
        return classDefsSize;
    }

    public int methodCount() {
        return methodIdsSize;
    }

    public int fieldCount() {
        return fieldIdsSize;
    }

    public int stringCount() {
        return stringIdsSize;
    }

    public String[] strings() {
        return strings;
    }

    public ClassInfo[] classes() {
        if (cachedClasses != null) return cachedClasses;
        ClassInfo[] out = new ClassInfo[classDefsSize];
        for (int i = 0; i < classDefsSize; i++) {
            int base = classDefsOff + i * 32;
            if (base + 32 > data.length) break;
            ClassInfo ci = new ClassInfo();
            ci.descriptor = type(buf.getInt(base));
            int superIdx = buf.getInt(base + 8);
            ci.superDesc = superIdx == 0xffffffff ? null : type(superIdx);
            int srcIdx = buf.getInt(base + 16);
            ci.sourceFile = srcIdx == 0xffffffff ? null : str(srcIdx);
            ci.access = buf.getInt(base + 4);
            int classDataOff = buf.getInt(base + 24);
            if (classDataOff != 0) {
                try {
                    readClassData(ci, classDataOff);
                } catch (Exception ignored) {
                }
            }
            out[i] = ci;
        }
        cachedClasses = out;
        return out;
    }

    private void readClassData(ClassInfo ci, int off) {
        int[] p = new int[]{off};
        int staticFields = uleb(p);
        int instanceFields = uleb(p);
        int directMethods = uleb(p);
        int virtualMethods = uleb(p);
        int fidx = 0;
        for (int i = 0; i < staticFields + instanceFields; i++) {
            fidx += uleb(p);
            int flags = uleb(p);
            if (fidx >= 0 && fidx < fieldIdsSize) {
                FieldInfo f = new FieldInfo();
                int base = fieldIdsOff + fidx * 8;
                f.classDesc = type(buf.getShort(base) & 0xffff);
                f.typeDesc = type(buf.getShort(base + 2) & 0xffff);
                f.name = str(buf.getInt(base + 4));
                f.access = flags;
                ci.fields.add(f);
            }
        }
        int midx = 0;
        for (int i = 0; i < directMethods + virtualMethods; i++) {
            midx += uleb(p);
            int flags = uleb(p);
            int codeOff = uleb(p);
            if (midx >= 0 && midx < methodIdsSize) {
                MethodInfo m = new MethodInfo();
                int base = methodIdsOff + midx * 8;
                m.classDesc = type(buf.getShort(base) & 0xffff);
                int protoIdx = buf.getShort(base + 2) & 0xffff;
                m.name = str(buf.getInt(base + 4));
                m.descriptor = proto(protoIdx);
                m.access = flags;
                m.codeOff = codeOff;
                ci.methods.add(m);
            }
        }
    }

    private int uleb(int[] p) {
        int result = 0, shift = 0;
        while (p[0] < data.length) {
            int b = data[p[0]++] & 0xff;
            result |= (b & 0x7f) << shift;
            if ((b & 0x80) == 0) break;
            shift += 7;
        }
        return result;
    }

    private String readString(int off) {
        int[] p = new int[]{off};
        uleb(p);
        int start = p[0];
        int end = start;
        while (end < data.length && data[end] != 0) end++;
        return decodeMutf8(data, start, end);
    }

    private static String decodeMutf8(byte[] b, int start, int end) {
        StringBuilder sb = new StringBuilder(end - start);
        int i = start;
        while (i < end) {
            int a = b[i++] & 0xff;
            if (a < 0x80) sb.append((char) a);
            else if ((a & 0xe0) == 0xc0 && i < end) {
                int b2 = b[i++] & 0xff;
                sb.append((char) (((a & 0x1f) << 6) | (b2 & 0x3f)));
            } else if ((a & 0xf0) == 0xe0 && i + 1 < end) {
                int b2 = b[i++] & 0xff;
                int b3 = b[i++] & 0xff;
                sb.append((char) (((a & 0x0f) << 12) | ((b2 & 0x3f) << 6) | (b3 & 0x3f)));
            } else {
                sb.append('?');
            }
        }
        return sb.toString();
    }

    private String str(int idx) {
        if (idx < 0 || idx >= strings.length) return "";
        return strings[idx];
    }

    private String type(int idx) {
        if (idx < 0 || idx >= types.length) return "";
        return types[idx];
    }

    private String proto(int idx) {
        if (idx < 0 || idx >= protos.length) return "";
        return protos[idx];
    }

    private String fieldRef(int idx) {
        if (idx < 0 || idx >= fieldRefs.length) return "field@" + idx;
        return fieldRefs[idx];
    }

    private String methodRef(int idx) {
        if (idx < 0 || idx >= methodRefs.length) return "method@" + idx;
        return methodRefs[idx];
    }

    // ================================================================ 搜索

    public List<String> search(String query, int limit) {
        List<String> out = new ArrayList<>();
        if (query == null) return out;
        String q = query.toLowerCase();
        for (int i = 0; i < strings.length && out.size() < limit; i++) {
            String s = strings[i];
            if (s != null && s.toLowerCase().contains(q)) out.add("string\t" + s);
        }
        for (ClassInfo ci : classes()) {
            if (out.size() >= limit) break;
            if (ci.descriptor != null && ci.descriptor.toLowerCase().contains(q)) {
                out.add("class\t" + ci.descriptor);
            }
            for (MethodInfo m : ci.methods) {
                if (out.size() >= limit) break;
                if ((m.name != null && m.name.toLowerCase().contains(q))
                        || (m.smaliLine() != null && m.smaliLine().toLowerCase().contains(q))) {
                    out.add("method\t" + m.smaliLine());
                }
            }
            for (FieldInfo f : ci.fields) {
                if (out.size() >= limit) break;
                if (f.ref().toLowerCase().contains(q)) out.add("field\t" + f.ref());
            }
        }
        return out;
    }

    // ================================================================ Smali 输出

    public void decompileTo(File outDir, Progress progress) throws Exception {
        outDir.mkdirs();
        ClassInfo[] all = classes();
        int total = all.length;
        for (int i = 0; i < total; i++) {
            ClassInfo ci = all[i];
            String rel = ci.descriptor;
            if (rel == null || rel.length() < 3 || !rel.startsWith("L")) rel = "Lunknown/Class" + i + ";";
            rel = rel.substring(1, rel.length() - 1).replace('/', File.separatorChar) + ".smali";
            File out = new File(outDir, rel);
            File parent = out.getParentFile();
            if (parent != null) parent.mkdirs();
            String smali = disassembleClass(ci);
            try (FileOutputStream fos = new FileOutputStream(out);
                 OutputStreamWriter osw = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
                osw.write(smali);
            }
            if (progress != null && (i % 25 == 0 || i == total - 1)) {
                progress.onStep("Smali " + (i + 1) + "/" + total + " · " + ci.descriptor);
            }
        }
    }

    public String disassembleClass(ClassInfo ci) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append(".class ").append(accessFlags(ci.access, true)).append(' ').append(ci.descriptor).append('\n');
        if (ci.superDesc != null) sb.append(".super ").append(ci.superDesc).append('\n');
        if (ci.sourceFile != null) sb.append(".source \"").append(escape(ci.sourceFile)).append("\"\n");
        sb.append('\n');
        for (FieldInfo f : ci.fields) {
            sb.append(".field ").append(accessFlags(f.access, false)).append(' ')
                    .append(f.name).append(':').append(f.typeDesc).append('\n');
        }
        if (!ci.fields.isEmpty()) sb.append('\n');
        for (MethodInfo m : ci.methods) {
            sb.append(".method ").append(accessFlags(m.access, false)).append(' ')
                    .append(m.name).append(m.descriptor).append('\n');
            if (m.codeOff != 0) {
                try {
                    disassembleCode(sb, m.codeOff);
                } catch (Exception e) {
                    sb.append("    # 代码解析失败：").append(e.getMessage()).append('\n');
                }
            }
            sb.append(".end method\n\n");
            if (sb.length() > 2_000_000) {
                sb.append("# 输出过大，已截断\n");
                break;
            }
        }
        return sb.toString();
    }

    private static final class Insn {
        int pc;
        int next;
        String text;
    }

    private void disassembleCode(StringBuilder sb, int codeOff) {
        int registers = buf.getShort(codeOff) & 0xffff;
        int ins = buf.getShort(codeOff + 2) & 0xffff;
        int tries = buf.getShort(codeOff + 6) & 0xffff;
        int insnsSize = buf.getInt(codeOff + 12);
        int insnsOff = codeOff + 16;
        sb.append("    .registers ").append(registers).append('\n');
        List<Insn> list = new ArrayList<>();
        List<Integer> labels = new ArrayList<>();
        int pc = 0;
        while (pc < insnsSize) {
            int u0 = insn(insnsOff, pc, insnsSize);
            int code = u0 & 0xff;
            String name = OP[code];
            char fmt = FMT[code];
            int len = length(fmt);
            // 跳过 switch / fill-array-data 的 payload 伪指令区，避免被当成 nop 指令误解析
            int payloadKind = (u0 >>> 8) & 0xff;
            if (code == 0x00 && payloadKind != 0) {
                int plen = payloadLength(insnsOff, pc, insnsSize, payloadKind);
                Insn pin = new Insn();
                pin.pc = pc;
                pin.next = pc + plen;
                pin.text = payloadKind == 1 ? "# packed-switch-payload（" + plen + " 个代码单元）"
                        : payloadKind == 2 ? "# sparse-switch-payload（" + plen + " 个代码单元）"
                        : "# fill-array-data-payload（" + plen + " 个代码单元）";
                list.add(pin);
                pc += Math.max(1, plen);
                continue;
            }
            int next = pc + len;
            if (next > insnsSize + 1) break;
            Insn in = new Insn();
            in.pc = pc;
            in.next = next;
            try {
                in.text = formatInsn(code, name, fmt, insnsOff, pc, insnsSize, labels);
            } catch (Exception e) {
                in.text = name + " # 解析错误: " + e.getMessage();
            }
            list.add(in);
            pc = next;
            if (list.size() > 200_000) break;
        }
        // 保留尝试块边界信息
        for (int i = 0; i < list.size(); i++) {
            Insn in = list.get(i);
            if (labels.contains(in.pc)) sb.append("    :L").append(String.format("%04x", in.pc)).append('\n');
            sb.append("    ").append(in.text).append('\n');
            // 在函数末尾插入 try/catch 信息（若存在）
        }
        if (tries > 0) {
            sb.append("\n    # 该函数包含 ").append(tries).append(" 个 try/catch 块（Web 查看器略去指令级异常表）\n");
        }
    }

    private int payloadLength(int base, int pc, int size, int kind) {
        if (kind == 1) {
            int n = insn(base, pc + 1, size);
            return 4 + n * 2;
        }
        if (kind == 2) {
            int n = insn(base, pc + 1, size);
            return 2 + n * 4;
        }
        if (kind == 3) {
            int width = insn(base, pc + 1, size);
            long n = ((long) insn(base, pc + 2, size) & 0xffffL)
                    | (((long) insn(base, pc + 3, size) & 0xffffL) << 16);
            return (int) (4 + (width * n + 1) / 2);
        }
        return 1;
    }

    private int insn(int base, int pc, int size) {
        if (pc < 0 || pc >= size) return 0;
        return buf.getShort(base + pc * 2) & 0xffff;
    }

    private int length(char fmt) {
        switch (fmt) {
            case '1': return 1; // 10x/12x/11x/11n/10t
            case '2': return 2; // 20t/22x/21*/23x/22*
            case '3': return 3; // 30t/32x/31*/35c/3rc
            case '4': return 4; // 45cc/4rcc
            case '5': return 5; // 51l
            default: return 1;
        }
    }

    private String formatInsn(int code, String name, char fmt, int base, int pc, int size, List<Integer> labels) {
        String f = formatOf(code);
        int u0 = insn(base, pc, size);
        int A = (u0 >>> 8) & 0xff;
        int A4 = (u0 >>> 8) & 0xf;
        int B4 = (u0 >>> 12) & 0xf;
        if ("10x".equals(f)) return name;
        if ("12x".equals(f)) return name + " v" + A4 + ", v" + B4;
        if ("11n".equals(f)) {
            int v = (u0 >>> 12) & 0xf;
            if (v >= 8) v -= 16;
            return name + " v" + A4 + ", #" + v;
        }
        if ("11x".equals(f)) return name + " v" + A;
        if ("10t".equals(f)) {
            int off = (byte) (u0 >>> 8);
            int target = pc + off;
            labels.add(target);
            return name + " :L" + String.format("%04x", target);
        }
        if ("20t".equals(f) || "21t".equals(f) || "22t".equals(f) || "21s".equals(f)
                || "21h".equals(f) || "21c".equals(f) || "22x".equals(f) || "22s".equals(f)
                || "22c".equals(f) || "22b".equals(f) || "23x".equals(f)) {
            int u1 = insn(base, pc + 1, size);
            if ("20t".equals(f)) {
                int off = (short) u1;
                int target = pc + off;
                labels.add(target);
                return name + " :L" + String.format("%04x", target);
            }
            if ("21t".equals(f)) {
                int off = (short) u1;
                int target = pc + off;
                labels.add(target);
                return name + " v" + A + ", :L" + String.format("%04x", target);
            }
            if ("21s".equals(f)) return name + " v" + A + ", " + (short) u1;
            if ("21h".equals(f)) {
                if ("const-wide/high16".equals(name)) {
                    long val = ((long) (short) u1) << 48;
                    return name + " v" + A + ", 0x" + String.format("%016x", val);
                }
                return name + " v" + A + ", 0x" + String.format("%08x", ((int) (short) u1) << 16);
            }
            if ("21c".equals(f)) return name + " v" + A + ", " + cRef(code, u1);
            if ("22x".equals(f)) return name + " v" + A + ", v" + u1;
            if ("22t".equals(f)) {
                int off = (short) u1;
                int target = pc + off;
                labels.add(target);
                return name + " v" + A4 + ", v" + B4 + ", :L" + String.format("%04x", target);
            }
            if ("22s".equals(f)) return name + " v" + A4 + ", v" + B4 + ", " + (short) u1;
            if ("22c".equals(f)) return name + " v" + A4 + ", v" + B4 + ", " + cRef(code, u1);
            if ("22b".equals(f)) {
                int b = u1 & 0xff;
                int c = (byte) ((u1 >>> 8) & 0xff);
                return name + " v" + A + ", v" + b + ", " + c;
            }
            if ("23x".equals(f)) {
                int B = u1 & 0xff;
                int C = (u1 >>> 8) & 0xff;
                return name + " v" + A + ", v" + B + ", v" + C;
            }
        }
        if ("30t".equals(f) || "32x".equals(f) || "31i".equals(f) || "31t".equals(f)
                || "31c".equals(f) || "35c".equals(f) || "3rc".equals(f)) {
            int u1 = insn(base, pc + 1, size);
            int u2 = insn(base, pc + 2, size);
            if ("30t".equals(f)) {
                int off = u1 | (u2 << 16);
                int target = pc + off;
                labels.add(target);
                return name + " :L" + String.format("%04x", target);
            }
            if ("32x".equals(f)) return name + " v" + u1 + ", v" + u2;
            if ("31i".equals(f)) {
                int val = u1 | (u2 << 16);
                return name + " v" + A + ", " + val;
            }
            if ("31t".equals(f)) {
                int off = u1 | (u2 << 16);
                int target = pc + off;
                labels.add(target);
                return name + " v" + A + ", :L" + String.format("%04x", target);
            }
            if ("31c".equals(f)) {
                int idx = u1 | (u2 << 16);
                return name + " v" + A + ", \"" + escape(str(idx)) + "\"";
            }
            if ("35c".equals(f)) {
                int cnt = (u0 >>> 12) & 0xf;
                int g = (u0 >>> 8) & 0xf;
                int c = u2 & 0xf, d = (u2 >>> 4) & 0xf, e = (u2 >>> 8) & 0xf, ff = (u2 >>> 12) & 0xf;
                int[] regs = {c, d, e, ff, g};
                StringBuilder rs = new StringBuilder("{");
                for (int i = 0; i < cnt && i < 5; i++) {
                    if (i > 0) rs.append(", ");
                    rs.append('v').append(regs[i]);
                }
                rs.append('}');
                return name + " " + rs + ", " + invokeRef(code, u1);
            }
            if ("3rc".equals(f)) {
                int cnt = A;
                StringBuilder rs = new StringBuilder("{");
                for (int i = 0; i < cnt; i++) {
                    if (i > 0) rs.append(", ");
                    rs.append('v').append(u2 + i);
                }
                rs.append('}');
                return name + " " + rs + ", " + invokeRef(code, u1);
            }
        }
        if ("45cc".equals(f) || "4rcc".equals(f)) {
            int u1 = insn(base, pc + 1, size);
            int u2 = insn(base, pc + 2, size);
            int u3 = insn(base, pc + 3, size);
            if ("45cc".equals(f)) {
                int cnt = (u0 >>> 12) & 0xf;
                int g = (u0 >>> 8) & 0xf;
                int c = u2 & 0xf, d = (u2 >>> 4) & 0xf, e = (u2 >>> 8) & 0xf, ff = (u2 >>> 12) & 0xf;
                int[] regs = {c, d, e, ff, g};
                StringBuilder rs = new StringBuilder("{");
                for (int i = 0; i < cnt && i < 5; i++) {
                    if (i > 0) rs.append(", ");
                    rs.append('v').append(regs[i]);
                }
                rs.append('}');
                return name + " " + rs + ", " + methodRef(u1) + "(" + proto(u3) + ")";
            }
            int cnt = A;
            StringBuilder rs = new StringBuilder("{");
            for (int i = 0; i < cnt; i++) {
                if (i > 0) rs.append(", ");
                rs.append('v').append(u2 + i);
            }
            rs.append('}');
            return name + " " + rs + ", " + methodRef(u1) + "(" + proto(u3) + ")";
        }
        if ("51l".equals(f)) {
            long val = ((long) insn(base, pc + 1, size) & 0xffffL)
                    | (((long) insn(base, pc + 2, size) & 0xffffL) << 16)
                    | (((long) insn(base, pc + 3, size) & 0xffffL) << 32)
                    | (((long) insn(base, pc + 4, size) & 0xffffL) << 48);
            return name + " v" + A + ", 0x" + String.format("%016x", val);
        }
        return name;
    }

    // 由于 char 无法唯一区分所有格式，改用 code 对应的格式字符串表
    // 通过覆盖 fmtName 的调用路径可能不够，提供 formatOf(code) 方法。
    private String formatOf(int code) {
        int c = code & 0xff;
        if (c == 0x00 || c == 0x0e) return "10x";
        // 这里直接维护常用格式，未列出的回退到 FMT 粗分类
        if (c == 0x12) return "11n";
        if (c >= 0x0a && c <= 0x0d || c == 0x0f || c == 0x10 || c == 0x11 || c == 0x1d || c == 0x1e || c == 0x27) return "11x";
        if (c == 0x28) return "10t";
        if (c == 0x29) return "20t";
        if (c == 0x2a) return "30t";
        if (c >= 0x2d && c <= 0x31 || c >= 0x44 && c <= 0x51 || c >= 0x90 && c <= 0xaf) return "23x";
        if (c >= 0x32 && c <= 0x37) return "22t";
        if (c >= 0x38 && c <= 0x3d) return "21t";
        if (c == 0x26 || c == 0x2b || c == 0x2c) return "31t";
        if (c >= 0x52 && c <= 0x5f || c == 0x20 || c == 0x23) return "22c";
        if (c >= 0x60 && c <= 0x6d || c == 0x1a || c == 0x1c || c == 0x1f || c == 0x22 || c == 0xfe || c == 0xff) return "21c";
        if (c >= 0x6e && c <= 0x72 || c == 0x24 || c == 0xfc) return "35c";
        if (c >= 0x74 && c <= 0x78 || c == 0x25 || c == 0xfd) return "3rc";
        if (c >= 0x7b && c <= 0x8f || c >= 0xb0 && c <= 0xcf) return "12x";
        if (c >= 0xd0 && c <= 0xd7) return "22s";
        if (c >= 0xd8 && c <= 0xe2) return "22b";
        if (c == 0x13 || c == 0x16) return "21s";
        if (c == 0x14 || c == 0x17) return "31i";
        if (c == 0x15 || c == 0x19) return "21h";
        if (c == 0x18) return "51l";
        if (c == 0x1b) return "31c";
        if (c == 0xfa) return "45cc";
        if (c == 0xfb) return "4rcc";
        if (c == 0x01 || c == 0x04 || c == 0x07 || c == 0x21) return "12x";
        if (c == 0x02 || c == 0x05 || c == 0x08) return "22x";
        if (c == 0x03 || c == 0x06 || c == 0x09) return "32x";
        return "?";
    }

    private String cRef(int code, int idx) {
        if (code == 0x1a || code == 0x1b) return "\"" + escape(str(idx)) + "\"";
        if (code == 0x1c || code == 0x1f || code == 0x22 || code == 0x20 || code == 0x23 || code == 0xfe || code == 0xff) {
            return type(idx);
        }
        if (code >= 0x52 && code <= 0x6d) return fieldRef(idx);
        return "idx@" + idx;
    }

    private String invokeRef(int code, int idx) {
        if (code == 0x24 || code == 0x25) return type(idx);
        if (code == 0xfc || code == 0xfd) return "call_site@" + idx;
        return methodRef(idx);
    }

    private String accessFlags(int flags, boolean cls) {
        StringBuilder sb = new StringBuilder();
        if ((flags & 0x1) != 0) sb.append("public ");
        if ((flags & 0x2) != 0) sb.append("private ");
        if ((flags & 0x4) != 0) sb.append("protected ");
        if ((flags & 0x8) != 0) sb.append("static ");
        if ((flags & 0x10) != 0) sb.append("final ");
        if ((flags & 0x20) != 0) sb.append("synchronized ");
        if ((flags & 0x40) != 0) sb.append((flags & 0x400) != 0 ? "volatile " : "bridge ");
        if ((flags & 0x80) != 0) sb.append((flags & 0x400) != 0 ? "transient " : "varargs ");
        if ((flags & 0x100) != 0) sb.append("native ");
        if ((flags & 0x200) != 0) sb.append("interface ");
        if ((flags & 0x400) != 0) sb.append("abstract ");
        if ((flags & 0x800) != 0) sb.append("strict ");
        if ((flags & 0x1000) != 0) sb.append("synthetic ");
        if ((flags & 0x2000) != 0) sb.append("annotation ");
        if ((flags & 0x4000) != 0) sb.append("enum ");
        return sb.toString().trim();
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': out.append("\\\\"); break;
                case '"': out.append("\\\""); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }
}