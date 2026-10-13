---
name: spatial-test-cases
description: 维护 SpatialStudio 的 test-cases 测试素材、准备生成测试集，并向 Debug 应用或本地模拟器上传。适用于新增或修改素材、重建、补缺及指定路径替换；只启动已准备好的应用或创建性能 benchmark 时不触发。
---

# SpatialStudio 测试集维护与使用

当前开发阶段，涉及APK的构建、安装、实验、诊断和回归统一使用Debug；本地testing目录、开发CA及调试入口只用于Debug。除用户当轮明确要求Android Release专项外，不构建、安装、运行Release smoke或在交付中附带Release换装命令。目录releaseId、软件包发布和Guest优化构建不等于Android Release。

使用仓库已有脚本完成素材准备和复制，具体操作见 [测试集说明](../../../TEST-CASES.md)。
命令从仓库根目录的 WSL2/Linux Bash 执行；只处理本次请求指定的素材、目标和范围。

## 文件边界

- `test-cases/` 是 Git 追踪的源：分类保存小文件，以及对应目录的 `.remote-files` 大文件直连清单。
- `SpatialStudioTestCases/` 是被 Git 忽略的本地生成目录：下载、加工和上传均使用这里的文件。
- 两端目标都是 `/home/spatialdesktop/SpatialStudioTestCases/`；设备实际位于 app-private Linux home，模拟器实际位于 `tmp/benchmark-emulator/home/SpatialStudioTestCases/`。
  模拟器保存独立副本，客体编辑不会自动回写本地生成目录或 Git 源。

源、生成目录和目标不会自动同步。维护小文件时修改 Git 源，再把受影响文件复制到生成目录，
或按本次授权重建后上传。需要持久化的客体/本地编辑结果，应明确选择后放回 Git 源；
视频等大文件只保留在生成目录，Git 提交清单及必要的来源/加工说明，不恢复归档打包流程。

## 新增或修改远程素材

`.remote-files` 每行四列，以 TAB 分隔：`文件名、字节数、SHA-256、HTTPS 直连`。
下载到清单所在目录；保留来源和许可证，实际下载核对大小/hash后再记录，不能用旧 hash 描述新内容。
文件名只用字母、数字、点、下划线和连字符，不含路径，也不能是 `.`、`..` 或 `.remote-files`。
完整格式见测试集说明，校验实现见 [清单校验器](../../../scripts/lib/test-cases-common.sh)。

```bash
./scripts/init-test-cases.sh
```

初始化会**删除整个旧生成目录**，复制 Git 源并逐条下载校验。重建前处理需要保留的本地素材；
已有重建授权直接执行，不重复询问。只更新少量素材时可同步受影响的小文件，无需重下无关大文件。
下载失败就报告失败及缺失素材；不把半成品称为就绪，不无限重试或静默跳过校验。
可选加工按素材目录说明执行，产物留在生成目录；上传前确认要使用的文件实际存在。

## 选择上传方式

设备需已有 Debug APK 和已安装 rootfs，连接读取 `spatialstudio.local.toml`；本地模拟器需已导入 APK。
上传本身不要求启动 GUI、重装应用或重新导入模拟器。重新导入会清除模拟器 home，需要再次上传。

| 需求 | 设备命令 | 行为 |
|---|---|---|
| 补充缺少的文件 | `./scripts/push-test-case-linux.sh device diff` | 默认方式；逐级仅比较相对路径名称，保留同名内容及目标独有文件 |
| 更新指定文件 | `./scripts/push-test-case-linux.sh device text/utf8-sample.txt` | 替换该文件，其它路径保留 |
| 替换指定目录 | `./scripts/push-test-case-linux.sh device images` | 删除该目录旧内容，再复制本地子树 |
| 完整替换测试集 | `./scripts/push-test-case-linux.sh device all` | 删除该目标的整个旧测试集，再复制本地生成目录 |

模拟器将上述 `device` 换为 `local`。范围来自用户请求：未要求整体清空时，新增素材用 `diff`，
同名内容修改用指定路径；`diff` 不比较内容/时间/大小，也不会更新同名文件。
路径相对于生成目录，或带 `SpatialStudioTestCases/` 前缀；若文件/目录名为 `all` 或 `diff`，
使用此前缀或 `./` 明确为路径。只接受普通文件和目录，不能通过符号链接绕开范围检查。

`--dry-run` 只预览计划。设备预览不连接 ADB、不读取目标，候选数量不能当作实际缺少数量；
实际复制失败不能当作上传完成。设备 `run-as` 仅支持 Debug，不因上传请求安装 Release。
统一准备完成后，按 [设备启动说明](../../../DEVICE-APPS.md) 或 [模拟器启动说明](../../../LOCAL-EMULATOR.md)
在需要验证应用内容时打开目标文件；上传完成本身不要求打开图片/视频窗口或逐款应用补测。设备功能验证先读[真机验证次数与窗口预算](../../../scripts/AGENTS.md#真机验证次数与窗口预算)，无需每款应用重复上传。

## 校验与记录

只维护 skill、说明或素材来源时，不触发下载、设备操作或模拟器重置。
修改复制/初始化脚本时运行 `python3 scripts/test_push_test_cases.py`，需要设备验证时用独立临时夹具，
不为验证 `all` 擅自清空用户现有目标测试集。验证完成后精确清理自身夹具。
复制成功只证明文件部署；应用出窗、内容正确、GPU、性能和头显体验分别需要对应证据。
实现或验证状态变化按仓库的 TODO 维护流程同步；单纯使用既有素材不重写应用审核状态。
