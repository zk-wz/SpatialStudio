# 应用审核、入口与合集（2）

[安装、应用目录与供给](README.md)

## 单应用完整依赖合集安装

2026-10-07，PICO Swan / PICO OS 6.2.0 / Android 16/API36、arm64-only；Debug clientVersion 1.0.5。
当前签名目录schema v4，每应用或套件一个含应用名/版本/内容修订的tar.gz，14个下载入口共12个合集。
LibreOffice三个入口共用一个套件包，内置foot不下载。合集针对APK真实rootfs/overlay基线，包含主包、
递归依赖、基线升级、GPU运行包、共享入口包以及签名DB；不是任意Linux发行版离线安装包。
客户端整体size/SHA校验、安全平面USTAR解包与成员核验后，交固定file仓库的PackageService求解安装；
提交前仅检查本地成员，无逐依赖网络回退。外部文件服务仅提供tar.gz，旧公开散包和旧目录已清理。
共享入口包2.0.5-3；同版本字节变化的构建拒绝检查防止旧缓存与新签名冲突。
切换来源须先停止旧会话/受管包服务；切换后仅清理旧release的受管repo/bundle缓存，不触及home和已安装文件。

供给66项主机检查、当前工作区package-manager 72项、app 93项、runtime-supervisor 68项、
模块边界及Debug构建通过；最终基础smoke 17.1秒通过，rootfs/overlay READY 20260815，覆盖安装保留数据。
Debug实际imv单合集安装Completed，HTTPS文件服务只传输490729542字节；入口包2.0.5-3及16入口/实际图标检查通过。
目录离线卸载与恢复目录后的缓存重装均Completed，文件服务累计字节前后均490729542，新增制品流量为0；其它入口及终端保留。
当前来源vscode-cli-20261007；旧驻留包服务拒绝切换后，正常停止受管会话，再从已下载合集安装成功。
设备已安装APK为838211572字节，SHA-256 `9ddc8378bf7731f686b692e85f8ad03c1244cb78df2407f0c8474e759eab9ce4`。
完整合集安装证据、制品hash与服务传输字节见[应用中心验证](../../research/delivery/appcenter-direct-links-validation-20261004.md#安装与呈现证据)。
当前应用审核不因运输格式变化重新授予GPU、功能矩阵或Release结果。

复现：

```bash
python3 AppCenterServer/scripts/verify-bundles.py
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app imv --mode cycle
```

Android Release未在该范围验证，当前实验使用Debug。



换签需卸载重装，会清除app数据、rootfs和Linux home；重新安装离线环境。
当前测试来源与开发CA仅进入Debug，Release不继承；Release smoke仅做无probe receiver、非DEBUGGABLE等静态断言。
脚本不覆盖头显安装进度、布局、清晰度、空间交互或实际应用功能；公网供给配置完成后才能另验Release安装链路。

## 官方供给与其他应用分类

当前规则：全部仅列官方可下载入口；未收录本地desktop只列其他应用，按精确desktopId及实际pacman包所有权判断收录，同包辅助入口不继承官方分类。内置终端保留首页/开发，不计入全部。Vim的专门展示/图标/动作策略已移除，原始desktop与终端命令保留。

2026-10-07：最终Debug客户端1.0.5、targetSdk36、arm64，rootfs/overlay20260815，PICO OS6.2.0。主机Debug/JVM468项、Release JVM364项、服务端66项及模块边界通过；TODO133项与两个应用skill结构校验通过。Release JVM测试不证明Release APK或头显行为。

设备实际catalogAvailable=true，全部14个官方可下载入口，其他应用仅vim.desktop；内置终端为BUILTIN/DEVELOPMENT且不进入全部。官方下载及内置入口实际图标解码/绘制核对通过，Vim消费上游desktop图标，不再使用APK专门图标。临时用户desktop命名Firefox并声明Office/Graphics/Development，扫描结果仍为LOCAL/OTHER，未进入全部；随后精确删除并刷新，其他应用恢复仅Vim。最终基础smoke16.5秒通过，未运行共享窗口/GPU完整矩阵；同签名覆盖安装DATA_RESET=false，rootfs与home保留。

全部客户端版本清单核对：1.0.0/1.0.1各11个官方入口，1.0.2～1.0.5各14个，额外展示入口均只为平台内置终端；没有其它外部应用专门展示规则。生成器拒绝将无内置配方的本地入口添加为visibleEntries，且按精确desktopId及包身份消费分类、文案与动作策略；共包辅助入口不继承另一入口的审核或分类。构建审查将未匹配入口记为local-application；既有签名安装包与目录保持原字节，本轮未重新生成或发布Linux安装包。

头显中英文分类布局、搜索、详情返回及点击操作仍待用户目视；不授予应用新审核状态。原始证据保留在项目tmp/appcenter-source及tmp/appcenter-device-20261007-010804，临时desktop、设备请求缓存、验证脚本与固定APK副本已清理。

Debug复现：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
bash scripts/install-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --mode audit --selection AppCenterServer/apps/client-versions/1.0.5.json
bash scripts/smoke-device-linux.sh
```

Android Release未在该范围验证，当前实验使用Debug。



Debug与Release换签需卸载重装，会清除应用数据/rootfs/home并重新准备环境；Release smoke只检查非DEBUGGABLE及无probe等静态边界，不覆盖佩戴头显查看全部/其他应用、中英文分类布局、搜索、详情返回与打开操作。

## 应用中心静态清单与按需下载

2026-10-16按用户明确要求调整应用中心列表与服务的职责。Debug客户端清单1.0.39使用相同21个官方应用、原包版本与deepseek-harness-20261015-r3供给；APK SHA-256为aa8a335af77135c50ed76fc847c04c47eeb51a2cca4bf668a369c065169b836f。同签名覆盖安装保留rootfs、Linux home及用户应用资料，本轮不涉及Android Release或新增应用审核。

官方身份、分类、网站、许可与文案由配方选择清单生成并编译到APK；初始快照在本地扫描前就提供21个下载入口及内置播放器。后续只扫描实际desktop/包所有权合并安装动作，未知用户应用动态归其他应用；环境替换清除旧安装资格时仍保留静态官方卡片。浏览、搜索和刷新不请求服务器；点击安装后才由统一包管理路径取得并验证签名目录、精确版本直链和合集。目录或文件连接失败显示“服务连接失败，请检查网络连接后重试”，签名/版本等元数据错误显示“应用中心下载信息校验失败”；失败不移除卡片、不创建包提交。静态展示不授予远端下载信任，原签名、TLS及完整升级校验保持。

主机验证：82项目录、74项包管理、101项app单元测试及模块边界通过；32项配方检查通过，覆盖编译身份/网站/许可与下载注册表匹配、首次未扫描列表、无Linux环境、卸载后卡片保留、用户入口动态增删、旧卡片拒绝启动、环境替换与连接失败后重试。Debug构建通过，不重编Linux制品或改写已签供给。

真机验证预算为零Linux测试窗口、一轮Postman普通卸载/离线安装失败/恢复重装，不清个人资料；最终快照初始化补充后只针对最终APK做离线冷启动及未安装Remmina的一次失败反馈，不重复卸载和重装。实际客户端刷新前后目录服务健康计数完全相同，证明浏览未请求目录。移除配置中的目录USB reverse后，Postman普通卸载Completed，21个官方入口、22个全部条目及原其他应用列表保持；Postman动作恢复INSTALL。离线安装Failed且返回固定连接失败提示，列表与安装状态不变；恢复原转发后通过同一StoreController签名安装Completed、reindexFailed=false，Postman恢复OPEN。

最终APK在目录转发断开时同签覆盖并冷启动，首次只读state在本地扫描前即返回21个下载入口、22个全部条目，随后扫描正确恢复Postman已安装状态；未安装Remmina点击安装返回同一连接失败提示，官方与其他列表不变、服务器计数无变化。测试后由既有device.py精确恢复转发，Postman保持安装，未安装Remmina未被修改。最终管理窗口1760×1200实际PixelCopy显示应用中心全部列表、开发分类及Postman卡片，文字、图标和分类布局保持；此像素仅证明Android窗口内容，不能代替头显最终合成。设备回执已由公共入口取回并删除，临时报告与截图留项目忽略的tmp。

历史1.0.38及以前的“目录不可达时未安装官方卡片消失”行为不再适用于当前实现；早先服务恢复记录仅说明该次供给链路，不能替代本节的客户端修复。G0～G6、应用审核、账号功能、头显最终合成及Android Release范围均不因列表修复而改变。

---

[前篇：应用审核、入口与合集（1）](supply.md) · [后篇：初始化、版本与预装](startup.md)
