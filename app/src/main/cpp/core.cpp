// VSCode Mobile — 编辑器核心引擎实现（纯 C++17）
#include "core.hpp"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <fstream>
#include <map>
#include <regex>
#include <set>
#include <sys/stat.h>
#include <unistd.h>
#include <unordered_map>
#include <unordered_set>
#include <utility>

namespace core {

// ---------------------------------------------------------------- 基础工具

static inline bool isIdentStart(unsigned char c) {
    return std::isalpha(c) || c == '_' || c == '$' || c >= 0x80;
}
static inline bool isIdentChar(unsigned char c) {
    return std::isalnum(c) || c == '_' || c == '$' || c >= 0x80;
}
static inline bool startsWith(const std::string& s, size_t i, const char* lit) {
    size_t n = std::strlen(lit);
    return i + n <= s.size() && s.compare(i, n, lit) == 0;
}
static inline std::string lowerAscii(std::string s) {
    for (auto& c : s) c = (char)std::tolower((unsigned char)c);
    return s;
}

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 16);
    out.push_back('"');
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out.push_back((char)c);
                }
        }
    }
    out.push_back('"');
    return out;
}

// ---------------------------------------------------------------- 语言定义

static std::vector<std::string> splitWords(const char* s) {
    std::vector<std::string> out;
    const char* p = s;
    while (*p) {
        while (*p == ' ' || *p == '\n') ++p;
        if (!*p) break;
        const char* q = p;
        while (*q && *q != ' ' && *q != '\n') ++q;
        out.emplace_back(p, q - p);
        p = q;
    }
    return out;
}

static const std::map<std::string, LangSpec>& specs() {
    static std::map<std::string, LangSpec> m;
    if (!m.empty()) return m;

    auto add = [&](const std::string& id, const char* kw, const char* ctl, const char* typ) {
        LangSpec L;
        L.id = id;
        L.keywords = splitWords(kw);
        L.control = splitWords(ctl);
        L.types = splitWords(typ);
        m[id] = L;
    };

    // C / C++
    add("cpp",
        "alignas alignof asm auto bool char char8_t char16_t char32_t class const consteval constexpr "
        "constinit const_cast decltype delete double dynamic_cast enum explicit export extern float "
        "friend inline int long mutable namespace new noexcept nullptr operator private protected "
        "public register reinterpret_cast short signed sizeof static static_assert static_cast struct "
        "template this thread_local typedef typeid typename union unsigned using virtual void volatile "
        "wchar_t override final",
        "if else for while do switch case break continue return goto throw try catch default",
        "size_t ssize_t int8_t int16_t int32_t int64_t uint8_t uint16_t uint32_t uint64_t "
        "intptr_t uintptr_t ptrdiff_t string vector map set unordered_map shared_ptr unique_ptr");
    m["cpp"].lineComments = {"//"};
    m["cpp"].blockComment = true;
    m["cpp"].preprocessor = true;
    m["cpp"].stringDelims = "\"'";

    // Java
    add("java",
        "abstract assert boolean byte char class const double enum extends final float implements "
        "import instanceof int interface long native new package private protected public short "
        "static strictfp super synchronized this transient volatile void",
        "if else for while do switch case break continue return goto throw throws try catch finally default",
        "String Object Integer Long Double Float Boolean Character Byte Short List Map Set ArrayList "
        "HashMap HashSet System Math Thread Exception RuntimeException Override Deprecated SuppressWarnings");
    m["java"].lineComments = {"//"};
    m["java"].blockComment = true;
    m["java"].annotations = true;
    m["java"].stringDelims = "\"'";

    // Python
    add("python",
        "and as assert async await class del from global import in is lambda nonlocal not or pass "
        "raise with yield",
        "if elif else for while break continue return try except finally with raise",
        "str int float bool list dict tuple set bytes object range len print open type isinstance "
        "issubclass super self cls None True False");
    m["python"].lineComments = {"#"};
    m["python"].tripleQuote = true;
    m["python"].decorators = true;
    m["python"].stringDelims = "\"'";

    // JavaScript / TypeScript
    add("javascript",
        "async await class const debugger delete export extends function import in instanceof let "
        "new of static super this typeof var void with yield interface type enum implements "
        "namespace declare abstract readonly public private protected",
        "if else for while do switch case break continue return throw try catch finally default",
        "String Number Boolean Object Array Promise Map Set Date RegExp Error JSON Math console "
        "document window require module exports");
    m["javascript"].lineComments = {"//"};
    m["javascript"].blockComment = true;
    m["javascript"].stringDelims = "\"'`";

    // JSON
    add("json", "true false null", "", "");
    m["json"].jsonMode = true;
    m["json"].stringDelims = "\"";

    // HTML / XML
    add("html", "", "", "");
    m["html"].htmlComment = true;
    m["html"].htmlMode = true;
    m["html"].stringDelims = "\"'";

    // CSS
    add("css", "", "", "");
    m["css"].blockComment = true;
    m["css"].cssMode = true;
    m["css"].stringDelims = "\"'";

    // Markdown
    add("markdown", "", "", "");
    m["markdown"].markdownMode = true;

    // Shell
    add("shell",
        "function in select time coproc",
        "if then else elif fi for while until do done case esac break continue return",
        "echo cd ls cat grep sed awk export local readonly printf test");
    m["shell"].lineComments = {"#"};
    m["shell"].shellMode = true;
    m["shell"].dollarVar = true;
    m["shell"].stringDelims = "\"'`";

    // 扩展语言（按需下载语言包后启用）
    add("go",
        "break default func interface select case defer go map struct chan else goto package switch "
        "const fallthrough if range type continue for import return var",
        "if else for range switch select return defer go",
        "bool byte complex64 complex128 error float32 float64 int int8 int16 int32 int64 rune string "
        "uint uint8 uint16 uint32 uint64 uintptr nil true false make new len cap append copy delete panic recover");
    m["go"].lineComments = {"//"};
    m["go"].blockComment = true;
    m["go"].stringDelims = "\"'`";

    add("rust",
        "as async await break const continue crate dyn else enum extern false fn for if impl in let loop "
        "match mod move mut pub ref return self Self static struct super trait true type unsafe use where while",
        "if else for while loop match return break continue",
        "i8 i16 i32 i64 i128 isize u8 u16 u32 u64 u128 usize f32 f64 bool char str String Vec Option Result Box Rc Arc");
    m["rust"].lineComments = {"//"};
    m["rust"].blockComment = true;
    m["rust"].stringDelims = "\"'";

    add("ruby",
        "alias and begin break case class def defined do else elsif end ensure false for if in module "
        "next nil not or redo rescue retry return self super then true undef unless until when while yield require",
        "if elsif else unless while until for case when begin rescue ensure return break next",
        "String Integer Float Array Hash Symbol Proc Range TrueClass FalseClass NilClass puts print p attr_accessor");
    m["ruby"].lineComments = {"#"};
    m["ruby"].stringDelims = "\"'";

    add("php",
        "abstract and array as break callable case catch class clone const continue declare default do echo "
        "else elseif empty enddeclare endfor endforeach endif endswitch endwhile extends final finally fn for "
        "foreach function global goto if implements include include_once instanceof insteadof interface isset "
        "list match namespace new or print private protected public require require_once return static switch "
        "throw trait try unset use var while xor yield",
        "if else elseif for foreach while do switch case break continue return try catch finally throw",
        "int float string bool array object mixed void iterable callable null true false self parent static");
    m["php"].lineComments = {"//", "#"};
    m["php"].blockComment = true;
    m["php"].dollarVar = true;
    m["php"].stringDelims = "\"'";

    add("csharp",
        "abstract as base bool break byte case catch char checked class const continue decimal default delegate "
        "do double else enum event explicit extern false finally fixed float for foreach goto if implicit in int "
        "interface internal is lock long namespace new null object operator out override params private protected "
        "public readonly ref return sbyte sealed short sizeof stackalloc static string struct switch this throw "
        "true try typeof uint ulong unchecked unsafe ushort using var virtual void volatile while async await "
        "record init get set",
        "if else for foreach while do switch case break continue return try catch finally throw lock yield",
        "String Int32 Int64 Double Boolean Object List Dictionary Task Console Math Exception");
    m["csharp"].lineComments = {"//"};
    m["csharp"].blockComment = true;
    m["csharp"].stringDelims = "\"'";

    add("kotlin",
        "as break class continue do else false for fun if in interface is null object package return super "
        "this throw true try typealias typeof val var when while by catch constructor delegate dynamic field "
        "file finally get import init param property receiver set setparam where actual abstract annotation "
        "companion const crossinline data enum expect external final infix inline inner internal lateinit "
        "noinline open operator out override private protected public reified sealed suspend tailrec vararg",
        "if else for while do when return break continue try catch finally throw",
        "Int Long Double Float Boolean String Char List MutableList Map Set Array Any Unit Nothing println");
    m["kotlin"].lineComments = {"//"};
    m["kotlin"].blockComment = true;
    m["kotlin"].stringDelims = "\"'";

    add("swift",
        "associatedtype class deinit enum extension fileprivate func import init inout internal let open "
        "operator private protocol public rethrows static struct subscript typealias var break case continue "
        "default defer do else fallthrough for guard if in repeat return switch where while as Any catch false "
        "is nil super self Self throw throws true try weak unowned lazy override final mutating nonmutating "
        "convenience required dynamic public private fileprivate internal",
        "if else guard for while repeat switch case return break continue defer throw do catch",
        "Int Double Float Bool String Character Array Dictionary Set Optional Any Void print");
    m["swift"].lineComments = {"//"};
    m["swift"].blockComment = true;
    m["swift"].stringDelims = "\"";

    add("lua",
        "and break do else elseif end false for function goto if in local nil not or repeat return then true "
        "until while",
        "if elseif else for while repeat until do return break",
        "print pairs ipairs tonumber tostring type table string math io require assert error pcall");
    m["lua"].lineComments = {"--"};
    m["lua"].stringDelims = "\"'";

    add("dart",
        "abstract as assert async await base break case catch class const continue covariant default deferred "
        "do dynamic else enum export extends extension external factory false final finally for Function get "
        "hide if implements import in interface is late library mixin new null on operator part required "
        "rethrow return sealed set show static super switch sync this throw true try typedef var void when "
        "while with yield",
        "if else for while do switch case break continue return try catch finally throw yield",
        "int double num bool String List Map Set Object dynamic Future Stream print");
    m["dart"].lineComments = {"//"};
    m["dart"].blockComment = true;
    m["dart"].stringDelims = "\"'";

    add("r",
        "if else repeat while function for in next break TRUE FALSE NULL Inf NaN NA library require",
        "if else repeat while for next break",
        "print cat paste c length sum mean median sd seq rep data.frame list vector numeric character logical");
    m["r"].lineComments = {"#"};
    m["r"].stringDelims = "\"'";

    add("sql",
        "select from where insert into values update set delete create table drop alter add index view "
        "primary key foreign references join inner left right full outer on group by order having limit "
        "offset as distinct union all exists in is null not and or case when then else end begin commit "
        "rollback transaction grant revoke default unique check constraint trigger procedure function",
        "select from where insert update delete create drop alter join group order having limit offset "
        "union case when then else end begin commit rollback",
        "int integer bigint smallint tinyint decimal numeric float double real char varchar text date "
        "time timestamp boolean bool blob primary foreign key index table view");
    m["sql"].lineComments = {"--"};
    m["sql"].blockComment = true;
    m["sql"].stringDelims = "\"'";

    add("yaml",
        "true false null yes no on off",
        "",
        "string number boolean null");
    m["yaml"].lineComments = {"#"};
    m["yaml"].stringDelims = "\"'";

    add("toml",
        "true false",
        "",
        "string integer float boolean datetime array table");
    m["toml"].lineComments = {"#"};
    m["toml"].stringDelims = "\"'";

    // 纯文本
    add("plaintext", "", "", "");
    m["plaintext"].stringDelims = "";

    // 属性文件 / INI
    add("properties", "", "", "");
    m["properties"].lineComments = {"#", ";"};

    return m;
}

