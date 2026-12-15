---
name: spatialstudio-vibelab
description: 准备 SpatialStudio 参加 PICO 中国区 Space Program 的 Vibe Lab（VibeLab）Android Spatial 源码交付。用于查询比赛提交 ID、更新 GitHub 的 vibelab 分支、导出独立工程、复验云构建与 Release APK、排查 Gradle/R8/JNI 故障或交接手动送审。不是应用中心 OTA、日常 Debug 安装或自动提交审核。
---

# SpatialStudio 中国区 Vibe Lab 交付

先读[发布指南](../../../docs/guides/VIBELAB.md)，涉及交付范围或工程结构时再读[设计](../../../docs/design/VIBELAB.md)和[实施计划](../../../docs/progress/VIBELAB-PLAN.md)。从开发仓库根操作。按用户要求选择起点和停止位置，不把查询、导出、Git 提交、GitHub 推送、云端草稿和送审视为同一授权。

## 只查提交或交接已有版本

- 只问「比赛填哪个 SHA」时，查询远端分支，不重新构建或提交。用户指定历史版本时按目标提交核对，不用最新分支头替代。

```bash
git ls-remote --exit-code origin refs/heads/vibelab
```

- 用发布提交根的 `provenance.json` 中 `sourceCommit` 追溯开发版本，`prebuiltCommit` 追溯预制物（旧版无该字段时为同一开发提交）。两者都不是送审 ID。核对已有验包记录对应的发布 SHA；只有远端分支头而没有同一提交的证据时，只报告远端可见，不称已验包。不要硬编码上次的 SHA、版本、包大小或本机路径。
- 交付无凭据的 GitHub 仓库地址、`vibelab`、完整 40 位发布 SHA、包名及版本。分别说明本地构建、验包、远端可见、平台构建、真机运行和审核结果。未执行的步骤明确标注，不把 Git 推送当成平台已拉取。

## 导出或更新源码

1. 根据[项目约定](../../../AGENTS.md)核对本轮授权、开发提交及工作区归属。开发树有未提交修改时，不擅自提交、藏起或丢弃；需要导出指定已提交版本时使用独立干净检出。工具链、输入来源和官方要求有变化时按指南中的官方链接复核。
2. 默认通过 [SpatialBuildKit 入口](../../../sbk) 和[组件锁](../../../spatial-build.toml)生成独立快照。`tmp/sbk/snapshot` 会替换，先保全需要的已有结果。只要求导出时交付目录和来源清单后停止。不要把 `prebuilt.tar.gz` 或 APK 当发布源码。

```bash
./sbk --local snapshot --pinned
```

3. 保留开发端锁定的 Smithay 补丁、主机 PRoot 和现有工作树。生产失败时按首个错误检查上游重放、ARM sysroot、环境覆盖和 JNI 导出，不用旧二进制替换，不手改通过标记。云端不得执行这些生产任务。
4. 只验包时用 `./sbk release --pinned`，或运行默认 Android 工作流且不发布。指纹失效要从已提交输入 `./sbk prepare` 或在工作流勾选 `rebuild`，验包后按指南锁定新组件。只有明确授权更新 `vibelab` 才从默认分支勾选 `publish` 或发布版本标签。核对工作流显示的 SHA 与远端一致。不能把普通开发仓库的 push 授权当成发布授权；不覆盖旧提交、不强推、不合并回开发分支。

## 验证候选并交接

- 按[独立验收](../../../docs/guides/VIBELAB.md#验收)从候选提交另行检出，禁用 LFS 自动下载和子模块递归。使用 JDK 17、SDK 36、标准 Build Tools、空 Gradle 用户目录和公开仓库；不要引入开发机签名、NDK 路径、私有仓库或额外预处理。快速 `:app:compileReleaseKotlin` 只用于诊断。正式构建在发布检出根执行 `./gradlew assembleRelease`，保留构建目录。
- 回到 `sourceCommit` 对应的开发仓库运行 `scripts/spatial-build.sh verify <已构建目录绝对路径>`，参数传发布检出根，不是 APK。核对跟踪文件和摘要、唯一未签名 APK、环境清单、空间资产、ELF、R8 后的 JNI、反射和服务发现。验包器使用 Python 3.11+、JDK、Build Tools 和 `llvm-readelf`，不属于云端任务。无 `.git` 的快照核实实际文件而非 Git 索引，只记为快照验包。
- 开发与发布共享 [模块边界](../../../SpatialStudio/gradle/modules.properties)、各模块构建脚本、依赖目录和 [R8 规则](../../../SpatialStudio/app/proguard-rules.pro)。预制物变更时同步[文件映射](../../../scripts/vibelab/export.py)和[验包器](../../../scripts/vibelab/verify.py)，从干净独立检出按[分步生产和复用](../../../docs/guides/VIBELAB.md#分步生产和复用)重新生产。R8 报错先查实际 AAR、JVM 签名、依赖作用域和缺类报告，不全包保留或全局忽略警告。修复回开发树重新导出，别只改临时检出。
- 仅在用户明确要求推送时，将实际验收的提交快进推送到 `vibelab`，再核对远端 SHA。远端已前进或写入结果不明时先只读核实，不能覆盖他人版本。保留本次构建日志、APK 及对应映射，不随源码推送。
- 默认按[手动提交](../../../docs/guides/VIBELAB.md#手动提交)交给用户。私库按平台提示使用只读 Deploy Key，不输出凭据。只有明确要求代传草稿或代送审才转交 `release-to-vibelab`，使用已核实的发布工程根和提交；不代签协议，不擅自换签、卸载或清除头显数据。
