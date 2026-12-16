---
name: spatialstudio-app-release
description: 核查 SpatialStudio 应用中心正式供给规范，制作或修订 Linux 应用合集，核对本地重试结果并按授权发布 GitCode。适用于单款与全量配方审查，不用于单纯启动服务、OTA 上架或 Android Release。
---

# 应用正式供给

从项目根目录操作。先读 [供给规范](../../../AppCenterServer/AGENTS.md)、[入口规则](../../../AppCenterServer/apps/AGENTS.md)、应用专属说明及[属性约定](../../../AppCenterServer/apps/APP-ATTRIBUTES.md)。检查和制作分开记录，不把管理员审核、GitCode 发布、目录 OTA、设备运行相互替代。

## 确定范围和证据

1. 从 `AppCenterServer/apps/defaults.json` 解析客户端清单，使用 `apps/tools/recipes.py` 的 selection 和 client_documents 解析 recipeVersion、packageVersion、真实包名与所有 desktopId。按安装包分组，逐个核对所有入口。全量核查另列内置、运行库、本地入口和未选配方，避免把下架或候选应用自动上架。
2. 对照 `AppCenterServer/bootstrap/gitcode-app.json` 及同目录较新的独立批次，按包名、版本、文件名和长度找到实际发布归档。记录证据缺失，按发布清单在对应版本的 bundles 目录定位实际文件，不能只读 workspace 中最后生成的回执。另查已做本地验证但尚未发布的版本锁与客户端选择，核实能否复用。读取 bundle.json、主包元数据、实际 desktop 和共享入口包内 desktop-policy.json。按各自仓库快照核对 suppliedEntries 的来源文件、路径、图标和角色。其他软件的历史文件名按该快照判断。
3. 核对应用专属 AGENTS.md 与补丁说明的时效，复核 app.json 的入口、图标、显示版本、翻译、参数、安装卸载目标与实际文件、URI 占位符。上游已有正确关联时保留，需补充时通过版本锁 desktopEntries 和 mimeDefinitions 统一生成。已有 softwareVersions 时核实新修订的精确版本映射，在生成的 curated-catalog.json 中复核。只修改展示时更新客户端，保留用户文案。

可从仓库根目录运行[只读核查脚本](scripts/inspect_bundles.py)。默认采用当前客户端和 GitCode 默认清单。用 `--selection` 指定客户端，用可重复的 `--manifest` 按从早到晚的顺序追加适用的独立恢复清单。相同包名和版本采用最后指定的批次。每行输出一个包的 JSON，`review` 列出缺少本体入口或审查来源不一致的 desktopId，`note` 提示证据缺口。另行复核软链接目标、隐藏入口、文件大小、命令、应用能力和许可证。脚本只读已在工作区的成品，不下载、不重算摘要、不作准入判定。

```bash
python3 -B .agents/skills/spatialstudio-app-release/scripts/inspect_bundles.py --selection AppCenterServer/apps/client-versions/1.0.67.json --manifest AppCenterServer/bootstrap/gitcode-apps-2026-12-16.json
```

## 按制品类型判断

- [源码示例](../../../AppCenterServer/apps/deepseek-harness/versions/0.3.0.rc2-2.json)固定上游提交、工具链与生产依赖。版本工作区隔离，检查补丁理由、精确适用性、移除条件、许可证及产物中的本机路径。通过 build.sh 构建，记录实际执行范围。
- [厂商示例](../../../AppCenterServer/apps/vscode/patches/README.md)核对厂商版本、架构、来源可恢复性与许可，保留主程序、参数和维护脚本边界。局部文本修改与辅助进程环境限定到确有依据的目标。滚动链接需说明历史复建条件，不能猜测永久地址或更换包身份。
- 仓库包复用实际包，核对依赖求解、套件子入口和必要的修订。Wine 包核对 PE、运行时前置要求、入口及原始资源边界。仅按配方真实需要改造，不套用示例的沙箱选项、工具链或补丁。

## 修订与交付

- 按缺陷归属修正。程序、补丁、编译选项或主包内容变化提升包修订。仅共享入口记录或依赖数据库变化时复用主包，更新共享策略修订和合集内容修订。保留原有历史文件和发布身份，禁止覆盖、重传旧 GitCode 成品。没有明确问题的包不重制。
- 按[本地操作](../../../AppCenterServer/docs/local-testing.md)从同一客户端选择与实际冻结输入生成入口审查和依赖闭包。可下载的是完整合集，应用不签名。遵守[制品检查规则](../../../docs/guides/ARTIFACT-VALIDATION.md)，仅复用现有协议要求的摘要，不加内部文件校验。
- 获授权时按实际改动重试本地构建、恢复和下载，逐项记录结果。设备测试遵守 scripts/AGENTS.md 预算，隔离用户数据。单字节 Range 只证明可达，完整恢复只证明交付链路，功能结论需要真机证据。
- 仅获发布授权的范围按[GitCode 指南](../../../docs/guides/GITCODE.md)使用 upload-gitcode.py，先干跑核对待传清单。失败先核对同批次附件，已上传分卷保持原尺寸与名称，按需 --resume，不覆盖或重复创建。确认公开链接、回执与恢复清单。保持 OTA、管理员审核和本机调试选择独立。
- 交付逐包结果、未验证项及可追溯路径。清单中的 verified 仅依管理员对指定版本的确认维护。
