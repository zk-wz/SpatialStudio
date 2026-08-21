# rootfs-transcode crate 约定

## 责任
host 侧构建工具（bin）：官方 Arch Linux ARM gzip 包 → zstd-19 流式转码，产出安装
manifest（rootfsVersion/entryCount/totalBytes/requiredElfs/requiredSymlinks/sha256）。

## 约定
- 只消费官方 `os.archlinuxarm.org` 源 tar.gz；不下载内容，输入路径由脚本传入。
- 转码与 manifest 度量必须与 `rootfs-extract` 的 wrote_bytes 口径一致（hardlink 0 字节）。
- 产物（tar.zst + manifest）由 `scripts/fetch-rootfs-linux.sh` 落到
  `SpatialStudio/app/rootfs-asset/rootfs/`（gitignored 生成物）。

## 测试
`tests/roundtrip.rs`：转码回环 + manifest 条目数/字节数断言。
