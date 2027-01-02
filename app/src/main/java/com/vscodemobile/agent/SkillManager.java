package com.vscodemobile.agent;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Skills 管理（对应 Operit 的 SkillManager / SkillPackage）：
 * 扫描 SKILL.md（YAML frontmatter: name/description/tools），支持目录、zip、URL 安装，
 * 启用/停用/删除，索引 + 按需读取的渐进式加载。
 */
public final class SkillManager {
    public static final class Skill {
        public String name;
        public String description;
        public String tools;
        public String body;
        public File file;
        public File dir;
        public boolean enabled = true;

        public String toIndexLine() {
            return "- " + name + "：" + description + (tools == null || tools.isEmpty() ? "" : "（建议工具：" + tools + "）");
        }
    }

    private final Context app;
    private final File rootDir;
    private final File disabledFile;
    private final Set<String> disabled = new HashSet<String>();
    private final Map<String, Skill> cache = new HashMap<String, Skill>();
    private boolean builtinsReady;

    public SkillManager(Context c) {
        this.app = c.getApplicationContext();
        File agent = new File(app.getFilesDir(), "agent");
        this.rootDir = new File(agent, "skills");
        if (!rootDir.exists()) rootDir.mkdirs();
        this.disabledFile = new File(rootDir, ".disabled");
        loadDisabled();
        ensureBuiltins();
    }

    private void loadDisabled() {
        disabled.clear();
        if (!disabledFile.isFile()) return;
        try {
            String s = MemoryStore.readText(disabledFile);
            for (String l : s.split("\n")) {
                if (!l.trim().isEmpty()) disabled.add(l.trim());
            }
        } catch (Exception ignored) {
        }
    }

    private void saveDisabled() {
        try {
            StringBuilder sb = new StringBuilder();
            for (String n : disabled) sb.append(n).append('\n');
            MemoryStore.writeText(disabledFile, sb.toString());
        } catch (Exception ignored) {
        }
    }

    public File rootDir() {
        return rootDir;
    }

    /** 首次运行写入内置技能（编码、调试、重构、测试、安全审计、APK 分析、项目初始化）。 */
    public synchronized void ensureBuiltins() {
        if (builtinsReady) return;
        builtinsReady = true;
        Object[][] builtins = new Object[][]{
                {"coding", "编码实现", "write_file,replace_in_file,read_file,list_files,search_code,run_terminal",
                        "先读代码再改：用 list_files / read_file / search_code 了解现有结构、命名与风格；\n只做必要的最小修改，优先 replace_in_file 精确替换；\n新文件用 write_file，路径使用工作区相对路径；\n改完检查是否破坏调用方，并运行编译或测试验证。\n"},
                {"debugging", "问题定位与修复", "read_file,search_code,run_terminal,compile_run,replace_in_file",
                        "复现：先确认报错信息、触发条件与相关文件；\n定位：从报错位置回溯调用链，必要时搜索关键字符串；\n修复：只改根因，不掩盖错误；\n验证：重新编译/运行，确认问题消失且未引入新问题。\n"},
                {"refactoring", "安全重构", "read_file,search_code,replace_in_file,run_terminal",
                        "重构前先搜索所有引用点，确认修改范围；\n保持外部行为不变，小步修改并每步验证；\n提取重复逻辑、命名清晰、拆分过长函数；\n完成后运行编译或测试，并向用户说明结构调整。\n"},
                {"testing", "编写与运行测试", "read_file,write_file,run_terminal,compile_run,list_files",
                        "先了解项目语言与测试框架，没有则选择轻量方案；\n覆盖正常路径、边界条件与错误路径；\n测试命名清晰，断言明确；\n运行测试并修复失败项，报告通过情况。\n"},
                {"security-audit", "安全审计", "read_file,search_code,list_files",
                        "检查输入校验、路径穿越、命令注入、SQL 注入、硬编码密钥、不安全反序列化、权限过度申请；\n按严重程度列出问题：位置、原因、利用方式、修复建议；\n只做代码审查与建议，不执行破坏性操作。\n"},
                {"apk-analysis", "APK 结构分析", "list_files,read_file,search_code",
                        "核对 AndroidManifest：包名、权限、exported 组件、明文流量；\n检查签名与证书、native 库 ABI、assets 中的敏感文件；\n排查第三方 SDK、调试开关、日志输出；\n输出结构化报告。\n"},
                {"project-init", "项目初始化", "write_file,list_files,run_terminal",
                        "先确认目标语言与目录；\n创建最小可运行骨架与说明文件；\n补充 .gitignore、构建脚本与基础测试；\n最后运行一次构建验证。\n"}
        };
        for (Object[] b : builtins) {
            try {
                File dir = new File(rootDir, (String) b[0]);
                File f = new File(dir, "SKILL.md");
                if (f.isFile()) continue;
                if (!dir.exists()) dir.mkdirs();
                MemoryStore.writeText(f, buildBuiltin(b));
            } catch (Exception ignored) {
            }
        }
    }

