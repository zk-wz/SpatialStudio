# rootfs-extract

## 责任
流式解压原始rootfs tar.gz、组件tar.zst及最终补丁tar（借用的 fd/reader，不持所有权），产出 ExtractStats。

## 安全语义（不可回退）
- 入口路径与 hardlink 目标：绝对路径 / `..` 组件 → 硬错误 `ExtractError::UnsafePath` / `UnsafeLink`。
- 任何条目不得落在 symlink 祖先之下（逐组件 `symlink_metadata` 检查，缺失中间目录才建真目录）。
- symlink 目标是数据：允许绝对/`..`（rootfs 合法内容），提取期不解析；guest 内运行时才解析。
- Regular末组件遇普通文件或symlink先删再建，不截断旧inode、不跟随链接；支持0555文件的overlay升级且不改旧hardlink别名，按新归档恢复权限。Directory末组件遇symlink仍拒绝。
- hardlink 目标全组件必须已是真实非 symlink 路径且末组件为 regular file；同设备 hard_link 失败才降级 copy，副本必须恢复 tar mode 并剥除 setuid/setgid；copy 失败记入 problems。
- 调用方约定：problems 非空 = 安装失败（RootfsManager.verify 判 fatal）。

## 约定
- 不持有输入 fd；取消标志每 chunk 检查；setuid/setgid 剥除；fifo/device 跳过计数。
- 测试：tests/extract.rs 用 tar::Builder 与手搓 GNU 头构造恶意包；恶意 tar 必须走硬错误路径。