const LangSpec& langSpec(const std::string& lang) {
    auto& m = specs();
    auto it = m.find(lang);
    if (it == m.end()) return m.at("plaintext");
    return it->second;
}

std::string detectLang(const std::string& filename) {
    auto dot = filename.find_last_of('.');
    if (dot == std::string::npos) {
        auto slash = filename.find_last_of('/');
        std::string base = slash == std::string::npos ? filename : filename.substr(slash + 1);
        if (base == "Makefile" || base == "CMakeLists.txt") return "cpp";
        if (base == "Dockerfile") return "shell";
        if (base == "Gemfile" || base == "Rakefile" || base == "Vagrantfile") return "ruby";
        if (base == "go.mod" || base == "go.sum") return "go";
        if (base == "Cargo.toml" || base == "pyproject.toml" || base == "Pipfile") return "toml";
        if (base == "requirements.txt") return "plaintext";
        return "plaintext";
    }
    std::string ext = lowerAscii(filename.substr(dot + 1));
    static const std::unordered_map<std::string, std::string> map = {
        {"c", "cpp"}, {"h", "cpp"}, {"cc", "cpp"}, {"cpp", "cpp"}, {"cxx", "cpp"},
        {"hpp", "cpp"}, {"hh", "cpp"}, {"hxx", "cpp"}, {"ino", "cpp"},
        {"java", "java"}, {"kt", "kotlin"}, {"kts", "kotlin"}, {"gradle", "kotlin"},
        {"go", "go"}, {"mod", "go"},
        {"rs", "rust"},
        {"rb", "ruby"}, {"rake", "ruby"}, {"gemspec", "ruby"},
        {"php", "php"}, {"phtml", "php"},
        {"cs", "csharp"}, {"csx", "csharp"},
        {"swift", "swift"},
        {"lua", "lua"},
        {"dart", "dart"},
        {"r", "r"}, {"rmd", "markdown"},
        {"sql", "sql"},
        {"yaml", "yaml"}, {"yml", "yaml"},
        {"toml", "toml"},
        {"py", "python"}, {"pyw", "python"},
        {"js", "javascript"}, {"mjs", "javascript"}, {"cjs", "javascript"},
        {"jsx", "javascript"}, {"ts", "javascript"}, {"tsx", "javascript"}, {"vue", "html"}, {"svelte", "html"},
        {"json", "json"}, {"jsonc", "json"},
        {"html", "html"}, {"htm", "html"}, {"xml", "html"}, {"svg", "html"}, {"xhtml", "html"},
        {"css", "css"}, {"scss", "css"}, {"less", "css"},
        {"md", "markdown"}, {"markdown", "markdown"}, {"mdx", "markdown"},
        {"sh", "shell"}, {"bash", "shell"}, {"zsh", "shell"}, {"ksh", "shell"},
        {"properties", "properties"}, {"ini", "properties"}, {"conf", "properties"},
        {"cfg", "properties"}, {"env", "properties"}, {"txt", "plaintext"}, {"log", "plaintext"},
    };
    auto it = map.find(ext);
    return it == map.end() ? "plaintext" : it->second;
}

// ---------------------------------------------------------------- 词法分析

