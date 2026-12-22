# 示例：Ruby（使用内置 ruby：ruby hello.rb）
class Greeter
  attr_reader :name

  def initialize(name)
    @name = name
  end

  def greet
    "Hello, #{@name}! Ruby #{RUBY_VERSION} 正在内置工具链中运行。"
  end
end

puts Greeter.new("VS Code Mobile").greet
puts (1..10).map { |n| n * n }.inject(:+)
