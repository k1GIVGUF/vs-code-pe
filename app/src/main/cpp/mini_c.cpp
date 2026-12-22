// 内置轻量 C / C++ / Java 解释器（离线子集）。
// 目标：在手机上无需外部工具链即可编译并运行常见教学/示例程序，
// 同时把语法错误、空指针、释放后使用、重复释放、内存泄漏等以诊断形式返回。
#include "runtime.hpp"
#include "core.hpp"

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <map>
#include <memory>
#include <set>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

namespace core {
namespace {

struct Tok {
    enum K { End, Id, Num, Str, Chr, Op } k = End;
    std::string s;
    long long iv = 0;
    double dv = 0;
    bool isInt = true;
    int line = 1, col = 1;
};

static bool isIdStart(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || c == '$';
}
static bool isIdChar(char c) {
    return isIdStart(c) || (c >= '0' && c <= '9');
}

static std::vector<Tok> lexMini(const std::string& src) {
    std::vector<Tok> out;
    int line = 1, col = 1;
    size_t i = 0, n = src.size();
    auto adv = [&]() {
        if (src[i] == '\n') { line++; col = 1; } else { col++; }
        i++;
    };
    while (i < n) {
        char c = src[i];
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') { adv(); continue; }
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
        if (c == '#') { // 预处理指令：整行跳过
            while (i < n && src[i] != '\n') adv();
            continue;
        }
        if (c == '@') { // Java 注解：跳过 @Name
            adv();
            while (i < n && isIdChar(src[i])) adv();
            continue;
        }
        int tl = line, tc = col;
        if (isIdStart(c)) {
            size_t st = i;
            while (i < n && isIdChar(src[i])) adv();
            Tok t; t.k = Tok::Id; t.s = src.substr(st, i - st); t.line = tl; t.col = tc;
            out.push_back(t);
            continue;
        }
        if ((c >= '0' && c <= '9') || (c == '.' && i + 1 < n && src[i + 1] >= '0' && src[i + 1] <= '9')) {
            size_t st = i;
            bool isHex = false, isFloat = false;
            if (c == '0' && i + 1 < n && (src[i + 1] == 'x' || src[i + 1] == 'X')) {
                isHex = true; adv(); adv();
                while (i < n && ((src[i] >= '0' && src[i] <= '9') || (src[i] >= 'a' && src[i] <= 'f') || (src[i] >= 'A' && src[i] <= 'F'))) adv();
            } else {
                while (i < n && src[i] >= '0' && src[i] <= '9') adv();
                if (i < n && src[i] == '.') { isFloat = true; adv(); while (i < n && src[i] >= '0' && src[i] <= '9') adv(); }
                if (i < n && (src[i] == 'e' || src[i] == 'E')) {
                    isFloat = true; adv();
                    if (i < n && (src[i] == '+' || src[i] == '-')) adv();
                    while (i < n && src[i] >= '0' && src[i] <= '9') adv();
                }
            }
            size_t numEnd = i;
            while (i < n && (src[i] == 'f' || src[i] == 'F' || src[i] == 'l' || src[i] == 'L' || src[i] == 'u' || src[i] == 'U')) adv();
            std::string lit = src.substr(st, numEnd - st);
            Tok t; t.k = Tok::Num; t.line = tl; t.col = tc;
            if (isHex) {
                t.iv = (long long)strtoull(lit.c_str(), nullptr, 16);
                t.dv = (double)t.iv; t.isInt = true;
            } else if (isFloat) {
                t.dv = strtod(lit.c_str(), nullptr); t.iv = (long long)t.dv; t.isInt = false;
            } else {
                t.iv = strtoll(lit.c_str(), nullptr, 10);
                t.dv = (double)t.iv; t.isInt = true;
            }
            out.push_back(t);
            continue;
        }
        if (c == '"' || c == '\'') {
            char q = c;
            adv();
            std::string val;
            while (i < n && src[i] != q) {
                if (src[i] == '\\' && i + 1 < n) {
                    adv();
                    char e = src[i];
                    switch (e) {
                        case 'n': val.push_back('\n'); break;
                        case 't': val.push_back('\t'); break;
                        case 'r': val.push_back('\r'); break;
                        case '0': val.push_back('\0'); break;
                        case '\\': val.push_back('\\'); break;
                        case '"': val.push_back('"'); break;
                        case '\'': val.push_back('\''); break;
                        default: val.push_back(e); break;
                    }
                    adv();
                } else {
                    val.push_back(src[i]);
                    adv();
                }
            }
            if (i < n && src[i] == q) adv();
            Tok t; t.k = q == '"' ? Tok::Str : Tok::Chr; t.s = val; t.line = tl; t.col = tc;
            out.push_back(t);
            continue;
        }
        // 运算符
        static const char* ops3[] = {"<<=", ">>=", "...", nullptr};
        static const char* ops2[] = {"==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=", "-=",
                                     "*=", "/=", "%=", "<<", ">>", "->", "::", "&=", "|=", "^=", nullptr};
        bool matched = false;
        for (int k = 0; ops3[k]; k++) {
            if (i + 2 < n && src[i] == ops3[k][0] && src[i + 1] == ops3[k][1] && src[i + 2] == ops3[k][2]) {
                Tok t; t.k = Tok::Op; t.s = ops3[k]; t.line = tl; t.col = tc;
                out.push_back(t); adv(); adv(); adv(); matched = true; break;
            }
        }
        if (matched) continue;
        for (int k = 0; ops2[k]; k++) {
            if (i + 1 < n && src[i] == ops2[k][0] && src[i + 1] == ops2[k][1]) {
                Tok t; t.k = Tok::Op; t.s = ops2[k]; t.line = tl; t.col = tc;
                out.push_back(t); adv(); adv(); matched = true; break;
            }
        }
        if (matched) continue;
        Tok t; t.k = Tok::Op; t.s = std::string(1, c); t.line = tl; t.col = tc;
        out.push_back(t);
        adv();
    }
    Tok e; e.k = Tok::End; e.line = line; e.col = col;
    out.push_back(e);
    return out;
}

struct Cell;
struct Value;
using CellP = std::shared_ptr<Cell>;
using ValP = std::shared_ptr<Value>;

struct Value {
    enum T { Nil, Int, Dbl, Bool, Str, Chr, Arr, Obj, Ptr, Stream, Endl, Type } t = Nil;
    long long i = 0;
    double d = 0;
    bool b = false;
    std::string s;
    std::vector<CellP> arr;
    std::string cls;
    std::map<std::string, CellP> fields;
    CellP ptr;
    bool heap = false;
    int allocLine = 0;
    bool freed = false;
    bool allocArray = false;
};

struct Cell {
    ValP v;
    bool alive = true;
    bool heap = false;
    int allocLine = 0;
    bool allocArray = false;
};

static ValP mkNil() { auto v = std::make_shared<Value>(); v->t = Value::Nil; return v; }
static ValP mkInt(long long x) { auto v = std::make_shared<Value>(); v->t = Value::Int; v->i = x; v->d = (double)x; return v; }
static ValP mkDbl(double x) { auto v = std::make_shared<Value>(); v->t = Value::Dbl; v->d = x; v->i = (long long)x; return v; }
static ValP mkBool(bool b) { auto v = std::make_shared<Value>(); v->t = Value::Bool; v->b = b; v->i = b ? 1 : 0; return v; }
static ValP mkStr(const std::string& s) { auto v = std::make_shared<Value>(); v->t = Value::Str; v->s = s; return v; }
static ValP mkChr(char c) { auto v = std::make_shared<Value>(); v->t = Value::Chr; v->i = (unsigned char)c; v->s = std::string(1, c); return v; }
static ValP mkArr() { auto v = std::make_shared<Value>(); v->t = Value::Arr; return v; }
static ValP mkObj(const std::string& cls) { auto v = std::make_shared<Value>(); v->t = Value::Obj; v->cls = cls; return v; }
static ValP mkStream() { auto v = std::make_shared<Value>(); v->t = Value::Stream; return v; }
static ValP mkEndl() { auto v = std::make_shared<Value>(); v->t = Value::Endl; return v; }
static ValP mkPtr(CellP c) { auto v = std::make_shared<Value>(); v->t = Value::Ptr; v->ptr = c; return v; }

struct ParseErr : std::runtime_error {
    int line, col;
    ParseErr(int l, int c, const std::string& m) : std::runtime_error(m), line(l), col(c) {}
};
struct RuntimeErr : std::runtime_error {
    int line, col;
    RuntimeErr(int l, int c, const std::string& m) : std::runtime_error(m), line(l), col(c) {}
};
struct ReturnSig { ValP v; };
struct BreakSig {};
struct ContinueSig {};

struct Param { std::string type, name; };

struct FuncDef {
    std::string name, retType, className;
    std::vector<Param> params;
    size_t bodyStart = 0, bodyEnd = 0;
    bool isCtor = false;
    bool isStatic = false;
    bool isVirtual = false;
    int line = 1;
};

struct ClassDef {
    std::string name, base, outer;
    std::map<std::string, ValP> fieldDefaults;
    std::map<std::string, std::string> fieldTypes;
    std::map<std::string, CellP> statics;
    std::map<std::string, FuncDef> methods;
    std::shared_ptr<FuncDef> ctor;
    std::vector<std::string> fieldOrder;
};

class Mini {
public:
    std::string lang;
    std::string src;
    std::vector<Tok> toks;
    size_t p = 0;
    std::string out;
    std::string stdinText;
    std::vector<std::map<std::string, CellP>> scopes;
    std::map<std::string, FuncDef> funcs;
    std::map<std::string, std::shared_ptr<ClassDef>> classes;
    std::vector<CellP> heapAllocs;
    std::set<CellP> reportedLeaks;
    std::string curClass;
    long long steps = 0;
    static constexpr long long STEP_LIMIT = 8000000;
    std::vector<RunError> runtimeWarnings;

    Mini(const std::string& source, const std::string& language, const std::string& in)
        : lang(language), src(source), stdinText(in) {
        toks = lexMini(source);
        scopes.push_back({});
    }

    // ---------- 词法辅助 ----------
    Tok& cur() { return toks[p]; }
    Tok& peek(int k = 1) { return toks[std::min(toks.size() - 1, p + k)]; }
    bool atEnd() { return cur().k == Tok::End; }
    bool isId(const char* s) { return cur().k == Tok::Id && cur().s == s; }
    bool isOp(const char* s) { return cur().k == Tok::Op && cur().s == s; }
    bool eatId(const char* s) { if (isId(s)) { p++; return true; } return false; }
    bool eatOp(const char* s) { if (isOp(s)) { p++; return true; } return false; }
    void expectOp(const char* s) {
        if (!eatOp(s)) err("此处需要 '" + std::string(s) + "'，但遇到 '" + tokText(cur()) + "'");
    }
    std::string tokText(const Tok& t) {
        if (t.k == Tok::End) return "文件结尾";
        if (t.k == Tok::Str) return "\"" + t.s + "\"";
        return t.s;
    }
    void err(const std::string& m) { throw ParseErr(cur().line, cur().col, m); }
    void checkSteps(int line) {
        if (++steps > STEP_LIMIT) throw RuntimeErr(line, 1, "执行步数超过上限（可能存在死循环）");
    }

    static bool isBuiltinType(const std::string& t) {
        static const std::set<std::string> s = {
            "void", "int", "long", "short", "char", "float", "double", "bool", "boolean", "byte",
            "unsigned", "signed", "size_t", "auto", "var", "String", "string", "Object", "var"
        };
        return s.count(t) > 0;
    }
    static bool isArrayLikeType(const std::string& t) {
        return t.find("vector") != std::string::npos || t.find("List") != std::string::npos ||
               t.find("list") != std::string::npos || t.find("[]") != std::string::npos ||
               t.find("Array") != std::string::npos;
    }

    // ---------- 作用域 ----------
    void enterScope() { scopes.push_back({}); }
    void leaveScope() { if (scopes.size() > 1) scopes.pop_back(); }
    CellP lookup(const std::string& name) {
        for (int i = (int)scopes.size() - 1; i >= 0; i--) {
            auto it = scopes[i].find(name);
            if (it != scopes[i].end()) return it->second;
        }
        return nullptr;
    }
    CellP declare(const std::string& name, ValP v) {
        auto c = std::make_shared<Cell>();
        c->v = v ? v : mkNil();
        scopes.back()[name] = c;
        return c;
    }
    void assignVar(const std::string& name, ValP v) {
        CellP c = lookup(name);
        if (c) { c->v = v; return; }
        // 静态字段 / 当前实例字段
        if (!curClass.empty()) {
            auto ci = classes.find(curClass);
            if (ci != classes.end()) {
                auto st = ci->second->statics.find(name);
                if (st != ci->second->statics.end()) { st->second->v = v; return; }
            }
        }
        CellP th = lookup("this");
        if (th && th->v && th->v->t == Value::Obj) {
            auto f = th->v->fields.find(name);
            if (f != th->v->fields.end()) { f->second->v = v; return; }
        }
        throw ParseErr(cur().line, cur().col, "未定义的变量: " + name);
    }

