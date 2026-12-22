// JNI 桥：Java <-> C++ 核心引擎。
// C++ 引擎按 UTF-8 字节处理文本，而 Java 字符串是 UTF-16 码元。
// 所有"位置/长度"在这里做 字节偏移 <-> UTF-16 偏移 的换算，保证中文、emoji 都正确。
#include <jni.h>
#include "core.hpp"
#include "runtime.hpp"

#include <algorithm>
#include <cstdint>
#include <string>
#include <vector>

namespace {

std::string jstr2utf8(JNIEnv* env, jstring js) {
    if (!js) return "";
    jsize n = env->GetStringLength(js);
    const jchar* c = env->GetStringChars(js, nullptr);
    if (!c) return "";
    std::string out;
    out.reserve((size_t)n * 3 / 2 + 8);
    for (jsize i = 0; i < n; ++i) {
        uint32_t cp = c[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < n) {
            uint32_t lo = c[i + 1];
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                ++i;
            }
        }
        if (cp < 0x80) {
            out.push_back((char)cp);
        } else if (cp < 0x800) {
            out.push_back((char)(0xC0 | (cp >> 6)));
            out.push_back((char)(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back((char)(0xE0 | (cp >> 12)));
            out.push_back((char)(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back((char)(0x80 | (cp & 0x3F)));
        } else {
            out.push_back((char)(0xF0 | (cp >> 18)));
            out.push_back((char)(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back((char)(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back((char)(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(js, c);
    return out;
}

jstring utf82jstr(JNIEnv* env, const std::string& s) {
    std::vector<jchar> out;
    out.reserve(s.size());
    size_t i = 0, n = s.size();
    while (i < n) {
        uint32_t cp = 0;
        unsigned char c = (unsigned char)s[i];
        if (c < 0x80) { cp = c; ++i; }
        else if ((c & 0xE0) == 0xC0 && i + 1 < n) {
            cp = ((c & 0x1F) << 6) | ((unsigned char)s[i + 1] & 0x3F);
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < n) {
            cp = ((c & 0x0F) << 12) | (((unsigned char)s[i + 1] & 0x3F) << 6) |
                 ((unsigned char)s[i + 2] & 0x3F);
            i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < n) {
            cp = ((c & 0x07) << 18) | (((unsigned char)s[i + 1] & 0x3F) << 12) |
                 (((unsigned char)s[i + 2] & 0x3F) << 6) | ((unsigned char)s[i + 3] & 0x3F);
            i += 4;
        } else {
            cp = 0xFFFD;
            ++i;
        }
        if (cp <= 0xFFFF) {
            out.push_back((jchar)cp);
        } else {
            cp -= 0x10000;
            out.push_back((jchar)(0xD800 + (cp >> 10)));
            out.push_back((jchar)(0xDC00 + (cp & 0x3FF)));
        }
    }
    return env->NewString(out.data(), (jsize)out.size());
}

inline int utf8SeqLen(unsigned char c) {
    if ((c & 0x80) == 0) return 1;
    if ((c & 0xE0) == 0xC0) return 2;
    if ((c & 0xF0) == 0xE0) return 3;
    if ((c & 0xF8) == 0xF0) return 4;
    return 1;
}

/** 字节偏移 -> UTF-16 偏移 映射表（size = bytes + 1） */
std::vector<int> byteToUtf16Map(const std::string& s) {
    std::vector<int> map(s.size() + 1, 0);
    size_t b = 0;
    int u = 0;
    while (b < s.size()) {
        unsigned char c = (unsigned char)s[b];
        int len = utf8SeqLen(c);
        if (b + len > s.size()) len = 1;
        int units = (len == 4) ? 2 : 1;
        for (int k = 0; k < len; ++k) map[b + k] = u;
        b += len;
        u += units;
    }
    map[s.size()] = u;
    return map;
}

/** UTF-16 偏移 -> UTF-8 字节偏移 */
int utf16ToByte(const std::string& s, int pos16) {
    if (pos16 <= 0) return 0;
    size_t b = 0;
    int u = 0;
    while (b < s.size() && u < pos16) {
        unsigned char c = (unsigned char)s[b];
        int len = utf8SeqLen(c);
        if (b + len > s.size()) len = 1;
        b += len;
        u += (len == 4) ? 2 : 1;
    }
    return (int)b;
}

jintArray intVec2jint(JNIEnv* env, const std::vector<int>& v) {
    jintArray arr = env->NewIntArray((jsize)v.size());
    if (!arr) return nullptr;
    if (!v.empty()) env->SetIntArrayRegion(arr, 0, (jsize)v.size(), (const jint*)v.data());
    return arr;
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeVersion(JNIEnv* env, jclass) {
    return utf82jstr(env, "VSCode Mobile Engine 1.0 · C++17 · arm64-v8a");
}

JNIEXPORT jintArray JNICALL
Java_com_vscodemobile_core_NativeCore_nativeHighlight(JNIEnv* env, jclass, jstring src, jstring lang) {
    std::string s = jstr2utf8(env, src);
    std::string l = jstr2utf8(env, lang);
    auto toks = core::highlight(s, l);
    auto map = byteToUtf16Map(s);
    std::vector<int> flat;
    flat.reserve(toks.size() * 3);
    for (const auto& t : toks) {
        int st = map[(size_t)t.start];
        int en = map[(size_t)std::min((size_t)(t.start + t.len), s.size())];
        if (en <= st) continue;
        flat.push_back(st);
        flat.push_back(en - st);
        flat.push_back(t.type);
    }
    return intVec2jint(env, flat);
}

JNIEXPORT jintArray JNICALL
Java_com_vscodemobile_core_NativeCore_nativeLineStarts(JNIEnv* env, jclass, jstring src) {
    std::string s = jstr2utf8(env, src);
    auto ls = core::lineStarts(s);
    auto map = byteToUtf16Map(s);
    std::vector<int> out;
    out.reserve(ls.size());
    for (int p : ls) out.push_back(map[(size_t)std::min((size_t)p, s.size())]);
    return intVec2jint(env, out);
}

JNIEXPORT jintArray JNICALL
Java_com_vscodemobile_core_NativeCore_nativeSearch(JNIEnv* env, jclass, jstring src, jstring query,
                                                   jboolean caseSensitive, jboolean wholeWord) {
    std::string s = jstr2utf8(env, src);
    auto pos = core::searchAll(s, jstr2utf8(env, query), caseSensitive, wholeWord);
    auto map = byteToUtf16Map(s);
    std::vector<int> out;
    out.reserve(pos.size());
    for (size_t i = 0; i + 1 < pos.size(); i += 2) {
        int st = map[(size_t)std::min((size_t)pos[i], s.size())];
        int en = map[(size_t)std::min((size_t)(pos[i] + pos[i + 1]), s.size())];
        out.push_back(st);
        out.push_back(en - st);
    }
    return intVec2jint(env, out);
}

JNIEXPORT jint JNICALL
Java_com_vscodemobile_core_NativeCore_nativeMatchBracket(JNIEnv* env, jclass, jstring src, jint pos) {
    std::string s = jstr2utf8(env, src);
    int bpos = utf16ToByte(s, pos);
    int r = core::matchBracket(s, bpos);
    if (r < 0) return -1;
    auto map = byteToUtf16Map(s);
    return map[(size_t)std::min((size_t)r, s.size())];
}

JNIEXPORT jintArray JNICALL
Java_com_vscodemobile_core_NativeCore_nativeWordAt(JNIEnv* env, jclass, jstring src, jint pos) {
    std::string s = jstr2utf8(env, src);
    int bpos = utf16ToByte(s, pos);
    auto w = core::wordAt(s, bpos);
    auto map = byteToUtf16Map(s);
    std::vector<int> out;
    if (w.size() == 2 && w[1] > 0) {
        int st = map[(size_t)std::min((size_t)w[0], s.size())];
        int en = map[(size_t)std::min((size_t)(w[0] + w[1]), s.size())];
        out.push_back(st);
        out.push_back(en - st);
    } else {
        out.push_back(pos);
        out.push_back(0);
    }
    return intVec2jint(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeAutoIndent(JNIEnv* env, jclass, jstring src, jint pos,
                                                       jint tabSize, jboolean insertSpaces) {
    std::string s = jstr2utf8(env, src);
    int bpos = utf16ToByte(s, pos);
    return utf82jstr(env, core::autoIndent(s, bpos, tabSize, insertSpaces));
}

JNIEXPORT jobjectArray JNICALL
Java_com_vscodemobile_core_NativeCore_nativeCompletions(JNIEnv* env, jclass, jstring src, jint pos,
                                                        jstring lang, jint limit) {
    std::string s = jstr2utf8(env, src);
    int bpos = utf16ToByte(s, pos);
    auto v = core::completions(s, bpos, jstr2utf8(env, lang), limit);
    jclass strCls = env->FindClass("java/lang/String");
    jobjectArray arr = env->NewObjectArray((jsize)v.size(), strCls, nullptr);
    for (size_t i = 0; i < v.size(); ++i) {
        env->SetObjectArrayElement(arr, (jsize)i, utf82jstr(env, v[i]));
    }
    return arr;
}

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeOutline(JNIEnv* env, jclass, jstring src, jstring lang) {
    return utf82jstr(env, core::outlineJson(jstr2utf8(env, src), jstr2utf8(env, lang)));
}

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeStats(JNIEnv* env, jclass, jstring src) {
    return utf82jstr(env, core::statsJson(jstr2utf8(env, src)));
}

JNIEXPORT jintArray JNICALL
Java_com_vscodemobile_core_NativeCore_nativeFoldingRanges(JNIEnv* env, jclass, jstring src, jstring lang) {
    std::vector<int> r = core::foldingRanges(jstr2utf8(env, src), jstr2utf8(env, lang));
    jintArray arr = env->NewIntArray((jsize)r.size());
    if (arr) env->SetIntArrayRegion(arr, 0, (jsize)r.size(), reinterpret_cast<const jint*>(r.data()));
    return arr;
}

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeDiagnose(JNIEnv* env, jclass, jstring src) {
    return utf82jstr(env, core::diagnoseJson(jstr2utf8(env, src)));
}

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeScanTree(JNIEnv* env, jclass, jstring root, jint maxDepth) {
    return utf82jstr(env, core::scanTreeJson(jstr2utf8(env, root), maxDepth));
}

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeReadFile(JNIEnv* env, jclass, jstring path) {
    bool ok = false;
    std::string data = core::readFile(jstr2utf8(env, path), &ok);
    if (!ok) return nullptr;
    return utf82jstr(env, data);
}

JNIEXPORT jboolean JNICALL
Java_com_vscodemobile_core_NativeCore_nativeWriteFile(JNIEnv* env, jclass, jstring path, jstring content) {
    return core::writeFile(jstr2utf8(env, path), jstr2utf8(env, content)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeDetectLang(JNIEnv* env, jclass, jstring filename) {
    return utf82jstr(env, core::detectLang(jstr2utf8(env, filename)));
}

} // extern "C"

extern "C" JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeAnalyze(JNIEnv* env, jclass, jstring jsrc, jstring jlang) {
    std::string src = jstr2utf8(env, jsrc);
    std::string lang = jstr2utf8(env, jlang);
    return utf82jstr(env, core::analyzeJson(src, lang));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_vscodemobile_core_NativeCore_nativeRunSource(JNIEnv* env, jclass, jstring jsrc, jstring jlang, jstring jstdin) {
    std::string src = jstr2utf8(env, jsrc);
    std::string lang = jstr2utf8(env, jlang);
    std::string in = jstr2utf8(env, jstdin);
    return utf82jstr(env, core::runSourceJson(src, lang, in));
}