namespace {

struct LangIndex {
    std::unordered_set<std::string> kw, ctl, typ;
};

const LangIndex& indexOf(const LangSpec& L) {
    static std::unordered_map<std::string, LangIndex> cache;
    auto it = cache.find(L.id);
    if (it != cache.end()) return it->second;
    LangIndex idx;
    idx.kw.insert(L.keywords.begin(), L.keywords.end());
    idx.ctl.insert(L.control.begin(), L.control.end());
    idx.typ.insert(L.types.begin(), L.types.end());
    return cache.emplace(L.id, std::move(idx)).first->second;
}

inline void push(std::vector<Token>& out, int start, int len, int type) {
    if (len <= 0) return;
    if (!out.empty()) {
        Token& last = out.back();
        if (last.start + last.len == start && last.type == type) {
            last.len += len;
            return;
        }
    }
    out.push_back(Token{start, len, type});
}

bool allCapsConstant(const std::string& w) {
    if (w.size() < 2) return false;
    bool hasAlpha = false;
    for (unsigned char c : w) {
        if (std::isalpha(c)) {
            hasAlpha = true;
            if (!std::isupper(c)) return false;
        } else if (!std::isdigit(c) && c != '_') {
            return false;
        }
    }
    return hasAlpha;
}

bool looksLikeType(const std::string& w) {
    if (w.empty() || !std::isupper((unsigned char)w[0])) return false;
    for (size_t i = 1; i < w.size(); ++i) {
        if (std::islower((unsigned char)w[i])) return true;
    }
    return false;
}

std::vector<Token> tokenizeGeneric(const std::string& src, const LangSpec& L) {
    std::vector<Token> out;
    const LangIndex& idx = indexOf(L);
    const size_t n = src.size();
    size_t i = 0;
    bool atLineStart = true;

    while (i < n) {
        unsigned char c = (unsigned char)src[i];

        if (c == '\n') { ++i; atLineStart = true; continue; }
        if (c == ' ' || c == '\t' || c == '\r') { ++i; continue; }

        // 行注释
        bool matched = false;
        for (const auto& lc : L.lineComments) {
            if (startsWith(src, i, lc.c_str())) {
                size_t j = src.find('\n', i);
                if (j == std::string::npos) j = n;
                push(out, (int)i, (int)(j - i), T_COMMENT);
                i = j;
                matched = true;
                break;
            }
        }
        if (matched) continue;

        // 块注释
        if (L.blockComment && startsWith(src, i, "/*")) {
            size_t j = src.find("*/", i + 2);
            j = (j == std::string::npos) ? n : j + 2;
            push(out, (int)i, (int)(j - i), T_COMMENT);
            i = j;
            atLineStart = false;
            continue;
        }
        if (L.htmlComment && startsWith(src, i, "<!--")) {
            size_t j = src.find("-->", i + 4);
            j = (j == std::string::npos) ? n : j + 3;
            push(out, (int)i, (int)(j - i), T_COMMENT);
            i = j;
            atLineStart = false;
            continue;
        }

        // 预处理指令
        if (L.preprocessor && c == '#' && atLineStart) {
            size_t j = i + 1;
            while (j < n && isIdentChar((unsigned char)src[j])) ++j;
            push(out, (int)i, (int)(j - i), T_PREPROC);
            i = j;
            atLineStart = false;
            // #include <xxx> 头文件按字符串着色
            size_t k = i;
            while (k < n && (src[k] == ' ' || src[k] == '\t')) ++k;
            if (k < n && src[k] == '<') {
                size_t e = src.find('>', k);
                if (e != std::string::npos && e - k < 256 && src.find('\n', k) > e) {
                    push(out, (int)k, (int)(e - k + 1), T_STRING);
                    i = e + 1;
                }
            }
            continue;
        }

        // 字符串
        if (!L.stringDelims.empty() && L.stringDelims.find((char)c) != std::string::npos) {
            if (L.tripleQuote && c == '"' && startsWith(src, i, "\"\"\"")) {
                size_t j = src.find("\"\"\"", i + 3);
                j = (j == std::string::npos) ? n : j + 3;
                push(out, (int)i, (int)(j - i), T_STRING);
                i = j;
                atLineStart = false;
                continue;
            }
            size_t j = i + 1;
            while (j < n) {
                if (src[j] == '\\' && j + 1 < n) { j += 2; continue; }
                if (src[j] == (char)c) { ++j; break; }
                if (src[j] == '\n' && c != '`') break;
                ++j;
            }
            push(out, (int)i, (int)(j - i), T_STRING);
            // JSON: 字符串后面紧跟 ':' 说明是 key
            if (L.jsonMode) {
                size_t k = j;
                while (k < n && (src[k] == ' ' || src[k] == '\t')) ++k;
                if (k < n && src[k] == ':' && !out.empty()) out.back().type = T_PROPERTY;
            }
            i = j;
            atLineStart = false;
            continue;
        }

        // @ 注解 / 装饰器
        if (c == '@' && (L.annotations || (L.decorators && atLineStart))) {
            size_t j = i + 1;
            while (j < n && isIdentChar((unsigned char)src[j])) ++j;
            if (j > i + 1) {
                push(out, (int)i, (int)(j - i), T_ANNOTATION);
                i = j;
                atLineStart = false;
                continue;
            }
        }

        // $变量
        if (c == '$' && L.dollarVar) {
            size_t j = i + 1;
            if (j < n && src[j] == '{') {
                size_t e = src.find('}', j);
                j = (e == std::string::npos) ? n : e + 1;
            } else if (j < n && src[j] == '(') {
                size_t e = src.find(')', j);
                j = (e == std::string::npos) ? n : e + 1;
            } else {
                while (j < n && isIdentChar((unsigned char)src[j])) ++j;
            }
            push(out, (int)i, (int)(j - i), T_VAR);
            i = j;
            atLineStart = false;
            continue;
        }

        // 数字
        if (std::isdigit(c) || (c == '.' && i + 1 < n && std::isdigit((unsigned char)src[i + 1]))) {
            size_t j = i;
            if (c == '0' && j + 1 < n && (src[j + 1] == 'x' || src[j + 1] == 'X' ||
                                          src[j + 1] == 'b' || src[j + 1] == 'B')) {
                j += 2;
                while (j < n && (std::isxdigit((unsigned char)src[j]) || src[j] == '_' || src[j] == '\'')) ++j;
            } else {
                while (j < n && (std::isdigit((unsigned char)src[j]) || src[j] == '_' || src[j] == '\'')) ++j;
                if (j < n && src[j] == '.') {
                    ++j;
                    while (j < n && (std::isdigit((unsigned char)src[j]) || src[j] == '_' || src[j] == '\'')) ++j;
                }
                if (j < n && (src[j] == 'e' || src[j] == 'E')) {
                    size_t k = j + 1;
                    if (k < n && (src[k] == '+' || src[k] == '-')) ++k;
                    if (k < n && std::isdigit((unsigned char)src[k])) {
                        j = k;
                        while (j < n && std::isdigit((unsigned char)src[j])) ++j;
                    }
                }
            }
            while (j < n && (src[j] == 'f' || src[j] == 'F' || src[j] == 'l' || src[j] == 'L' ||
                             src[j] == 'u' || src[j] == 'U' || src[j] == 'd' || src[j] == 'D')) ++j;
            push(out, (int)i, (int)(j - i), T_NUMBER);
            i = j;
            atLineStart = false;
            continue;
        }

        // 标识符
        if (isIdentStart(c)) {
            size_t j = i;
            while (j < n && isIdentChar((unsigned char)src[j])) ++j;
            std::string w = src.substr(i, j - i);
            int type = T_VAR;

            if (L.jsonMode) {
                if (w == "true" || w == "false" || w == "null") type = T_CONSTANT;
            } else if (idx.ctl.count(w)) {
                type = T_CONTROL;
            } else if (idx.kw.count(w)) {
                type = T_KEYWORD;
            } else if (idx.typ.count(w)) {
                type = T_TYPE;
            } else if (L.shellMode && (w == "true" || w == "false")) {
                type = T_CONSTANT;
            } else if (allCapsConstant(w)) {
                type = T_CONSTANT;
            } else if (looksLikeType(w)) {
                type = T_TYPE;
            } else {
                // 函数调用：后面（跳过空白）紧跟 '('
                size_t k = j;
                while (k < n && (src[k] == ' ' || src[k] == '\t')) ++k;
                if (k < n && src[k] == '(') type = T_FUNCTION;
            }
            push(out, (int)i, (int)(j - i), type);
            i = j;
            atLineStart = false;
            continue;
        }

        // 运算符 / 标点
        if (std::strchr("()[]{};,", (char)c)) {
            push(out, (int)i, 1, T_PUNCT);
        } else {
            push(out, (int)i, 1, T_OPERATOR);
        }
        ++i;
        atLineStart = false;
    }
    return out;
}

// ---------------------------------------------------------------- HTML

std::vector<Token> tokenizeHtml(const std::string& src) {
    std::vector<Token> out;
    const size_t n = src.size();
    size_t i = 0;
    while (i < n) {
        if (startsWith(src, i, "<!--")) {
            size_t e = src.find("-->", i + 4);
            e = (e == std::string::npos) ? n : e + 3;
            push(out, (int)i, (int)(e - i), T_COMMENT);
            i = e;
            continue;
        }
        if (src[i] == '<') {
            size_t j = i + 1;
            if (j < n && (src[j] == '/' || src[j] == '!' || src[j] == '?')) ++j;
            size_t nameStart = j;
            while (j < n && (std::isalnum((unsigned char)src[j]) || src[j] == '-' || src[j] == ':' || src[j] == '_')) ++j;
            if (j > nameStart) {
                push(out, (int)i, 1, T_PUNCT);
                push(out, (int)nameStart, (int)(j - nameStart), T_TAG);
                i = j;
            } else {
                push(out, (int)i, 1, T_PUNCT);
                ++i;
                continue;
            }
            // 标签内部属性
            while (i < n && src[i] != '>') {
                unsigned char c = (unsigned char)src[i];
                if (c == '"' || c == '\'') {
                    size_t s = i++;
                    while (i < n && src[i] != (char)c) ++i;
                    if (i < n) ++i;
                    push(out, (int)s, (int)(i - s), T_STRING);
                } else if (c == '=') {
                    push(out, (int)i, 1, T_OPERATOR);
                    ++i;
                } else if (isIdentStart(c) || c == '-' || c == ':' || c == '@') {
                    size_t s = i;
                    while (i < n && (isIdentChar((unsigned char)src[i]) || src[i] == '-' || src[i] == ':' || src[i] == '@')) ++i;
                    push(out, (int)s, (int)(i - s), T_PROPERTY);
                } else if (c == '/' || c == '>') {
                    push(out, (int)i, 1, T_PUNCT);
                    ++i;
                } else {
                    ++i;
                }
            }
            if (i < n) { push(out, (int)i, 1, T_PUNCT); ++i; }
            continue;
        }
        // 文本节点：&entity; 高亮
        if (src[i] == '&') {
            size_t e = src.find(';', i);
            if (e != std::string::npos && e - i < 12) {
                push(out, (int)i, (int)(e - i + 1), T_CONSTANT);
                i = e + 1;
                continue;
            }
        }
        push(out, (int)i, 1, T_DEFAULT);
        ++i;
    }
    return out;
}

// ---------------------------------------------------------------- CSS

std::vector<Token> tokenizeCss(const std::string& src) {
    std::vector<Token> out;
    const size_t n = src.size();
    size_t i = 0;
    int depth = 0;
    while (i < n) {
        unsigned char c = (unsigned char)src[i];
        if (c == '\n' || c == ' ' || c == '\t' || c == '\r') { ++i; continue; }
        if (startsWith(src, i, "/*")) {
            size_t e = src.find("*/", i + 2);
            e = (e == std::string::npos) ? n : e + 2;
            push(out, (int)i, (int)(e - i), T_COMMENT);
            i = e;
            continue;
        }
        if (c == '{') { push(out, (int)i, 1, T_PUNCT); ++depth; ++i; continue; }
        if (c == '}') { push(out, (int)i, 1, T_PUNCT); if (depth > 0) --depth; ++i; continue; }
        if (c == '"' || c == '\'') {
            size_t s = i++;
            while (i < n && src[i] != (char)c) { if (src[i] == '\\') ++i; ++i; }
            if (i < n) ++i;
            push(out, (int)s, (int)(i - s), T_STRING);
            continue;
        }
        if (c == '@') {
            size_t s = i++;
            while (i < n && (isIdentChar((unsigned char)src[i]) || src[i] == '-')) ++i;
            push(out, (int)s, (int)(i - s), T_KEYWORD);
            continue;
        }
        if (c == '#' && i + 1 < n && std::isxdigit((unsigned char)src[i + 1])) {
            size_t s = i++;
            while (i < n && std::isxdigit((unsigned char)src[i])) ++i;
            push(out, (int)s, (int)(i - s), T_NUMBER);
            continue;
        }
        if (std::isdigit(c)) {
            size_t s = i;
            while (i < n && (std::isalnum((unsigned char)src[i]) || src[i] == '.' || src[i] == '%')) ++i;
            push(out, (int)s, (int)(i - s), T_NUMBER);
            continue;
        }
        if (isIdentStart(c) || c == '-' || c == '.' || c == ':') {
            size_t s = i;
            while (i < n && (isIdentChar((unsigned char)src[i]) || src[i] == '-' || src[i] == '.' || src[i] == ':')) ++i;
            std::string w = src.substr(s, i - s);
            int type;
            if (depth == 0) {
                type = (c == '.' || c == '#') ? T_TYPE : T_TAG;
            } else {
                size_t k = i;
                while (k < n && (src[k] == ' ' || src[k] == '\t')) ++k;
                type = (k < n && src[k] == ':') ? T_PROPERTY : T_VAR;
            }
            push(out, (int)s, (int)(i - s), type);
            continue;
        }
        push(out, (int)i, 1, T_OPERATOR);
        ++i;
    }
    return out;
}

// ---------------------------------------------------------------- Markdown

std::vector<Token> tokenizeMarkdown(const std::string& src) {
    std::vector<Token> out;
    const size_t n = src.size();
    size_t i = 0;
    bool inFence = false;
    size_t fenceStart = 0;

    auto inlineMd = [&](size_t s, size_t e) {
        size_t i2 = s;
        while (i2 < e) {
            if (src[i2] == '`') {
                size_t c2 = src.find('`', i2 + 1);
                if (c2 != std::string::npos && c2 < e) {
                    push(out, (int)i2, (int)(c2 - i2 + 1), T_LINK);
                    i2 = c2 + 1;
                    continue;
                }
            }
            if (src[i2] == '[') {
                size_t rb = src.find(']', i2);
                if (rb != std::string::npos && rb + 1 < e && src[rb + 1] == '(') {
                    size_t rp = src.find(')', rb + 2);
                    if (rp != std::string::npos && rp < e) {
                        push(out, (int)i2, (int)(rb - i2 + 1), T_VAR);
                        push(out, (int)(rb + 1), (int)(rp - rb), T_STRING);
                        i2 = rp + 1;
                        continue;
                    }
                }
            }
            if (startsWith(src, i2, "**")) {
                size_t c2 = src.find("**", i2 + 2);
                if (c2 != std::string::npos && c2 < e) {
                    push(out, (int)i2, (int)(c2 - i2 + 2), T_KEYWORD);
                    i2 = c2 + 2;
                    continue;
                }
            }
            ++i2;
        }
    };

    while (i < n) {
        size_t ls = i;
        size_t le = src.find('\n', i);
        if (le == std::string::npos) le = n;
        size_t k = ls;
        while (k < le && (src[k] == ' ' || src[k] == '\t')) ++k;

        if (startsWith(src, k, "```")) {
            if (!inFence) {
                inFence = true;
                fenceStart = ls;
            } else {
                inFence = false;
                push(out, (int)fenceStart, (int)(le - fenceStart), T_LINK);
            }
            i = le < n ? le + 1 : n;
            continue;
        }
        if (inFence) { i = le < n ? le + 1 : n; continue; }

        if (k < le && src[k] == '#') {
            push(out, (int)ls, (int)(le - ls), T_KEYWORD);
        } else if (k < le && src[k] == '>') {
            push(out, (int)ls, (int)(le - ls), T_COMMENT);
        } else if (k + 1 < le && (src[k] == '-' || src[k] == '*' || src[k] == '+') && src[k + 1] == ' ') {
            push(out, (int)k, 1, T_CONTROL);
            inlineMd(k + 2, le);
        } else if (std::isdigit((unsigned char)src[k]) && k + 1 < le && src[k + 1] == '.') {
            push(out, (int)k, 2, T_CONTROL);
            inlineMd(k + 2, le);
        } else {
            inlineMd(ls, le);
        }
        i = le < n ? le + 1 : n;
    }
    return out;
}

} // namespace

