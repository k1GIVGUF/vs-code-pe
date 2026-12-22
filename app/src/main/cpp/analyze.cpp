// 静态分析：括号配对 + 语言级启发式检查。
// C/C++ 重点：内存泄漏（new/malloc 未释放）、重复释放、释放后使用、
// 空指针/未初始化指针解引用、delete/delete[] 不匹配；Java：空指针访问；
// Python：缺少冒号、print 语法、缩进问题；JS：== 建议等。
#include "core.hpp"

#include <algorithm>
#include <cctype>
#include <cstring>
#include <map>
#include <set>
#include <sstream>
#include <string>
#include <vector>

namespace core {
namespace {

struct Diag {
    int line, col;
    std::string msg, severity, rule;
};

struct ATok {
    enum K { Id, Num, Str, Op } k;
    std::string s;
    int line, col;
};

bool idStart(char c) { return isalpha((unsigned char)c) || c == '_' || c == '$'; }
bool idChar(char c) { return idStart(c) || isdigit((unsigned char)c); }

std::vector<ATok> tokenize(const std::string& src) {
    std::vector<ATok> out;
    int line = 1, col = 1;
    size_t i = 0, n = src.size();
    auto adv = [&]() {
        if (src[i] == '\n') { line++; col = 1; } else col++;
        i++;
    };
    bool lineStart = true;
    while (i < n) {
        char c = src[i];
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') { adv(); if (c == '\n') lineStart = true; continue; }
        if (lineStart && c == '#') {
            while (i < n && src[i] != '\n') adv();
            continue;
        }
        lineStart = false;
        if (c == '/' && i + 1 < n && src[i + 1] == '/') {
            while (i < n && src[i] != '\n') adv();
            continue;
        }
        if (c == '/' && i + 1 < n && src[i + 1] == '*') {
            adv(); adv();
            while (i < n && !(src[i] == '*' && i + 1 < n && src[i + 1] == '/')) adv();
            if (i < n) { adv(); adv(); }
            continue;
        }
        int tl = line, tc = col;
        if (idStart(c)) {
            size_t st = i;
            while (i < n && idChar(src[i])) adv();
            out.push_back({ATok::Id, src.substr(st, i - st), tl, tc});
            continue;
        }
        if (isdigit((unsigned char)c)) {
            size_t st = i;
            while (i < n && (isalnum((unsigned char)src[i]) || src[i] == '.' || src[i] == '_')) adv();
            out.push_back({ATok::Num, src.substr(st, i - st), tl, tc});
            continue;
        }
        if (c == '"' || c == '\'') {
            char q = c;
            adv();
            std::string val;
            while (i < n && src[i] != q) {
                if (src[i] == '\\' && i + 1 < n) { adv(); val.push_back(src[i]); adv(); }
                else if (src[i] == '\n') break;
                else { val.push_back(src[i]); adv(); }
            }
            if (i < n && src[i] == q) adv();
            out.push_back({ATok::Str, val, tl, tc});
            continue;
        }
        static const char* ops[] = {"===", "!==", "<<=", ">>=", "==", "!=", "<=", ">=", "&&", "||", "++", "--",
                                    "+=", "-=", "*=", "/=", "%=", "<<", ">>", "->", "::", "&=", "|=", "^=", nullptr};
        bool matched = false;
        for (int k = 0; ops[k]; k++) {
            size_t len = strlen(ops[k]);
            if (i + len <= n && src.compare(i, len, ops[k]) == 0) {
                out.push_back({ATok::Op, ops[k], tl, tc});
                for (size_t z = 0; z < len; z++) adv();
                matched = true;
                break;
            }
        }
        if (matched) continue;
        out.push_back({ATok::Op, std::string(1, c), tl, tc});
        adv();
    }
    return out;
}

void bracketDiags(const std::string& src, std::vector<Diag>& out) {
    struct Open { char c; int line, col; };
    std::vector<Open> st;
    int line = 1, col = 1;
    const int n = (int)src.size();
    auto push = [&](int l, int c, const std::string& msg) {
        out.push_back({l, c, msg, "error", "bracket"});
    };
    auto advance = [&](char ch) {
        if (ch == '\n') { line++; col = 1; }
        else if (((unsigned char)ch & 0xC0) != 0x80) col++;
    };
    int i = 0;
    while (i < n) {
        char ch = src[i];
        if (ch == '/' && i + 1 < n && src[i + 1] == '/') {
            while (i < n && src[i] != '\n') { advance(src[i]); i++; }
            continue;
        }
        if (ch == '/' && i + 1 < n && src[i + 1] == '*') {
            advance('/'); advance('*'); i += 2;
            while (i < n && !(src[i] == '*' && i + 1 < n && src[i + 1] == '/')) { advance(src[i]); i++; }
            if (i < n) { advance('*'); advance('/'); i += 2; }
            continue;
        }
        if (ch == '"' || ch == '\'' || ch == '`') {
            char q = ch;
            advance(ch); i++;
            while (i < n) {
                if (src[i] == '\\' && i + 1 < n) { advance(src[i]); advance(src[i + 1]); i += 2; continue; }
                if (src[i] == q) { advance(src[i]); i++; break; }
                if (src[i] == '\n' && q != '`') break;
                advance(src[i]); i++;
            }
            continue;
        }
        if (ch == '(' || ch == '[' || ch == '{') {
            if (st.size() < 400) st.push_back({ch, line, col});
            advance(ch); i++;
            continue;
        }
        if (ch == ')' || ch == ']' || ch == '}') {
            char want = ch == ')' ? '(' : (ch == ']' ? '[' : '{');
            if (st.empty()) {
                push(line, col, std::string("多余的 '") + ch + "'，没有与之配对的 '" + want + "'");
            } else if (st.back().c != want) {
                char expect = st.back().c == '(' ? ')' : (st.back().c == '[' ? ']' : '}');
                push(line, col, std::string("括号不匹配：此处应为 '") + expect + "'，却遇到 '" + ch + "'");
                st.pop_back();
            } else {
                st.pop_back();
            }
            advance(ch); i++;
            continue;
        }
        advance(ch); i++;
    }
    for (const auto& o : st) {
        char close = o.c == '(' ? ')' : (o.c == '[' ? ']' : '}');
        push(o.line, o.col, std::string("'") + o.c + "' 缺少配对的 '" + close + "'");
    }
}

bool isTypeName(const std::string& s) {
    static const std::set<std::string> types = {
        "int", "long", "short", "char", "float", "double", "void", "bool", "unsigned", "signed",
        "size_t", "ssize_t", "uint8_t", "uint16_t", "uint32_t", "uint64_t", "int8_t", "int16_t",
        "int32_t", "int64_t", "wchar_t", "auto", "FILE", "string", "String", "byte"
    };
    if (types.count(s)) return true;
    if (!s.empty() && isupper((unsigned char)s[0])) return true; // 类名/自定义类型
    if (s.size() > 2 && s.substr(s.size() - 2) == "_t") return true;
    return false;
}

void checkAssignInCondition(const std::vector<ATok>& ts, std::vector<Diag>& out) {
    for (size_t i = 0; i + 2 < ts.size(); i++) {
        if (ts[i].k == ATok::Id && (ts[i].s == "if" || ts[i].s == "while") &&
            ts[i + 1].k == ATok::Op && ts[i + 1].s == "(") {
            int depth = 0;
            for (size_t j = i + 1; j < ts.size(); j++) {
                if (ts[j].k == ATok::Op && ts[j].s == "(") depth++;
                else if (ts[j].k == ATok::Op && ts[j].s == ")") { depth--; if (depth == 0) break; }
                else if (depth == 1 && ts[j].k == ATok::Op && ts[j].s == "=") {
                    out.push_back({ts[j].line, ts[j].col, "条件表达式中使用了赋值运算符 '='，是否应为 '=='？",
                                   "warning", "assignment-in-condition"});
                }
            }
        }
    }
}

struct PtrVar {
    int declLine = 0;
    int scopeDepth = 0;
    int allocLine = 0;
    int freedLine = 0;
    std::string kind; // new / new[] / malloc
    bool allocated = false;
    bool freed = false;
    bool isNull = false;
    bool uninit = false;
    bool escaped = false;
    bool reported = false;
    bool usedAsPtr = false;
};

bool isUnaryContext(const std::vector<ATok>& ts, size_t i) {
    if (i == 0) return true;
    const ATok& p = ts[i - 1];
    if (p.k == ATok::Op) {
        const std::string& s = p.s;
        if (s == "(" || s == "," || s == "=" || s == "==" || s == "!=" || s == "&&" || s == "||" ||
            s == "!" || s == "?" || s == ":" || s == ";" || s == "{" || s == "}" || s == "+" ||
            s == "-" || s == "*" || s == "/" || s == "%" || s == "<" || s == ">" || s == "<=" ||
            s == ">=" || s == "<<" || s == ">>" || s == "&" || s == "|" || s == "^" || s == "+=" || s == "-=")
            return true;
    }
    if (p.k == ATok::Id && (p.s == "return" || p.s == "throw" || p.s == "case")) return true;
    return false;
}

void analyzeCpp(const std::vector<ATok>& ts, bool java, std::vector<Diag>& out) {
    checkAssignInCondition(ts, out);
    std::map<std::string, PtrVar> vars;
    std::vector<std::string> order;
    int depth = 0;

    auto reportLeak = [&](const std::string& name, PtrVar& v) {
        if (v.reported || v.freed || v.escaped || !v.allocated) return;
        v.reported = true;
        out.push_back({v.allocLine, 1,
                       "可能存在内存泄漏：'" + name + "' 通过 " + v.kind + " 分配（第 " +
                           std::to_string(v.allocLine) + " 行）后未释放",
                       "error", "memory-leak"});
    };

    // 解析赋值右侧：返回 kind（"new"/"new[]"/"malloc"/"null"/"addr"/"other"）
    auto classifyRhs = [&](size_t eqPos, int& allocLine, std::string& kind) -> std::string {
        size_t j = eqPos + 1;
        // 跳过强制类型转换 (Type*)
        if (j < ts.size() && ts[j].k == ATok::Op && ts[j].s == "(") {
            size_t k = j + 1;
            bool hasStar = false;
            while (k < ts.size() && !(ts[k].k == ATok::Op && ts[k].s == ")")) {
                if (ts[k].k == ATok::Op && ts[k].s == "*") hasStar = true;
                k++;
            }
            if (k < ts.size() && hasStar) j = k + 1;
        }
        if (j >= ts.size()) return "other";
        if (ts[j].k == ATok::Id) {
            if (ts[j].s == "new") {
                allocLine = ts[j].line;
                // 判断 new Type[n] 还是 new Type(...)
                size_t k = j + 1;
                bool arr = false;
                while (k < ts.size()) {
                    if (ts[k].k == ATok::Op && ts[k].s == "[") { arr = true; break; }
                    if (ts[k].k == ATok::Op && (ts[k].s == ";" || ts[k].s == "," || ts[k].s == ")")) break;
                    if (ts[k].k == ATok::Op && ts[k].s == "(") {
                        // 跳过构造参数
                        int d = 0;
                        for (; k < ts.size(); k++) {
                            if (ts[k].s == "(") d++;
                            else if (ts[k].s == ")") { d--; if (d == 0) { k++; break; } }
                        }
                        break;
                    }
                    k++;
                }
                kind = arr ? "new[]" : "new";
                return "alloc";
            }
            if (ts[j].s == "malloc" || ts[j].s == "calloc" || ts[j].s == "realloc" || ts[j].s == "strdup" || ts[j].s == "strndup") {
                allocLine = ts[j].line;
                kind = ts[j].s;
                return "alloc";
            }
            if (ts[j].s == "nullptr" || ts[j].s == "NULL") { kind = "null"; return "null"; }
        }
        if (ts[j].k == ATok::Num && ts[j].s == "0") {
            // 只有单独的 0 才视为空指针
            if (j + 1 >= ts.size() || (ts[j + 1].k == ATok::Op && (ts[j + 1].s == ";" || ts[j + 1].s == "," || ts[j + 1].s == ")")))
                { kind = "null"; return "null"; }
        }
        if (ts[j].k == ATok::Op && ts[j].s == "&") { kind = "addr"; return "addr"; }
        return "other";
    };

    size_t i = 0;
    while (i < ts.size()) {
        const ATok& t = ts[i];
        if (t.k == ATok::Op && t.s == "{") { depth++; i++; continue; }
        if (t.k == ATok::Op && t.s == "}") {
            depth = std::max(0, depth - 1);
            for (auto& kv : vars) {
                if (kv.second.scopeDepth > depth) reportLeak(kv.first, kv.second);
            }
            i++;
            continue;
        }
        if (java) {
            // Java 空指针分析：Type name = null;
            if (t.k == ATok::Id && isTypeName(t.s) && i + 3 < ts.size() &&
                ts[i + 1].k == ATok::Id && ts[i + 2].k == ATok::Op && ts[i + 2].s == "=" &&
                ts[i + 3].k == ATok::Id && ts[i + 3].s == "null") {
                std::string name = ts[i + 1].s;
                PtrVar v; v.declLine = t.line; v.isNull = true; v.scopeDepth = depth;
                vars[name] = v;
                i += 4;
                continue;
            }
            // name = ...
            if (t.k == ATok::Id && i + 1 < ts.size() && ts[i + 1].k == ATok::Op && ts[i + 1].s == "=") {
                auto it = vars.find(t.s);
                if (it != vars.end()) {
                    int al = 0; std::string kind;
                    std::string c = classifyRhs(i + 1, al, kind);
                    it->second.isNull = (c == "null");
                }
                i += 2;
                continue;
            }
            // name.xxx 使用
            if (t.k == ATok::Id && i + 1 < ts.size() && ts[i + 1].k == ATok::Op && ts[i + 1].s == ".") {
                auto it = vars.find(t.s);
                if (it != vars.end() && it->second.isNull && !it->second.reported) {
                    it->second.reported = true;
                    out.push_back({t.line, t.col,
                                   "可能发生空指针访问：'" + t.s + "' 在此处为 null，访问其成员可能抛出 NullPointerException",
                                   "error", "null-deref"});
                }
            }
            i++;
            continue;
        }

        // C/C++ 指针声明：Type * name
        if (t.k == ATok::Id && isTypeName(t.s)) {
            size_t j = i + 1;
            int stars = 0;
            while (j < ts.size() && ts[j].k == ATok::Op && ts[j].s == "*") { stars++; j++; }
            if (stars > 0 && j < ts.size() && ts[j].k == ATok::Id) {
                // 排除乘法表达式：要求声明前处于语句起始位置
                bool declCtx = (i == 0) || (ts[i - 1].k == ATok::Op &&
                    (ts[i - 1].s == ";" || ts[i - 1].s == "{" || ts[i - 1].s == "}" || ts[i - 1].s == "(" ||
                     ts[i - 1].s == ",")) || (ts[i - 1].k == ATok::Id && (ts[i - 1].s == "return" || ts[i - 1].s == "const"));
                if (declCtx) {
                    std::string name = ts[j].s;
                    PtrVar v;
                    v.declLine = ts[j].line;
                    v.scopeDepth = depth;
                    v.uninit = true;
                    size_t k = j + 1;
                    if (k < ts.size() && ts[k].k == ATok::Op && ts[k].s == "=") {
                        int al = 0; std::string kind;
                        std::string c = classifyRhs(k, al, kind);
                        v.uninit = false;
                        if (c == "alloc") {
                            v.allocated = true; v.allocLine = al; v.kind = kind;
                        } else if (c == "null") {
                            v.isNull = true;
                        }
                        k++;
                    }
                    if (vars.count(name) == 0) order.push_back(name);
                    vars[name] = v;
                    i = k;
                    continue;
                }
            }
        }

        // 赋值 name = RHS（排除 *p = / p->x = / p.x = 这类通过指针修改目标的赋值）
        bool throughPtr = i > 0 && ts[i - 1].k == ATok::Op &&
                          ((ts[i - 1].s == "*" && isUnaryContext(ts, i - 1)) ||
                           ts[i - 1].s == "->" || ts[i - 1].s == ".");
        if (!throughPtr && t.k == ATok::Id && i + 1 < ts.size() && ts[i + 1].k == ATok::Op && ts[i + 1].s == "=") {
            auto it = vars.find(t.s);
            if (it != vars.end()) {
                PtrVar& v = it->second;
                int al = 0; std::string kind;
                std::string c = classifyRhs(i + 1, al, kind);
                if (c == "alloc") {
                    if (v.allocated && !v.freed) reportLeak(t.s, v);
                    v.allocated = true; v.allocLine = al; v.kind = kind;
                    v.freed = false; v.isNull = false; v.uninit = false; v.reported = false;
                    v.scopeDepth = depth;
                } else if (c == "null") {
                    if (v.allocated && !v.freed) reportLeak(t.s, v);
                    v.isNull = true; v.allocated = false; v.uninit = false;
                } else if (c == "addr") {
                    if (v.allocated && !v.freed) reportLeak(t.s, v);
                    v.allocated = false; v.isNull = false; v.uninit = false;
                } else {
                    // 可能是从另一个指针赋值
                    size_t rhs = i + 2;
                    if (rhs < ts.size() && ts[rhs].k == ATok::Id) {
                        auto src = vars.find(ts[rhs].s);
                        if (src != vars.end()) src->second.escaped = true;
                    }
                    if (v.allocated && !v.freed) reportLeak(t.s, v);
                    v.allocated = false; v.isNull = false; v.uninit = false;
                }
            }
            i += 2;
            continue;
        }

        // delete / delete[]
        if (t.k == ATok::Id && t.s == "delete") {
            bool isArr = false;
            size_t j = i + 1;
            if (j + 1 < ts.size() && ts[j].k == ATok::Op && ts[j].s == "[" &&
                ts[j + 1].k == ATok::Op && ts[j + 1].s == "]") {
                isArr = true; j += 2;
            }
            if (j < ts.size() && ts[j].k == ATok::Id) {
                auto it = vars.find(ts[j].s);
                if (it == vars.end()) {
                    out.push_back({t.line, t.col, "delete 了未由 new 分配的指针 '" + ts[j].s + "'", "warning", "bad-delete"});
                } else {
                    PtrVar& v = it->second;
                    if (v.freed) {
                        out.push_back({t.line, t.col, "重复释放（double free）：'" + ts[j].s + "' 已经被释放过", "error", "double-free"});
                    } else if (v.isNull) {
                        out.push_back({t.line, t.col, "delete 空指针（无效果）", "warning", "null-delete"});
                    } else if (v.uninit) {
                        out.push_back({t.line, t.col, "delete 未初始化的指针 '" + ts[j].s + "'", "warning", "uninit-delete"});
                    } else if (v.allocated) {
                        bool allocArr = v.kind == "new[]";
                        if (v.kind.rfind("new", 0) == 0 && allocArr != isArr) {
                            out.push_back({t.line, t.col,
                                           isArr ? "对非数组 new 使用了 delete[]，应为 delete" : "对 new[] 分配的内存使用了 delete，应为 delete[]",
                                           "warning", "delete-mismatch"});
                        }
                        v.freed = true; v.freedLine = t.line; v.allocated = false;
                    }
                }
                i = j + 1;
                continue;
            }
            i++;
            continue;
        }

        // free(name)
        if (t.k == ATok::Id && t.s == "free" && i + 2 < ts.size() &&
            ts[i + 1].k == ATok::Op && ts[i + 1].s == "(" && ts[i + 2].k == ATok::Id) {
            auto it = vars.find(ts[i + 2].s);
            if (it != vars.end()) {
                PtrVar& v = it->second;
                if (v.freed) {
                    out.push_back({t.line, t.col, "重复释放（double free）：'" + ts[i + 2].s + "' 已经被 free 过", "error", "double-free"});
                } else if (v.allocated) {
                    v.freed = true; v.freedLine = t.line; v.allocated = false;
                }
            }
            i += 3;
            continue;
        }

        // 解引用 *p / p-> / p[
        if (t.k == ATok::Op && t.s == "*" && i + 1 < ts.size() && ts[i + 1].k == ATok::Id && isUnaryContext(ts, i)) {
            auto it = vars.find(ts[i + 1].s);
            if (it != vars.end()) {
                PtrVar& v = it->second;
                const std::string& name = ts[i + 1].s;
                if (v.freed) {
                    out.push_back({t.line, t.col, "释放后使用（use-after-free）：'" + name + "' 在释放后仍被解引用", "error", "use-after-free"});
                } else if (v.isNull) {
                    out.push_back({t.line, t.col, "空指针解引用：'" + name + "' 为 null，访问 *" + name + " 会崩溃", "error", "null-deref"});
                } else if (v.uninit) {
                    out.push_back({t.line, t.col, "未初始化的指针被解引用：'" + name + "'", "warning", "uninit-deref"});
                }
            }
            i++;
            continue;
        }
        if (t.k == ATok::Id && i + 1 < ts.size() && ts[i + 1].k == ATok::Op &&
            (ts[i + 1].s == "->" || ts[i + 1].s == "[")) {
            auto it = vars.find(t.s);
            if (it != vars.end()) {
                PtrVar& v = it->second;
                if (v.freed) {
                    out.push_back({t.line, t.col, "释放后使用（use-after-free）：'" + t.s + "' 在释放后仍被访问", "error", "use-after-free"});
                } else if (v.isNull) {
                    out.push_back({t.line, t.col, "空指针访问：'" + t.s + "' 为 null", "error", "null-deref"});
                } else if (v.uninit) {
                    out.push_back({t.line, t.col, "未初始化的指针被访问：'" + t.s + "'", "warning", "uninit-deref"});
                }
            }
        }

        // return p / 函数参数传递：视为指针逃逸，避免误报泄漏
        if (t.k == ATok::Id && t.s == "return" && i + 1 < ts.size() && ts[i + 1].k == ATok::Id) {
            auto it = vars.find(ts[i + 1].s);
            if (it != vars.end()) it->second.escaped = true;
        }
        if (t.k == ATok::Id && i > 0 && i + 1 < ts.size() &&
            (ts[i - 1].s == "(" || ts[i - 1].s == ",") && (ts[i + 1].s == ")" || ts[i + 1].s == ",")) {
            auto it = vars.find(t.s);
            if (it != vars.end()) it->second.escaped = true;
        }
        i++;
    }
    for (auto& kv : vars) reportLeak(kv.first, kv.second);
}

void analyzePython(const std::string& src, std::vector<Diag>& out) {
    std::istringstream iss(src);
    std::string raw;
    int lineNo = 0;
    std::vector<std::string> lines;
    while (std::getline(iss, raw)) {
        if (!raw.empty() && raw.back() == '\r') raw.pop_back();
        lines.push_back(raw);
    }
    bool inTriple = false;
    char tripleChar = 0;
    int prevBlockLine = -1; // 行号（0 基）
    int prevIndent = 0;
    for (int idx = 0; idx < (int)lines.size(); idx++) {
        const std::string& ln = lines[idx];
        int indent = 0;
        bool tab = false, space = false;
        size_t k = 0;
        while (k < ln.size() && (ln[k] == ' ' || ln[k] == '\t')) {
            if (ln[k] == '\t') { tab = true; indent += 4; } else { space = true; indent++; }
            k++;
        }
        // 去除字符串与注释（简化：跳过引号内容，找 # 注释）
        std::string code;
        std::string rawCode;
        bool inStr = false;
        char q = 0;
        for (size_t z = k; z < ln.size(); z++) {
            char c = ln[z];
            if (inTriple) {
                if (c == tripleChar && z + 2 < ln.size() && ln[z + 1] == tripleChar && ln[z + 2] == tripleChar) {
                    inTriple = false; z += 2;
                }
                continue;
            }
            if (inStr) {
                if (c == '\\') { z++; continue; }
                if (c == q) inStr = false;
                continue;
            }
            if (c == '#') break;
            if (c == '"' || c == '\'') {
                // 三引号
                if (z + 2 < ln.size() && ln[z + 1] == c && ln[z + 2] == c) {
                    inTriple = true; tripleChar = c; z += 2; continue;
                }
                inStr = true; q = c;
                rawCode.push_back(c);
                continue;
            }
            code.push_back(c);
            rawCode.push_back(c);
        }
        while (!rawCode.empty() && isspace((unsigned char)rawCode.back())) rawCode.pop_back();
        // 去掉尾部空白
        while (!code.empty() && isspace((unsigned char)code.back())) code.pop_back();
        size_t first = code.find_first_not_of(" \t");
        if (first == std::string::npos) continue;
        std::string trimmed = code.substr(first);
        if (inTriple) continue;
        lineNo = idx + 1;
        if (tab && space) {
            out.push_back({lineNo, 1, "缩进混用了 Tab 与空格，建议统一使用 4 个空格", "warning", "indent-mix"});
        }
        // 检查上一行是否是块起始
        if (prevBlockLine >= 0) {
            if (indent <= prevIndent) {
                out.push_back({lineNo, 1, "缩进块缺失：冒号后的代码块需要进一步缩进", "error", "indent-block"});
            }
            prevBlockLine = -1;
        }
        static const char* blockKw[] = {"if", "elif", "else", "for", "while", "def", "class", "try",
                                        "except", "finally", "with", "match", "case", nullptr};
        bool isBlock = false;
        for (int b = 0; blockKw[b]; b++) {
            std::string kw = blockKw[b];
            if (trimmed.rfind(kw, 0) == 0 && (trimmed.size() == kw.size() || !idChar(trimmed[kw.size()]))) {
                isBlock = true; break;
            }
        }
        if (isBlock) {
            if (trimmed.empty() || trimmed.back() != ':') {
                out.push_back({lineNo, (int)(k + 1), "此处缺少冒号 ':'", "error", "python-colon"});
            } else {
                prevBlockLine = lineNo - 1;
                prevIndent = indent;
            }
        }
        // Python 3 print 必须带括号
        std::string rawTrim = rawCode;
        size_t rf = rawTrim.find_first_not_of(" \t");
        if (rf != std::string::npos) rawTrim = rawTrim.substr(rf);
        if (rawTrim.rfind("print", 0) == 0 && rawTrim.size() > 5 && !idChar(rawTrim[5])) {
            size_t z = 5;
            while (z < rawTrim.size() && (rawTrim[z] == ' ' || rawTrim[z] == '\t')) z++;
            if (z < rawTrim.size() && rawTrim[z] != '(' && rawTrim[z] != '=') {
                out.push_back({lineNo, (int)(k + 1), "Python 3 的 print 是函数，需要写成 print(...)", "error", "python-print"});
            }
        }
        // 条件中单等号
        if (trimmed.rfind("if ", 0) == 0 || trimmed.rfind("elif ", 0) == 0 || trimmed.rfind("while ", 0) == 0) {
            for (size_t z = 0; z < trimmed.size(); z++) {
                if (trimmed[z] != '=') continue;
                char prev = z > 0 ? trimmed[z - 1] : 0;
                char next = z + 1 < trimmed.size() ? trimmed[z + 1] : 0;
                if (prev == '=' || prev == '!' || prev == '<' || prev == '>' || prev == ':' || next == '=') continue;
                out.push_back({lineNo, (int)(k + 1 + z), "条件表达式中使用了 '='，是否应为 '=='？", "warning", "assignment-in-condition"});
                break;
            }
        }
        // def 缺少参数括号
        if (trimmed.rfind("def ", 0) == 0 && trimmed.find('(') == std::string::npos) {
            out.push_back({lineNo, (int)(k + 1), "def 语句缺少参数括号 ()", "error", "python-def"});
        }
    }
}

void analyzeJs(const std::vector<ATok>& ts, std::vector<Diag>& out) {
    checkAssignInCondition(ts, out);
    for (size_t i = 0; i < ts.size(); i++) {
        if (ts[i].k == ATok::Op && (ts[i].s == "==" || ts[i].s == "!=")) {
            out.push_back({ts[i].line, ts[i].col, "建议使用严格相等 '" + ts[i].s + "=' 代替 '" + ts[i].s + "'",
                           "warning", "eqeqeq"});
        }
    }
}

} // namespace

std::string analyzeJson(const std::string& src, const std::string& lang) {
    std::vector<Diag> diags;
    bracketDiags(src, diags);
    try {
        if (lang == "cpp" || lang == "c" || lang == "java" || lang == "javascript") {
            auto ts = tokenize(src);
            if (lang == "cpp" || lang == "c") analyzeCpp(ts, false, diags);
            else if (lang == "java") analyzeCpp(ts, true, diags);
            else analyzeJs(ts, diags);
        } else if (lang == "python") {
            analyzePython(src, diags);
        }
    } catch (...) {
    }
    // 排序 + 去重
    std::sort(diags.begin(), diags.end(), [](const Diag& a, const Diag& b) {
        if (a.line != b.line) return a.line < b.line;
        if (a.col != b.col) return a.col < b.col;
        return a.rule < b.rule;
    });
    std::vector<Diag> uniq;
    for (auto& d : diags) {
        bool dup = false;
        for (auto& u : uniq) {
            if (u.line == d.line && u.col == d.col && u.rule == d.rule && u.msg == d.msg) { dup = true; break; }
        }
        if (!dup) uniq.push_back(d);
        if (uniq.size() >= 200) break;
    }
    std::string out = "[";
    for (size_t i = 0; i < uniq.size(); i++) {
        if (i) out += ",";
        const auto& d = uniq[i];
        out += "{\"line\":" + std::to_string(d.line) + ",\"col\":" + std::to_string(d.col) +
               ",\"msg\":" + jsonEscape(d.msg) + ",\"severity\":" + jsonEscape(d.severity) +
               ",\"rule\":" + jsonEscape(d.rule) + "}";
    }
    out += "]";
    return out;
}

} // namespace core
