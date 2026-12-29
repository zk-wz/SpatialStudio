# Wine 261229-1：ARM64 Wine 与 FEX

本地 Debug 使用 [Proton 11.0-3](https://github.com/ValveSoftware/Proton/tree/proton-11.0-3) 的 [Wine](wine.json)、[FEX](fex.json)、[DXVK 和 VKD3D-Proton](graphics.json) 固定提交及[工具链](toolchain.json)。更换组件时以同一个 Proton 标签为单位，不分别追踪主线。运行库不含 Steam、umu、Linux x86 运行环境、独立显卡驱动、游戏或用户前缀。

## 制作与本地供给

从仓库根目录使用 Windows PowerShell 和已有的 SBK Docker 构建器。先按[构建指南](../../docs/guides/PATCH-AND-APK-BUILD.md)准备锁定的 ARM64 sysroot。以下命令在容器内取源、应用[Wine 补丁](../../upstream/patches/wine/README.md)、交叉编译、检查依赖与模块架构、打包并生成本地下载描述。

```powershell
$py = uv python find 3.12
& $py sbk exec bash environment-patches/wine-261229-1/build.sh
```

全量制作重新生成本配方的编译目录。已编译同一组源码而只改了启动器或安装脚本时，在命令末尾加 `--stage package` 即可。`workspace/final` 位于 SBK 的项目卷内，不在 Windows 工作树中。归档带有组件来源和许可，发布前按[分发规则](../../docs/maintenance/DISTRIBUTION.md)核对对应源代码交付。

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

## 安装和升级

可从未安装基线 `260815`、已发布的 `261214-1`、`261215` 或本地开发版 `261228`、`261229` 安装。应用中心确认下载并按 APK 固定摘要检查后，`wine-runtime` 在 `/opt/spatial-wine/versions/261229-1` 暂存并就位，`wine-launcher` 原子更新受管入口。两步分别执行安装与复核，Host 单独提交 Wine 版本。安装空间预算 2 GiB，另计下载、解包与用户前缀占用。

已有应用可在详情页检查 Wine 更新，不提高原应用最低版本。关闭 Windows 应用后确认更新。下次启动仍使用原用户和原前缀；由 Wine 更新内建模块和 FEX 注册，再部署受管图形库。保留自定义 DLL、盘符和存档，不重建家目录。未升级的环境继续使用原包自带的加载器；新版失败时不切换旧引擎。初始化中断后由用户确认是否原位重新初始化。