std::vector<Token> highlight(const std::string& src, const std::string& lang) {
    const LangSpec& L = langSpec(lang);
    if (L.htmlMode) return tokenizeHtml(src);
    if (L.cssMode) return tokenizeCss(src);
    if (L.markdownMode) return tokenizeMarkdown(src);
    return tokenizeGeneric(src, L);
}

// ---------------------------------------------------------------- 行索引

std::vector<int> lineStarts(const std::string& src) {
    std::vector<int> out;
    out.reserve(src.size() / 32 + 2);
    out.push_back(0);
    for (size_t i = 0; i < src.size(); ++i) {
        if (src[i] == '\n') out.push_back((int)i + 1);
    }
    // 末尾哨兵：若文本以 '\n' 结尾，这里会与上一项相同，正好表示末尾的空行
    out.push_back((int)src.size());
    return out;
}

// ---------------------------------------------------------------- 查找

std::vector<int> searchAll(const std::string& src, const std::string& query,
                           bool caseSensitive, bool wholeWord) {
    std::vector<int> out;
    if (query.empty()) return out;
    std::string hay = caseSensitive ? src : lowerAscii(src);
    std::string needle = caseSensitive ? query : lowerAscii(query);
    size_t pos = 0;
    while (true) {
        size_t f = hay.find(needle, pos);
        if (f == std::string::npos) break;
        bool ok = true;
        if (wholeWord) {
            bool leftOk = (f == 0) || !isIdentChar((unsigned char)hay[f - 1]);
            size_t e = f + needle.size();
            bool rightOk = (e >= hay.size()) || !isIdentChar((unsigned char)hay[e]);
            ok = leftOk && rightOk;
        }
        if (ok) {
            out.push_back((int)f);
            out.push_back((int)needle.size());
        }
        pos = f + 1;
    }
    return out;
}

