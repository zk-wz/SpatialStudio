# 初始环境成品与制作范围

当前选择为完整环境261105，由[选择配置](../../versions/environment-patches.json)引用单一配方。全新260815逐个安装、检查并保护应用，已有261102-1或261103仅补齐已安装包保护；固定原始rootfs 20260815不变。大小、各卷与整体SHA-256和公开直链以[rootfs清单](../../versions/rootfs-download.json)及[补丁成品清单](../../environment-patches/261105/artifact.json)为准。构造及验证范围见[Phase 8证据](device-validation-phase8.md)。

## 制作与消费

补丁在本机显式制作，方法、来源、许可证、执行计划和检查规则随Git维护；下载、源码、sysroot及最终归档留在配方workspace中。GitCode仅保存最终成品或分卷，不发布补丁制作中间材料。其他开发者直接复用成品清单，不要求复现制作或重建相同字节；APK构建只编入清单，不下载或打入环境负载。

设备先取得固定原始rootfs并完整核验，再本地解包，同时预取所需补丁；补丁安全解包、成员核验后通过单PRoot顺序安装。版本文件异常时退出更新，中断事务不自动重放。完整规则见[补丁制作与APK构建](../guides/PATCH-AND-APK-BUILD.md)。

## 应用供给

应用目录及合集以rootfsVersion、environmentVersion、runtimeId和architecture声明兼容；真实包版本及依赖由固定包数据库与原始签名约束。传输摘要核对发布字节，不作为不同开发机的环境兼容身份。签名目录v6统一携带parts，并兼容v5已签单文件来源；bundle.json为schemaVersion=2。

默认恢复入口为[公开清单](../../AppCenterServer/bootstrap/gitcode-app.json)，供给规则见[合集契约](../../AppCenterServer/docs/bundle-contract.md)。已配置供给若版本、签名或客户端契约不匹配必须报错；完全未准备供给时允许编译，不能据此声称应用下载可用。

## 验收边界

Debug构建、模块边界、APK负载排除与保留数据仅安装已完成；本轮未启动客户端或Guest，未执行回归或动态测试。首次网络初始化、更新、断网及分卷流程待用户手动确认，Android Release不在本轮范围。设备事实与G0～G6维持各自证据范围。
