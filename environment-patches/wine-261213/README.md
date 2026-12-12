# Wine 261213

[完整补丁](artifact.json)覆盖未安装基线到 261204，空间预算 2 GiB。复用 [261204](../wine-261204/README.md) 的 QEMU、GPU、DXVK、音频、Windows PE、x86 运行库和安装后检查。以 [Wine 11.21](https://github.com/wine-mirror/wine/tree/wine-11.21) 为源，按 [LGPL-2.1-or-later 补丁](../../upstream/patches/wine/0001-virtual-z-root.patch) 重编 x86_64 Unix 侧 ntdll.so 和 mountmgr.so，供 32 位和 64 位应用共用。补丁、构建脚本及来源随成品提供。

默认 dosdevices/z: 为 23 字节普通文件，NTDLL 负责路径双向转换，MountMgr 负责盘符查询和设置。QEMU 的 -L 会把直接访问 / 的目录枚举重定向到 x86 库目录。正向查找经 Guest 固有的 /opt/.. 取根，返回 Unix 路径时消去该前缀。用户从 Wine 中删除或改配 Z 盘沿用盘符管理器，重新设置为 / 时写普通文件。

安装步骤按 Guest UID 1000 的账户主目录定位受管命名前缀和历史默认前缀。仅原位替换目标恰好为 / 的 z: 符号链接，不跟随重定向前缀。保留 C 盘、用户设置、注册表、存档、其它映射和旧版本目录。旧 Wine 不识别新表示，能力版本由原补丁事务前进，不能手改版本行降级。

在项目根目录依次执行以下命令。第一步使用现有工具链和项目 Arch 构建域 D-Bus 头文件，仅重编两个 Unix 模块。第二步复用 261204 的制作目录，更新 ICD 及运行库记录，生成完整归档。

```bash
bash environment-patches/wine-261213/build-unix.sh
bash environment-patches/wine-261213/build.sh
```