// ---------------------------------------------------------------- 括号匹配

int matchBracket(const std::string& src, int pos) {
    if (pos < 0 || pos >= (int)src.size()) return -1;
    char c = src[pos];
    const char* open = "([{";
    const char* close = ")]}";
    const char* o = std::strchr(open, c);
    const char* cl = std::strchr(close, c);
    if (!o && !cl) return -1;
    char partner = o ? close[o - open] : open[cl - close];

    int dir = o ? 1 : -1;
    int depth = 0;
    int i = pos;
    const int n = (int)src.size();
    int lineComment = -1; // 1 = //, 2 = #, 3 = ; (properties)
    bool inBlock = false;

    while (i >= 0 && i < n) {
        char ch = src[i];
        if (ch == '\n') { lineComment = -1; i += dir; continue; }

        if (dir > 0) {
            if (!inBlock && ch == '/' && i + 1 < n && src[i + 1] == '/') { lineComment = 1; i += 2; continue; }
            if (!inBlock && ch == '/' && i + 1 < n && src[i + 1] == '*') { inBlock = true; i += 2; continue; }
            if (inBlock && ch == '*' && i + 1 < n && src[i + 1] == '/') { inBlock = false; i += 2; continue; }
        }
        if (inBlock) { ++i; continue; }
        if (lineComment == 1 && dir > 0) { ++i; continue; }
        if (ch == '"' || ch == '\'' || ch == '`') {
            char q = ch;
            if (dir > 0) {
                ++i;
                while (i < n) {
                    if (src[i] == '\\') { i += 2; continue; }
                    if (src[i] == q) { ++i; break; }
                    if (src[i] == '\n' && q != '`') break;
                    ++i;
                }
                continue;
            } else {
                --i;
                while (i >= 0) {
                    if (src[i] == q) {
                        // 判断是否被转义
                        int bs = 0;
                        int k = i - 1;
                        while (k >= 0 && src[k] == '\\') { ++bs; --k; }
                        if (bs % 2 == 0) { --i; break; }
                    }
                    if (src[i] == '\n' && q != '`') break;
                    --i;
                }
                continue;
            }
        }
        if (ch == c) ++depth;
        else if (ch == partner) {
            --depth;
            if (depth == 0) return i;
        }
        i += dir;
    }
    return -1;
}

// ---------------------------------------------------------------- 单词

std::vector<int> wordAt(const std::string& src, int pos) {
    int n = (int)src.size();
    if (n == 0) return {0, 0};
    if (pos > n) pos = n;
    int s = pos, e = pos;
    // 光标落在单词末尾时也算在该单词内
    if (s > 0 && (s == n || !isIdentChar((unsigned char)src[s]))) {
        if (isIdentChar((unsigned char)src[s - 1])) s = s - 1;
    }
    while (s > 0 && isIdentChar((unsigned char)src[s - 1])) --s;
    e = std::max(e, s);
    while (e < n && isIdentChar((unsigned char)src[e])) ++e;
    if (e == s) return {pos, 0};
    return {s, e - s};
}

// ---------------------------------------------------------------- 自动缩进

std::string autoIndent(const std::string& src, int pos, int tabSize, bool insertSpaces) {
    int n = (int)src.size();
    if (pos < 0) pos = 0;
    if (pos > n) pos = n;
    int ls = pos;
    while (ls > 0 && src[ls - 1] != '\n') --ls;

    std::string indent;
    for (int i = ls; i < pos; ++i) {
        if (src[i] == ' ' || src[i] == '\t') indent.push_back(src[i]);
        else break;
    }

    // 光标前最后一个非空白字符
    int p = pos - 1;
    while (p >= ls && (src[p] == ' ' || src[p] == '\t')) --p;
    char prev = p >= ls ? src[p] : '\0';
    bool extra = (prev == '{' || prev == '[' || prev == '(');

    std::string unit = insertSpaces ? std::string(std::max(1, tabSize), ' ') : std::string("\t");
    std::string out = "\n" + indent;
    if (extra) out += unit;
    return out;
}

// ---------------------------------------------------------------- 补全