    ValP lookupValue(const std::string& name) {
        CellP c = lookup(name);
        if (c) return c->v;
        std::string cn = curClass;
        for (int guard = 0; !cn.empty() && guard < 8; guard++) {
            auto ci = classes.find(cn);
            if (ci == classes.end()) break;
            auto st = ci->second->statics.find(name);
            if (st != ci->second->statics.end()) return st->second->v;
            cn = ci->second->outer;
        }
        CellP th = lookup("this");
        if (th && th->v && th->v->t == Value::Obj) {
            auto f = th->v->fields.find(name);
            if (f != th->v->fields.end()) return f->second->v;
        }
        return nullptr;
    }

    // ---------- 值工具 ----------
    static bool truthy(const ValP& v) {
        if (!v) return false;
        switch (v->t) {
            case Value::Nil: return false;
            case Value::Bool: return v->b;
            case Value::Int: return v->i != 0;
            case Value::Dbl: return v->d != 0;
            case Value::Str: return !v->s.empty();
            case Value::Chr: return v->i != 0;
            case Value::Arr: return true;
            case Value::Obj: return true;
            case Value::Ptr: return v->ptr != nullptr;
            case Value::Endl: return true;
            case Value::Stream: return true;
            default: return false;
        }
    }
    static bool isNum(const ValP& v) {
        return v && (v->t == Value::Int || v->t == Value::Dbl || v->t == Value::Chr || v->t == Value::Bool);
    }
    static double numOf(const ValP& v) {
        if (!v) return 0;
        if (v->t == Value::Dbl) return v->d;
        if (v->t == Value::Bool) return v->b ? 1 : 0;
        return (double)v->i;
    }
    static long long intOf(const ValP& v) {
        if (!v) return 0;
        if (v->t == Value::Dbl) return (long long)v->d;
        if (v->t == Value::Bool) return v->b ? 1 : 0;
        return v->i;
    }
    std::string toStr(const ValP& v) {
        if (!v) return "";
        switch (v->t) {
            case Value::Nil: return lang == "java" ? "null" : "nil";
            case Value::Int: return std::to_string(v->i);
            case Value::Dbl: {
                char buf[64];
                double d = v->d;
                if (std::fabs(d - (double)(long long)d) < 1e-9 && std::fabs(d) < 1e15) {
                    snprintf(buf, sizeof(buf), "%.1f", d);
                } else {
                    snprintf(buf, sizeof(buf), "%.6g", d);
                }
                return buf;
            }
            case Value::Bool: return v->b ? "true" : "false";
            case Value::Str: return v->s;
            case Value::Chr: return v->s.empty() ? std::string(1, (char)v->i) : v->s;
            case Value::Arr: {
                std::string r = "[";
                for (size_t k = 0; k < v->arr.size(); k++) {
                    if (k) r += ", ";
                    r += toStr(v->arr[k] ? v->arr[k]->v : mkNil());
                }
                return r + "]";
            }
            case Value::Obj: {
                if (v->cls == "__PrintStream" || v->cls == "__System") return v->cls;
                auto ci = classes.find(v->cls);
                if (ci != classes.end()) {
                    auto mi = ci->second->methods.find("toString");
                    if (mi != ci->second->methods.end()) {
                        try {
                            ValP r = callFunction(mi->second, {}, v, v->cls);
                            if (r && r->t == Value::Str) return r->s;
                            if (r) return toStr(r);
                        } catch (...) {
                        }
                    }
                }
                return v->cls + "@" + std::to_string((uintptr_t)v.get() & 0xFFFF);
            }
            case Value::Ptr: {
                if (!v->ptr) return lang == "java" ? "null" : "nullptr";
                if (!v->ptr->alive) return "<freed>";
                return "<pointer>";
            }
            case Value::Endl: return "\n";
            case Value::Stream: return "<stream>";
            default: return "";
        }
    }
    ValP cloneVal(const ValP& v) {
        if (!v) return mkNil();
        if (v->t == Value::Arr) {
            ValP n = mkArr();
            n->arr.clear();
            return n;
        }
        if (v->t == Value::Obj) {
            ValP n = mkObj(v->cls);
            for (auto& kv : v->fields) {
                auto c = std::make_shared<Cell>();
                c->v = cloneVal(kv.second->v);
                n->fields[kv.first] = c;
            }
            return n;
        }
        return v;
    }

    // ---------- 类型解析 ----------
    static std::string normalizeType(const std::string& t) {
        std::string s = t;
        size_t pos;
        while ((pos = s.find("std::")) != std::string::npos) s.erase(pos, 5);
        s.erase(std::remove(s.begin(), s.end(), '*'), s.end());
        s.erase(std::remove(s.begin(), s.end(), '&'), s.end());
        return s;
    }

    // 从当前位置解析一个类型（不移动指针的探测版本）
    bool probeType(size_t pos, std::string& typeOut, size_t& after) {
        size_t q = pos;
        // 跳过限定修饰
        static const std::set<std::string> quals = {
            "const", "unsigned", "signed", "long", "short", "static", "final", "volatile",
            "mutable", "struct", "class", "enum", "extern", "inline", "explicit", "constexpr"
        };
        while (q < toks.size() && toks[q].k == Tok::Id && quals.count(toks[q].s)) q++;
        if (q >= toks.size()) return false;
        std::string ty;
        if (toks[q].k != Tok::Id) return false;
        // 读取 A::B<...>
        ty = toks[q].s;
        q++;
        while (q + 1 < toks.size() && toks[q].k == Tok::Op && toks[q].s == "::" && toks[q + 1].k == Tok::Id) {
            ty += "::" + toks[q + 1].s;
            q += 2;
        }
        if (q < toks.size() && toks[q].k == Tok::Op && toks[q].s == "<") {
            int depth = 0;
            size_t start = q;
            while (q < toks.size()) {
                if (toks[q].k == Tok::Op && toks[q].s == "<") depth++;
                else if (toks[q].k == Tok::Op && toks[q].s == ">") { depth--; if (depth == 0) { q++; break; } }
                else if (toks[q].k == Tok::Op && toks[q].s == ">>") { depth -= 2; if (depth <= 0) { q++; break; } }
                q++;
            }
            ty += "<>";
            (void)start;
        }
        // 指针 / 引用 / 数组后缀
        while (q < toks.size() && toks[q].k == Tok::Op && (toks[q].s == "*" || toks[q].s == "&")) {
            ty += toks[q].s;
            q++;
        }
        while (q + 1 < toks.size() && toks[q].k == Tok::Op && toks[q].s == "[" && toks[q + 1].k == Tok::Op && toks[q + 1].s == "]") {
            ty += "[]";
            q += 2;
        }
        if (q >= toks.size() || toks[q].k != Tok::Id) return false;
        typeOut = ty;
        after = q;
        return true;
    }

    std::string parseType(bool* isPtr = nullptr, bool* isRef = nullptr) {
        static const std::set<std::string> quals = {
            "const", "unsigned", "signed", "long", "short", "static", "final", "volatile",
            "mutable", "struct", "class", "enum", "inline", "explicit", "constexpr", "extern"
        };
        bool uns = false;
        while (cur().k == Tok::Id && quals.count(cur().s)) {
            if (cur().s == "unsigned" || cur().s == "long") uns = true;
            p++;
        }
        if (cur().k != Tok::Id) err("此处需要类型名，但遇到 '" + tokText(cur()) + "'");
        std::string ty = cur().s;
        p++;
        while (isOp("::") && peek().k == Tok::Id) {
            p++;
            ty += "::" + cur().s;
            p++;
        }
        if (isOp("<")) {
            int depth = 0;
            while (!atEnd()) {
                if (isOp("<")) depth++;
                else if (isOp(">")) { depth--; p++; if (depth == 0) break; continue; }
                else if (isOp(">>")) { depth -= 2; p++; if (depth <= 0) break; continue; }
                p++;
            }
            ty += "<>";
        }
        while (isOp("*") || isOp("&")) {
            if (isOp("*")) { ty += "*"; if (isPtr) *isPtr = true; }
            else { ty += "&"; if (isRef) *isRef = true; }
            p++;
        }
        while (isOp("[") && peek().k == Tok::Op && peek().s == "]") {
            ty += "[]";
            p += 2;
        }
        if (uns && (ty == "int" || ty == "long" || ty == "short" || ty == "char")) {
            // keep as is; unsigned semantics not critical
        }
        return ty;
    }

    // ---------- 程序入口 ----------
    RunOutput run() {
        RunOutput r;
        try {
            parseTopLevel();
            // 查找 main
            FuncDef* mainFn = nullptr;
            for (auto& kv : funcs) {
                if (kv.first == "main") { mainFn = &kv.second; break; }
            }
            if (!mainFn) {
                for (auto& kv : classes) {
                    auto mi = kv.second->methods.find("main");
                    if (mi != kv.second->methods.end()) { mainFn = &mi->second; break; }
                }
            }
            if (mainFn) {
                ValP args = mkArr();
                if (!mainFn->params.empty()) {
                    callFunction(*mainFn, {args}, nullptr, mainFn->className);
                } else {
                    callFunction(*mainFn, {}, nullptr, mainFn->className);
                }
            }
            // 程序结束：报告未释放的堆内存
            for (auto& c : heapAllocs) {
                if (c && c->alive && c->heap && c->allocLine > 0) {
                    if (lang == "java") continue;
                    r.errors.push_back({c->allocLine, 1,
                        "内存泄漏：此处分配的内存（" + std::string(c->allocArray ? "new[]" : "new") + "）在程序结束前未释放",
                        "warning", "leak-at-exit"});
                }
            }
            r.ok = true;
        } catch (const ParseErr& e) {
            r.ok = false;
            r.errors.push_back({e.line, e.col, std::string("编译错误：") + e.what(), "error", "compile"});
        } catch (const RuntimeErr& e) {
            r.ok = false;
            r.errors.push_back({e.line, e.col, std::string("运行时错误：") + e.what(), "error", "runtime"});
        } catch (const ReturnSig&) {
            r.ok = true;
        } catch (const std::exception& e) {
            r.ok = false;
            r.errors.push_back({1, 1, std::string("执行失败：") + e.what(), "error", "runtime"});
        }
        r.output = out;
        r.engine = (lang == "java" ? "内置 Java 解释器" : (lang == "c" ? "内置 C 解释器" : "内置 C++ 解释器"));
        return r;
    }

    void skipToSemi() {
        while (!atEnd() && !isOp(";")) p++;
        if (isOp(";")) p++;
    }
    size_t skipBalanced(const char* open, const char* close) {
        // 当前位于 open 上，返回匹配 close 之后的位置
        int depth = 0;
        while (!atEnd()) {
            if (cur().k == Tok::Op && cur().s == open) depth++;
            else if (cur().k == Tok::Op && cur().s == close) {
                depth--;
                if (depth == 0) { p++; return p; }
            }
            p++;
        }
        return p;
    }
    void skipTemplateHeader() {
        p++; // template
        if (isOp("<")) skipBalanced("<", ">");
    }

    void parseTopLevel(bool nested = false) {
        size_t lastPos = (size_t)-1;
        while (!atEnd()) {
            if (nested && isOp("}")) return;
            if (p == lastPos) p++; // 防御：无法识别的记号必须前进，避免死循环
            lastPos = p;
            if (isOp(";")) { p++; continue; }
            if (isId("using") || isId("typedef") || isId("import") || isId("package")) { skipToSemi(); continue; }
            if (isId("template")) { skipTemplateHeader(); continue; }
            if (isId("namespace")) {
                p++;
                if (cur().k == Tok::Id) p++;
                if (isOp("{")) {
                    p++;
                    parseTopLevel(true);
                    if (isOp("}")) p++;
                }
                continue;
            }
            if (isId("class") || isId("struct")) { parseClass(); continue; }
            if (isId("enum")) {
                p++;
                if (cur().k == Tok::Id) p++;
                if (isOp("{")) skipBalanced("{", "}");
                if (isOp(";")) p++;
                continue;
            }
            if (isId("public") || isId("private") || isId("protected") || isId("static") ||
                isId("final") || isId("abstract") || isId("synchronized")) {
                size_t save = p;
                while (cur().k == Tok::Id &&
                       (cur().s == "public" || cur().s == "private" || cur().s == "protected" ||
                        cur().s == "static" || cur().s == "final" || cur().s == "abstract" ||
                        cur().s == "synchronized")) p++;
                if (isId("class") || isId("struct")) { parseClass(); continue; }
                if (isId("enum")) { p = save; }
                p = save;
            }
            // 尝试解析函数定义
            if (tryParseFunction()) continue;
            // 全局变量
            parseVarDecl(true, nullptr, true);
        }
    }

