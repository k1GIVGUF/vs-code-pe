#!/data/data/com.termux/files/usr/bin/bash
# VS Code PE 脚本 API 演示（类 Termux:API）
# 运行前：首次编译会提示下载约 1 GB 离线工具链；请在“设置 → 脚本 API”中授予悬浮窗和通知权限。
echo "== VS Code PE 脚本 API 演示 =="
echo "电量：$(vscm-battery)"

vscm-toast "Hello from VS Code PE"
vscm-vibrate 300
vscm-notify "VS Code PE 脚本" "构建完成：exit code = 0"

vscm-clipboard set "hello from vscm-api $(date +%H:%M:%S)"
echo "剪贴板：$(vscm-clipboard get)"

vscm-overlay "脚本运行中（可拖动，点击关闭）" 5000
vscm-open "https://example.com"
echo "完成。长按本文件并选择“创建桌面快捷方式”，即可从桌面直接运行本脚本。"
