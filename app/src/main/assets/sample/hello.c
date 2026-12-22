// hello.c — C 示例（内置 C 解释器可直接运行）
#include <stdio.h>

int square(int x) {
    return x * x;
}

int main() {
    int sum = 0;
    for (int i = 1; i <= 5; i++) {
        sum += square(i);
    }
    printf("Hello, VSCode Mobile (C)!\n");
    printf("1^2 + ... + 5^2 = %d\n", sum);
    int* p = malloc(sizeof(int));
    if (p == NULL) {
        printf("out of memory\n");
        return 1;
    }
    *p = 99;
    printf("*p = %d\n", *p);
    free(p);
    return 0;
}