    bool tryParseFunction() {
        size_t save = p;
        while (cur().k == Tok::Id &&
               (cur().s == "public" || cur().s == "private" || cur().s == "protected" ||
                cur().s == "static" || cur().s == "final" || cur().s == "inline" ||
                cur().s == "virtual" || cur().s == "explicit" || cur().s == "constexpr" ||
                cur().s == "extern")) p++;
        std::string ty;
        try {
            if (isId("~")) { p = save; return false; }
            ty = parseType();
        } catch (...) { p = save; return false; }
        if (cur().k != Tok::Id) { p = save; return false; }
        std::string name = cur().s;
        p++;
        if (!isOp("(")) { p = save; return false; }
        // 跳过参数列表
        size_t lp = p;
        skipBalanced("(", ")");
        // C++ 构造函数初始化列表
        if (isOp(":")) {
            while (!atEnd() && !isOp("{") && !isOp(";")) p++;
        }
        if (cur().k == Tok::Id && (cur().s == "const" || cur().s == "override" || cur().s == "noexcept")) p++;
        if (isOp(";")) { p++; return true; } // 声明
        if (!isOp("{")) { p = save; return false; }
        // 解析参数
        p = lp;
        FuncDef f;
        f.name = name;
        f.retType = ty;
        f.line = toks[lp].line;
        f.params = parseParams();
        while (cur().k == Tok::Id && (cur().s == "const" || cur().s == "override" || cur().s == "noexcept")) p++;
        if (!isOp("{")) { p = save; return false; }
        size_t open = p;
        size_t after = skipBalanced("{", "}");
        f.bodyStart = open + 1;
        f.bodyEnd = after - 1;
        if (lang == "java" || ty == "void" || ty == "int" || ty == "long" || ty == "double" ||
            ty == "float" || ty == "bool" || ty == "boolean" || ty == "char" || ty == "String" ||
            ty == "string" || ty == "auto" || classes.count(normalizeType(ty)) || ty.find('*') != std::string::npos) {
            funcs[name] = f;
            return true;
        }
        funcs[name] = f;
        return true;
    }

    std::vector<Param> parseParams() {
        std::vector<Param> ps;
        expectOp("(");
        if (isOp(")")) { p++; return ps; }
        while (!atEnd()) {
            if (isId("void") && peek().k == Tok::Op && peek().s == ")") { p++; break; }
            // 跳过 final 等
            while (cur().k == Tok::Id && (cur().s == "final" || cur().s == "const" || cur().s == "unsigned" ||
                                          cur().s == "long" || cur().s == "short" || cur().s == "signed")) p++;
            std::string ty;
            try { ty = parseType(); } catch (...) { ty = "auto"; }
            std::string name;
            if (cur().k == Tok::Id) { name = cur().s; p++; }
            // 默认参数
            if (isOp("=")) {
                p++;
                parseExpr(false);
            }
            Param pr; pr.type = ty; pr.name = name;
            ps.push_back(pr);
            if (isOp(",")) { p++; continue; }
            break;
        }
        expectOp(")");
        return ps;
    }

    void parseClass() {
        bool isStruct = isId("struct");
        p++;
        if (cur().k != Tok::Id) err("class 后需要类名");
        std::string name = cur().s;
        p++;
        auto cd = std::make_shared<ClassDef>();
        cd->name = name;
        if (isId("extends") || isOp(":")) {
            p++;
            while (cur().k == Tok::Id && (cur().s == "public" || cur().s == "private" || cur().s == "protected")) p++;
            if (cur().k == Tok::Id) { cd->base = cur().s; p++; }
        }
        if (isOp("<")) skipBalanced("<", ">");
        if (!isOp("{")) { skipToSemi(); return; }
        p++;
        cd->outer = curClass;
        classes[name] = cd;
        std::string prevClass = curClass;
        curClass = name;
        while (!atEnd() && !isOp("}")) {
            if (isOp(";")) { p++; continue; }
            if (isId("public") || isId("private") || isId("protected")) {
                if (peek().k == Tok::Op && peek().s == ":") { p += 2; continue; }
            }
            if (isId("template")) { skipTemplateHeader(); continue; }
            bool isStatic = false, isCtorCandidate = false;
            while (cur().k == Tok::Id &&
                   (cur().s == "public" || cur().s == "private" || cur().s == "protected" ||
                    cur().s == "static" || cur().s == "final" || cur().s == "virtual" ||
                    cur().s == "explicit" || cur().s == "inline" || cur().s == "abstract" ||
                    cur().s == "synchronized" || cur().s == "const" || cur().s == "constexpr" ||
                    cur().s == "mutable")) {
                if (cur().s == "static") isStatic = true;
                p++;
            }
            if (isId("class") || isId("struct")) { parseClass(); continue; }
            if (isId("enum")) {
                p++;
                if (cur().k == Tok::Id) p++;
                if (isOp("{")) skipBalanced("{", "}");
                if (isOp(";")) p++;
                continue;
            }
            if (isOp("~")) { // 析构函数
                p++;
                if (cur().k == Tok::Id) p++;
                if (isOp("(")) skipBalanced("(", ")");
                while (!atEnd() && !isOp("{") && !isOp(";")) p++;
                if (isOp("{")) skipBalanced("{", "}");
                else if (isOp(";")) p++;
                continue;
            }
            // 构造函数：ClassName(...)
            if (cur().k == Tok::Id && cur().s == name && peek().k == Tok::Op && peek().s == "(") {
                p++;
                FuncDef f;
                f.name = name;
                f.className = name;
                f.isCtor = true;
                f.isStatic = false;
                f.line = cur().line;
                f.params = parseParams();
                // 构造函数初始化列表 : a(b), c(d)
                if (isOp(":")) {
                    while (!atEnd() && !isOp("{") && !isOp(";")) p++;
                }
                while (cur().k == Tok::Id && (cur().s == "const" || cur().s == "override" || cur().s == "noexcept")) p++;
                if (isOp("{")) {
                    size_t open = p;
                    size_t after = skipBalanced("{", "}");
                    f.bodyStart = open + 1;
                    f.bodyEnd = after - 1;
                    cd->ctor = std::make_shared<FuncDef>(f);
                } else if (isOp(";")) p++;
                continue;
            }
            // 字段 / 方法
            std::string ty;
            try { ty = parseType(); } catch (...) {
                p++;
                continue;
            }
            if (cur().k != Tok::Id) { skipToSemi(); continue; }
            std::string memberName = cur().s;
            p++;
            if (isOp("(")) {
                // 方法
                p--;
                // 回退到参数列表
                p++;
                FuncDef f;
                f.name = memberName;
                f.retType = ty;
                f.className = name;
                f.isStatic = isStatic;
                f.line = cur().line;
                f.params = parseParams();
                while (cur().k == Tok::Id && (cur().s == "const" || cur().s == "override" || cur().s == "noexcept")) p++;
                if (isOp(";")) { p++; continue; }
                if (isOp("{")) {
                    size_t open = p;
                    size_t after = skipBalanced("{", "}");
                    f.bodyStart = open + 1;
                    f.bodyEnd = after - 1;
                    cd->methods[memberName] = f;
                }
                continue;
            }
            // 字段（可能有多个声明，用逗号分隔）
            while (true) {
                std::string ftype = ty;
                // 字段数组后缀 int a[3]
                if (isOp("[")) {
                    p++;
                    ValP szv = parseExpr(true);
                    long long sz = intOf(szv);
                    expectOp("]");
                    ftype += "[]";
                    if (isStatic) {
                        ValP arr = mkArr();
                        for (long long k = 0; k < sz; k++) arr->arr.push_back(std::make_shared<Cell>());
                        auto c = std::make_shared<Cell>(); c->v = arr;
                        cd->statics[memberName] = c;
                        cd->fieldTypes[memberName] = ftype;
                    } else {
                        ValP arr = mkArr();
                        for (long long k = 0; k < sz; k++) arr->arr.push_back(std::make_shared<Cell>());
                        cd->fieldDefaults[memberName] = arr;
                        cd->fieldTypes[memberName] = ftype;
                        cd->fieldOrder.push_back(memberName);
                    }
                } else {
                    ValP def = defaultForType(ftype);
                    if (isOp("=")) {
                        p++;
                        def = parseExpr(true);
                    } else if (isOp("(")) { // C++ 直接初始化
                        p++;
                        std::vector<ValP> args;
                        while (!atEnd() && !isOp(")")) {
                            args.push_back(parseExpr(true));
                            if (!eatOp(",")) break;
                        }
                        expectOp(")");
                        def = constructValue(ftype, args, cur().line);
                    }
                    if (isStatic) {
                        auto c = std::make_shared<Cell>(); c->v = def;
                        cd->statics[memberName] = c;
                    } else {
                        cd->fieldDefaults[memberName] = def;
                        cd->fieldOrder.push_back(memberName);
                    }
                    cd->fieldTypes[memberName] = ftype;
                }
                if (eatOp(",")) {
                    if (cur().k == Tok::Id) { memberName = cur().s; p++; continue; }
                }
                break;
            }
            if (isOp(";")) p++;
            else if (!atEnd() && !isOp("}")) {
                // 容错：跳到下一个分号或类结尾
                while (!atEnd() && !isOp(";") && !isOp("}")) p++;
                if (isOp(";")) p++;
            }
        }
        if (isOp("}")) p++;
        if (isOp(";")) p++;
        curClass = prevClass;
    }

    ValP defaultForType(const std::string& rawType) {
        std::string ty = normalizeType(rawType);
        if (isArrayLikeType(ty)) return mkArr();
        if (ty == "String" || ty == "string") return mkStr("");
        if (ty == "double" || ty == "float") return mkDbl(0);
        if (ty == "bool" || ty == "boolean") return mkBool(false);
        if (ty == "char") return mkChr(0);
        if (ty == "int" || ty == "long" || ty == "short" || ty == "byte" || ty == "size_t" ||
            ty == "unsigned" || ty == "signed") return mkInt(0);
        if (ty.find('*') != std::string::npos) return mkPtr(nullptr);
        if (classes.count(ty)) return constructObject(ty, {});
        return mkNil();
    }

    // ---------- 变量声明 ----------
    bool parseVarDecl(bool run, const std::string* forcedType = nullptr, bool global = false) {
        size_t save = p;
        std::string ty;
        if (forcedType) {
            ty = *forcedType;
        } else {
            size_t after = p;
            if (!probeType(p, ty, after)) return false;
            p = after;
        }
        // 类型后可能是函数名（全局情况已由 tryParseFunction 处理）
        if (cur().k != Tok::Id) { p = save; return false; }
        // 防止把 `a * b;` 这类表达式误判为声明
        if (!forcedType) {
            std::string norm = normalizeType(ty);
            std::string base = norm;
            size_t cut = base.find_first_of("<[");
            if (cut != std::string::npos) base = base.substr(0, cut);
            while (!base.empty() && (base.back() == ']' || base.back() == '[')) base.pop_back();
            bool okType = isBuiltinType(base) || classes.count(base) > 0 ||
                          base == "vector" || base == "List" || base == "ArrayList" ||
                          base == "Array" || base == "list" || base == "string" || base == "String" ||
                          base == "Object";
            if (!okType) {
                p = save;
                return false;
            }
        }
        if (!run) {
            // 跳过整条声明
            while (!atEnd() && !isOp(";")) {
                if (isOp("{") || isOp("(") || isOp("[")) {
                    const char* o = cur().s.c_str();
                    const char* c = isOp("{") ? "}" : (isOp("(") ? ")" : "]");
                    skipBalanced(o, c);
                } else p++;
            }
            if (isOp(";")) p++;
            return true;
        }
        bool first = true;
        while (!atEnd()) {
            if (cur().k != Tok::Id) {
                if (first) { p = save; return false; }
                break;
            }
            std::string name = cur().s;
            p++;
            bool isPtr = ty.find('*') != std::string::npos;
            std::string declType = ty;
            ValP val;
            bool hasInit = false;
            if (isOp("[")) {
                // 数组大小 int a[5]
                p++;
                if (isOp("]")) {
                    p++;
                    declType += "[]";
                } else {
                    ValP szv = parseExpr(true);
                    long long sz = std::max(0LL, intOf(szv));
                    expectOp("]");
                    declType += "[]";
                    val = mkArr();
                    for (long long k = 0; k < sz; k++) {
                        auto c = std::make_shared<Cell>();
                        c->v = defaultForType(declType);
                        val->arr.push_back(c);
                    }
                    hasInit = true;
                }
            }
            if (isOp("=")) {
                p++;
                ValP init = parseExpr(true);
                val = coerce(declType, init, cur().line);
                hasInit = true;
            } else if (isOp("(") && lang != "java") {
                p++;
                std::vector<ValP> args;
                while (!atEnd() && !isOp(")")) {
                    args.push_back(parseExpr(true));
                    if (!eatOp(",")) break;
                }
                expectOp(")");
                val = constructValue(declType, args, cur().line);
                hasInit = true;
            } else if (isOp("{") && (isArrayLikeType(declType))) {
                // 已由 parseExpr 处理 = {...}
            }
            if (!hasInit) {
                if (isArrayLikeType(declType)) val = mkArr();
                else val = defaultForType(declType);
            }
            CellP cell = declare(name, val);
            if (global) scopes[0][name] = cell;
            first = false;
            if (eatOp(",")) {
                // 继续下一个声明符，沿用类型
                continue;
            }
            break;
        }
        expectOp(";");
        return true;
    }

