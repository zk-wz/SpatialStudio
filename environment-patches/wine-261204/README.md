# Wine 261204

完整运行时覆盖首次安装和历史版本直接升级。安装与后置检查统一按补丁配方核对支持的来源、目标版本和步骤。QEMU、Wine和DXVK沿用[261202-2](../wine-261202-2/README.md)，更新Vulkan ICD位置并随包提供当前受管启动器。

从项目根目录运行构建命令，复用261202-2配方已经制作的运行时及其来源记录。

```bash
bash environment-patches/wine-261204/build.sh
```

APK的[默认Wine清单](../../versions/wine-patches.json)使用此版本[正式制品](artifact.json)的固定直链和摘要。
