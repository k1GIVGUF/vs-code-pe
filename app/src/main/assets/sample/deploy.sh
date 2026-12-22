#!/system/bin/sh
# deploy.sh — Shell 示例脚本（在终端面板里可以直接运行）
set -e

APP_NAME="vscode-mobile"
BUILD_DIR="build"
OUTPUT="${APP_NAME}.apk"

echo "==> 清理旧构建"
rm -rf "$BUILD_DIR"

echo "==> 编译 C++ 核心 (arm64-v8a)"
mkdir -p "$BUILD_DIR"
for src in core.cpp jni.cpp; do
    echo "  [CC] $src"
done

echo "==> 打包 $OUTPUT"
if [ -f "$OUTPUT" ]; then
    echo "  已存在: $OUTPUT"
else
    echo "  未找到 $OUTPUT（示例脚本，仅演示语法高亮）"
fi

echo "完成"
