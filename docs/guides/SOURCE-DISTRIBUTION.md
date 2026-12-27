# 源码公开与第三方材料

[文档地图](../README.md) · [发布检查](../work/release.md#安全许可诊断与正式交接) · [独立交付](VIBELAB.md)

能看到源码、能构建、获准重用、获准把第三方内容随安装包分发，是四个不同问题。公开仓库前，请分别核对源码、Git 历史、APK 内文件和下载服务上的资源。此页不是授权声明。

## 需要权利人确认的事项

| 范围 | 核对依据 | 公开前的决定 |
| --- | --- | --- |
| 项目自有代码和文档 | 根目录尚无覆盖本项目的许可证；[许可与对应源码条目](../work/release.md#安全许可诊断与正式交接)仍需完成 | 确认各贡献者的授权和预期开放范围，选定许可证并明确不包含的第三方素材。不能从上游某一个组件的许可反推整个项目的许可。 |
| 键盘音效 | [来源记录](../research/input/spatial-keyboard-style.md)与[原始资源目录](../../SpatialStudio/spatial-window-host/src/main/res/raw)中的四个 `pico_keyboard_*.ogg` | 从系统输入法提取得到原文件，不等于取得再分发许可。确认授权是否涵盖源码托管和 APK；否则须在公开前更换，并一并审查提交历史。 |
| 场景与展示图片 | [固件场景来源](../research/environment/system-scenes/README.md)、[下载目录](../../versions/spatial-environments.json)、[首页图片](../images) | 场景负载在外部，仍需单独确认提取、托管、下发和展示许可。核实演示图片中的应用标识、背景、文件名和可识别信息能否公开。 |
| 第三方程序、媒体引擎、图标与字体 | [版本与依赖来源](../../versions/manifest.json)、[应用图标声明](../../SpatialStudio/app/src/main/assets/store-icons/NOTICES.md)、[应用配方](../../AppCenterServer/apps/README.md) | 按实际链接和分发方式核实 libmpv 等组件、对应源码、修改补丁、署名与许可证文本。第三方许可原文保持完整，不因一般文档篇幅限制拆改。 |

## 不要按相同文件名或相同字节批量清理

- [osu-lazer.png](../../SpatialStudio/app/src/main/assets/store-icons/osu-lazer.png) 和 [store_osu.png](../../AppCenterServer/icons/store_osu.png) 的字节相同。前者随 APK 保留原图与[来源声明](../../SpatialStudio/app/src/main/assets/store-icons/NOTICES.md)；后者供[应用中心目录生成器](../../AppCenterServer/ota/prepare_catalog.py)制作 OTA 缩略图。若要单源生成，应先同步生成规则和许可清单，再检查 APK 与目录，不能仅删一个副本。
- [旧客户端目录](../../AppCenterServer/apps/client-versions)、[环境补丁](../../environment-patches)和[已发布附件](GITCODE.md#保护旧客户端)有不同消费方。即使某两版脚本内容相同，也不能据此删除原版本入口、归档或分卷。需要回收时先列出仍使用它们的版本。
- [基准工具的源归档](../../benchmarks/assets/benchmark-kit/vendor/sources)是离线构建输入，不是运行后产生的下载缓存。保留版本、来源与对应许可，改取用方式前先核对安装脚本。
- [历史公钥材料](../../AppCenterServer/trust)不是私钥。现行应用安装以[归档和分卷检查规则](ARTIFACT-VALIDATION.md)为准。清理旧公钥前须分清旧客户端、快照、参考材料和清理脚本引用；不应为保留公钥而恢复目录签名要求。

## 发布前逐项复查

1. 在干净检出中确认子模块地址、补丁、锁定组件和 ARM 编译输入均能按[首次配置](../../README.zh-CN.md#首次配置)取得。用仅有外部读者权限的账号验证 Release 附件访问；维护者的构建缓存不能代替这一步。
2. 检查全部待公开分支、标签、历史对象和构建附件。重点查看私钥、令牌、设备编号、局域网配置、用户存档、日志和截图。`.gitignore` 只影响未跟踪文件，不会清除历史。发现仍有效的凭据先撤销并轮换，再定向处理历史；不要直接改写共享分支。
3. 本机参数保存在不提交的 `spatialstudio.local.toml`，签名和凭据在 `.secrets/`。不要把 `tmp/`、`downloads/`、配方的 `workspace/`、设备导出或 `user-backups/` 一起打包。备份是用户资料，不能当作临时缓存删除。
4. 按实际发布物重新核对许可与对应源码。Git 仓库、独立构建源码、Android 应用、Linux 软件合集和线上资源不是同一份清单。最后检查[制品边界](ARTIFACT-VALIDATION.md)和[云构建结果](VIBELAB.md#github-actions)。