    ValP coerce(const std::string& rawType, const ValP& v, int line) {
        std::string ty = normalizeType(rawType);
        if (isArrayLikeType(ty) || rawType.find('*') != std::string::npos || rawType.find('&') != std::string::npos) return v;
        if (ty == "String" || ty == "string") {
            if (!v || v->t == Value::Nil) return v ? v : mkNil();
            if (v->t == Value::Str) return v;
            return mkStr(toStr(v));
        }
        if (ty == "int" || ty == "long" || ty == "short" || ty == "byte" || ty == "size_t" ||
            ty == "unsigned" || ty == "signed") {
            if (v && v->t == Value::Dbl) return mkInt((long long)v->d);
            if (v && v->t == Value::Int) return v;
            if (v && v->t == Value::Bool) return mkInt(v->b ? 1 : 0);
            if (v && v->t == Value::Chr) return mkInt(v->i);
            return mkInt(0);
        }
        if (ty == "double" || ty == "float") {
            if (v && v->t == Value::Dbl) return v;
            return mkDbl(numOf(v));
        }
        if (ty == "bool" || ty == "boolean") return mkBool(truthy(v));
        if (ty == "char") return mkChr((char)intOf(v));
        (void)line;
        return v;
    }

    // ---------- 表达式 ----------
    ValP parseExpr(bool run) { return parseAssign(run); }

    ValP parseAssign(bool run) {
        return parseAssignImpl(run);
    }

    ValP parseAssignImpl(bool run) {
        size_t start = p;
        CellP target = tryParseLValue(run);
        if (target && (isOp("=") || isOp("+=") || isOp("-=") || isOp("*=") || isOp("/=") || isOp("%=") ||
                       isOp("&=") || isOp("|=") || isOp("^=") || isOp("<<=") || isOp(">>="))) {
            std::string op = cur().s;
            int line = cur().line;
            p++;
            ValP rhs = parseAssign(run);
            if (!run) return mkNil();
            if (op == "=") {
                target->v = rhs;
            } else {
                std::string bop = op.substr(0, op.size() - 1);
                ValP old = target->v;
                target->v = applyBinary(bop, old, rhs, line);
            }
            return target->v;
        }
        p = start;
        return parseTernary(run);
    }

    // 尝试把当前位置解析为左值；失败则恢复并返回 nullptr
    CellP tryParseLValue(bool run) {
        size_t save = p;
        // 标识符链：a、a[i]、a.b、a->b、*p、this.x
        CellP cell;
        try {
            if (isOp("*")) {
                int line = cur().line;
                p++;
                ValP pv = parseUnary(run);
                if (!pv || pv->t != Value::Ptr) { p = save; return nullptr; }
                if (!run) { p = save; return nullptr; }
                checkPtr(pv->ptr, line, "解引用");
                cell = pv->ptr;
            } else if (cur().k == Tok::Id) {
                // 不能是关键字/字面量
                if (isId("true") || isId("false") || isId("null") || isId("nullptr") || isId("new") ||
                    isId("this") || isId("cout") || isId("endl") || isId("System") || isId("Math")) {
                    if (isId("this")) {
                        p++;
                        CellP th = lookup("this");
                        if (!th) { p = save; return nullptr; }
                        cell = th;
                    } else {
                        p = save; return nullptr;
                    }
                } else {
                    std::string name = cur().s;
                    p++;
                    cell = lookup(name);
                    if (!cell) {
                        // 可能是类静态字段或当前实例字段
                        if (!curClass.empty()) {
                            auto ci = classes.find(curClass);
                            if (ci != classes.end()) {
                                auto st = ci->second->statics.find(name);
                                if (st != ci->second->statics.end()) cell = st->second;
                            }
                        }
                        if (!cell) {
                            CellP th = lookup("this");
                            if (th && th->v && th->v->t == Value::Obj) {
                                auto f = th->v->fields.find(name);
                                if (f != th->v->fields.end()) cell = f->second;
                            }
                        }
                    }
                    if (!cell) { p = save; return nullptr; }
                }
            } else {
                p = save; return nullptr;
            }
            // 后缀
            while (true) {
                if (isOp("[")) {
                    int line = cur().line;
                    p++;
                    ValP idxv = parseExpr(run);
                    expectOp("]");
                    if (!run) { p = save; return nullptr; }
                    ValP arrv = cell->v;
                    if (!arrv) { p = save; return nullptr; }
                    if (arrv->t == Value::Str) {
                        long long k = intOf(idxv);
                        if (k < 0 || k >= (long long)arrv->s.size()) {
                            throw RuntimeErr(line, 1, "字符串下标越界");
                        }
                        p = save; return nullptr; // 字符串下标不可赋值
                    }
                    if (arrv->t == Value::Ptr) {
                        checkPtr(arrv->ptr, line, "下标访问");
                        if (!arrv->ptr->v || arrv->ptr->v->t != Value::Arr) { p = save; return nullptr; }
                        arrv = arrv->ptr->v;
                    }
                    if (arrv->t != Value::Arr) { p = save; return nullptr; }
                    long long k = intOf(idxv);
                    if (k < 0 || k >= (long long)arrv->arr.size()) {
                        throw RuntimeErr(line, 1, "数组下标越界: " + std::to_string(k));
                    }
                    cell = arrv->arr[(size_t)k];
                    continue;
                }
                if (isOp(".") || isOp("->")) {
                    bool arrow = isOp("->");
                    int line = cur().line;
                    p++;
                    if (cur().k != Tok::Id) { p = save; return nullptr; }
                    std::string field = cur().s;
                    p++;
                    if (isOp("(")) { p = save; return nullptr; } // 方法调用不是左值
                    if (!run) { p = save; return nullptr; }
                    ValP objv = cell->v;
                    if (arrow) {
                        if (!objv || objv->t != Value::Ptr) { p = save; return nullptr; }
                        checkPtr(objv->ptr, line, "-> 访问");
                        objv = objv->ptr->v;
                    }
                    if (!objv) { p = save; return nullptr; }
                    if (objv->t == Value::Obj) {
                        auto f = objv->fields.find(field);
                        if (f == objv->fields.end()) {
                            auto c = std::make_shared<Cell>(); c->v = mkNil();
                            objv->fields[field] = c;
                            cell = c;
                        } else cell = f->second;
                        continue;
                    }
                    if (objv->t == Value::Arr && (field == "length" || field == "size")) {
                        p = save; return nullptr;
                    }
                    p = save; return nullptr;
                }
                break;
            }
            return cell;
        } catch (const RuntimeErr&) {
            throw;
        } catch (...) {
            p = save;
            return nullptr;
        }
    }

    ValP parseTernary(bool run) {
        ValP c = parseOr(run);
        if (isOp("?")) {
            p++;
            ValP a = parseAssign(run);
            expectOp(":");
            ValP b = parseTernary(run);
            if (!run) return mkNil();
            return truthy(c) ? a : b;
        }
        return c;
    }

    ValP parseOr(bool run) {
        ValP l = parseAnd(run);
        while (isOp("||")) {
            int line = cur().line;
            p++;
            if (run && truthy(l)) {
                parseAnd(false);
                l = mkBool(true);
            } else {
                ValP r = parseAnd(run);
                if (run) l = mkBool(truthy(l) || truthy(r));
            }
            (void)line;
        }
        return l;
    }
    ValP parseAnd(bool run) {
        ValP l = parseBitOr(run);
        while (isOp("&&")) {
            p++;
            if (run && !truthy(l)) {
                parseBitOr(false);
                l = mkBool(false);
            } else {
                ValP r = parseBitOr(run);
                if (run) l = mkBool(truthy(l) && truthy(r));
            }
        }
        return l;
    }
    ValP parseBitOr(bool run) {
        ValP l = parseBitXor(run);
        while (isOp("|")) { int line = cur().line; p++; ValP r = parseBitXor(run); if (run) l = applyBinary("|", l, r, line); }
        return l;
    }
    ValP parseBitXor(bool run) {
        ValP l = parseBitAnd(run);
        while (isOp("^")) { int line = cur().line; p++; ValP r = parseBitAnd(run); if (run) l = applyBinary("^", l, r, line); }
        return l;
    }
    ValP parseBitAnd(bool run) {
        ValP l = parseEquality(run);
        while (isOp("&")) { int line = cur().line; p++; ValP r = parseEquality(run); if (run) l = applyBinary("&", l, r, line); }
        return l;
    }
    ValP parseEquality(bool run) {
        ValP l = parseRelational(run);
        while (isOp("==") || isOp("!=")) {
            std::string op = cur().s; int line = cur().line; p++;
            ValP r = parseRelational(run);
            if (run) l = applyBinary(op, l, r, line);
        }
        return l;
    }
    ValP parseRelational(bool run) {
        ValP l = parseShift(run);
        while (isOp("<") || isOp(">") || isOp("<=") || isOp(">=") || isId("instanceof")) {
            std::string op = cur().s; int line = cur().line; p++;
            if (op == "instanceof") {
                if (cur().k == Tok::Id) p++;
                if (run) l = mkBool(true);
                continue;
            }
            ValP r = parseShift(run);
            if (run) l = applyBinary(op, l, r, line);
        }
        return l;
    }
    ValP parseShift(bool run) {
        ValP l = parseAdd(run);
        while (isOp("<<") || isOp(">>")) {
            std::string op = cur().s; int line = cur().line; p++;
            ValP r = parseAdd(run);
            if (!run) continue;
            if (op == "<<" && l && l->t == Value::Stream) {
                if (r && r->t == Value::Endl) out.push_back('\n');
                else out += toStr(r);
                // 保持 l 为 stream
            } else if (op == "<<" && r && r->t == Value::Stream) {
                if (l && l->t == Value::Endl) out.push_back('\n');
                else out += toStr(l);
                l = r;
            } else {
                l = applyBinary(op, l, r, line);
            }
        }
        return l;
    }
    ValP parseAdd(bool run) {
        ValP l = parseMul(run);
        while (isOp("+") || isOp("-")) {
            std::string op = cur().s; int line = cur().line; p++;
            ValP r = parseMul(run);
            if (run) l = applyBinary(op, l, r, line);
        }
        return l;
    }
    ValP parseMul(bool run) {
        ValP l = parseUnary(run);
        while (isOp("*") || isOp("/") || isOp("%")) {
            std::string op = cur().s; int line = cur().line; p++;
            ValP r = parseUnary(run);
            if (run) l = applyBinary(op, l, r, line);
        }
        return l;
    }

    ValP parseUnary(bool run) {
        int line = cur().line, col = cur().col;
        if (isOp("!")) {
            p++; ValP v = parseUnary(run);
            return run ? mkBool(!truthy(v)) : mkNil();
        }
        if (isOp("-")) {
            p++; ValP v = parseUnary(run);
            if (!run) return mkNil();
            if (v && v->t == Value::Dbl) return mkDbl(-v->d);
            return mkInt(-intOf(v));
        }
        if (isOp("+")) {
            p++; return parseUnary(run);
        }
        if (isOp("~")) {
            p++; ValP v = parseUnary(run);
            return run ? mkInt(~intOf(v)) : mkNil();
        }
        if (isOp("++") || isOp("--")) {
            bool inc = isOp("++");
            p++;
            size_t save = p;
            CellP c = tryParseLValue(run);
            if (!c) { p = save; err("自增/自减需要变量"); }
            if (!run) return mkNil();
            long long v = intOf(c->v) + (inc ? 1 : -1);
            c->v = (c->v && c->v->t == Value::Dbl) ? mkDbl(c->v->d + (inc ? 1 : -1)) : mkInt(v);
            return c->v;
        }
        if (isOp("*")) {
            p++;
            ValP pv = parseUnary(run);
            if (!run) return mkNil();
            if (!pv || pv->t != Value::Ptr) throw RuntimeErr(line, col, "对非指针类型使用解引用");
            checkPtr(pv->ptr, line, "解引用");
            return pv->ptr->v;
        }
        if (isOp("&")) {
            p++;
            size_t save = p;
            CellP c = tryParseLValue(run);
            if (!c) { p = save; err("取地址需要左值"); }
            if (!run) return mkNil();
            return mkPtr(c);
        }
        if (isId("sizeof")) {
            p++;
            if (isOp("(")) { skipBalanced("(", ")"); } else parseUnary(false);
            return mkInt(4);
        }
        if (isId("new")) {
            p++;
            return parseNew(run, line, col);
        }
        if (isId("delete")) {
            p++;
            bool arr = false;
            if (isOp("[")) { p++; expectOp("]"); arr = true; }
            ValP pv = parseUnary(run);
            if (!run) return mkNil();
            if (!pv || pv->t != Value::Ptr || !pv->ptr) throw RuntimeErr(line, col, "delete 的目标不是有效指针");
            if (!pv->ptr->alive) throw RuntimeErr(line, col, "重复释放（double free）");
            if (pv->ptr->heap && pv->ptr->allocArray != arr) {
                runtimeWarnings.push_back({line, col,
                    arr ? "对非数组 new 使用了 delete[]" : "对 new[] 分配的内存使用了 delete（应为 delete[]）",
                    "warning", "delete-mismatch"});
            }
            pv->ptr->alive = false;
            return mkNil();
        }
        return parsePostfix(run);
    }

