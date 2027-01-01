# 离线版工具链归档占位目录

构建 `offline` flavor 前，请把约 1.0 GB 的 `toolchain.tar.gz` 以 `toolchain.pak` 文件名放到本目录（可使用软链接或硬链接）：

```bash
ln /path/to/toolchain.tar.gz app/src/offline/assets/toolchain.pak
./gradlew assembleOfflineRelease -PtargetAbi=arm64-v8a
```

`toolchain.pak` 体积过大，不提交到源码仓库；源码 Release 与源码 zip 均不包含该文件。
