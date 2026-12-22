// 示例：TypeScript（使用内置 esbuild + Node.js：esbuild demo.ts --outfile=demo.js && node demo.js）
interface Language {
  name: string;
  compiler: string;
}

const langs: Language[] = [
  { name: "C/C++", compiler: "Clang" },
  { name: "Java", compiler: "OpenJDK" },
  { name: "Go", compiler: "go" },
  { name: "Rust", compiler: "rustc" },
  { name: "TypeScript", compiler: "esbuild" },
];

const text = langs.map((l) => `${l.name} -> ${l.compiler}`).join("\n");
console.log("TypeScript 已由 esbuild 编译并在 Node.js 中运行：\n" + text);