    void checkPtr(const CellP& c, int line, const char* what) {
        if (!c) throw RuntimeErr(line, 1, std::string("空指针") + what + "（NullPointerException）");
        if (!c->alive) throw RuntimeErr(line, 1, std::string("释放后使用（use-after-free）：") + what);
    }

    ValP parseNew(bool run, int line, int col) {
        // new Type、new Type(args)、new Type[size]、new Type[]{...}
        if (cur().k != Tok::Id) err("new 后需要类型名");
        std::string ty = cur().s;
        p++;
        while (isOp("::") && peek().k == Tok::Id) { p++; ty = cur().s; p++; }
        if (isOp("<")) skipBalanced("<", ">");
        bool isArray = false;
        long long arrSize = -1;
        if (isOp("[")) {
            p++;
            if (!isOp("]")) {
                ValP szv = parseExpr(run);
                arrSize = intOf(szv);
            }
            expectOp("]");
            isArray = true;
            // 多维数组跳过
            while (isOp("[")) skipBalanced("[", "]");
            if (isOp("{")) {
                ValP init = parseArrayInit(run);
                if (run) return init;
                return mkNil();
            }
        }
        if (!run) {
            if (isOp("(")) skipBalanced("(", ")");
            return mkNil();
        }
        if (isArray) {
            ValP arr = mkArr();
            long long sz = std::max(0LL, arrSize);
            for (long long k = 0; k < sz; k++) {
                auto c = std::make_shared<Cell>();
                c->v = defaultForType(ty + "[]");
                arr->arr.push_back(c);
            }
            if (lang == "java") return arr;
            auto hc = std::make_shared<Cell>();
            hc->v = arr; hc->heap = true; hc->allocLine = line; hc->allocArray = true;
            heapAllocs.push_back(hc);
            return mkPtr(hc);
        }
        if (isOp("(")) {
            p++;
            std::vector<ValP> args;
            while (!atEnd() && !isOp(")")) {
                args.push_back(parseExpr(true));
                if (!eatOp(",")) break;
            }
            expectOp(")");
            if (ty == "ArrayList" || ty == "List" || ty == "vector") return mkArr();
            if (classes.count(ty)) {
                ValP obj = constructObject(ty, args);
                if (lang == "java") return obj;
                auto c = std::make_shared<Cell>();
                c->v = obj; c->heap = true; c->allocLine = line;
                heapAllocs.push_back(c);
                return mkPtr(c);
            }
            // 基本类型 new int / new int(5)
            ValP cellVal = args.empty() ? defaultForType(ty) : coerce(ty, args[0], line);
            auto c = std::make_shared<Cell>();
            c->v = cellVal; c->heap = true; c->allocLine = line;
            heapAllocs.push_back(c);
            return mkPtr(c);
        }
        // new Type (无括号，C++)
        if (classes.count(ty)) return constructObject(ty, {});
        ValP def = defaultForType(ty);
        if (def->t == Value::Obj || def->t == Value::Arr) return def;
        auto c = std::make_shared<Cell>();
        c->v = def; c->heap = true; c->allocLine = line;
        heapAllocs.push_back(c);
        return mkPtr(c);
    }

    ValP constructObject(const std::string& cls, const std::vector<ValP>& args) {
        auto ci = classes.find(cls);
        if (ci == classes.end()) {
            ValP obj = mkObj(cls);
            if (!args.empty()) {
                auto mc = std::make_shared<Cell>();
                mc->v = args[0];
                obj->fields["message"] = mc;
            }
            return obj;
        }
        ValP obj = mkObj(cls);
        auto cd = ci->second;
        for (auto& kv : cd->fieldDefaults) {
            auto c = std::make_shared<Cell>();
            c->v = cloneVal(kv.second);
            obj->fields[kv.first] = c;
        }
        if (cd->ctor) {
            callFunction(*cd->ctor, args, obj, cls);
        }
        return obj;
    }

    ValP constructValue(const std::string& rawType, const std::vector<ValP>& args, int line) {
        std::string ty = normalizeType(rawType);
        if (isArrayLikeType(ty)) return mkArr();
        if (classes.count(ty)) return constructObject(ty, args);
        if (ty == "String" || ty == "string") return mkStr(args.empty() ? "" : toStr(args[0]));
        if (ty == "int" || ty == "long") return mkInt(args.empty() ? 0 : intOf(args[0]));
        if (ty == "double" || ty == "float") return mkDbl(args.empty() ? 0 : numOf(args[0]));
        if (ty == "bool" || ty == "boolean") return mkBool(!args.empty() && truthy(args[0]));
        (void)line;
        return mkNil();
    }

    ValP parseArrayInit(bool run) {
        expectOp("{");
        ValP arr = mkArr();
        if (run) {
            while (!atEnd() && !isOp("}")) {
                auto c = std::make_shared<Cell>();
                c->v = parseExpr(run);
                arr->arr.push_back(c);
                if (!eatOp(",")) break;
            }
        } else {
            skipBalanced("{", "}");
            return mkNil();
        }
        expectOp("}");
        return arr;
    }

    bool looksLikeCall() {
        size_t q = p;
        if (q >= toks.size() || toks[q].k != Tok::Id) return false;
        if (toks[q].s == "if" || toks[q].s == "while" || toks[q].s == "for" || toks[q].s == "switch" ||
            toks[q].s == "return" || toks[q].s == "new" || toks[q].s == "delete" || toks[q].s == "sizeof")
            return false;
        q++;
        while (q + 1 < toks.size() && toks[q].k == Tok::Op &&
               (toks[q].s == "::" || toks[q].s == "." || toks[q].s == "->") &&
               toks[q + 1].k == Tok::Id) {
            q += 2;
        }
        return q < toks.size() && toks[q].k == Tok::Op && toks[q].s == "(";
    }

    ValP parsePostfix(bool run) {
        size_t save = p;
        if (looksLikeCall()) return parseCall(run);
        ValP v = parsePrimary(run);
        while (true) {
            if (isOp("(")) {
                // 函数/方法调用：需要知道被调用者名称
                // 若 v 是函数值不可行，这里重新根据 save 解析调用目标
                p = save;
                return parseCall(run);
            }
            if (isOp("[")) {
                int line = cur().line;
                p++;
                ValP idx = parseExpr(run);
                expectOp("]");
                if (!run) continue;
                if (!v) throw RuntimeErr(line, 1, "对空值取下标");
                if (v->t == Value::Arr) {
                    long long k = intOf(idx);
                    if (k < 0 || k >= (long long)v->arr.size()) throw RuntimeErr(line, 1, "数组下标越界: " + std::to_string(k));
                    v = v->arr[(size_t)k]->v;
                } else if (v->t == Value::Str) {
                    long long k = intOf(idx);
                    if (k < 0 || k >= (long long)v->s.size()) throw RuntimeErr(line, 1, "字符串下标越界");
                    v = mkChr(v->s[(size_t)k]);
                } else if (v->t == Value::Ptr) {
                    checkPtr(v->ptr, line, "下标访问");
                    if (v->ptr->v && v->ptr->v->t == Value::Arr) {
                        long long k = intOf(idx);
                        if (k < 0 || k >= (long long)v->ptr->v->arr.size()) throw RuntimeErr(line, 1, "数组下标越界");
                        v = v->ptr->v->arr[(size_t)k]->v;
                    } else {
                        throw RuntimeErr(line, 1, "指针下标访问需要数组");
                    }
                } else {
                    throw RuntimeErr(line, 1, "该值不支持下标访问");
                }
                continue;
            }
            if (isOp(".") || isOp("->")) {
                bool arrow = isOp("->");
                int line = cur().line, col = cur().col;
                p++;
                if (cur().k != Tok::Id) err("'.' 后需要成员名");
                std::string name = cur().s;
                p++;
                if (isOp("(")) {
                    p = save;
                    return parseCall(run);
                }
                if (!run) continue;
                if (arrow) {
                    if (!v || v->t != Value::Ptr) throw RuntimeErr(line, col, "对非指针使用 '->'");
                    checkPtr(v->ptr, line, "-> 访问");
                    v = v->ptr->v;
                }
                if (!v) throw RuntimeErr(line, col, "访问空对象的成员");
                if (v->t == Value::Arr && (name == "length" || name == "size")) {
                    v = mkInt((long long)v->arr.size());
                } else if (v->t == Value::Obj) {
                    auto f = v->fields.find(name);
                    if (f != v->fields.end()) v = f->second->v;
                    else {
                        // 静态字段
                        auto ci = classes.find(v->cls);
                        if (ci != classes.end()) {
                            auto st = ci->second->statics.find(name);
                            if (st != ci->second->statics.end()) v = st->second->v;
                            else throw RuntimeErr(line, col, "对象 " + v->cls + " 没有成员 " + name);
                        } else throw RuntimeErr(line, col, "对象没有成员 " + name);
                    }
                } else if (v->t == Value::Str && name == "length") {
                    v = mkInt((long long)v->s.size());
                } else {
                    throw RuntimeErr(line, col, "无法访问成员 " + name);
                }
                continue;
            }
            if (isOp("++") || isOp("--")) {
                bool inc = isOp("++");
                p++;
                if (!run) continue;
                // 简单情况：变量
                p = save;
                CellP c = tryParseLValue(run);
                if (!c) throw RuntimeErr(cur().line, cur().col, "自增/自减需要变量");
                if (isOp("++") || isOp("--")) p++;
                ValP old = c->v;
                long long nv = intOf(old) + (inc ? 1 : -1);
                c->v = (old && old->t == Value::Dbl) ? mkDbl(old->d + (inc ? 1 : -1)) : mkInt(nv);
                return old;
            }
            break;
        }
        return v;
    }

