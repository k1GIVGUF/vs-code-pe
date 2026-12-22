// 示例：Kotlin（使用内置 kotlinc + OpenJDK：kotlinc Hello.kt -include-runtime -d Hello.jar && java -jar Hello.jar）
fun main() {
    val nums = (1..10).toList()
    val sum = nums.sumOf { it * it }
    println("Hello, VS Code Mobile! Kotlin 正在内置工具链中运行。")
    println("平方和 = $sum")
}
