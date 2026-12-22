// 多语言运行时：Python（PocketPy）、JavaScript（QuickJS）、
// C/C++/Java（内置轻量解释器）。返回统一 JSON，供 Java 侧显示输出与诊断。
#include "runtime.hpp"
#include "core.hpp"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

extern "C" {
#include "pocketpy.h"
#include "quickjs.h"
}

namespace core {
namespace {

// ---------------------------------------------------------------- PocketPy

std::mutex g_pyMutex;
bool g_pyReady = false;
std::string* g_pyOut = nullptr;

void pyPrintCb(const char* s) {
    if (g_pyOut && s) g_pyOut->append(s);
}
void pyFlushCb() {}

std::string pyErrorText() {
    char* e = py_formatexc();
    std::string msg = e ? e : "Python 执行失败";
    if (e) py_free(e);
    py_clearexc(nullptr);
    return msg;
}

RunOutput runPython(const std::string& src, const std::string& stdinText) {
    RunOutput r;
    r.engine = "PocketPy (Python 3 子集)";
    std::lock_guard<std::mutex> lock(g_pyMutex);
    if (!g_pyReady) {
        py_initialize();
        g_pyReady = true;
    }
    try {
        py_resetvm();
    } catch (...) {
    }
    py_callbacks()->print = pyPrintCb;
    py_callbacks()->flush = pyFlushCb;
    std::string out;
    g_pyOut = &out;
    std::string code = src;
    // 注入 stdin 文本为全局变量（插件可用）
    if (!stdinText.empty()) {
        code = "STDIN_TEXT = " + jsonEscape(stdinText) + "\n" + code;
    }
    bool ok = py_exec(code.c_str(), "main.py", EXEC_MODE, nullptr);
    g_pyOut = nullptr;
    r.output = out;
    if (!ok) {
        std::string err = pyErrorText();
        int line = 1, col = 1;
        size_t p = err.find("line ");
        if (p != std::string::npos) {
            line = atoi(err.c_str() + p + 5);
            if (!stdinText.empty() && line > 1) line--;
        }
        // 取最后一行作为简洁错误信息
        std::string last = err;
        size_t nl = last.rfind('\n');
        while (nl != std::string::npos && nl + 1 < last.size() && last[nl + 1] == '\n') nl = last.rfind('\n', nl - 1);
        size_t lastLineStart = err.rfind('\n');
        if (lastLineStart != std::string::npos && lastLineStart + 1 < err.size()) {
            last = err.substr(lastLineStart + 1);
        }
        if (last.empty()) last = err;
        r.ok = false;
        r.errors.push_back({line, col, last, "error", "python"});
    }
    return r;
}

// ---------------------------------------------------------------- QuickJS

struct JsCtx {
    std::string* out = nullptr;
    std::chrono::steady_clock::time_point deadline;
};

JSValue jsPrintFn(JSContext* ctx, JSValueConst, int argc, JSValueConst* argv) {
    JsCtx* jc = (JsCtx*)JS_GetContextOpaque(ctx);
    std::string line;
    for (int i = 0; i < argc; i++) {
        const char* s = JS_ToCString(ctx, argv[i]);
        if (s) {
            if (i) line += " ";
            line += s;
            JS_FreeCString(ctx, s);
        }
    }
    if (jc && jc->out) jc->out->append(line);
    if (jc && jc->out) jc->out->push_back('\n');
    return JS_UNDEFINED;
}

int jsInterrupt(JSContext* ctx, void* opaque) {
    (void)ctx;
    JsCtx* jc = (JsCtx*)opaque;
    if (!jc) return 0;
    if (std::chrono::steady_clock::now() > jc->deadline) return 1;
    return 0;
}

RunOutput runJs(const std::string& src, const std::string& stdinText) {
    RunOutput r;
    r.engine = "QuickJS (JavaScript ES2023)";
    JsCtx jc;
    std::string out;
    jc.out = &out;
    jc.deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(3000);
    JSRuntime* rt = JS_NewRuntime();
    if (!rt) {
        r.ok = false;
        r.errors.push_back({1, 1, "无法创建 JS 运行时", "error", "js"});
        return r;
    }
    JS_SetMemoryLimit(rt, 64 * 1024 * 1024);
    JS_SetMaxStackSize(rt, 2 * 1024 * 1024);
    JS_SetInterruptHandler(rt, jsInterrupt, &jc);
    JSContext* ctx = JS_NewContext(rt);
    JS_SetContextOpaque(ctx, &jc);
    JSValue global = JS_GetGlobalObject(ctx);
    JS_SetPropertyStr(ctx, global, "print", JS_NewCFunction(ctx, jsPrintFn, "print", 1));
    JS_FreeValue(ctx, global);
    std::string prelude =
        "var console = { log: function(){ print.apply(null, arguments); },"
        " info: function(){ print.apply(null, arguments); },"
        " warn: function(){ print.apply(null, arguments); },"
        " error: function(){ print.apply(null, arguments); } };"
        "var document = { querySelector: function(){ return null; },"
        " querySelectorAll: function(){ return []; }, addEventListener: function(){} };"
        "var window = this;"
        "function setTimeout(fn, ms) { return 0; }"
        "function clearTimeout(id) {}"
        "function alert(s) { print(s); }";
    if (!stdinText.empty()) {
        prelude += "var STDIN_TEXT = " + jsonEscape(stdinText) + ";";
    }
    JSValue pv = JS_Eval(ctx, prelude.c_str(), prelude.size(), "<prelude>", JS_EVAL_TYPE_GLOBAL);
    JS_FreeValue(ctx, pv);
    JSValue v = JS_Eval(ctx, src.c_str(), src.size(), "main.js", JS_EVAL_TYPE_GLOBAL);
    if (JS_IsException(v)) {
        JSValue exc = JS_GetException(ctx);
        std::string msg = "JS 错误";
        int line = 1, col = 1;
        JSValue stack = JS_GetPropertyStr(ctx, exc, "stack");
        if (!JS_IsUndefined(stack) && !JS_IsNull(stack)) {
            const char* ss = JS_ToCString(ctx, stack);
            if (ss) {
                std::string st = ss;
                JS_FreeCString(ctx, ss);
                size_t p = st.find("main.js:");
                if (p != std::string::npos) {
                    line = atoi(st.c_str() + p + 8);
                    size_t q = st.find(':', p + 8);
                    if (q != std::string::npos) col = atoi(st.c_str() + q + 1);
                }
                size_t nl = st.find('\n');
                msg = nl == std::string::npos ? st : st.substr(0, nl);
            }
        }
        JS_FreeValue(ctx, stack);
        if (msg.empty() || msg == "JS 错误") {
            const char* es = JS_ToCString(ctx, exc);
            if (es) { msg = es; JS_FreeCString(ctx, es); }
        }
        JS_FreeValue(ctx, exc);
        r.ok = false;
        if (msg.find("interrupted") != std::string::npos || msg.find("Interrupted") != std::string::npos) {
            msg = "执行超时（可能存在死循环）";
        }
        r.errors.push_back({line, col, msg, "error", "javascript"});
    } else {
        r.ok = true;
    }
    JS_FreeValue(ctx, v);
    JS_FreeContext(ctx);
    JS_FreeRuntime(rt);
    r.output = out;
    return r;
}

std::string errorsJson(const std::vector<RunError>& errors) {
    std::string out = "[";
    for (size_t i = 0; i < errors.size(); i++) {
        if (i) out += ",";
        const auto& e = errors[i];
        out += "{\"line\":" + std::to_string(e.line) + ",\"col\":" + std::to_string(e.col) +
               ",\"msg\":" + jsonEscape(e.msg) + ",\"severity\":" + jsonEscape(e.severity) +
               ",\"rule\":" + jsonEscape(e.rule) + "}";
    }
    out += "]";
    return out;
}

} // namespace

std::string runSourceJson(const std::string& src, const std::string& lang,
                          const std::string& stdinText) {
    auto t0 = std::chrono::steady_clock::now();
    RunOutput r;
    try {
        if (lang == "python") {
            r = runPython(src, stdinText);
        } else if (lang == "javascript") {
            r = runJs(src, stdinText);
        } else if (lang == "java" || lang == "cpp" || lang == "c") {
            r = runMini(src, lang, stdinText);
        } else if (lang == "shell") {
            r.ok = false;
            r.engine = "系统 Shell";
            r.errors.push_back({1, 1, "Shell 脚本请使用集成终端运行", "error", "shell"});
        } else {
            r.ok = false;
            r.engine = "未内置";
            r.errors.push_back({1, 1, "该语言未内置运行时，可尝试下载语言包或使用终端", "error", "runtime"});
        }
    } catch (const std::exception& e) {
        r.ok = false;
        r.errors.push_back({1, 1, std::string("运行时异常：") + e.what(), "error", "runtime"});
    } catch (...) {
        r.ok = false;
        r.errors.push_back({1, 1, "未知运行时异常", "error", "runtime"});
    }
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
    std::string out = "{";
    out += "\"ok\":" + std::string(r.ok ? "true" : "false");
    out += ",\"engine\":" + jsonEscape(r.engine);
    out += ",\"ms\":" + std::to_string((long long)ms);
    out += ",\"output\":" + jsonEscape(r.output);
    out += ",\"errors\":" + errorsJson(r.errors);
    out += "}";
    return out;
}

} // namespace core
