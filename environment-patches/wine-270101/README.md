# Wine 270101：ARM64 Wine 与 FEX

[GitCode 成品](artifact.json)使用 [Proton 11.0-3](https://github.com/ValveSoftware/Proton/tree/proton-11.0-3) 的 [Wine](wine.json)、[FEX](fex.json)、[DXVK 和 VKD3D-Proton](graphics.json) 固定提交及[工具链](toolchain.json)。更换组件时以同一个 Proton 标签为单位，不分别追踪主线。运行库不含 Steam、umu、Linux x86 运行环境、独立显卡驱动、游戏或用户前缀。

## 网卡与字体

从 [261229-1](../wine-261229-1/README.md) 复制独立配方。沿用该版 FEX 和两套图形转换库。修改 [Wine 补丁系列](../../upstream/patches/wine/README.md)，修正接口枚举失败时的持锁异常，并让系统字体链接保留中文与符号回退。配套 APK 使用[共享网络观察库](../../docs/design/platform/GUEST-IDENTITY.md#普通应用网络接口发现)，同时支持邮箱入口、文件关联和前缀升级。旧 APK 不会自动得到这些改动。

[字体制作脚本](fonts.py) 固定 Noto Sans CJK、Noto Serif CJK、Noto Sans Mono CJK、霞鹜文楷轻便版、Liberation 2、DejaVu Sans 和 Noto Sans Math 的来源，安装在版本目录的 wine/share/wine/fonts，保留 licenses/fonts。复用工作台供给的 Noto Sans CJK SC 常规体、Noto Sans Symbols 2 和 Noto Color Emoji。打包时从编译输出生成带 BOM 的 UTF-16LE wine.inf，按缺失的字体族提供替代。已有自定义配置和真实字体优先。

## 制作与本地供给

普通 Debug 和正式版构建从[统一选择清单](../../versions/wine-patches.json)读取 GitCode 下载信息，构建者无需运行下列制作步骤。以下是发布前制作和本地验证用的 Windows PowerShell 与 SBK Docker 命令。先按[构建指南](../../docs/guides/PATCH-AND-APK-BUILD.md)准备锁定的 ARM64 sysroot。以下命令在容器内取源、应用[Wine 补丁](../../upstream/patches/wine/README.md)、交叉编译、检查依赖与模块架构、打包并生成本地下载描述。

```powershell
$py = uv python find 3.12
& $py sbk exec bash environment-patches/wine-270101/build.sh
```

全量制作重新生成本配方的编译目录。在未发布的制作目录中已编译同一组源码而只改了启动器或安装脚本时，在命令末尾加 `--stage package` 即可。`workspace/final` 位于 SBK 的项目卷内，不在 Windows 工作树中。归档带有组件来源和许可，发布前按[分发规则](../../docs/maintenance/DISTRIBUTION.md)核对对应源代码交付。

```powershell
$work = (& $py sbk exec pwd | Select-Object -Last 1)
$cfg = if (Test-Path spatialstudio.local.toml) { 'spatialstudio.local.toml' } else { 'spatialstudio.local.example.toml' }
$base = & $py scripts/lib/project_config.py --config $cfg path appcenter_files.data_dir
$target = New-Item -Force -ItemType Directory (Join-Path $base 'wine-270101')
$tar = 'wine-environment-patch-270101.tar'
docker cp "sbk-builder:${work}/environment-patches/wine-270101/workspace/final/$tar" (Join-Path $target.FullName $tar)
$source = & $py AppCenterServer/scripts/init-local-files.py --wine-source
& $py sbk debug checkModuleBoundaries "-PlocalWine=$source"
```

仅该次 Debug 使用本机 HTTPS 下载地址、公钥证书和本次归档摘要。私钥保留在 Windows 本地，APK 不含运行库。省略 `-PlocalWine` 的 Debug 与正式版本仍按[已发布选择](../../versions/wine-patches.json)生成。设备下载需要另行开启[本地文件服务与端口转发](../../AppCenterServer/docs/local-testing.md)，构建本身不启动服务、不连接设备、不发布。

## GitCode 制作记录

本次将旧版编译输入、源码及编译产物复制到本配方独立的 workspace，调整构建路径，应用 0006 和 0007。运行 wine 阶段重新编译受影响模块，再由 package 阶段取得字体、生成替代配置、检查依赖及打包。45 个 ARM64 入口的导入符号均可解析，无需附加私有 Linux 库。运行库 1342211672 字节，保留 2 GiB 安装预算。

[发布流程](../../docs/guides/GITCODE.md#上传与登记成品)使用标签 `patches-wine-270101`，归档 281180160 字节，payload/sources 包含上游版本、源码补丁和制作脚本。旧版[游戏验证](../../docs/evidence/games/wine.md#融合版首帧)只对应当时构建。270101 的启动、联网和界面文字仍需真机复验。

## 安装和升级

可从未安装基线 `260815`、已发布的 `261214-1`、`261215`、`261229-1` 或本地开发版 `261228`、`261229` 安装。应用中心确认下载并按所选 Wine 清单的逐卷和整体摘要检查后，`wine-runtime` 在 `/opt/spatial-wine/versions/270101` 暂存并就位，`wine-launcher` 原子更新受管入口。两步分别执行安装与复核，Host 单独提交 Wine 版本。安装空间预算 2 GiB，另计下载、解包与用户前缀占用。

首页和设置关于页共用[Wine 升级流程](../../docs/design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)。APK 管理确认、关闭进程、版本提交、原位迁移和清理旧运行库。首次使用前升级不创建前缀。未升级的环境继续使用原包自带的加载器，新版失败时不切换旧引擎。
