# 初始环境成品与制作范围

[构建、安装与分发](README.md)

基础镜像永久固定为 Arch Linux ARM AArch64 20260815（环境基线 `260815`）。原始大小和 SHA-256 记录在[版本清单](../../../versions/manifest.json)，镜像地址见[下载清单](../../../versions/rootfs-download.json)。两条补丁链由 APK 分别选择，不能用某个配方目录的存在推定它正在下发。

| 选择 | 起点和内容 |
| --- | --- |
| [通用环境](../../../versions/environment-patches.json) | `260815` 经 [261214 完整包](../../../environment-patches/261214/README.md) 初始化，随后 [261215](../../../environment-patches/261215/artifact.json) 更新 yay、XKB 数据与私有 Mesa，[261222](../../../environment-patches/261222/README.md) 处理终端 sudo 授权，[261230](../../../environment-patches/261230/artifact.json) 更新受管的图形驱动。已有环境从已提交版本继续。 |
| [Wine 扩展](../../../versions/wine-patches.json) | 按需确认后由 [wine-261215](../../../environment-patches/wine-261215/artifact.json) 从未安装基线或 261214-1 更新，不覆盖既有用户前缀。 |

[安装与发布记录](../../evidence/baseline/upgrade/README.md)按当时下载的具体产品、版本和固件解读。

## 制作与消费

补丁在本机显式制作，方法、来源、许可证、执行计划和检查规则随Git维护；下载、源码、sysroot及最终归档留在配方workspace中。GitCode仅保存最终成品或分卷，不发布补丁制作中间材料。其他开发者直接复用成品清单，不要求复现制作或重建相同字节；APK构建只编入清单，不下载或打入环境负载。

设备取得完整基础镜像后按长度和归档格式处理，不以原始摘要作为安装门槛。本地解包可与通用补丁预取并行。补丁按 APK 固定的各卷和整体 SHA-256 核对后解包，在唯一 SRT 会话内依次执行，后置检查通过再记版；失败时保留数据，不自动重放中断事务。见[补丁制作与 APK 构建](../../guides/PATCH-AND-APK-BUILD.md)。

## 应用供给

[应用中心 OTA](../../design/platform/APP-CENTER-OTA.md)独立于环境更新。客户端从 APK 初始目录或已应用的 OTA 目录取得应用信息和安装来源。最低通用环境或组件版本由[客户端前置要求](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md)决定，不把应用目录绑定到某一次环境发布。

[应用合集](../../../AppCenterServer/docs/bundle-contract.md)的各卷和完整归档使用服务随直链提供的 SHA-256。复用完整缓存也在解包前比较，预期值缺失或不一致不进入事务。固定本地仓库按真实依赖求解，不以内部包、数据库签名或已安装文件摘要作为准入条件。见[制品检查规则](../../guides/ARTIFACT-VALIDATION.md)。

以下交付记录仅对应原完整包 261214，不涵盖后续增量。

## 验收边界

Debug构建、模块边界、APK负载排除与保留数据仅安装已完成；本轮未启动客户端或Guest，未执行回归或动态测试。首次网络初始化、更新、断网及分卷流程待用户手动确认，Android Release不在本轮范围。设备事实与G0～G6维持各自证据范围。

