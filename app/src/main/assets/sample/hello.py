# hello.py — Python 示例（内置 PocketPy 运行时）
import math


def fib(n):
    a, b = 0, 1
    out = []
    for _ in range(n):
        out.append(a)
        a, b = b, a + b
    return out


def main():
    print("Hello, VSCode Mobile (Python)!")
    print("fib(10) =", fib(10))
    print("sqrt(2) =", round(math.sqrt(2), 6))
    data = {"lang": "Python", "runtime": "PocketPy", "offline": True}
    for k in sorted(data.keys()):
        print("  %s = %s" % (k, data[k]))


main()
