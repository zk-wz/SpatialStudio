# 性能基线套件约定

## 责任

提供可移植到 Arch Linux/Arch Linux ARM 的固定工作负载、安装入口、分组运行入口、
原始结果和 CSV/Markdown 汇总。APK 只负责把 `assets/benchmark-kit` 原样部署到 guest home。

## 不得承担

- 不把 QEMU/PRoot 模拟器成绩与真机成绩比较。
- 不静默回退 GPU 后端或 I/O 模式；回退和跳过必须写入结果。
- 不使用 `pacman -Sy <package>`，安装依赖只能完整 `pacman -Syu`。

## 测试

Shell 静态检查、`run.sh list`、模拟 rootfs 的 smoke profile；GPU 数值只在真实 Wayland/
Turnip/Zink 环境采集。本地同 APK rootfs/guest-base 的入口统一为
`scripts/benchmark-emulator-linux.sh`；新增目标必须先跑容器单目标与 smoke，再把完全相同的
`run.sh target <category>/<target>` 命令交给真机。
