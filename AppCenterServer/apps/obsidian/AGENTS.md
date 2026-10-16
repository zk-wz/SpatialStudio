# Obsidian 应用供给

保留官方 ARM64 tar.gz 资源树并固定来源及摘要，由公共厂商包构建器映射到 usr/lib/obsidian，不执行安装脚本。当前设备的 namespace 与 setuid 沙箱不可用，用户已接受本配方的 --no-sandbox；不得把该限制扩散为全局沙箱关闭。当前供给保持 unverified，登录和完整使用待管理员确认。
