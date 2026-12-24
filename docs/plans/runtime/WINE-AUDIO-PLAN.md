# Wine 再次执行时的音频依赖

[运行时与兼容](README.md)

按[空间音响的单一音频图](../../design/desktop/objects/model.md#空间音响怎样使用)，对照 Wine 11.21 的 [loader_exec](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/unix/loader.c)、[MMDevAPI 驱动加载](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/mmdevapi/main.c)和 [ALSA 设备枚举](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/winealsa.drv/alsa.c)。核对实际 QEMU 启动参数与 ALSA 依赖。用独立前缀做一次同一播放程序前后对照，检查设备枚举、打开与完成播放。修订受管加载脚本后制作完整能力包，保留用户前缀和驱动选择。游戏复验检查 FMOD 启动、实际映射、PipeWire 播放流与宿主输出。

2026-12-13 [261213-1 真机复验](../../evidence/games/wine.md#融合版-wine-重新加载后无声)通过 Windows 播放和融合版非静音输出检查。当前目录和应用最低版本保持，未确认佩戴听感。
