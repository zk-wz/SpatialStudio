# Wine 261202-1 本地候选

QEMU x86-64 linux-user 初始化 Linux ABI 的 32 位用户代码段 0x23。该描述符使用 DPL3、32 位默认操作数和 4 GiB 平坦地址范围，适用于 WoW64 的兼容模式返回。沿用原 CPU 段权限检查和 Wine 初始化流程。

运行时基底来自 Wine 261202，构建方式见[上一配方](../wine-261202/README.md)。从旧工作区复制 QEMU 构建输入、完整运行时和输入回执，再在本配方执行以下命令。

```bash
python3 environment-patches/wine-261202-1/build-qemu.py --jobs 12
bash environment-patches/wine-261202-1/build.sh
```

真机证据见[同步异常修复 Plan](../../docs/progress/WINE-X86-SIGNAL-PLAN.md)。发布选择按用户授权维护。
