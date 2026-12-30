# Android 自动构建与 PICO 中国区 Vibe Lab 交付

日常开发从[Debug 构建](../../README.zh-CN.md#构建与验证)开始，不需要导出发布工程。下文区分 GitHub 的构建组件、设备从 [GitCode](GITCODE.md) 下载的运行环境，以及提交给平台的独立源码。

## GitHub Actions

向 `master` 推送或从本仓向 `master` 提 PR，默认不填参数。[Android 工作流](../../.github/workflows/android.yml)调用 [SpatialBuildKit 共享工作流](https://github.com/zk-wz/SpatialBuildKit#github-actions) 选择组件、导出独立源码、编译 Release 并验包。外部 fork 的 PR 不运行这条链。

### 提交前看改了什么

| 改动 | 需要做什么 |
| --- | --- |
| 仅 Kotlin 界面、普通资源或文档 | 不改组件锁。源码随本次提交导出，不复用旧 APK。 |
| `native/`、`versions/`、`environment-patches/`、`AppCenterServer/apps/`、`AppCenterServer/bootstrap/gitcode-app.json` 等 | 把源码、配方和清单一起提交。组件含原生库、Guest 工具和生成的目录及下载清单，不只是一组 `.so`。由 CI 选择或重建，不上传本地 `tmp/sbk/`。 |
| 增加生成器、输入路径或发布资产 | 对照 [producer_inputs](../../spatial-build.toml) 补齐影响预制物的路径；对照[快照映射](../../scripts/vibelab/export.py)和[验包器](../../scripts/vibelab/verify.py)确认独立工程能拿到新文件。不要只在开发工程中生成。 |
| 新增 Guest 编译用的头文件或链接库 | 对照[锁定的 ARM sysroot](PATCH-AND-APK-BUILD.md#arm-编译输入)检查精简归档。CI 重建的是组件，不是编译输入；本机已有完整 sysroot 可能掩盖缺项。 |
| 升级 SBK 本身 | 同时更新 `spatial-build.toml` 的 `kit` 和工作流 `jobs.android.uses` 的完整提交 SHA。普通应用改动不必改这两处。 |

### 维护启动画像

日常发布不需要连接头显或重新采样。工作台的 [Startup Profile](../../SpatialStudio/app/src/release/baselineProfiles/startup-prof.txt) 只列首帧经过的稳定类，供 R8 整理 DEX；[Baseline Profile](../../SpatialStudio/app/src/release/baselineProfiles/baseline-prof.txt) 按完整方法签名补充 ART 提示，与依赖画像合并。两者随 `app/src/release` 进入独立工程，不属于原生组件，不需要新增保留规则。

启动流程、PICO SDK 或 Compose 变化后，按[同机采样与验包记录](../evidence/distribution/build.md#release-启动画像与-arm64-像素转换)复核。只选实机经过、用本次 R8 映射能定位到方法体的路径；排除调试代码、合成名及混淆短名。分别核对主 DEX 类、最终 `baseline.prof` 的方法标记与 APK 增量。删除失效条目，不用整包通配符补齐。发布包在设备上的实际编译状态要另验。

### 推送后怎么看结果

在 [Actions → Android](https://github.com/zk-wz/SpatialStudio/actions/workflows/android.yml) 按**本次提交号**打开对应运行，先看失败的是哪一步：

- `android / snapshot` 优先复用输入相同的锁定组件，再找当前历史中匹配的 `components-<开发 SHA>`；都没有就重建。日志中的 `Snapshot: … (prebuilt from …)` 指明最终组件来源。
- `android / build` 在干净环境编译并核对 APK。只有这步通过才算验包成功；本地 Debug 或快照成功不能代替。

重建且验包通过后，`master` 和 `v*` 标签才会保存 GitHub 组件预发布（`prebuilt.json`、`prebuilt.tar.gz`）。PR 不发布；普通复用时 `android / publish` 跳过是正常的。**组件预发布不会上传 GitCode、变更 OTA 目录或送审。**

### 组件不匹配怎么办

- `The prebuilt components do not match the current producer inputs` 表示这份预制物不对应当前源码或编译输入。先确认是否手动指定了历史 `components`、`--tag` 或 `--pinned`。普通 CI 留空自动选；指定组件时不会自动改用另一份。不要修改摘要、移除输入或跳过校验。
- 需要强制重建时，手动运行 Android，留空 `components`、勾选 `rebuild`，不勾选 `publish`。如果失败的是附件缺失、无权读取或摘要不符，先检查报错中的仓库、标签、附件和 `gh` 读取权限。ARM sysroot 是[独立编译输入](PATCH-AND-APK-BUILD.md#apk选择与构建)，不是运行环境补丁。
- 只有明确要更新 `vibelab` 时，才在默认分支手动勾选 `publish`，或推送 `v*` 版本标签。验包通过后取摘要中的 `Manual VibeLab SHA`，按[手动提交](#手动提交)操作。普通推送不更新该分支，工作流不代送审。

## 导出

本地命令不会像 Actions 一样搜索历史标签。以下按需选一条；`--pinned` 严格复现锁定版本，不表示最新可用版本。下载已有组件需要 Git、Bash、Python 3.11.4+ 和可读取仓库的 `gh`。生产输入有未提交改动时先用 Debug 开发，正式导出用已提交的干净检出。

```bash
./sbk --local snapshot --pinned               # 仅当锁定组件仍匹配
./sbk --local snapshot --tag "components-$SHA" # SHA 为生成组件的完整开发提交号
./sbk snapshot                               # Docker 初始化后，从源码生产组件并导出
./sbk release                                # 从源码生产、导出、隔离编译并验包
```

`tmp/sbk/snapshot/` 的内容就是发布工程根；重复导出会替换该目录，先保存需要保留的结果。`vibelab` 只收录未构建的快照，包括隐藏文件、可执行 `gradlew`、Wrapper、源码、预制库、下载清单、复现材料和 `provenance.json`。不使用 LFS 或子模块，不将发布分支合回开发分支。

## 分步生产和复用

日常从源码调试按[宿主选择 Debug 构建命令](../../README.zh-CN.md#构建与验证)，可追加 Gradle 参数。以下为底层分步接口，需在独立、干净且可写的 Linux 原生检出中准备好 `SPATIAL_INPUTS`、JDK 17、SDK 36、Build Tools 36.1.0、NDK 30.0.16248370 和开发工具链。预制目录不是可构建工程，不含调试播放器或签名。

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

正式版包名固定为 `com.zkwz.spatialstudio`。日常 [Debug](../../README.zh-CN.md#debug-真机) 用 `.debug` 后缀，可并存但不能替代平台同签名覆盖测试。旧版若同包名而签名不同，先导出所需数据，不要直接卸载。

取得平台签名包后，在干净设备确认首启公网下载、存储空间、中断恢复、解包进度、应用中心安装及可选 Wine、窗口合成、输入法、剪贴板、手势和框架播放器。平台构建和真机验收均不能用本地编译成功代替。
