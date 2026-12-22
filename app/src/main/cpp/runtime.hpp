#pragma once

#include <string>
#include <vector>

namespace core {

struct RunError {
    int line = 1;
    int col = 1;
    std::string msg;
    std::string severity = "error"; // error / warning
    std::string rule;
};

struct RunOutput {
    bool ok = true;
    std::string output;
    std::vector<RunError> errors;
    std::string engine;
};

// 执行源码（python / javascript / java / cpp / c），返回 JSON：
// { ok, output, engine, errors:[{line,col,msg,severity,rule}], leaks:[...] }
std::string runSourceJson(const std::string& src, const std::string& lang,
                          const std::string& stdinText = "");

// C/C++/Java 轻量解释器（供 runtime.cpp 调用）
RunOutput runMini(const std::string& src, const std::string& lang,
                  const std::string& stdinText);

} // namespace core
