// memory_demo.cpp — 演示 C++ 内存诊断：泄漏 / 空指针会以红色波浪线标出
#include <iostream>

int main() {
    int* leak = new int(7);        // 红色：new 后未 delete（内存泄漏）
    std::cout << *leak << std::endl;

    int* p = nullptr;
    *p = 1;                        // 红色：空指针解引用

    int* q = new int;
    delete q;
    delete q;                      // 红色：重复释放（double free）
    return 0;
}
