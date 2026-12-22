// VSCode Mobile — 编辑器核心引擎（纯 C++17，不依赖 Android）
// 所有与"编辑器"相关的重活都在这里：词法高亮、行索引、查找、括号匹配、
// 自动缩进、大纲提取、补全候选、文件树扫描、原子写文件。
#pragma once

#include <string>
#include <vector>
#include <cstdint>

namespace core {

// 与 Java 侧 Theme 中的颜色表一一对应（索引即类型）
enum TokenType : int {
    T_DEFAULT = 0,
    T_KEYWORD,     // if / for / return / class ...
    T_CONTROL,     // 控制流 / 预处理指令
    T_TYPE,        // int / String / 自定义类型名
    T_STRING,      // 字符串
    T_COMMENT,     // 注释
    T_NUMBER,      // 数字
    T_FUNCTION,    // 函数名
    T_VAR,         // 变量 / 属性
    T_PREPROC,     // #include 等
    T_OPERATOR,    // 运算符
    T_PUNCT,       // 括号、逗号、分号
    T_ANNOTATION,  // @Override / @decorator
    T_TAG,         // HTML 标签
    T_PROPERTY,    // JSON key / CSS 属性
    T_CONSTANT,    // 全大写常量 / true / null
    T_LINK,        // Markdown 链接 / 代码块
    T_TYPE_COUNT
};

struct Token {
    int start = 0;
    int len = 0;
    int type = T_DEFAULT;
};

struct LangSpec {
    std::string id;
    std::vector<std::string> keywords;
    std::vector<std::string> control;
    std::vector<std::string> types;
    std::vector<std::string> lineComments;
    bool blockComment = false;
    bool htmlComment = false;
    bool tripleQuote = false;
    bool preprocessor = false;
    bool annotations = false;
    bool decorators = false;
    bool jsonMode = false;
    bool htmlMode = false;
    bool markdownMode = false;
    bool cssMode = false;
    bool shellMode = false;
    bool dollarVar = false;
    std::string stringDelims = "\"'";
};

// 语言识别
std::string detectLang(const std::string& filename);
const LangSpec& langSpec(const std::string& lang);

// 词法高亮：返回按 start 升序、互不重叠的 token
std::vector<Token> highlight(const std::string& src, const std::string& lang);

// 行首偏移表：size = 行数 + 1，最后一项 = src.size()
std::vector<int> lineStarts(const std::string& src);

// 查找：返回 [pos, len, pos, len, ...]
std::vector<int> searchAll(const std::string& src, const std::string& query,
                           bool caseSensitive, bool wholeWord);

// 括号匹配：pos 处是 ()[]{} 之一则返回配对位置，否则 -1
int matchBracket(const std::string& src, int pos);

// 光标处单词范围：返回 {start, len}，没有则 len = 0
std::vector<int> wordAt(const std::string& src, int pos);

// 回车后的自动缩进：返回应当插入的文本（包含换行符）
std::string autoIndent(const std::string& src, int pos, int tabSize, bool insertSpaces);

// 补全候选：文档内单词 + 语言关键字，前缀匹配
std::vector<std::string> completions(const std::string& src, int pos,
                                     const std::string& lang, int limit);

// 大纲：JSON 数组 [{name, kind, line}]，line 为 0 基行号
std::string outlineJson(const std::string& src, const std::string& lang);

// 统计：JSON {lines, chars, words, bytes}
std::string statsJson(const std::string& src);

// 括号诊断：JSON 数组 [{line, col, msg}]，line/col 从 1 开始；跳过注释与字符串
std::string diagnoseJson(const std::string& src);

// 语言级静态分析（含括号）：JSON 数组
// [{line, col, msg, severity:"error"|"warning", rule}]
std::string analyzeJson(const std::string& src, const std::string& lang);

// 代码折叠范围：返回 [startLine, endLine, ...]（0 基、升序）。包含括号块、
// Python/Shell/属性文件的缩进块、Markdown 标题层级块。
std::vector<int> foldingRanges(const std::string& src, const std::string& lang);

// 文件树扫描：JSON [{name, path, dir, size}]，已按 目录优先 + 名称排序
std::string scanTreeJson(const std::string& root, int maxDepth = 8);

// 本地文件读写（UTF-8，写为临时文件 + rename 原子替换）
std::string readFile(const std::string& path, bool* ok = nullptr);
bool writeFile(const std::string& path, const std::string& content);

// 把任意字符串转成 JSON 字面量（含引号）
std::string jsonEscape(const std::string& s);

} // namespace core