    private String buildBuiltin(Object[] b) {
        String name = (String) b[0];
        String title = (String) b[1];
        String desc = (String) b[2];
        String tools = (String) b[3];
        String body;
        switch (name) {
            case "coding":
                body = "先读代码再改：用 list_files / read_file / search_code 了解现有结构、命名与风格；\n只做必要的最小修改，优先 replace_in_file 精确替换；\n新文件用 write_file，路径使用工作区相对路径；\n改完检查是否破坏调用方，并运行编译或测试验证。\n";
                break;
            case "debugging":
                body = "复现：先确认报错信息、触发条件与相关文件；\n定位：从报错位置回溯调用链，必要时搜索关键字符串；\n修复：只改根因，不掩盖错误；\n验证：重新编译/运行，确认问题消失且未引入新问题。\n";
                break;
            case "refactoring":
                body = "重构前先搜索所有引用点，确认修改范围；\n保持外部行为不变，小步修改并每步验证；\n提取重复逻辑、命名清晰、拆分过长函数；\n完成后运行编译或测试，并向用户说明结构调整。\n";
                break;
            case "testing":
                body = "先了解项目语言与测试框架，没有则选择轻量方案；\n覆盖正常路径、边界条件与错误路径；\n测试命名清晰，断言明确；\n运行测试并修复失败项，报告通过情况。\n";
                break;
            case "security-audit":
                body = "检查输入校验、路径穿越、命令注入、SQL 注入、硬编码密钥、不安全反序列化、权限过度申请；\n按严重程度列出问题：位置、原因、利用方式、修复建议；\n只做代码审查与建议，不执行破坏性操作。\n";
                break;
            case "apk-analysis":
                body = "核对 AndroidManifest：包名、权限、exported 组件、明文流量；\n检查签名与证书、native 库 ABI、assets 中的敏感文件；\n排查第三方 SDK、调试开关、日志输出；\n输出结构化报告。\n";
                break;
            case "project-init":
            default:
                body = "先确认目标语言与目录；\n创建最小可运行骨架与说明文件；\n补充 .gitignore、构建脚本与基础测试；\n最后运行一次构建验证。\n";
                break;
        }
        return "---\nname: " + title + "\ndescription: " + desc + "\ntools: " + tools + "\n---\n\n# " + title + "\n\n" + body;
    }