    ValP parseCall(bool run) {
        size_t start = p;
        int line = cur().line, col = cur().col;
        // 解析被调用表达式（不解析括号调用）
        std::string name;
        std::vector<std::string> path;
        // 跳过命名空间前缀 std:: / demo::
        if (cur().k == Tok::Id) {
            path.push_back(cur().s);
            p++;
            while (isOp("::") && peek().k == Tok::Id) {
                p++;
                path.back() = cur().s; // 丢弃命名空间前缀
                p++;
            }
            while ((isOp(".") || isOp("->")) && peek().k == Tok::Id) {
                p++;
                path.push_back(cur().s);
                p++;
            }
        }
        if (isOp("(")) {
            p++;
            std::vector<ValP> args;
            while (!atEnd() && !isOp(")")) {
                args.push_back(parseExpr(run));
                if (!eatOp(",")) break;
            }
            expectOp(")");
            if (!run) return mkNil();
            if (path.size() == 1) {
                name = path[0];
                // 构造函数式强制转换 / 内建函数 / 用户函数
                if (name == "int" || name == "long") return mkInt(args.empty() ? 0 : intOf(args[0]));
                if (name == "double" || name == "float") return mkDbl(args.empty() ? 0 : numOf(args[0]));
                if (name == "String" || name == "string") return mkStr(args.empty() ? "" : toStr(args[0]));
                if (name == "bool" || name == "boolean") return mkBool(!args.empty() && truthy(args[0]));
                if (name == "char") return mkChr(args.empty() ? 0 : (char)intOf(args[0]));
                if (name == "printf") { doPrintf(args); return mkInt((long long)out.size()); }
                if (name == "malloc" || name == "calloc") {
                    long long bytes = args.empty() ? 0 : intOf(args[0]);
                    if (name == "calloc" && args.size() >= 2) bytes = intOf(args[0]) * intOf(args[1]);
                    long long n = std::max(1LL, std::min(4096LL, bytes / 4));
                    ValP arr = mkArr();
                    for (long long k = 0; k < n; k++) {
                        auto cc = std::make_shared<Cell>();
                        cc->v = mkInt(0);
                        arr->arr.push_back(cc);
                    }
                    auto hc = std::make_shared<Cell>();
                    hc->v = arr; hc->heap = true; hc->allocLine = line; hc->allocArray = true;
                    heapAllocs.push_back(hc);
                    return mkPtr(hc);
                }
                if (name == "free") {
                    if (!args.empty() && args[0] && args[0]->t == Value::Ptr && args[0]->ptr) {
                        auto cc = args[0]->ptr;
                        if (!cc->alive) throw RuntimeErr(line, col, "重复释放（double free）");
                        cc->alive = false;
                    }
                    return mkNil();
                }
                if (name == "realloc") {
                    if (!args.empty() && args[0] && args[0]->t == Value::Ptr) return args[0];
                    return mkPtr(nullptr);
                }
                if (name == "strlen") return mkInt(args.empty() ? 0 : (long long)toStr(args[0]).size());
                if (name == "atoi" || name == "atol") return mkInt(args.empty() ? 0 : std::atoll(toStr(args[0]).c_str()));
                if (name == "toupper" || name == "tolower") {
                    if (args.empty()) return mkChr(0);
                    char ch = (char)intOf(args[0]);
                    return mkChr(name == "toupper" ? (char)std::toupper((unsigned char)ch) : (char)std::tolower((unsigned char)ch));
                }
                if (name == "exit") throw ReturnSig();
                if (name == "println" || name == "print") { printArgs(args, name == "println"); return mkNil(); }
                if (name == "len") return mkInt(args.empty() ? 0 : (args[0]->t == Value::Str ? (long long)args[0]->s.size() : (args[0]->t == Value::Arr ? (long long)args[0]->arr.size() : 0)));
                if (name == "str") return mkStr(args.empty() ? "" : toStr(args[0]));
                if (name == "sqrt") return mkDbl(args.empty() ? 0 : std::sqrt(numOf(args[0])));
                if (name == "pow") return mkDbl(args.size() < 2 ? 0 : std::pow(numOf(args[0]), numOf(args[1])));
                if (name == "abs") return args.empty() ? mkInt(0) : (args[0]->t == Value::Dbl ? mkDbl(std::fabs(args[0]->d)) : mkInt(std::llabs(intOf(args[0]))));
                if (name == "min" || name == "max") {
                    if (args.size() < 2) return args.empty() ? mkInt(0) : args[0];
                    double a = numOf(args[0]), b = numOf(args[1]);
                    bool pickA = name == "min" ? a <= b : a >= b;
                    return pickA ? args[0] : args[1];
                }
                auto fi = funcs.find(name);
                if (fi != funcs.end()) return callFunction(fi->second, args, nullptr, "");
                if (!curClass.empty() && classes.count(curClass)) {
                    auto cd = classes[curClass];
                    auto mi = cd->methods.find(name);
                    if (mi != cd->methods.end()) {
                        ValP th = lookupValue("this");
                        return callFunction(mi->second, args, mi->second.isStatic ? nullptr : th, curClass);
                    }
                }
                for (auto& kv : classes) {
                    auto mi = kv.second->methods.find(name);
                    if (mi != kv.second->methods.end() && mi->second.isStatic) {
                        return callFunction(mi->second, args, nullptr, kv.first);
                    }
                }
                if (classes.count(name)) return constructObject(name, args);
                throw RuntimeErr(line, col, "未定义的函数: " + name + "()");
            }
            // 多段：System.out.println / Math.max / obj.method / Class.staticMethod
            if (path.size() == 3 && path[0] == "System" && path[1] == "out") {
                if (path[2] == "println") { printArgs(args, true); return mkNil(); }
                if (path[2] == "print") { printArgs(args, false); return mkNil(); }
                if (path[2] == "printf") { doPrintf(args); return mkNil(); }
            }
            if (path.size() == 2 && path[0] == "Math") {
                std::string m = path[1];
                if (m == "max" && args.size() >= 2) return numOf(args[0]) >= numOf(args[1]) ? args[0] : args[1];
                if (m == "min" && args.size() >= 2) return numOf(args[0]) <= numOf(args[1]) ? args[0] : args[1];
                if (m == "abs" && !args.empty()) return args[0]->t == Value::Dbl ? mkDbl(std::fabs(args[0]->d)) : mkInt(std::llabs(intOf(args[0])));
                if (m == "sqrt" && !args.empty()) return mkDbl(std::sqrt(numOf(args[0])));
                if (m == "pow" && args.size() >= 2) return mkDbl(std::pow(numOf(args[0]), numOf(args[1])));
                if (m == "floor" && !args.empty()) return mkDbl(std::floor(numOf(args[0])));
                if (m == "ceil" && !args.empty()) return mkDbl(std::ceil(numOf(args[0])));
                if (m == "random") return mkDbl((double)(rand() % 1000000) / 1000000.0);
            }
            if (path.size() == 2 && path[0] == "String") {
                if (path[1] == "valueOf" && !args.empty()) return mkStr(toStr(args[0]));
                if (path[1] == "join" && args.size() >= 2) {
                    std::string sep = toStr(args[0]);
                    std::string r;
                    if (args[1]->t == Value::Arr) {
                        for (size_t k = 0; k < args[1]->arr.size(); k++) {
                            if (k) r += sep;
                            r += toStr(args[1]->arr[k]->v);
                        }
                    }
                    return mkStr(r);
                }
            }
            if (path.size() == 2 && path[0] == "Integer") {
                if (path[1] == "parseInt" && !args.empty()) {
                    try { return mkInt(std::stoll(toStr(args[0]))); } catch (...) { throw RuntimeErr(line, col, "无法解析整数: " + toStr(args[0])); }
                }
                if (path[1] == "toString" && !args.empty()) return mkStr(toStr(args[0]));
            }
            if (path.size() == 2 && path[0] == "Arrays") {
                if (path[1] == "toString" && !args.empty()) return mkStr(toStr(args[0]));
            }
            if (path.size() == 2 && path[0] == "System") {
                if (path[1] == "currentTimeMillis") return mkInt(1700000000000LL);
                if (path[1] == "exit") throw ReturnSig{mkInt(args.empty() ? 0 : intOf(args[0]))};
            }
            if (path.size() == 2) {
                // 对象方法 或 类静态方法
                std::string objName = path[0];
                std::string method = path[1];
                ValP obj = lookupValue(objName);
                if (obj) {
                    return callMethod(obj, method, args, line, col);
                } else if (classes.count(objName)) {
                    auto ci = classes.find(objName);
                    auto mi = ci->second->methods.find(method);
                    if (mi != ci->second->methods.end()) return callFunction(mi->second, args, nullptr, objName);
                }
                throw RuntimeErr(line, col, "未定义的对象或方法: " + objName + "." + method);
            }
            // 更深路径：a.b.c()
            std::string method = path.back();
            ValP obj = lookupValue(path[0]);
            for (size_t k = 1; k + 1 < path.size() && obj; k++) {
                if (obj->t == Value::Obj) {
                    auto f = obj->fields.find(path[k]);
                    if (f != obj->fields.end()) obj = f->second->v;
                    else obj = nullptr;
                } else obj = nullptr;
            }
            if (obj) return callMethod(obj, method, args, line, col);
            throw RuntimeErr(line, col, "无法解析调用: " + method);
        }
        p = start;
        return parsePrimary(run);
    }

    ValP callMethod(const ValP& obj, const std::string& method, const std::vector<ValP>& args, int line, int col) {
        if (!obj) throw RuntimeErr(line, col, "空对象调用方法 " + method);
        if (obj->t == Value::Obj) {
            auto ci = classes.find(obj->cls);
            if (ci != classes.end()) {
                auto mi = ci->second->methods.find(method);
                if (mi != ci->second->methods.end()) return callFunction(mi->second, args, obj, obj->cls);
            }
            if (obj->cls == "__PrintStream" || obj->cls == "__System") {
                if (method == "println") { printArgs(args, true); return mkNil(); }
                if (method == "print") { printArgs(args, false); return mkNil(); }
                if (method == "printf") { doPrintf(args); return mkNil(); }
            }
            throw RuntimeErr(line, col, "类 " + obj->cls + " 没有方法 " + method + "()");
        }
        if (obj->t == Value::Arr) {
            auto& a = obj->arr;
            if (method == "add" || method == "push_back" || method == "append") {
                if (!args.empty()) { auto c = std::make_shared<Cell>(); c->v = args[0]; a.push_back(c); }
                return mkNil();
            }
            if (method == "size" || method == "length") return mkInt((long long)a.size());
            if (method == "empty" || method == "isEmpty") return mkBool(a.empty());
            if (method == "get") {
                long long k = args.empty() ? 0 : intOf(args[0]);
                if (k < 0 || k >= (long long)a.size()) throw RuntimeErr(line, col, "列表下标越界: " + std::to_string(k));
                return a[(size_t)k]->v;
            }
            if (method == "set") {
                long long k = args.size() > 0 ? intOf(args[0]) : 0;
                if (k < 0 || k >= (long long)a.size()) throw RuntimeErr(line, col, "列表下标越界");
                ValP old = a[(size_t)k]->v;
                a[(size_t)k]->v = args.size() > 1 ? args[1] : mkNil();
                return old;
            }
            if (method == "remove" || method == "erase") {
                long long k = args.empty() ? 0 : intOf(args[0]);
                if (k < 0 || k >= (long long)a.size()) throw RuntimeErr(line, col, "列表下标越界");
                ValP old = a[(size_t)k]->v;
                a.erase(a.begin() + k);
                return old;
            }
            if (method == "clear") { a.clear(); return mkNil(); }
            if (method == "contains") {
                for (auto& c : a) if (valEq(c->v, args.empty() ? mkNil() : args[0])) return mkBool(true);
                return mkBool(false);
            }
            if (method == "indexOf") {
                for (size_t k = 0; k < a.size(); k++) if (valEq(a[k]->v, args.empty() ? mkNil() : args[0])) return mkInt((long long)k);
                return mkInt(-1);
            }
            if (method == "pop_back") {
                if (a.empty()) throw RuntimeErr(line, col, "pop_back 空容器");
                ValP old = a.back()->v; a.pop_back(); return old;
            }
            if (method == "front") return a.empty() ? mkNil() : a.front()->v;
            if (method == "back") return a.empty() ? mkNil() : a.back()->v;
            if (method == "join") {
                std::string sep = args.empty() ? "" : toStr(args[0]);
                std::string r;
                for (size_t k = 0; k < a.size(); k++) { if (k) r += sep; r += toStr(a[k]->v); }
                return mkStr(r);
            }
            if (method == "sort") {
                std::sort(a.begin(), a.end(), [&](const CellP& x, const CellP& y) {
                    if (x->v && y->v && (x->v->t == Value::Str || y->v->t == Value::Str)) return toStr(x->v) < toStr(y->v);
                    return numOf(x->v) < numOf(y->v);
                });
                return mkNil();
            }
            if (method == "reverse") { std::reverse(a.begin(), a.end()); return mkNil(); }
            throw RuntimeErr(line, col, "数组/列表没有方法 " + method + "()");
        }
        if (obj->t == Value::Str) {
            const std::string& s = obj->s;
            if (method == "length" || method == "size") return mkInt((long long)s.size());
            if (method == "trim") {
                size_t b = 0, e = s.size();
                while (b < e && isspace((unsigned char)s[b])) b++;
                while (e > b && isspace((unsigned char)s[e - 1])) e--;
                return mkStr(s.substr(b, e - b));
            }
            if (method == "toUpperCase") { std::string r = s; for (auto& c : r) c = (char)toupper((unsigned char)c); return mkStr(r); }
            if (method == "toLowerCase") { std::string r = s; for (auto& c : r) c = (char)tolower((unsigned char)c); return mkStr(r); }
            if (method == "substr" || method == "substring") {
                long long a = args.size() > 0 ? intOf(args[0]) : 0;
                long long b = args.size() > 1 ? intOf(args[1]) : (long long)s.size();
                if (method == "substring" && args.size() > 1) { /* b is end index */ }
                if (a < 0) a = 0;
                if (b < a) b = a;
                if (b > (long long)s.size()) b = (long long)s.size();
                if (method == "substr") return mkStr(s.substr((size_t)a, (size_t)(b - a)));
                return mkStr(s.substr((size_t)a, (size_t)(b - a)));
            }
            if (method == "charAt") {
                long long k = args.empty() ? 0 : intOf(args[0]);
                if (k < 0 || k >= (long long)s.size()) throw RuntimeErr(line, col, "字符串下标越界");
                return mkChr(s[(size_t)k]);
            }
            if (method == "contains") return mkBool(!args.empty() && s.find(toStr(args[0])) != std::string::npos);
            if (method == "indexOf") return mkInt(args.empty() ? -1 : (long long)s.find(toStr(args[0])));
            if (method == "startsWith") return mkBool(!args.empty() && s.rfind(toStr(args[0]), 0) == 0);
            if (method == "endsWith") {
                if (args.empty()) return mkBool(false);
                std::string suf = toStr(args[0]);
                return mkBool(s.size() >= suf.size() && s.compare(s.size() - suf.size(), suf.size(), suf) == 0);
            }
            if (method == "equals") return mkBool(!args.empty() && s == toStr(args[0]));
            if (method == "isEmpty") return mkBool(s.empty());
            if (method == "replace") {
                if (args.size() < 2) return mkStr(s);
                std::string a = toStr(args[0]), b = toStr(args[1]);
                if (a.empty()) return mkStr(s);
                std::string r; size_t pos = 0;
                while (true) {
                    size_t f = s.find(a, pos);
                    if (f == std::string::npos) { r += s.substr(pos); break; }
                    r += s.substr(pos, f - pos) + b;
                    pos = f + a.size();
                }
                return mkStr(r);
            }
            if (method == "split") {
                std::string sep = args.empty() ? " " : toStr(args[0]);
                ValP arr = mkArr();
                size_t pos = 0;
                while (true) {
                    size_t f = s.find(sep, pos);
                    std::string part = (f == std::string::npos) ? s.substr(pos) : s.substr(pos, f - pos);
                    auto c = std::make_shared<Cell>(); c->v = mkStr(part); arr->arr.push_back(c);
                    if (f == std::string::npos) break;
                    pos = f + sep.size();
                }
                return arr;
            }
            if (method == "compareTo") return mkInt(!args.empty() ? (long long)s.compare(toStr(args[0])) : 0);
            throw RuntimeErr(line, col, "String 没有方法 " + method + "()");
        }
        if (obj->t == Value::Ptr) {
            checkPtr(obj->ptr, line, "方法调用");
            if (obj->ptr->v && obj->ptr->v->t == Value::Obj) return callMethod(obj->ptr->v, method, args, line, col);
            throw RuntimeErr(line, col, "指针指向的值没有方法 " + method + "()");
        }
        if (obj->t == Value::Int || obj->t == Value::Dbl) {
            if (method == "toString") return mkStr(toStr(obj));
            if (method == "intValue") return mkInt(intOf(obj));
            if (method == "doubleValue") return mkDbl(numOf(obj));
        }
        throw RuntimeErr(line, col, "类型不支持方法 " + method + "()");
    }

