# Wine 261229-1：ARM64 Wine 与 FEX

[GitCode 成品](artifact.json)使用 [Proton 11.0-3](https://github.com/ValveSoftware/Proton/tree/proton-11.0-3) 的 [Wine](wine.json)、[FEX](fex.json)、[DXVK 和 VKD3D-Proton](graphics.json) 固定提交及[工具链](toolchain.json)。更换组件时以同一个 Proton 标签为单位，不分别追踪主线。运行库不含 Steam、umu、Linux x86 运行环境、独立显卡驱动、游戏或用户前缀。

## 制作与本地供给

普通 Debug 和正式版构建从[统一选择清单](../../versions/wine-patches.json)读取 GitCode 下载信息，构建者无需运行下列制作步骤。以下是发布前制作和本地验证用的 Windows PowerShell 与 SBK Docker 命令。先按[构建指南](../../docs/guides/PATCH-AND-APK-BUILD.md)准备锁定的 ARM64 sysroot。以下命令在容器内取源、应用[Wine 补丁](../../upstream/patches/wine/README.md)、交叉编译、检查依赖与模块架构、打包并生成本地下载描述。

```powershell
$py = uv python find 3.12
& $py sbk exec bash environment-patches/wine-261229-1/build.sh
```

全量制作重新生成本配方的编译目录。在未发布的制作目录中已编译同一组源码而只改了启动器或安装脚本时，在命令末尾加 `--stage package` 即可。`workspace/final` 位于 SBK 的项目卷内，不在 Windows 工作树中。归档带有组件来源和许可，发布前按[分发规则](../../docs/maintenance/DISTRIBUTION.md)核对对应源代码交付。

```powershell
$work = (& $py sbk exec pwd | Select-Object -Last 1)
$cfg = if (Test-Path spatialstudio.local.toml) { 'spatialstudio.local.toml' } else { 'spatialstudio.local.example.toml' }
$base = & $py scripts/lib/project_config.py --config $cfg path appcenter_files.data_dir
$target = New-Item -Force -ItemType Directory (Join-Path $base 'wine-261229-1')
$tar = 'wine-environment-patch-261229-1.tar'
docker cp "sbk-builder:${work}/environment-patches/wine-261229-1/workspace/final/$tar" (Join-Path $target.FullName $tar)
$source = & $py AppCenterServer/scripts/init-local-files.py --wine-source
& $py sbk debug checkModuleBoundaries "-PlocalWine=$source"
```

仅该次 Debug 使用本机 HTTPS 下载地址、公钥证书和本次归档摘要。私钥保留在 Windows 本地，APK 不含运行库。省略 `-PlocalWine` 的 Debug 与正式版本仍按[已发布选择](../../versions/wine-patches.json)生成。设备下载需要另行开启[本地文件服务与端口转发](../../AppCenterServer/docs/local-testing.md)，构建本身不启动服务、不连接设备、不发布。

## GitCode 制作记录

本次在 Linux 工作树执行同一配方的 `--stage prepare`、`wine`、`fex`、`graphics`、`package`。Wine 使用项目的 ARM64 交叉编译器、锁定的 Debian 编译输入和 LLVM-MinGW，FEX 在 SBK 固定镜像内编译。使用完整 Arch ARM64 sysroot 组包时，按 Guest 的 libpulse.so.0 自带的 RUNPATH 从 /usr/lib/pulseaudio 解析配套的 libpulsecommon，避免与 Debian 同名库混用。45 个入口的导入符号均可解析，无需附加私有 Linux 库。

[发布流程](../../docs/guides/GITCODE.md#上传与登记成品)使用标签 `patches-wine-261229-1`。归档中的 payload/sources 包含上游版本、源码补丁和制作脚本，运行库内的 licenses 保留各组件许可。本次重新制作的归档大小为 187146240 字节，旧本地包的[实测记录](../../docs/evidence/games/wine.md#融合版首帧)仅对应当时的构建。

## 安装和升级

可从未安装基线 `260815`、已发布的 `261214-1`、`261215` 或本地开发版 `261228`、`261229` 安装。应用中心确认下载并按 APK 固定摘要检查后，`wine-runtime` 在 `/opt/spatial-wine/versions/261229-1` 暂存并就位，`wine-launcher` 原子更新受管入口。两步分别执行安装与复核，Host 单独提交 Wine 版本。安装空间预算 2 GiB，另计下载、解包与用户前缀占用。

首页和已安装应用详情共用[Wine 升级流程](../../docs/design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)。APK 管理确认、关闭进程、版本提交、原位迁移和清理旧运行库。首次使用前升级不创建前缀。未升级的环境继续使用原包自带的加载器，新版失败时不切换旧引擎。
