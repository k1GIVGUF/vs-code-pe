// demo.js — JavaScript 示例（内置 QuickJS 运行时）
function sum(arr) {
  let total = 0;
  for (const x of arr) total += x;
  return total;
}

const nums = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10];
console.log("Hello, VSCode Mobile (JavaScript)!");
console.log("sum(1..10) =", sum(nums));
const squares = nums.filter(n => n % 2 === 0).map(n => n * n);
console.log("偶数的平方:", squares.join(", "));
const info = { runtime: "QuickJS", offline: true, lang: "JavaScript" };
console.log(JSON.stringify(info));