std::vector<std::string> completions(const std::string& src, int pos,
                                     const std::string& lang, int limit) {
    int n = (int)src.size();
    if (pos < 0) pos = 0;
    if (pos > n) pos = n;
    int ws = pos;
    while (ws > 0 && isIdentChar((unsigned char)src[ws - 1])) --ws;
    std::string prefix = lowerAscii(src.substr(ws, pos - ws));

    std::unordered_map<std::string, int> freq;
    const LangSpec& L = langSpec(lang);
    for (const auto& k : L.keywords) freq[k] += 1000;
    for (const auto& k : L.control) freq[k] += 1000;
    for (const auto& k : L.types) freq[k] += 800;

    int i = 0;
    while (i < n) {
        if (isIdentStart((unsigned char)src[i])) {
            int s = i;
            while (i < n && isIdentChar((unsigned char)src[i])) ++i;
            if (i - s >= 2) freq[src.substr(s, i - s)]++;
        } else {
            ++i;
        }
    }

    std::vector<std::pair<int, std::string>> items;
    for (const auto& kv : freq) {
        if ((int)kv.first.size() < 2) continue;
        if (kv.first == src.substr(ws, pos - ws)) continue;
        if (!prefix.empty()) {
            std::string lw = lowerAscii(kv.first);
            if (lw.compare(0, prefix.size(), prefix) != 0) continue;
            // 前缀匹配优先
            if (lw.size() >= prefix.size() && kv.first.compare(0, prefix.size(), src.substr(ws, pos - ws)) == 0)
                items.emplace_back(kv.second + 5000, kv.first);
            else
                items.emplace_back(kv.second, kv.first);
        } else {
            items.emplace_back(kv.second, kv.first);
        }
    }
    std::sort(items.begin(), items.end(), [](const auto& a, const auto& b) {
        if (a.first != b.first) return a.first > b.first;
        return a.second < b.second;
    });
    std::vector<std::string> out;
    for (const auto& it : items) {
        out.push_back(it.second);
        if ((int)out.size() >= limit) break;
    }
    return out;
}

// ---------------------------------------------------------------- 大纲

static std::string outlineItem(const std::string& name, const std::string& kind, int line) {
    return "{\"name\":" + jsonEscape(name) + ",\"kind\":" + jsonEscape(kind) +
           ",\"line\":" + std::to_string(line) + "}";
}

std::string outlineJson(const std::string& src, const std::string& lang) {
    std::vector<std::string> items;
    std::vector<int> ls = lineStarts(src);
    int lineCount = (int)ls.size() - 1;

    std::regex reClass, reFunc, rePyClass, rePyDef, reJsClass, reJsFunc, reCppClass, reCppFunc, reMacro;

    if (lang == "java") {
        reClass = std::regex(R"(^\s*(?:(?:public|private|protected|abstract|final|static|sealed|non-sealed)\s+)*(class|interface|enum|record)\s+([^\s{<]+))");
        reFunc = std::regex(R"(^\s*(?:(?:public|private|protected|static|final|abstract|synchronized|native|default|strictfp)\s+)*(?:<[^>]+>\s+)?([A-Za-z_$][\w$<>\[\],\s.?]*?)\s+([^\s(]+)\s*\([^;]*\)\s*(?:throws\s+[\w.,\s]+)?\{?\s*$)");
    } else if (lang == "python") {
        rePyClass = std::regex(R"(^\s*class\s+([A-Za-z_]\w*))");
        rePyDef = std::regex(R"(^\s*(?:async\s+)?def\s+([A-Za-z_]\w*)\s*\()");
    } else if (lang == "javascript") {
        reJsClass = std::regex(R"(^\s*(?:export\s+)?(?:default\s+)?class\s+([A-Za-z_$][\w$]*))");
        reJsFunc = std::regex(R"(^\s*(?:export\s+)?(?:default\s+)?(?:async\s+)?function\s*\*?\s*([A-Za-z_$][\w$]*)\s*\()");
    } else if (lang == "cpp") {
        reCppClass = std::regex(R"(^\s*(?:template\s*<[^>]*>\s*)?(class|struct|namespace|enum(?:\s+class)?)\s+([^\s{:<]+))");
        reCppFunc = std::regex(R"(^\s*(?:(?:static|inline|virtual|extern|constexpr|explicit|friend|unsigned|signed|const|struct|enum|typename|auto)\s+)*[A-Za-z_][\w:<>,\s*&]*?[\s*&]+([A-Za-z_]\w*)\s*\([^;]*\)\s*(?:const\s*)?(?:noexcept\s*)?(?:override\s*)?\{?\s*$)");
        reMacro = std::regex(R"(^\s*#\s*define\s+([A-Za-z_]\w*))");
    } else if (lang == "shell") {
        reJsFunc = std::regex(R"(^\s*(?:function\s+)?([A-Za-z_]\w*)\s*\(\s*\)\s*\{?)");
    } else if (lang == "go") {
        reClass = std::regex(R"(^\s*type\s+([A-Za-z_]\w*)\s+(?:struct|interface|\S+))");
        reFunc = std::regex(R"(^\s*func\s+(?:\([^)]*\)\s*)?([A-Za-z_]\w*)\s*\()");
    } else if (lang == "rust") {
        reClass = std::regex(R"(^\s*(?:pub(?:\([^)]*\))?\s+)?(?:struct|enum|trait|mod)\s+([A-Za-z_]\w*))");
        reFunc = std::regex(R"(^\s*(?:pub(?:\([^)]*\))?\s+)?(?:async\s+)?(?:unsafe\s+)?(?:const\s+)?fn\s+([A-Za-z_]\w*)\s*[<(])");
    } else if (lang == "ruby") {
        reClass = std::regex(R"(^\s*(?:class|module)\s+([A-Za-z_][\w:]*)");
        reFunc = std::regex(R"(^\s*def\s+(?:self\.)?([A-Za-z_]\w*[!?=]?))");
    } else if (lang == "php") {
        reClass = std::regex(R"(^\s*(?:abstract\s+|final\s+)?(?:class|interface|trait)\s+([A-Za-z_]\w*))");
        reFunc = std::regex(R"(^\s*(?:(?:public|private|protected|static|final|abstract)\s+)*function\s+&?([A-Za-z_]\w*)\s*\()");
    } else if (lang == "kotlin") {
        reClass = std::regex(R"(^\s*(?:(?:public|private|protected|internal|open|abstract|sealed|data|inner|enum)\s+)*(?:class|interface|object)\s+([A-Za-z_]\w*))");
        reFunc = std::regex(R"(^\s*(?:(?:public|private|protected|internal|override|open|abstract|suspend|inline|operator)\s+)*fun\s+(?:<[^>]+>\s*)?(?:[A-Za-z_][\w.]*\.)?([A-Za-z_]\w*)\s*\()");
    } else if (lang == "csharp") {
        reClass = std::regex(R"(^\s*(?:(?:public|private|protected|internal|abstract|sealed|static|partial)\s+)*(?:class|interface|struct|enum|record)\s+([A-Za-z_]\w*))");
        reFunc = std::regex(R"(^\s*(?:(?:public|private|protected|internal|static|virtual|override|abstract|async|sealed)\s+)+[A-Za-z_][\w<>\[\],.?]*\s+([A-Za-z_]\w*)\s*\()");
    } else if (lang == "lua") {
        reFunc = std::regex(R"(^\s*(?:local\s+)?function\s+([A-Za-z_][\w.:]*)\s*\()");
    } else if (lang == "swift") {
        reClass = std::regex(R"(^\s*(?:(?:public|private|fileprivate|internal|open|final)\s+)*(?:class|struct|enum|protocol|extension)\s+([A-Za-z_]\w*))");
        reFunc = std::regex(R"(^\s*(?:(?:public|private|fileprivate|internal|open|static|class|override|mutating)\s+)*func\s+([A-Za-z_]\w*)\s*[(<])");
    } else if (lang == "r") {
        reFunc = std::regex(R"(^\s*([A-Za-z_.][\w.]*)\s*(?:<-|=)\s*function\s*\()");
    }

    for (int li = 0; li < lineCount; ++li) {
        int s = ls[li];
        int e = ls[li + 1];
        if (e > s && src[e - 1] == '\n') --e;
        if (e > s && src[e - 1] == '\r') --e;
        if (e - s > 400) continue;
        std::string line = src.substr(s, e - s);
        std::smatch m;
        try {
            if (lang == "java") {
                if (std::regex_search(line, m, reClass)) {
                    items.push_back(outlineItem(m[2], "class", li));
                } else if (std::regex_search(line, m, reFunc)) {
                    std::string ret = m[1];
                    std::string name = m[2];
                    if (name != "if" && name != "for" && name != "while" && name != "switch" &&
                        name != "catch" && name != "return" && name != "new")
                        items.push_back(outlineItem(name, "method", li));
                }
            } else if (lang == "python") {
                if (std::regex_search(line, m, rePyClass)) items.push_back(outlineItem(m[1], "class", li));
                else if (std::regex_search(line, m, rePyDef)) items.push_back(outlineItem(m[1], "function", li));
            } else if (lang == "javascript") {
                if (std::regex_search(line, m, reJsClass)) items.push_back(outlineItem(m[1], "class", li));
                else if (std::regex_search(line, m, reJsFunc)) items.push_back(outlineItem(m[1], "function", li));
            } else if (lang == "cpp") {
                if (std::regex_search(line, m, reMacro)) {
                    items.push_back(outlineItem(m[1], "macro", li));
                } else if (std::regex_search(line, m, reCppClass)) {
                    items.push_back(outlineItem(m[2], "class", li));
                } else if (std::regex_search(line, m, reCppFunc)) {
                    std::string name = m[1];
                    if (name != "if" && name != "for" && name != "while" && name != "switch" &&
                        name != "catch" && name != "return" && name != "sizeof")
                        items.push_back(outlineItem(name, "function", li));
                }
            } else if (lang == "shell") {
                if (std::regex_search(line, m, reJsFunc)) items.push_back(outlineItem(m[1], "function", li));
            } else if (lang == "go" || lang == "rust" || lang == "ruby" || lang == "php" ||
                       lang == "kotlin" || lang == "csharp" || lang == "lua" || lang == "swift" || lang == "r") {
                if (lang == "go" || lang == "rust" || lang == "ruby" || lang == "php" ||
                    lang == "kotlin" || lang == "csharp" || lang == "swift") {
                    if (reClass.mark_count() > 0 && std::regex_search(line, m, reClass)) {
                        items.push_back(outlineItem(m[1], "class", li));
                        continue;
                    }
                }
                if (reFunc.mark_count() > 0 && std::regex_search(line, m, reFunc)) {
                    items.push_back(outlineItem(m[1], "function", li));
                }
            }
        } catch (const std::regex_error&) {
            // 忽略单行正则异常
        }
        if (items.size() >= 400) break;
    }

    std::string out = "[";
    for (size_t i = 0; i < items.size(); ++i) {
        if (i) out += ",";
        out += items[i];
    }
    out += "]";
    return out;
}