    ValP callFunction(const FuncDef& f, const std::vector<ValP>& args, const ValP& thisObj, const std::string& cls) {
        if (++steps > STEP_LIMIT) throw RuntimeErr(f.line, 1, "函数调用次数超过上限（可能存在无限递归）");
        size_t savedPos = p;
        std::string savedClass = curClass;
        curClass = cls.empty() ? f.className : cls;
        scopes.push_back({});
        if (thisObj) {
            auto c = std::make_shared<Cell>(); c->v = thisObj;
            scopes.back()["this"] = c;
        }
        for (size_t k = 0; k < f.params.size(); k++) {
            ValP av = k < args.size() ? args[k] : defaultForType(f.params[k].type);
            av = coerce(f.params[k].type, av, f.line);
            auto c = std::make_shared<Cell>(); c->v = av;
            if (!f.params[k].name.empty()) scopes.back()[f.params[k].name] = c;
        }
        // 参数中声明为数组/对象的引用语义：直接使用传入的 shared_ptr
        ValP ret = mkNil();
        try {
            p = f.bodyStart;
            while (p < f.bodyEnd && !atEnd()) {
                if (isOp("}")) break;
                execStmt(true);
            }
        } catch (ReturnSig& r) {
            ret = r.v ? r.v : mkNil();
        }
        scopes.pop_back();
        p = savedPos;
        curClass = savedClass;
        return ret;
    }

    void printArgs(const std::vector<ValP>& args, bool newline) {
        for (size_t k = 0; k < args.size(); k++) {
            if (k) out += " ";
            out += toStr(args[k]);
        }
        if (newline) out.push_back('\n');
    }

    void doPrintf(const std::vector<ValP>& args) {
        if (args.empty()) return;
        std::string fmt = toStr(args[0]);
        size_t ai = 1;
        for (size_t i = 0; i < fmt.size(); i++) {
            if (fmt[i] != '%') { out.push_back(fmt[i]); continue; }
            if (i + 1 >= fmt.size()) break;
            i++;
            if (fmt[i] == '%') { out.push_back('%'); continue; }
            // 解析宽度/精度
            std::string spec = "%";
            while (i < fmt.size() && (isdigit((unsigned char)fmt[i]) || fmt[i] == '.' || fmt[i] == '-')) { spec.push_back(fmt[i]); i++; }
            if (i >= fmt.size()) break;
            // 跳过长度修饰
            while (i < fmt.size() && (fmt[i] == 'l' || fmt[i] == 'h' || fmt[i] == 'z')) i++;
            if (i >= fmt.size()) break;
            char c = fmt[i];
            ValP a = ai < args.size() ? args[ai++] : mkNil();
            char buf[128];
            if (c == 'd' || c == 'i' || c == 'u') {
                snprintf(buf, sizeof(buf), "%lld", intOf(a));
                out += buf;
            } else if (c == 'f' || c == 'g' || c == 'e') {
                double d = numOf(a);
                spec.push_back(c);
                snprintf(buf, sizeof(buf), spec.c_str(), d);
                out += buf;
            } else if (c == 's') {
                out += toStr(a);
            } else if (c == 'c') {
                out.push_back((char)intOf(a));
            } else {
                out.push_back('%');
                out.push_back(c);
            }
        }
    }

    ValP applyBinary(const std::string& op, const ValP& l, const ValP& r, int line) {
        // 指针算术
        if (l && r && op == "==" ) {
            if (l->t == Value::Ptr && r->t == Value::Ptr) return mkBool(l->ptr == r->ptr);
            if ((l->t == Value::Ptr && r->t == Value::Nil) || (r->t == Value::Ptr && l->t == Value::Nil)) return mkBool(false);
        }
        if (l && r && op == "!=") {
            if (l->t == Value::Ptr && r->t == Value::Ptr) return mkBool(l->ptr != r->ptr);
            if ((l->t == Value::Ptr && r->t == Value::Nil) || (r->t == Value::Ptr && l->t == Value::Nil)) return mkBool(true);
        }
        if (op == "+" && ((l && l->t == Value::Str) || (r && r->t == Value::Str))) {
            return mkStr(toStr(l) + toStr(r));
        }
        if (op == "+" && l && l->t == Value::Arr && r && r->t == Value::Arr) {
            ValP arr = mkArr();
            for (auto& c : l->arr) { auto n = std::make_shared<Cell>(); n->v = c->v; arr->arr.push_back(n); }
            for (auto& c : r->arr) { auto n = std::make_shared<Cell>(); n->v = c->v; arr->arr.push_back(n); }
            return arr;
        }
        if (op == "==" || op == "!=" || op == "<" || op == ">" || op == "<=" || op == ">=") {
            bool res = false;
            if (l && r && l->t == Value::Str && r->t == Value::Str) {
                if (op == "==") res = l->s == r->s;
                else if (op == "!=") res = l->s != r->s;
                else if (op == "<") res = l->s < r->s;
                else if (op == ">") res = l->s > r->s;
                else if (op == "<=") res = l->s <= r->s;
                else res = l->s >= r->s;
            } else if (l && r && (l->t == Value::Nil || r->t == Value::Nil || l->t == Value::Obj || r->t == Value::Obj)) {
                bool eq = l->t == r->t && ((l->t == Value::Nil) || (l->t == Value::Obj && l.get() == r.get()));
                res = op == "==" ? eq : (op == "!=" ? !eq : false);
            } else {
                double a = numOf(l), b = numOf(r);
                if (op == "==") res = a == b;
                else if (op == "!=") res = a != b;
                else if (op == "<") res = a < b;
                else if (op == ">") res = a > b;
                else if (op == "<=") res = a <= b;
                else res = a >= b;
            }
            return mkBool(res);
        }
        // 数值运算
        bool bothInt = l && r && (l->t == Value::Int || l->t == Value::Bool || l->t == Value::Chr) &&
                       (r->t == Value::Int || r->t == Value::Bool || r->t == Value::Chr);
        long long a = intOf(l), b = intOf(r);
        double da = numOf(l), db = numOf(r);
        if (op == "+") return bothInt ? mkInt(a + b) : mkDbl(da + db);
        if (op == "-") return bothInt ? mkInt(a - b) : mkDbl(da - db);
        if (op == "*") return bothInt ? mkInt(a * b) : mkDbl(da * db);
        if (op == "/") {
            if (db == 0) throw RuntimeErr(line, 1, "除以零（Division by zero）");
            if (bothInt) return mkInt(b == 0 ? 0 : a / b);
            return mkDbl(da / db);
        }
        if (op == "%") {
            if (b == 0) throw RuntimeErr(line, 1, "模零");
            return mkInt(a % b);
        }
        if (op == "&") return mkInt(a & b);
        if (op == "|") return mkInt(a | b);
        if (op == "^") return mkInt(a ^ b);
        if (op == "<<") return mkInt(a << (b & 63));
        if (op == ">>") return mkInt(a >> (b & 63));
        throw RuntimeErr(line, 1, "不支持的运算符: " + op);
    }

    bool valEq(const ValP& a, const ValP& b) {
        if (!a || !b) return false;
        if (a->t == Value::Str && b->t == Value::Str) return a->s == b->s;
        if (a->t == Value::Obj || b->t == Value::Obj) return a.get() == b.get();
        return numOf(a) == numOf(b);
    }

    ValP parsePrimary(bool run) {
        Tok& t = cur();
        if (t.k == Tok::Num) {
            p++;
            return t.isInt ? mkInt(t.iv) : mkDbl(t.dv);
        }
        if (t.k == Tok::Str) {
            std::string s = t.s;
            p++;
            // 相邻字符串字面量拼接（C/C++）
            while (cur().k == Tok::Str) { s += cur().s; p++; }
            return mkStr(s);
        }
        if (t.k == Tok::Chr) {
            p++;
            return mkChr(t.s.empty() ? 0 : t.s[0]);
        }
        if (isOp("(")) {
            p++;
            ValP v = parseExpr(run);
            expectOp(")");
            return v;
        }
        if (isOp("{")) {
            return parseArrayInit(run);
        }
        if (isOp("[")) { // Java 数组初始化 new int[]{...} 已处理；此处容错
            return parseArrayInit(run);
        }
        if (t.k == Tok::Id) {
            std::string name = t.s;
            if (name == "true") { p++; return mkBool(true); }
            if (name == "false") { p++; return mkBool(false); }
            if (name == "null" || name == "nullptr" || name == "NULL") { p++; return mkNil(); }
            if (name == "endl") { p++; return mkEndl(); }
            if (name == "cout" || name == "cerr") { p++; return mkStream(); }
            if (name == "std") {
                // std::cout / std::endl / std::string 等
                if (peek().k == Tok::Op && peek().s == "::") {
                    p += 2;
                    if (cur().k == Tok::Id) {
                        std::string nm = cur().s;
                        p++;
                        if (nm == "cout" || nm == "cerr") return mkStream();
                        if (nm == "endl") return mkEndl();
                        return parsePrimary(run);
                    }
                }
                p++;
                return mkNil();
            }
            if (name == "System") {
                p++;
                if (isOp(".")) {
                    p++;
                    if (cur().k == Tok::Id && cur().s == "out") {
                        p++;
                        if (isOp(".")) {
                            p++;
                            if (cur().k == Tok::Id) {
                                std::string m = cur().s;
                                p++;
                                // 这里不消费括号，交给 parsePostfix? 但我们已处于 primary，改为直接处理
                                if (isOp("(")) {
                                    p++;
                                    std::vector<ValP> args;
                                    while (!atEnd() && !isOp(")")) {
                                        args.push_back(parseExpr(run));
                                        if (!eatOp(",")) break;
                                    }
                                    expectOp(")");
                                    if (run) {
                                        if (m == "println") printArgs(args, true);
                                        else if (m == "print") printArgs(args, false);
                                        else if (m == "printf") doPrintf(args);
                                    }
                                    return mkNil();
                                }
                            }
                        }
                    }
                }
                return mkNil();
            }
            if (name == "new") { return parseUnary(run); }
            if (name == "this") {
                p++;
                CellP c = lookup("this");
                return c ? c->v : mkNil();
            }
            if (name == "super") { p++; return mkNil(); }
            // 普通标识符
            p++;
            // 命名空间限定 std:: / demo::
            while (isOp("::") && peek().k == Tok::Id) {
                p++;
                name = cur().s;
                p++;
            }
            if (isOp("(")) {
                // 调用由 parseCall 处理，这里回退
                p--;
                // 注意可能消耗了 ::，简化：直接走 parseCall
                return parseCall(run);
            }
            if (!run) return mkNil();
            // 枚举常量 / 宏之类
            CellP c = lookup(name);
            if (c) return c->v;
            ValP lv = lookupValue(name);
            if (lv) return lv;
            // 未知标识符：可能是枚举/未定义
            throw RuntimeErr(t.line, t.col, "未定义的标识符: " + name);
        }
        err("无法解析的表达式: '" + tokText(cur()) + "'");
        return mkNil();
    }

