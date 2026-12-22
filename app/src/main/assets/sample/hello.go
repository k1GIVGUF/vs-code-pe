package main

import (
	"fmt"
	"runtime"
	"sync"
)

// 示例：Go 并发求和（使用内置 Go 工具链：go run hello.go）
func main() {
	nums := []int{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}
	var wg sync.WaitGroup
	var mu sync.Mutex
	sum := 0
	for _, n := range nums {
		wg.Add(1)
		go func(v int) {
			defer wg.Done()
			mu.Lock()
			sum += v * v
			mu.Unlock()
		}(n)
	}
	wg.Wait()
	fmt.Printf("Go %s on %s/%s: 平方和 = %d\n", runtime.Version(), runtime.GOOS, runtime.GOARCH, sum)
}
