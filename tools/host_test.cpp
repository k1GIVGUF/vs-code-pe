#include "../app/src/main/cpp/core.hpp"
#include <cstdio>
#include <cassert>
using namespace core;

static const char* typeName(int t) {
    static const char* n[] = {"def","kw","ctl","type","str","cmt","num","fn","var","pp","op","punct","anno","tag","prop","const","link"};
    return n[t];
}
int main() {
    std::string src =
        "#include <vector>\n"
        "// 计算阶乘\n"
        "class Calc {\n"
        "public:\n"
        "    static int fact(int n) {\n"
        "        if (n <= 1) return 1;\n"
        "        return n * fact(n - 1); // 递归\n"
        "    }\n"
        "};\n"
        "int main() { return Calc::fact(5); }\n";
    auto ls = lineStarts(src);
    printf("lines=%zu first=%d last=%d\n", ls.size()-1, ls[0], ls.back());
    auto toks = highlight(src, "cpp");
    printf("tokens=%zu\n", toks.size());
    for (size_t i = 0; i < toks.size() && i < 14; ++i)
        printf("  [%d,%d) %-6s %s\n", toks[i].start, toks[i].len, typeName(toks[i].type), src.substr(toks[i].start, toks[i].len).c_str());
    auto s = searchAll(src, "fact", false, true);
    printf("search fact: %zu hits\n", s.size()/2);
    int b = (int)src.find("fact(int n) {") + 12; // '{'
    int m = matchBracket(src, b);
    printf("bracket %d -> %d (%c)\n", b, m, m>=0?src[m]:'?');
    assert(m > b && src[m]=='}');
    auto w = wordAt(src, (int)src.find("fact") + 2);
    printf("word: %s\n", src.substr(w[0], w[1]).c_str());
    int pos = (int)src.find("{") + 1;
    printf("autoIndent: [%s]\n", autoIndent(src, pos, 4, true).c_str());
    auto c = completions(src, (int)src.find("Calc::")+4, "cpp", 5);
    printf("completions: "); for (auto& x : c) printf("%s ", x.c_str()); printf("\n");
    printf("outline: %s\n", outlineJson(src, "cpp").c_str());
    printf("stats: %s\n", statsJson(src).c_str());
    printf("lang: %s %s %s\n", detectLang("a.java").c_str(), detectLang("a.py").c_str(), detectLang("Makefile").c_str());
    printf("scan: %.120s\n", scanTreeJson("/workspace/vscode-mobile/app/src/main/cpp").c_str());
    writeFile("/tmp/core_test.txt", "hello 中文\n");
    bool ok=false; std::string r = readFile("/tmp/core_test.txt", &ok);
    printf("io ok=%d content=%s", ok, r.c_str());
    printf("java outline: %s\n", outlineJson("public class Foo {\n  public static void main(String[] a) {\n  }\n  private int add(int x, int y) { return x+y; }\n}\n", "java").c_str());
    // 回归测试：反向扫描跨行时不能死循环（曾导致 ANR）
    {
        std::string code = "public class A {\n    int x = 1;\n}";
        int rb = matchBracket(code, (int)code.rfind('}'));
        assert(rb == (int)code.find('{'));
        int rb2 = matchBracket("if (a) {\n  foo();\n}\n", 18); // 指向 '}'
        assert(rb2 == 7);
        int rp = matchBracket("if (a) {\n  foo();\n}\n", 15); // 指向 ')'
        assert(rp == 14);
        int rf = matchBracket("void f() {\n\n}", 12);
        assert(rf == 9);
    }
    printf("json: %s\n", highlight("{\"name\": \"x\", \"n\": 12, \"ok\": true}", "json").size() ? "ok" : "bad");
    {
        std::string d1 = diagnoseJson("void f() {\n  if (a) {\n    x();\n}\n");
        printf("diagnose missing: %s\n", d1.c_str());
        assert(d1.find("缺少配对") != std::string::npos && d1.find("\"line\":1") != std::string::npos);
        std::string d2 = diagnoseJson("int x = 1;\n}\n");
        printf("diagnose extra: %s\n", d2.c_str());
        assert(d2.find("多余的 '}'") != std::string::npos && d2.find("\"line\":2") != std::string::npos);
        std::string d3 = diagnoseJson("// { \" [\nString s = \"{\";\nchar c = '{';\n/* ( */\n");
        printf("diagnose clean: %s\n", d3.c_str());
        assert(d3 == "[]");
    }
    {
        // 折叠范围：括号跨行 + 同名嵌套去重
        std::string code = "class A {\n  void f() {\n    x();\n  }\n}\n";
        auto fr = foldingRanges(code, "java");
        printf("folding java:");
        for (int v : fr) printf(" %d", v);
        printf("\n");
        assert(fr.size() == 4);
        assert(fr[0] == 0 && fr[1] == 4 && fr[2] == 1 && fr[3] == 3);
        std::string py = "def f():\n    if x:\n        y()\n    z()\n\nw()\n";
        auto fp = foldingRanges(py, "python");
        printf("folding py:");
        for (int v : fp) printf(" %d", v);
        printf("\n");
        assert(fp.size() == 4);
        std::string md = "# A\nline\n## B\nbody\n# C\n";
        auto fm = foldingRanges(md, "markdown");
        printf("folding md:");
        for (int v : fm) printf(" %d", v);
        printf("\n");
        assert(fm.size() == 4 && fm[0] == 0 && fm[1] == 3);
    }
    printf("ALL OK\n");
    return 0;
}