    public synchronized void reload() {
        cache.clear();
        loadDisabled();
        File[] dirs = rootDir.listFiles();
        if (dirs == null) return;
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            File f = new File(d, "SKILL.md");
            if (!f.isFile()) f = new File(d, "skill.md");
            if (!f.isFile()) continue;
            try {
                Skill s = parse(f, d);
                cache.put(s.name, s);
            } catch (Exception ignored) {
            }
        }
    }

    public synchronized List<Skill> list() {
        reload();
        List<Skill> out = new ArrayList<Skill>(cache.values());
        Collections.sort(out, new Comparator<Skill>() {
            @Override
            public int compare(Skill a, Skill b) {
                return a.name.compareTo(b.name);
            }
        });
        return out;
    }

    public synchronized Skill find(String name) {
        reload();
        if (name == null) return null;
        Skill s = cache.get(name);
        if (s != null) return s;
        for (Skill v : cache.values()) {
            if (v.name.equalsIgnoreCase(name)) return v;
        }
        return null;
    }

    private Skill parse(File f, File dir) throws Exception {
        String raw = MemoryStore.readText(f);
        Skill s = new Skill();
        s.file = f;
        s.dir = dir;
        String body = raw;
        String dirName = dir.getName();
        if (raw.startsWith("---")) {
            int end = raw.indexOf("\n---", 3);
            if (end > 0) {
                String fm = raw.substring(3, end).trim();
                body = raw.substring(end + 4).trim();
                for (String line : fm.split("\n")) {
                    int c = line.indexOf(':');
                    if (c <= 0) continue;
                    String k = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
                    String v = line.substring(c + 1).trim();
                    if (v.startsWith("\"") && v.endsWith("\"") && v.length() > 1) v = v.substring(1, v.length() - 1);
                    if (k.equals("name")) s.name = v;
                    else if (k.equals("description")) s.description = v;
                    else if (k.equals("tools") || k.equals("required_tools")) s.tools = v;
                }
            }
        }
        if (s.name == null || s.name.isEmpty()) s.name = dirName;
        if (s.description == null) s.description = "";
        s.body = body;
        s.enabled = !disabled.contains(s.name) && !disabled.contains(dirName);
        return s;
    }

    public synchronized void setEnabled(String name, boolean on) {
        Skill s = find(name);
        if (s == null) return;
        if (on) disabled.remove(s.name);
        else disabled.add(s.name);
        saveDisabled();
        if (s.dir != null) disabled.remove(s.dir.getName());
        saveDisabled();
    }

    public synchronized boolean delete(String name) {
        Skill s = find(name);
        if (s == null || s.dir == null) return false;
        deleteRec(s.dir);
        cache.remove(s.name);
        return true;
    }

    private static void deleteRec(File f) {
        if (f.isDirectory()) {
            File[] cs = f.listFiles();
            if (cs != null) for (File c : cs) deleteRec(c);
        }
        try {
            f.delete();
        } catch (Exception ignored) {
        }
    }

    /** 索引文本：仅列出启用技能的名称与描述（渐进式加载第一层）。 */
    public synchronized String indexPrompt() {
        List<Skill> all = list();
        StringBuilder sb = new StringBuilder();
        for (Skill s : all) {
            if (!s.enabled) continue;
            sb.append(s.toIndexLine()).append('\n');
        }
        return sb.toString();
    }

    /** 安装目录形式技能：复制整个目录到技能库。 */
    public synchronized String installFromDir(File srcDir) {
        File skillMd = new File(srcDir, "SKILL.md");
        if (!skillMd.isFile()) return "未找到 SKILL.md";
        String name = srcDir.getName();
        try {
            Skill tmp = parse(skillMd, srcDir);
            name = sanitize(tmp.name);
            File dst = new File(rootDir, name);
            copyDir(srcDir, dst);
            reload();
            return "已安装技能：" + name;
        } catch (Exception e) {
            return "安装失败：" + e.getMessage();
        }
    }

    /** 安装 zip 技能包。 */
    public synchronized String installFromZip(File zip) {
        if (zip == null || !zip.isFile()) return "压缩包不存在";
        File tmp = new File(app.getCacheDir(), "skill_unzip_" + System.currentTimeMillis());
        try {
            if (!tmp.mkdirs()) return "无法创建临时目录";
            ZipInputStream zin = new ZipInputStream(new FileInputStream(zip));
            byte[] buf = new byte[8192];
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                String n = e.getName().replace('\\', '/');
                if (n.contains("..")) continue;
                File out = new File(tmp, n);
                String canon = out.getCanonicalPath();
                if (!canon.startsWith(tmp.getCanonicalPath())) continue;
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                FileOutputStream fos = new FileOutputStream(out);
                int len;
                while ((len = zin.read(buf)) > 0) fos.write(buf, 0, len);
                fos.close();
                zin.closeEntry();
            }
            zin.close();
            File sm = findSkillMd(tmp);
            if (sm == null) return "压缩包内未找到 SKILL.md";
            File dir = sm.getParentFile();
            String msg = installFromDir(dir);
            deleteRec(tmp);
            return msg;
        } catch (Exception e) {
            deleteRec(tmp);
            return "安装失败：" + e.getMessage();
        }
    }

    private File findSkillMd(File dir) {
        File direct = new File(dir, "SKILL.md");
        if (direct.isFile()) return direct;
        File[] cs = dir.listFiles();
        if (cs == null) return null;
        if (cs.length == 1 && cs[0].isDirectory()) return findSkillMd(cs[0]);
        for (File c : cs) {
            if (c.isDirectory()) {
                File r = findSkillMd(c);
                if (r != null) return r;
            }
        }
        return null;
    }

    /** 从 URL 安装技能：zip 包或单个 SKILL.md 文本。 */
    public synchronized String installFromUrl(String url) {
        try {
            byte[] data = WebTools.download(app, url, 2 * 1024 * 1024, "application/octet-stream");
            if (data == null) return "下载失败";
            if (data.length > 4 && data[0] == 'P' && data[1] == 'K') {
                File z = new File(app.getCacheDir(), "skill_dl_" + System.currentTimeMillis() + ".zip");
                FileOutputStream fos = new FileOutputStream(z);
                fos.write(data);
                fos.close();
                return installFromZip(z);
            }
            String text = new String(data, "UTF-8");
            String name = "skill_" + System.currentTimeMillis();
            String lm = null;
            for (String line : text.split("\n")) {
                if (lm == null && line.toLowerCase(Locale.ROOT).startsWith("name:")) lm = line.substring(5).trim();
            }
            if (lm != null && !lm.isEmpty()) name = sanitize(lm);
            File dir = new File(rootDir, name);
            dir.mkdirs();
            MemoryStore.writeText(new File(dir, "SKILL.md"), text);
            reload();
            return "已安装技能：" + name;
        } catch (Exception e) {
            return "安装失败：" + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    public synchronized String installFromText(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "内容为空";
        String name = "skill_" + System.currentTimeMillis();
        for (String line : raw.split("\n")) {
            if (line.toLowerCase(Locale.ROOT).startsWith("name:")) name = sanitize(line.substring(5).trim());
        }
        File dir = new File(rootDir, name);
        dir.mkdirs();
        try {
            MemoryStore.writeText(new File(dir, "SKILL.md"), raw);
        } catch (Exception e) {
            return "保存失败";
        }
        reload();
        return "已安装技能：" + name;
    }

    private static String sanitize(String s) {
        String r = s.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        return r.isEmpty() ? "skill" : r;
    }

    private static void copyDir(File src, File dst) throws Exception {
        if (!dst.exists()) dst.mkdirs();
        File[] cs = src.listFiles();
        if (cs == null) return;
        for (File c : cs) {
            File t = new File(dst, c.getName());
            if (c.isDirectory()) copyDir(c, t);
            else {
                FileInputStream in = new FileInputStream(c);
                FileOutputStream out = new FileOutputStream(t);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                in.close();
                out.close();
            }
        }
    }
}
