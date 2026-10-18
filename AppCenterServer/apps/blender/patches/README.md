# ARM64 交叉编译工具

`cross-build-tools.patch`适用于Blender5.2.2官方源码，仅修改构建系统：交叉编译时使用宿主`wayland-scanner`，并为DNA、RNA、数据、着色器及翻译代码生成器显式传递`CMAKE_CROSSCOMPILING_EMULATOR`。上游命令直接执行目标ELF，交叉编译宿主无法运行ARM64程序；这是构建工具的执行域问题，PRoot与应用运行层不承担修复。

来源为[固定版本源码](https://github.com/blender/blender/tree/v5.2.2)，补丁与源码归GPL-2.0-or-later。版本锁保存源码、补丁和检查器SHA-256，`locks/patch-checks.json`固定修改前后文件摘要；`check-source.py`拒绝漂移，构建入口先检查再应用。上游全部生成命令支持交叉运行后可以移除此补丁。
