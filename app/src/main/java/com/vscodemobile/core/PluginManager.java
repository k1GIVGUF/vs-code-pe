package com.vscodemobile.core;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;

/**
 * 用户自定义插件：自动扫描插件目录（应用私有 plugins/ 以及工作区 plugins/）中的
 * 脚本文件，按扩展名自动识别语言（.py/.js/.sh/.java/.c/.cpp 等），并解析文件头部
 * 的 @name / @desc 元数据。任意语言编写的插件都可放入该目录，自动出现在扩展面板
 * 与命令面板中。
 */
public class PluginManager {

    public static class Plugin {
        public String path;
        public String name;
        public String desc;
        public String lang;
        public String fileName;
        public String sourceDir;
        public boolean runnable;
        public String version = "";
        public String author = "";
        public String tags = "";
        /** v5.3.0：内部插件（.vscm），可直接修改界面 / 输入方式 */
        public boolean internal = false;
        public boolean enabled = false;
        public JSONObject manifest = null;
    }

    /** 插件模板 / 插件市场条目 */
    public static class Template {
        public String name, desc, fileName, lang, content;
        public Template(String name, String desc, String fileName, String lang, String content) {
            this.name = name; this.desc = desc; this.fileName = fileName; this.lang = lang; this.content = content;
        }
    }

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "plugins");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static String langForFile(String name) {
        if (name == null) return "plaintext";
        String lower = name.toLowerCase();
        if (lower.endsWith(".py")) return "python";
        if (lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs")) return "javascript";
        if (lower.endsWith(".sh") || lower.endsWith(".bash")) return "shell";
        if (lower.endsWith(".java")) return "java";
        if (lower.endsWith(".c")) return "c";
        if (lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".cxx")) return "cpp";
        if (lower.endsWith(".go")) return "go";
        if (lower.endsWith(".rs")) return "rust";
        if (lower.endsWith(".rb")) return "ruby";
        if (lower.endsWith(".php")) return "php";
        if (lower.endsWith(".cs")) return "csharp";
        if (lower.endsWith(".kt")) return "kotlin";
        if (lower.endsWith(".swift")) return "swift";
        if (lower.endsWith(".lua")) return "lua";
        if (lower.endsWith(".dart")) return "dart";
        if (lower.endsWith(".r")) return "r";
        if (lower.endsWith(".vscm")) return "internal";
        return "plaintext";
    }

    public static String langDisplay(String lang) {
        switch (lang) {
            case "python": return "Python";
            case "javascript": return "JavaScript";
            case "shell": return "Shell";
            case "java": return "Java";
            case "c": return "C";
            case "cpp": return "C++";
            case "go": return "Go";
            case "rust": return "Rust";
            case "ruby": return "Ruby";
            case "php": return "PHP";
            case "csharp": return "C#";
            case "kotlin": return "Kotlin";
            case "swift": return "Swift";
            case "lua": return "Lua";
            case "dart": return "Dart";
            case "r": return "R";
            case "internal": return "内部插件";
            default: return "纯文本";
        }
    }

    public static boolean isSupported(String lang) {
        return !"plaintext".equals(lang);
    }

    public static boolean isInternal(String lang) {
        return "internal".equals(lang);
    }

    public static List<Plugin> scan(Context c, String workspaceRoot) {
        List<Plugin> out = new ArrayList<>();
        List<File> dirs = new ArrayList<>();
        dirs.add(dir(c));
        if (workspaceRoot != null && !workspaceRoot.isEmpty()) {
            File wsPlugins = new File(workspaceRoot, "plugins");
            if (wsPlugins.isDirectory()) dirs.add(wsPlugins);
        }
        Set<String> enabledInternal = new Prefs(c).enabledInternalPlugins();
        for (File d : dirs) {
            scanDir(d, out, 0, enabledInternal);
        }
        return out;
    }

    private static void scanDir(File dir, List<Plugin> out, int depth, Set<String> enabledInternal) {
        if (depth > 2) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            if (f.isDirectory()) {
                if (!f.getName().startsWith(".")) scanDir(f, out, depth + 1, enabledInternal);
                continue;
            }
            String lang = langForFile(f.getName());
            if ("plaintext".equals(lang)) continue;
            Plugin p = new Plugin();
            p.path = f.getAbsolutePath();
            p.fileName = f.getName();
            p.lang = lang;
            p.sourceDir = dir.getAbsolutePath();
            p.name = stripExt(f.getName());
            p.desc = "用户插件 · " + langDisplay(lang) + " · " + f.getName();
            p.runnable = RuntimeEngine.isBuiltIn(lang) || "shell".equals(lang) || "internal".equals(lang);
            if ("internal".equals(lang)) {
                // 内部插件：解析 JSON 清单；无效清单一律跳过并在扩展面板外忽略，避免安装坏插件影响启动。
                String json = readSmallText(f, 256 * 1024);
                if (json == null) continue;
                String err = InternalPluginEngine.validate(json);
                if (err != null) continue;
                try {
                    JSONObject o = new JSONObject(json);
                    p.internal = true;
                    p.manifest = o;
                    p.name = o.optString("name", p.name);
                    p.desc = o.optString("description", "内部插件 · 可修改界面与输入方式");
                    p.version = o.optString("version", "");
                    p.author = o.optString("author", "");
                    p.tags = o.optString("tags", "");
                    p.enabled = enabledInternal.contains(p.path);
                } catch (Exception e) {
                    continue;
                }
            } else {
                parseMeta(f, p);
            }
            out.add(p);
        }
    }

    private static String readSmallText(File f, int limit) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > limit) return null;
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static String stripExt(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    private static void parseMeta(File f, Plugin p) {
        try {
            byte[] data = new byte[(int) Math.min(f.length(), 8192)];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int n = in.read(data);
                if (n <= 0) return;
                String text = new String(data, 0, n, StandardCharsets.UTF_8);
                String[] lines = text.split("\n", 30);
                for (int i = 0; i < Math.min(lines.length, 20); i++) {
                    String line = lines[i].trim();
                    if (line.isEmpty()) continue;
                    boolean comment = line.startsWith("#") || line.startsWith("//") || line.startsWith("/*") || line.startsWith("*") || line.startsWith("--");
                    if (!comment && i > 2) break;
                    String body = line.replaceFirst("^(#+|//+|/\\*+|\\*+|--+)\\s*", "").trim();
                    if (body.startsWith("@name")) {
                        String v = afterColon(body);
                        if (!v.isEmpty()) p.name = v;
                    } else if (body.startsWith("@desc") || body.startsWith("@description")) {
                        String v = afterColon(body);
                        if (!v.isEmpty()) p.desc = v + " · " + langDisplay(p.lang);
                    } else if (body.startsWith("@version")) {
                        p.version = afterColon(body);
                    } else if (body.startsWith("@author")) {
                        p.author = afterColon(body);
                    } else if (body.startsWith("@tags")) {
                        p.tags = afterColon(body);
                    } else if (body.startsWith("@lang")) {
                        String v = afterColon(body).toLowerCase();
                        if (isSupported(v)) {
                            p.lang = v;
                            p.runnable = RuntimeEngine.isBuiltIn(v) || "shell".equals(v);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String afterColon(String body) {
        int c = body.indexOf(':');
        if (c < 0) c = body.indexOf('：');
        if (c < 0) return "";
        return body.substring(c + 1).trim();
    }

    public static boolean delete(Plugin p) {
        if (p == null || p.path == null) return false;
        return new File(p.path).delete();
    }

    /** 插件模板库：覆盖 Python / JavaScript / Shell / Java / C++ 等多种语言 */
    public static List<Template> templates() {
        List<Template> t = new ArrayList<>();
        t.add(new Template("Python 问候", "打印当前编辑器内容的前 80 个字符", "hello.py", "python",
                "# @name: Python 问候\n# @desc: 打印当前编辑器内容的前 80 个字符\n# @version: 1.0\n# @author: 内置模板\n"
                        + "text = STDIN_TEXT if 'STDIN_TEXT' in globals() else ''\n"
                        + "print('Hello from Python plugin!')\n"
                        + "print('当前文件长度:', len(text))\n"
                        + "print('预览:', text[:80].replace('\\n', ' '))\n"));
        t.add(new Template("JS 行数统计", "统计当前编辑器内容的行数与字符数", "count.js", "javascript",
                "// @name: JS 行数统计\n// @desc: 统计当前编辑器内容的行数与字符数\n// @version: 1.0\n"
                        + "var text = (typeof STDIN_TEXT !== 'undefined') ? STDIN_TEXT : '';\n"
                        + "console.log('Hello from JavaScript plugin!');\n"
                        + "console.log('行数:', text.split('\\n').length);\n"
                        + "console.log('字符数:', text.length);\n"));
        t.add(new Template("Shell 工作区信息", "输出当前目录与文件列表", "stats.sh", "shell",
                "#!/system/bin/sh\n# @name: Shell 工作区信息\n# @desc: 输出当前目录与文件列表\n# @version: 1.0\n"
                        + "echo \"Hello from Shell plugin!\"\n"
                        + "pwd\n"
                        + "ls -1\n"));
        t.add(new Template("Python 词频统计", "统计当前文件出现次数最多的前 10 个单词", "wordfreq.py", "python",
                "# @name: Python 词频统计\n# @desc: 统计当前文件出现次数最多的前 10 个单词\n# @version: 1.0\n"
                        + "text = STDIN_TEXT if 'STDIN_TEXT' in globals() else ''\n"
                        + "words = [w.strip('.,;:()[]{}\"\\'').lower() for w in text.split()]\n"
                        + "counts = {}\n"
                        + "for w in words:\n"
                        + "    if len(w) > 1:\n"
                        + "        counts[w] = counts.get(w, 0) + 1\n"
                        + "items = sorted(counts.items(), key=lambda kv: -kv[1])\n"
                        + "print('总单词数:', len(words), ' 不同单词:', len(counts))\n"
                        + "for w, c in items[:10]:\n"
                        + "    print('  %-16s %d' % (w, c))\n"));
        t.add(new Template("JS 文本转换", "把当前文件内容转为大写并输出前 200 字符", "upper.js", "javascript",
                "// @name: JS 文本转换\n// @desc: 把当前文件内容转为大写并输出前 200 字符\n// @version: 1.0\n"
                        + "var text = (typeof STDIN_TEXT !== 'undefined') ? STDIN_TEXT : '';\n"
                        + "console.log('大写预览:');\n"
                        + "console.log(text.toUpperCase().slice(0, 200));\n"));
        t.add(new Template("Shell 系统信息", "显示内核、时间与工作目录", "sysinfo.sh", "shell",
                "#!/system/bin/sh\n# @name: Shell 系统信息\n# @desc: 显示内核、时间与工作目录\n# @version: 1.0\n"
                        + "echo \"=== 系统信息 ===\"\n"
                        + "uname -a\n"
                        + "date\n"
                        + "echo \"PWD: $(pwd)\"\n"));
        t.add(new Template("Java 九九乘法表", "用内置 Java 解释器打印乘法表", "Table.java", "java",
                "// @name: Java 九九乘法表\n// @desc: 用内置 Java 解释器打印乘法表\n// @version: 1.0\n"
                        + "public class Table {\n"
                        + "    public static void main(String[] args) {\n"
                        + "        for (int i = 1; i <= 9; i++) {\n"
                        + "            String row = \"\";\n"
                        + "            for (int j = 1; j <= i; j++) {\n"
                        + "                row = row + i + \"x\" + j + \"=\" + (i * j) + \"  \";\n"
                        + "            }\n"
                        + "            System.out.println(row);\n"
                        + "        }\n"
                        + "    }\n"
                        + "}\n"));
        t.add(new Template("C++ 斐波那契", "用内置 C++ 解释器输出前 12 项斐波那契数", "fib.cpp", "cpp",
                "// @name: C++ 斐波那契\n// @desc: 用内置 C++ 解释器输出前 12 项斐波那契数\n// @version: 1.0\n"
                        + "#include <iostream>\n"
                        + "using namespace std;\n"
                        + "int main() {\n"
                        + "    int a = 0, b = 1;\n"
                        + "    for (int i = 0; i < 12; i++) {\n"
                        + "        cout << a << \" \";\n"
                        + "        int c = a + b;\n"
                        + "        a = b;\n"
                        + "        b = c;\n"
                        + "    }\n"
                        + "    cout << endl;\n"
                        + "    return 0;\n"
                        + "}\n"));
        t.add(new Template("Python 括号检查", "检查当前文件的括号是否成对匹配", "brackets.py", "python",
                "# @name: Python 括号检查\n# @desc: 检查当前文件的括号是否成对匹配\n# @version: 1.0\n"
                        + "text = STDIN_TEXT if 'STDIN_TEXT' in globals() else ''\n"
                        + "pairs = {')': '(', ']': '[', '}': '{'}\n"
                        + "stack = []\n"
                        + "bad = 0\n"
                        + "for ch in text:\n"
                        + "    if ch in '([{':\n"
                        + "        stack.append(ch)\n"
                        + "    elif ch in pairs:\n"
                        + "        if stack and stack[-1] == pairs[ch]:\n"
                        + "            stack.pop()\n"
                        + "        else:\n"
                        + "            bad += 1\n"
                        + "print('未闭合括号:', len(stack) + bad)\n"
                        + "print('检查完成' if not stack and bad == 0 else '存在不匹配的括号')\n"));
        // v5.3.0：内部插件模板（修改 UI / 输入方式）
        t.add(new Template("内部插件 · 极简专注 UI", "隐藏活动栏与缩略图、改配色与行高、Tab 改为 2 空格，直接修改应用界面与输入",
                "minimal_ui.vscm", "internal", InternalPluginEngine.sampleMinimal()));
        t.add(new Template("内部插件 · 中文标点转英文", "输入中文标点自动转为代码标点，输入 -> 变 →，并开启单字符补全",
                "input_rules.vscm", "internal", InternalPluginEngine.sampleInput()));
        t.add(new Template("内部插件 · 状态栏与符号栏改造", "修改状态栏颜色与文字、隐藏面包屑、替换底部快捷符号栏",
                "status_symbols.vscm", "internal", InternalPluginEngine.sampleStatus()));
        return t;
    }

    /** 在插件目录中写入示例插件（已存在则跳过）。 */
    public static int createSamples(Context c) {
        File d = dir(c);
        if (!d.exists()) d.mkdirs();
        int created = 0;
        for (Template t : templates()) {
            created += writeIfMissing(new File(d, t.fileName), t.content);
        }
        return created;
    }

    /** 安装一个插件模板（可覆盖同名文件），返回写入的文件 */
    public static File installTemplate(Context c, Template t, boolean overwrite) {
        File d = dir(c);
        if (!d.exists()) d.mkdirs();
        File f = new File(d, t.fileName);
        if (f.exists() && !overwrite) return f;
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(t.content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    /** 把一段插件源码写入插件目录（导入本地文件用） */
    public static File installText(Context c, String fileName, String content) {
        File d = dir(c);
        if (!d.exists()) d.mkdirs();
        String name = fileName == null ? "plugin.txt" : fileName.replaceAll("[^A-Za-z0-9._-]", "_");
        File f = new File(d, name);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    /** 从网址下载插件源码并安装到插件目录（按 URL 扩展名或内容自动识别语言）。 */
    public interface DownloadCallback {
        void onDone(String path, String error);
    }

    public static void downloadFromUrl(Context c, String url, DownloadCallback cb) {
        new Thread(() -> {
            String err = null;
            String saved = null;
            try {
                String u = url.trim();
                if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                List<String> candidates = new ArrayList<>();
                // v5.2.0：GitHub 源统一走加速镜像，不再使用 jsDelivr 等其他站点；原地址作为最后回退。
                if (u.startsWith("https://raw.githubusercontent.com/") || u.startsWith("https://github.com/")) {
                    candidates.add("https://ghproxy.net/" + u);
                    candidates.add("https://gh-proxy.com/" + u);
                    candidates.add("https://gh-proxy.org/" + u);
                }
                candidates.add(u);
                String lastErr = "下载失败";
                for (String cand : candidates) {
                    java.net.HttpURLConnection conn = null;
                    try {
                        java.net.URL urlObj = new java.net.URL(cand);
                        conn = (java.net.HttpURLConnection) urlObj.openConnection();
                        Net.apply(c, conn);
                        conn.setConnectTimeout(12000);
                        conn.setReadTimeout(15000);
                        conn.setInstanceFollowRedirects(true);
                        conn.setRequestProperty("User-Agent", "VSCodeMobile/1.0");
                        int code = conn.getResponseCode();
                        if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
                        InputStream in = conn.getInputStream();
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            bos.write(buf, 0, n);
                            if (bos.size() > 512 * 1024) throw new Exception("插件文件过大（超过 512KB）");
                        }
                        in.close();
                        String content = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                        String path = urlObj.getPath();
                        String name = path.substring(path.lastIndexOf('/') + 1);
                        if (name.isEmpty() || name.contains(" ")) name = "downloaded_plugin";
                        if (name.contains("?")) name = name.substring(0, name.indexOf('?'));
                        String lang = langForFile(name);
                        if (!isSupported(lang)) {
                            String lower = content.toLowerCase();
                            if (lower.startsWith("#!") && lower.contains("python")) { name = name + ".py"; lang = "python"; }
                            else if (lower.startsWith("#!") && (lower.contains("node"))) { name = name + ".js"; lang = "javascript"; }
                            else if (lower.startsWith("#!") || lower.contains("# @name") || lower.contains("#!/system/bin/sh")) { name = name + ".sh"; lang = "shell"; }
                            else if (lower.contains("public static void main") || lower.contains("system.out.println")) { name = name + ".java"; lang = "java"; }
                            else if (lower.contains("#include") || lower.contains("std::cout")) { name = name + ".cpp"; lang = "cpp"; }
                            else if (lower.contains("def ") || lower.contains("import ")) { name = name + ".py"; lang = "python"; }
                            else if (lower.contains("function ") || lower.contains("console.log")) { name = name + ".js"; lang = "javascript"; }
                            else if (lower.contains("\"vscmplugin\"") || lower.contains("'vscmplugin'")) { name = name + ".vscm"; lang = "internal"; }
                            else throw new Exception("无法识别插件语言（请使用带 .py/.js/.sh/.java/.cpp/.vscm 等扩展名的链接）");
                        }
                        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
                        File d = dir(c);
                        if (!d.exists()) d.mkdirs();
                        File f = new File(d, name);
                        try (FileOutputStream fos = new FileOutputStream(f)) {
                            fos.write(bos.toByteArray());
                        }
                        saved = f.getAbsolutePath();
                        lastErr = null;
                        break;
                    } catch (Exception e) {
                        lastErr = e.getMessage() == null ? "下载失败" : e.getMessage();
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }
                if (saved == null) err = lastErr;
            } catch (Exception e) {
                err = e.getMessage() == null ? "下载失败" : e.getMessage();
            }
            final String fSaved = saved, fErr = err;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> cb.onDone(fSaved, fErr));
        }, "vscm-plugin-dl").start();
    }

    private static int writeIfMissing(File f, String content) {
        if (f.exists()) return 0;
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            return 1;
        } catch (Exception e) {
            return 0;
        }
    }
}