    // ---------- 语句 ----------
    void execStmt(bool run) {
        if (atEnd()) return;
        checkSteps(cur().line);
        if (isOp("{")) {
            p++;
            if (!run) {
                p--;
                skipBalanced("{", "}");
                return;
            }
            enterScope();
            try {
                while (!atEnd() && !isOp("}")) execStmt(true);
            } catch (...) {
                leaveScope();
                throw;
            }
            leaveScope();
            if (isOp("}")) p++;
            return;
        }
        if (isOp(";")) { p++; return; }
        if (isId("if")) {
            p++;
            expectOp("(");
            ValP cond = parseExpr(run);
            expectOp(")");
            if (run) {
                if (truthy(cond)) {
                    execStmt(true);
                    if (isId("else")) { p++; skipStmt(); }
                } else {
                    skipStmt();
                    if (isId("else")) { p++; execStmt(true); }
                }
            } else {
                skipStmt();
                if (isId("else")) { p++; skipStmt(); }
            }
            return;
        }
        if (isId("while")) {
            p++;
            size_t condStart = p;
            expectOp("(");
            parseExpr(false);
            expectOp(")");
            size_t bodyStart = p;
            skipStmt();
            size_t bodyEnd = p;
            if (!run) return;
            int guard = 0;
            while (true) {
                checkSteps(cur().line);
                p = condStart;
                expectOp("(");
                ValP cond = parseExpr(true);
                expectOp(")");
                if (!truthy(cond)) break;
                p = bodyStart;
                try {
                    execStmt(true);
                } catch (BreakSig&) { break; }
                catch (ContinueSig&) { }
                p = bodyEnd;
                if (++guard > 2000000) throw RuntimeErr(cur().line, 1, "循环次数过多");
            }
            p = bodyEnd;
            return;
        }
        if (isId("do")) {
            p++;
            size_t bodyStart = p;
            skipStmt();
            size_t bodyEnd = p;
            if (!eatId("while")) err("do 后缺少 while");
            expectOp("(");
            size_t condStart = p;
            parseExpr(false);
            expectOp(")");
            if (isOp(";")) p++;
            if (!run) return;
            int guard = 0;
            while (true) {
                checkSteps(cur().line);
                p = bodyStart;
                try { execStmt(true); } catch (BreakSig&) { break; } catch (ContinueSig&) {}
                p = condStart;
                ValP cond = parseExpr(true);
                if (!truthy(cond)) break;
                p = bodyEnd;
                if (++guard > 2000000) throw RuntimeErr(cur().line, 1, "循环次数过多");
            }
            p = bodyEnd;
            if (isOp(";")) p++;
            return;
        }
        if (isId("for")) {
            execFor(run);
            return;
        }
        if (isId("return")) {
            p++;
            ValP v = mkNil();
            if (!isOp(";") && !atEnd()) v = parseExpr(run);
            if (isOp(";")) p++;
            if (run) throw ReturnSig{v};
            return;
        }
        if (isId("break")) { p++; if (isOp(";")) p++; if (run) throw BreakSig{}; return; }
        if (isId("continue")) { p++; if (isOp(";")) p++; if (run) throw ContinueSig{}; return; }
        if (isId("throw")) {
            p++;
            ValP v = parseExpr(run);
            if (isOp(";")) p++;
            if (run) {
                std::string msg = (v && v->t == Value::Obj) ? "异常" : toStr(v);
                if (v && v->t == Value::Obj && !v->cls.empty()) {
                    msg = v->cls;
                    // 若对象有 message 字段
                    auto f = v->fields.find("message");
                    if (f != v->fields.end()) msg += ": " + toStr(f->second->v);
                }
                throw RuntimeErr(toks[p > 0 ? p - 1 : 0].line, 1, "抛出异常 " + msg);
            }
            return;
        }
        if (isId("try")) {
            p++;
            // 简单支持 try { } catch (...) { }：执行 try 块，出错则执行 catch
            if (!isOp("{")) err("try 后需要 {");
            size_t tryStart = p;
            skipBalanced("{", "}");
            size_t tryEnd = p;
            size_t catchStart = 0, catchEnd = 0;
            if (isId("catch")) {
                p++;
                if (isOp("(")) skipBalanced("(", ")");
                if (isOp("{")) { catchStart = p; skipBalanced("{", "}"); catchEnd = p; }
            }
            if (!run) return;
            try {
                p = tryStart;
                execStmt(true);
            } catch (const RuntimeErr&) {
                if (catchStart > 0) {
                    p = catchStart;
                    execStmt(true);
                } else throw;
            }
            p = catchEnd > 0 ? catchEnd : tryEnd;
            return;
        }
        if (isId("switch")) {
            // 极简支持：执行 switch 块（不精确匹配 case 时会全部顺序执行）
            p++;
            if (isOp("(")) skipBalanced("(", ")");
            if (isOp("{")) {
                if (!run) { skipBalanced("{", "}"); return; }
                p++;
                while (!atEnd() && !isOp("}")) {
                    if (isId("case") || isId("default")) {
                        while (!atEnd() && !isOp(":")) p++;
                        if (isOp(":")) p++;
                        continue;
                    }
                    if (isId("break")) { p++; if (isOp(";")) p++; break; }
                    execStmt(true);
                }
                if (isOp("}")) p++;
            }
            return;
        }
        if (isId("synchronized")) {
            p++;
            if (isOp("(")) skipBalanced("(", ")");
            execStmt(run);
            return;
        }
        if (isId("else")) { p++; return; } // 容错
        if (isId("assert")) {
            p++;
            ValP c = parseExpr(run);
            if (isOp(":")) { p++; parseExpr(false); }
            if (isOp(";")) p++;
            if (run && !truthy(c)) throw RuntimeErr(cur().line, 1, "assert 失败");
            return;
        }
        if (isId("import") || isId("package")) { skipToSemi(); return; }
        if (isId("using")) { skipToSemi(); return; }
        // 声明 or 表达式
        size_t save = p;
        if (parseVarDecl(run)) return;
        p = save;
        if (!run) {
            // 跳过表达式语句
            int depth = 0;
            while (!atEnd()) {
                if (isOp("(") || isOp("[") || isOp("{")) depth++;
                else if (isOp(")") || isOp("]") || isOp("}")) {
                    if (depth == 0) break;
                    depth--;
                } else if (isOp(";") && depth == 0) { p++; return; }
                p++;
            }
            return;
        }
        parseExpr(true);
        if (isOp(";")) p++;
    }

    void skipStmt() {
        if (atEnd()) return;
        if (isOp("{")) { skipBalanced("{", "}"); return; }
        if (isId("if")) {
            p++;
            if (isOp("(")) skipBalanced("(", ")");
            skipStmt();
            if (isId("else")) { p++; skipStmt(); }
            return;
        }
        if (isId("while") || isId("for") || isId("switch") || isId("synchronized")) {
            p++;
            if (isOp("(")) skipBalanced("(", ")");
            skipStmt();
            return;
        }
        if (isId("do")) {
            p++;
            skipStmt();
            if (isId("while")) { p++; if (isOp("(")) skipBalanced("(", ")"); if (isOp(";")) p++; }
            return;
        }
        if (isId("try")) {
            p++;
            if (isOp("{")) skipBalanced("{", "}");
            if (isId("catch")) {
                p++;
                if (isOp("(")) skipBalanced("(", ")");
                if (isOp("{")) skipBalanced("{", "}");
            }
            return;
        }
        int depth = 0;
        while (!atEnd()) {
            if (isOp("(") || isOp("[") || isOp("{")) depth++;
            else if (isOp(")") || isOp("]") || isOp("}")) {
                if (depth == 0) break;
                depth--;
            } else if (isOp(";") && depth == 0) { p++; return; }
            p++;
        }
    }

    void execFor(bool run) {
        p++; // for
        expectOp("(");
        // 检测 foreach: for (Type x : expr)
        size_t scan = p;
        int par = 0;
        bool isForeach = false;
        size_t colonPos = 0;
        while (scan < toks.size()) {
            if (toks[scan].k == Tok::Op && toks[scan].s == "(") par++;
            else if (toks[scan].k == Tok::Op && toks[scan].s == ")") {
                if (par == 0) break;
                par--;
            } else if (toks[scan].k == Tok::Op && toks[scan].s == ";" && par == 0) break;
            else if (toks[scan].k == Tok::Op && toks[scan].s == ":" && par == 0) {
                // 排除 ?: 三元和 ::
                if (scan > 0 && toks[scan - 1].k == Tok::Op && toks[scan - 1].s == "?") { scan++; continue; }
                if (scan + 1 < toks.size() && toks[scan + 1].k == Tok::Op && toks[scan + 1].s == ":") { scan += 2; continue; }
                isForeach = true; colonPos = scan; break;
            }
            scan++;
        }
        if (isForeach) {
            // 解析 类型 名字 :
            while (cur().k == Tok::Id && (cur().s == "final" || cur().s == "const")) p++;
            std::string ty = "auto";
            if (cur().k == Tok::Id) {
                bool typeLike = isBuiltinType(cur().s) || (peek().k == Tok::Id) ||
                                (peek().k == Tok::Op && (peek().s == "*" || peek().s == "&" || peek().s == "[")) ||
                                classes.count(cur().s) > 0;
                if (typeLike) ty = parseType();
            }
            std::string var = cur().k == Tok::Id ? cur().s : "item";
            if (cur().k == Tok::Id) p++;
            expectOp(":");
            ValP iter = parseExpr(run);
            expectOp(")");
            size_t bodyStart = p;
            skipStmt();
            size_t bodyEnd = p;
            if (!run) return;
            std::vector<ValP> items;
            if (iter && iter->t == Value::Arr) {
                for (auto& c : iter->arr) items.push_back(c->v);
            } else if (iter && iter->t == Value::Str) {
                for (char ch : iter->s) items.push_back(mkChr(ch));
            } else if (iter && iter->t == Value::Ptr && iter->ptr && iter->ptr->v && iter->ptr->v->t == Value::Arr) {
                for (auto& c : iter->ptr->v->arr) items.push_back(c->v);
            } else {
                throw RuntimeErr(cur().line, 1, "foreach 需要数组/列表/字符串");
            }
            for (auto& item : items) {
                checkSteps(cur().line);
                enterScope();
                declare(var, coerce(ty, item, cur().line));
                p = bodyStart;
                try {
                    execStmt(true);
                } catch (BreakSig&) { leaveScope(); break; }
                catch (ContinueSig&) { leaveScope(); p = bodyEnd; continue; }
                catch (...) { leaveScope(); throw; }
                leaveScope();
                p = bodyEnd;
            }
            p = bodyEnd;
            return;
        }
        // 普通 for
        size_t initStart = p;
        size_t initEnd, condStart, condEnd, stepStart, stepEnd;
        if (isOp(";")) { initEnd = p; }
        else {
            if (!parseVarDecl(run)) {
                parseExpr(run);
                if (isOp(";")) p++;
            }
            initEnd = p;
        }
        // 此时 p 指向 cond 开始
        condStart = p;
        if (!isOp(";")) parseExpr(false);
        if (isOp(";")) p++;
        condEnd = p;
        stepStart = p;
        if (!isOp(")")) parseExpr(false);
        stepEnd = p;
        expectOp(")");
        size_t bodyStart = p;
        skipStmt();
        size_t bodyEnd = p;
        if (!run) return;
        int guard = 0;
        while (true) {
            checkSteps(cur().line);
            p = condStart;
            bool ok = true;
            if (condStart < condEnd) {
                ok = truthy(parseExpr(true));
            }
            if (!ok) break;
            p = bodyStart;
            bool brk = false;
            try {
                execStmt(true);
            } catch (BreakSig&) { brk = true; }
            catch (ContinueSig&) {}
            if (brk) break;
            p = stepStart;
            if (stepStart < stepEnd) parseExpr(true);
            p = bodyEnd;
            if (++guard > 2000000) throw RuntimeErr(cur().line, 1, "循环次数过多");
        }
        p = bodyEnd;
    }
};

} // namespace

RunOutput runMini(const std::string& src, const std::string& lang,
                  const std::string& stdinText) {
    Mini m(src, lang, stdinText);
    RunOutput r = m.run();
    // 合并运行时警告
    for (auto& w : m.runtimeWarnings) r.errors.push_back(w);
    return r;
}

} // namespace core
