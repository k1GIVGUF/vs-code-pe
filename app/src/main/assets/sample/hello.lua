-- 示例：Lua 5.4（使用内置 lua54：lua54 hello.lua）
local function square_sum(n)
  local s = 0
  for i = 1, n do
    s = s + i * i
  end
  return s
end

local t = { name = "VS Code Mobile", version = _VERSION }
print(string.format("Hello, %s! %s 正在内置工具链中运行。", t.name, t.version))
print("平方和 = " .. square_sum(10))
