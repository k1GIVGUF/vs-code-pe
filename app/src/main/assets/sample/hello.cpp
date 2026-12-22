// hello.cpp — C++17 示例（内置 C++ 解释器可直接运行）
#include <iostream>
#include <vector>
#include <string>
using namespace std;

class Greeter {
public:
    string name;
    Greeter(string n) { name = n; }
    void greet() {
        cout << "Hello, " << name << "!" << endl;
    }
};

int main() {
    Greeter g("VSCode Mobile");
    g.greet();

    vector<int> nums = {1, 2, 3, 4, 5};
    int total = 0;
    for (int x : nums) {
        total += x;
    }
    cout << "sum = " << total << endl;

    int* p = new int;
    *p = 42;
    cout << "*p = " << *p << endl;
    delete p;
    return 0;
}