// ---------------------------------------------------------------- 统计

std::string statsJson(const std::string& src) {
    int lines = 1;
    int chars = 0;
    int words = 0;
    bool inWord = false;
    for (size_t i = 0; i < src.size(); ++i) {
        unsigned char c = (unsigned char)src[i];
        if (c == '\n') ++lines;
        if (c == '\n') { inWord = false; continue; }
        if ((c & 0xC0) != 0x80) ++chars; // UTF-8 码点数
        bool w = std::isalnum(c) || c == '_' || c >= 0x80;
        if (w && !inWord) ++words;
        inWord = w;
    }
    return "{\"lines\":" + std::to_string(lines) + ",\"chars\":" + std::to_string(chars) +
           ",\"words\":" + std::to_string(words) + ",\"bytes\":" + std::to_string(src.size()) + "}";
}

// ---------------------------------------------------------------- 括号诊断

std::string diagnoseJson(const std::string& src) {
    struct Open { char c; int line; int col; };
    std::vector<Open> st;
    std::vector<std::string> items;
    const size_t MAX_ITEMS = 50;
    int line = 1, col = 1;
    const int n = (int)src.size();

    auto push = [&](int l, int c, const std::string& msg) {
        if (items.size() >= MAX_ITEMS) return;
        items.push_back("{\"line\":" + std::to_string(l) + ",\"col\":" + std::to_string(c) +
                        ",\"msg\":" + jsonEscape(msg) + "}");
    };
    auto advance = [&](char ch) {
        if (ch == '\n') { ++line; col = 1; }
        else if (((unsigned char)ch & 0xC0) != 0x80) ++col; // UTF-8 续字节不计列
    };

    int i = 0;
    while (i < n) {
        char ch = src[i];
        // 行注释 //
        if (ch == '/' && i + 1 < n && src[i + 1] == '/') {
            while (i < n && src[i] != '\n') { advance(src[i]); ++i; }
            continue;
        }
        // 块注释 /* */
        if (ch == '/' && i + 1 < n && src[i + 1] == '*') {
            advance('/'); advance('*'); i += 2;
            while (i < n && !(src[i] == '*' && i + 1 < n && src[i + 1] == '/')) { advance(src[i]); ++i; }
            if (i < n) { advance('*'); advance('/'); i += 2; }
            continue;
        }
        // 字符串 / 字符 / 模板串
        if (ch == '"' || ch == '\'' || ch == '`') {
            char q = ch;
            advance(ch); ++i;
            while (i < n) {
                if (src[i] == '\\' && i + 1 < n) { advance(src[i]); advance(src[i + 1]); i += 2; continue; }
                if (src[i] == q) { advance(src[i]); ++i; break; }
                if (src[i] == '\n' && q != '`') break; // 未闭合字符串按行结束
                advance(src[i]); ++i;
            }
            continue;
        }
        if (ch == '(' || ch == '[' || ch == '{') {
            if (st.size() < 200) st.push_back({ch, line, col});
            advance(ch); ++i;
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
            advance(ch); ++i;
            continue;
        }
        advance(ch); ++i;
    }
    for (const auto& o : st) {
        char close = o.c == '(' ? ')' : (o.c == '[' ? ']' : '}');
        push(o.line, o.col, std::string("'") + o.c + "' 缺少配对的 '" + close + "'");
    }

    std::string out = "[";
    for (size_t k = 0; k < items.size(); ++k) {
        if (k) out += ",";
        out += items[k];
    }
    out += "]";
    return out;
}

// ---------------------------------------------------------------- 代码折叠

