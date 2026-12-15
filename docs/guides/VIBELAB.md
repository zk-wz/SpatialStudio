# PICO 中国区 Vibe Lab 源码导出与送审

## 导出

使用 [SpatialBuildKit](https://github.com/zk-wz/SpatialBuildKit)，以已提交的开发版本及 [组件锁](../../spatial-build.toml) 为准。Spatial SDK 6.3.4 需要 PICO OS 6.3 或更高版本。日常 Kotlin 改动复用已验组件，无需下载完整 Linux 文件系统、补丁或安装交叉工具。应用首次运行时仍按清单下载环境。

```bash
./sbk --local snapshot --pinned   # 只导出；需要 Git、Bash、Python 3.11.4+ 和已授权 gh
./sbk release --pinned            # 或：首次 ./sbk init 后，隔离构建并验包
```

`tmp/sbk/snapshot/` 的内容就是发布工程根；重复导出会替换该目录，先保存需要保留的结果。`vibelab` 只收录未构建的快照，包括隐藏文件、可执行 `gradlew`、Wrapper、源码、预制库、下载清单、复现材料和 `provenance.json`。不使用 LFS 或子模块，不将发布分支合回开发分支。

## GitHub Actions

普通开发分支推送只构建和验包。确认稳定版本后，从默认分支手动运行 Android 工作流并勾选 `publish`，或推送 `v` 开头的版本标签。只有验包成功才快进 `vibelab`。摘要中的 `Manual VibeLab SHA` 是用户手动填写的提交号；工作流不代送审。不需要发布时不要勾选 `publish` 或推送版本标签。

预制输入变更时选择 `rebuild`，留空 `components`。生产机使用固定的 ARM 头文件和链接库子集，不构建完整根文件系统。成功后在本仓 `components-<开发 SHA>` Release 保存 `prebuilt.json` 和 `prebuilt.tar.gz`，将标签和清单 SHA-256 更新到 `spatial-build.toml` 后再走常规流程。也可以在有权限的 Linux 生产机执行 `./sbk prepare`、`./sbk release --prebuilt tmp/sbk`，核对后发布同一对文件。不要把凭据、rootfs、调试包或原始构建目录上传。`--tag` 可显式试验其他已发布的组件，但不能越过输入指纹和资产校验。

## 分步生产和复用

日常从源码调试使用 `./sbk debug`，可追加 Gradle 参数。自部署 Linux 可用 `./sbk --local init` 和 `./sbk --local debug`。以下为底层分步接口，需在独立、干净且可写的 Linux 原生检出中准备好 `SPATIAL_INPUTS`、JDK 17、SDK 36、Build Tools 36.1.0、NDK 30.0.16248370 和开发工具链。预制目录不是可构建工程，不含调试播放器或签名。

```bash
scripts/spatial-build.sh prepare "$PWD/tmp/release-overlay"
scripts/spatial-build.sh snapshot "$PWD/tmp/release-overlay" "$PWD/tmp/vibelab"
```

若仅改 Android 源码，可复用已核对版本、摘要与来源的预制目录，直接执行第二条。此步只需 Bash、Python 3.11+、Git 和当前开发检出，不需子模块、原生工具链、本地构建结果或系统包管理器。路径必须是绝对路径，输出目录不能已存在。源码按 Git 跟踪清单从当前工作树读取；新增未跟踪文件不导出，先纳入索引或走 `debug`。预制目录不得改写或混入其他文件。修改原生输入、Guest 工具、应用目录、下载描述、模型清单或其他生成输入后重新生产；手动拼接或只改摘要不能代替生产检查。

`provenance.json` 中 `sourceCommit` 是当前开发 HEAD，`prebuiltCommit` 是预制物的开发 HEAD。未提交开发改动只反映在逐文件摘要中，不会产生新的提交号。正式送审用干净的开发提交并留存两份来源，按 `prebuiltCommit` 复现预制物。

## 验收

以发布提交独立检出，使用 JDK 17、SDK 36 及 AGP 默认 Build Tools 35.0.0。正式预检用空的 Gradle 用户目录和公开仓库，不挂载本地配置、NDK、开发仓库或密钥。在检出根执行：

```bash
./gradlew assembleRelease
git rev-parse HEAD
```

保留构建目录。回到 `provenance.json` 指定的开发提交根，设置 `JAVA_HOME`、`ANDROID_HOME`，使用 Python 3.11+、Build Tools（含 `aapt2`、`dexdump`）和 `llvm-readelf`（系统 PATH 或开发端 NDK）核对实际构建，参数指向发布检出根：

```bash
scripts/spatial-build.sh verify "$PWD/tmp/vibelab-checkout"
```

也可继续运行 `python3 scripts/vibelab/verify.py tmp/vibelab-checkout`。尚未提交的导出快照可跳过 `git rev-parse HEAD`，构建后直接将其目录传给同一个验包入口；无 `.git` 时按实际输入文件集合和摘要核验，不借用父仓库的索引，不把结果记作已验发布提交。不要在快照内存放额外日志或预制目录。

归档发布 SHA、生产来源、构建日志、APK 和该次 `app/build/outputs/mapping/release/` 到非公开存储。本机构建的映射不代替平台构建的映射。

## 手动提交

在[中国区发布后台指南](https://developer.picoxr.com/zh/document/distribute/upload-to-vibelab/)指定的入口选择 Android Spatial，填写 GitHub 仓库和**发布分支提交的 40 位 SHA**，不是开发版 SHA。私库按后台提示配置该仓库只读 Deploy Key，不把授权信息写入工程。确认应用名、包名、版本及赛事关联后再手动提交。参见[云打包要求](https://developer.picoxr.com/zh/document/distribute/pico-vibelab-requirements/)。

取得平台签名包后，在干净设备确认首启公网下载、存储空间、中断恢复、解包进度、应用中心安装及可选 Wine、窗口合成、输入法、剪贴板、手势和框架播放器。签名不同不要直接卸载有存档的开发版；先另行备份。平台构建和真机验收均不能用本地编译成功代替。
