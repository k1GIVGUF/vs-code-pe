#!/usr/bin/env bash
# 下载 Operit 官方原版 APK 到 assets/operit/，用于从源码构建 v4.1.0 合包版。
# 发布版 APK 已内置该文件；从源码构建前需先执行本脚本（约 386 MB）。
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p app/src/main/assets/operit
URL="https://github.com/AAswordman/Operit/releases/download/v1.12.2/app-release.apk"
OUT="app/src/main/assets/operit/Operit-AI-v1.12.2.apk"
EXPECT="a04d283464b72d5734af22bff77a025c2b56b5679a95cbe5d57b8c31b41c0cb0"
if [ -f "$OUT" ] && [ "$(sha256sum "$OUT" | awk '{print $1}')" = "$EXPECT" ]; then
  echo "Operit 官方 APK 已存在且校验通过：$OUT"
  exit 0
fi
curl -L --fail --retry 5 --retry-delay 3 -o "$OUT" "$URL"
echo "$EXPECT  $OUT" | sha256sum -c -