std::vector<int> foldingRanges(const std::string& src, const std::string& lang) {
    std::vector<std::pair<int, int>> ranges;
    struct Open { char c; int line; };
    std::vector<Open> st;
    const int n = (int)src.size();
    int line = 0;
    int i = 0;
    while (i < n) {
        char ch = src[i];
        // 行注释 //
        if (ch == '/' && i + 1 < n && src[i + 1] == '/') {
            while (i < n && src[i] != '\n') ++i;
            continue;
        }
        // 块注释 /* */
        if (ch == '/' && i + 1 < n && src[i + 1] == '*') {
            i += 2;
            while (i < n && !(src[i] == '*' && i + 1 < n && src[i + 1] == '/')) {
                if (src[i] == '\n') ++line;
                ++i;
            }
            if (i < n) i += 2;
            continue;
        }
        // 字符串
        if (ch == '"' || ch == '\'' || ch == '`') {
            char q = ch;
            ++i;
            while (i < n) {
                if (src[i] == '\\' && i + 1 < n) {
                    if (src[i] == '\n' || src[i + 1] == '\n') ++line;
                    i += 2;
                    continue;
                }
                if (src[i] == q) { ++i; break; }
                if (src[i] == '\n') {
                    ++line;
                    ++i;
                    if (q != '`') break;
                    continue;
                }
                ++i;
            }
            continue;
        }
        if (ch == '{' || ch == '[' || ch == '(') {
            if (st.size() < 600) st.push_back({ch, line});
            ++i;
            continue;
        }
        if (ch == '}' || ch == ']' || ch == ')') {
            char want = ch == '}' ? '{' : (ch == ']' ? '[' : '(');
            if (!st.empty() && st.back().c == want) {
                int startLine = st.back().line;
                st.pop_back();
                if (line > startLine) ranges.push_back({startLine, line});
            }
            ++i;
            continue;
        }
        if (ch == '\n') ++line;
        ++i;
    }

    // 按行处理：缩进块 / Markdown 标题
    std::string L = lowerAscii(lang);
    bool indentLang = (L == "python" || L == "shell" || L == "properties");
    bool md = (L == "markdown");
    if (indentLang || md) {
        std::vector<std::string> lines;
        size_t pos = 0;
        while (pos <= src.size()) {
            size_t nl = src.find('\n', pos);
            if (nl == std::string::npos) {
                lines.push_back(src.substr(pos));
                break;
            }
            lines.push_back(src.substr(pos, nl - pos));
            pos = nl + 1;
            if (pos == src.size()) { lines.push_back(""); break; }
        }
        auto indentOf = [](const std::string& l) {
            int k = 0;
            for (char c : l) {
                if (c == ' ') ++k;
                else if (c == '\t') k += 4;
                else break;
            }
            return k;
        };
        auto trimmed = [](const std::string& l) {
            size_t a = 0, b = l.size();
            while (a < b && (l[a] == ' ' || l[a] == '\t' || l[a] == '\r')) ++a;
            while (b > a && (l[b - 1] == ' ' || l[b - 1] == '\t' || l[b - 1] == '\r')) --b;
            return l.substr(a, b - a);
        };
        const int m = (int)lines.size();
        if (md) {
            std::vector<std::pair<int, int>> heads; // line, level
            for (int k = 0; k < m; ++k) {
                std::string t = trimmed(lines[k]);
                int lv = 0;
                while (lv < (int)t.size() && t[lv] == '#') ++lv;
                if (lv >= 1 && lv <= 6 && lv < (int)t.size() && t[lv] == ' ') heads.push_back({k, lv});
            }
            for (size_t a = 0; a < heads.size(); ++a) {
                int end = -1;
                for (size_t b = a + 1; b < heads.size(); ++b) {
                    if (heads[b].second <= heads[a].second) { end = heads[b].first - 1; break; }
                }
                if (end < 0) end = m - 1;
                while (end > heads[a].first && trimmed(lines[end]).empty()) --end;
                if (end > heads[a].first) ranges.push_back({heads[a].first, end});
            }
        } else {
            for (int k = 0; k < m; ++k) {
                std::string t = trimmed(lines[k]);
                if (t.empty()) continue;
                if (L == "python" && t[0] == '#') continue;
                if (L == "python" && t.back() != ':') continue;
                int base = indentOf(lines[k]);
                int last = k;
                for (int b = k + 1; b < m; ++b) {
                    if (trimmed(lines[b]).empty()) continue;
                    if (indentOf(lines[b]) <= base) break;
                    last = b;
                }
                if (last > k) ranges.push_back({k, last});
            }
        }
    }

    std::sort(ranges.begin(), ranges.end(), [](const std::pair<int, int>& a, const std::pair<int, int>& b) {
        if (a.first != b.first) return a.first < b.first;
        return a.second < b.second;
    });
    ranges.erase(std::unique(ranges.begin(), ranges.end()), ranges.end());
    if (ranges.size() > 1500) ranges.resize(1500);
    std::vector<int> out;
    out.reserve(ranges.size() * 2);
    for (const auto& r : ranges) {
        out.push_back(r.first);
        out.push_back(r.second);
    }
    return out;
}

// ---------------------------------------------------------------- 文件树

static bool skipName(const std::string& n) {
    static const std::set<std::string> skip = {
        ".git", ".svn", ".hg", "node_modules", "__pycache__", ".gradle", ".idea",
        "build", "dist", ".dart_tool", ".cache", "target", ".vs", ".vscode"
    };
    return skip.count(n) > 0;
}

struct TreeEntry {
    std::string name;
    std::string path;
    bool dir;
    long long size;
};

static void scanRec(const std::string& root, const std::string& rel, int depth, int maxDepth,
                    std::vector<TreeEntry>& out) {
    if (depth > maxDepth || out.size() >= 3000) return;
    std::string dirPath = rel.empty() ? root : root + "/" + rel;
    DIR* d = opendir(dirPath.c_str());
    if (!d) return;
    std::vector<TreeEntry> local;
    struct dirent* ent;
    while ((ent = readdir(d)) != nullptr) {
        std::string name = ent->d_name;
        if (name == "." || name == "..") continue;
        if (name[0] == '.' && name.size() > 1) continue; // 隐藏文件
        if (skipName(name)) continue;
        std::string p = dirPath + "/" + name;
        struct stat st;
        if (lstat(p.c_str(), &st) != 0) continue;
        bool isDir = S_ISDIR(st.st_mode);
        if (S_ISLNK(st.st_mode)) continue;
        TreeEntry te;
        te.name = name;
        te.path = rel.empty() ? name : rel + "/" + name;
        te.dir = isDir;
        te.size = isDir ? 0 : (long long)st.st_size;
        local.push_back(te);
    }
    closedir(d);
    std::sort(local.begin(), local.end(), [](const TreeEntry& a, const TreeEntry& b) {
        if (a.dir != b.dir) return a.dir > b.dir;
        return lowerAscii(a.name) < lowerAscii(b.name);
    });
    for (const auto& te : local) {
        out.push_back(te);
        if (te.dir) scanRec(root, te.path, depth + 1, maxDepth, out);
        if (out.size() >= 3000) break;
    }
}

std::string scanTreeJson(const std::string& root, int maxDepth) {
    std::vector<TreeEntry> entries;
    scanRec(root, "", 0, maxDepth, entries);
    std::string out = "[";
    for (size_t i = 0; i < entries.size(); ++i) {
        if (i) out += ",";
        out += "{\"name\":" + jsonEscape(entries[i].name) +
               ",\"path\":" + jsonEscape(entries[i].path) +
               ",\"dir\":" + (entries[i].dir ? "true" : "false") +
               ",\"size\":" + std::to_string(entries[i].size) + "}";
    }
    out += "]";
    return out;
}

// ---------------------------------------------------------------- 文件读写

std::string readFile(const std::string& path, bool* ok) {
    if (ok) *ok = false;
    FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) return "";
    std::string data;
    char buf[65536];
    size_t r;
    while ((r = std::fread(buf, 1, sizeof(buf), f)) > 0) data.append(buf, r);
    bool good = !std::ferror(f);
    std::fclose(f);
    if (ok) *ok = good;
    return data;
}

bool writeFile(const std::string& path, const std::string& content) {
    std::string tmp = path + ".vscm-tmp";
    FILE* f = std::fopen(tmp.c_str(), "wb");
    if (!f) return false;
    size_t w = content.empty() ? 0 : std::fwrite(content.data(), 1, content.size(), f);
    bool ok = (w == content.size()) && std::fflush(f) == 0;
    if (fclose(f) != 0) ok = false;
    if (!ok) { std::remove(tmp.c_str()); return false; }
    if (std::rename(tmp.c_str(), path.c_str()) != 0) {
        std::remove(tmp.c_str());
        return false;
    }
    return true;
}

} // namespace core
