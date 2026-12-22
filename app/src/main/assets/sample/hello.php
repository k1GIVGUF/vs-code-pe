<?php
// 示例：PHP（使用内置 php：php hello.php）
$name = "VS Code Mobile";
$nums = range(1, 10);
$sum = array_reduce($nums, fn($carry, $n) => $carry + $n * $n, 0);
echo "Hello, {$name}! PHP " . PHP_VERSION . " 正在内置工具链中运行。\n";
echo "平方和 = {$sum}\n";
