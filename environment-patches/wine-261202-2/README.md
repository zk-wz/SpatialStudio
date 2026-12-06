# Wine 261202-2

QEMU x86-64 linux-user 根据当前翻译块的CS位宽、SS位宽和段寻址标志选择译码。WoW64在DPL3的32位兼容模式中可使用原有译码路径，原断言仍校验译码与实际CPU标志相符。

沿用[上一配方](../wine-261202-1/README.md)的构建输入、完整运行时与输入回执，在本配方执行以下命令。

```bash
python3 environment-patches/wine-261202-2/build-qemu.py --jobs 12
bash environment-patches/wine-261202-2/build.sh
```

此版本保留已发布制品及构建来源，作为[261204](../wine-261204/README.md)的构建基底；APK按[当前Wine选择清单](../../versions/wine-patches.json)使用所选完整补丁。真机证据见[同步异常修复 Plan](../../docs/progress/WINE-X86-SIGNAL-PLAN.md)。
