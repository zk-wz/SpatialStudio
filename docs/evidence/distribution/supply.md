# 应用审核、入口与合集（1）

[安装、应用目录与供给](README.md)

## 多应用启动失败的现场区分

2026-10-08，最终Debug1.0.13、Glycin2.1.5-8、rootfs20260815，目标PICO Swan/API36。此前Thunar两次450/555ms后退出134、Firefox1.23秒后崩溃，首个致命链均为GTK主题图标经原bubblewrap提前退出并断言。当前共享签名库8正常安装且Parent/代理实际摘要匹配，独立正常入口串行验证：Thunar出窗并通过菜单打开Downloads，实际800×646 Surface目录变化正确，未重现旧致命链；本轮共享包含修复后的再次正常入口验证，工具栏图标恢复且后退有效；此运行段另有三次PNG kind=1、code=-15拒绝，未关联具体资源，不能据此猜测ICC或位深；缩略图D-Bus服务未安装的警告仍在，实际缩略图功能未验。未完成全部文件操作，不标完整应用可用。

Firefox157.0-2正常入口创建1600×1215浏览器Surface，工具栏实际可见，原图标断言未重现；新标签内容为空且子进程反复signal31退出，PRoot报告调用99、data=0、SIGSYS-blocked=0，VideoBridge IPC异常关闭。调用99为arm64 set_robust_list；拒绝具体来源尚需区分浏览器自身与继承过滤器，不能仅凭该信号宣称缺少内核功能，不放宽过滤或假成功。该路径独立于图像加载和封印适配，网页/媒体未通过。达到失败证据阈值后关闭本次自有窗口，未继续点击播放或反复启动。

VS Code修订5既有真实启动在setuid_sandbox_host.cc:166致命退出，约704ms、signal5；当前普通宿主UID、PRoot虚拟root和缺少user namespace不能满足真实SUID/root隔离。保留该保护配置的受限状态，解除条件为真实宿主隔离后端或用户明确接受限定降级，不自动改架构或追加关闭沙箱参数。图像修复不覆盖此问题。其余已测GTK消费者复用共享库与合同，但未逐款执行正常入口，不能把共享原语或上述应用结果推广为全部可用。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：原namespace/SUID隔离标受限 | 缺user/PID namespace，虚拟root无宿主权限 |
| PRoot | 待查：Firefox调用99的真实拒绝来源 | 子进程signal31，未伪造成功或吞掉信号 |
| Linux公共环境 | 修复：共享签名库8供给及代理退出 | 真实摘要匹配，三种安装图标及生命周期通过 |
| 共享平台 | 修复：有界复用和内嵌XML解析及CSS优先级 | 既有26项、新增11项及两款真实图标通过 |
| 应用自身 | 不改：不按应用关闭检查或切换主题 | Thunar/Firefox已越过旧图标断言，限制仍可见 |

本次证据位于tmp/glycin-device/及tmp/spatial-device-debug/：GIMP新建画布和笔点Surface、原图/包含包装像素对照、最终Thunar目录切换Surface、Firefox空内容Surface与调用99日志。独立应用入口串行验证，完整窗口/GPU矩阵未重跑；本轮GIMP及Thunar完成符号图标复验。自有测试窗口及临时Guest库/配置、Parent故障配置与FIFO转发已清理，标准本地服务USB reverse保留；其它应用审核及APK Release分别维护。

## 已测应用兼容改动复核与暂时回退

2026-10-07～08，PICO Swan、Android16/API36、PICO OS6.2.0、固件20260929123621、rootfs20260815；Debug客户端1.0.7，供给compatibility-audit-20261007，共享入口包2.0.5-6。按用户要求复核GIMP、Chromium、QQ、LibreOffice、VS Code及其它已测入口的初始错误、历史改动和当前实现；[完整复核](../../research/apps/application-compatibility-audit.md)保存逐款判断及上游链接。

|范围|当前证据|
|---|---|
|撤回部署|真实bwrap恢复，SHA-256为3016d82c88481eeb15c1145ea82a591b11890faa6e957635b75bc148a1701e45，与当前包mtree匹配；compat/local direct-exec shim删除。浏览器默认关闭沙箱/忽略黑名单与Firefox content/sealing禁用撤回，LibreOffice恢复原始启动器，mkinitcpio exit0替代删除|
|实际程序|PackageService完整签名事务Completed、reindexFailed=false；code1.140.0-5、imv5.0.1-4及共享入口包2.0.5-6实际安装。code CLI不存在no-sandbox/disable-gpu-sandbox/ignore-gpu-blocklist，保留Wayland配置。CLI SHA-256为9c554a9e5c8c81095d7cffec04a5ff4fbd7b0b2b1577f457d8a3e28eb0abee3b，imv-wayland为2afbe18f1c28864a677f1ee7c764e14925677e774144b34b24093a2b1867c1f2，均匹配已验签包payload；源代码锁不应用imv倍率补丁|
|真实namespace|旧setns(-1)及unshare mount/net曾返回0，但对象不变且仍能访问原网络。0006撤回后setns无效FD为EBADF，unshare user为EINVAL，mount/PID/network为EPERM；ARM64五项namespace回归和七项SIGSYS回归通过，核对父进程完成标记|
|真实memfd|0007撤回Qt/PHP/apk名称特判；ARM64四种名称均创建与封印成功，封印后pwrite被EPERM拒绝；普通及Qt名称共享RX mmap成功。内核能力存在，不能笼统写PRoot不支持封印；Firefox只读重开/父子判据问题见独立根因节|
|LibreOffice原启动器|--version因/proc/version stat EACCES退出1。保留实际失败，不替换helper、不fake root权限或关闭保护|
|共享供给校验|旧客户端仅检查一个合集，拒绝完整升级计划中的另一应用；只读原计划精确为code5、imv4和入口包6。修正后只重验同一签名目录下精确版本的已缓存合集，核对重叠成员/摘要，原PackageService完整事务通过；缺缓存/未知包/目录漂移仍拒绝，未实现未缓存跨应用合集自动准备，任务P6.1-024开放|
|主机及构建|原生/PRoot加速/普通ptrace三路径的SIGSYS、namespace及memfd检查通过；包缓存校验包含缺缓存、损坏、版本错误、取消和目录漂移的Debug/Release单测通过。runtime迁移、目录/启动参数、窗口分数滚轮、app及模块边界检查通过；此处Release单测不代表Release真机安装|
|数据与预算|三次成功Debug覆盖各对应不同源码改动（保护回退、memfd语义、共享供给校验），均同签名且未卸载或清数据。一次构建未沿用项目Debug签名导致安装被拒绝，修正环境后覆盖，不用卸载处理。完整窗口矩阵0次，图片测试应用0次；新增memfd后不重跑已通过的namespace/SIGSYS，最后只核验包文件|

最终Debug APK SHA-256为b33bea34342122685628e910e2120f1f06fcfe1cdbee65edfdc33c505c18944a；PRoot0005/0006/0007原始构建SHA-256为338dc106def699cca0563357bdd81f914045fbfccbf7e899f984aaef4e8e1fee，BuildID为ed461a5462b78de74d04a7a151d8f54e741ede14。项目pacman配置实读不含DisableSandbox且签名Required。rootfs/home/现有应用数据保留，临时Guest探针及结果文件精确清理；脱敏结果在忽略的tmp/application-compatibility-audit/，不保存用户文件正文或凭据。

未证明：恢复保护后的各款实际功能、QQ未安装情况下厂商其余代码、完整namespace与安全隔离、Chromium实际GPU、Firefox剩余SIGSYS/图形及封印后端保护等价、实体滚轮完整单位与v120微小输入、Moonlight闪白/硬解、Remmina互联阻断机制、长稳、头显与Release。受影响启动profile重新标unverified；旧配置人工确认不授予新配置通过。当前普通应用UID未获得namespace能力，PRoot路径/fake UID不能授予真实内核权限，0006仅如实反馈；确切内核配置或拒绝规则仍不能仅凭errno断定。

Android Release未在该范围验证，当前实验使用Debug。

## 应用使用说明清空

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，VS Code 1.140.0-4、imv 5.0.1-3。按用户要求清空这两个配方的usageInstructions，并删除imv英文说明；默认说明留空，仅在用户明确指定该应用的说明内容时准备文案及翻译。已有详情逻辑只在说明非空时显示章节，未改安装包版本、启动规则或应用审核状态。

|检查|本次证据|
|---|---|
|主机|Debug构建、23项配方测试、78项目录测试、模块边界与skill/TODO校验通过；所有客户端版本生成的VS Code/imv说明为空|
|APK|clientVersion=1.0.6，两个入口usageInstructions均为空，翻译资源无残留说明；沿用项目内Debug密钥，签名与16K对齐通过，重新签名前后所有非签名成员hash一致|
|安装与数据|同签名覆盖安装成功，没有卸载或数据重置；rootfs/overlay 20260815为READY，AppStream元数据存在，未执行pacman -Syu|
|实际目录|一次app_center_refresh回执catalogAvailable=true；已安装和发现列表中的com.microsoft.VSCode.desktop与imv.desktop均为usageInstructions=""，版本分别为1.140.0-4和5.0.1-3|
|基础smoke|16.2秒通过，断言targetSdk 36、arm64-only、Debug probe及离线环境；完整GPU/窗口矩阵0次，Linux测试窗口0个|

安装APK的SHA-256为1068e996c942b2f1f9aeb1962fa76f827c96834da991467678e7e3fd621b2fb5。构建、APK核验及脱敏目录字段保存在忽略的tmp/usage-instructions-install/；设备上的本次Provider结果文件已删除。Debug复现从仓库根目录执行：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.6.json assembleDebug :app-catalog:test checkModuleBoundaries --console=plain)
bash scripts/smoke-device-linux.sh --configuration Debug --loop-count 1
```

本次未运行Release，也未佩戴头显检查中英文详情；用户仍需确认两款应用详情不再显示使用说明标题和正文。

## 离线与应用供给

foot由APK离线资产提供，额外应用由本地签名目录及独立HTTPS文件服务提供固定版本。
当前服务与应用版本见下方对应供给记录；共享入口规则包随客户端版本锁定。
管理员确认十一个下载入口及内置foot可用，Firefox 157.0-1与QQ 3.2.34-53644完成可用性确认；自动矩阵、GPU/安全/性能
和Android Release按实际范围分别维护。当前版本、安装与图标证据见
[应用中心验收](../../research/delivery/appcenter-direct-links-validation-20261004.md)。

## 应用版本配方与 imv 供给

2026-10-06，PICO Swan / OS6.2.0 / Android16，Debug、targetSdk36、arm64-only。
imv上游5.0.1，项目包5.0.1-3，已通过管理员验证；当前供给见[单应用合集](supply-2.md#单应用完整依赖合集安装)。
APK安装保留应用数据、rootfs及home；当前管理页APK、构建与smoke结果见[管理页面](../home/manage-2.md#spatialstudio管理页面)。
应用展示display随APK生成，含简短描述、详情简介、独立版本与空说明；
在线/离线消费同一本地配置，本机包版本读取通过。空使用说明不渲染标题或正文，头显目视与Release未验。

Gradle与服务器使用同一版本列表；当前配方、入口和冻结成员见
[当前供给](../../research/delivery/appcenter-direct-links-validation-20261004.md#当前供给)。
imv签名安装样本的目录准确字节、成员hash及base/overlay核对通过，
主机检查、构建与设备结果分别记录在[安装与呈现证据](../../research/delivery/appcenter-direct-links-validation-20261004.md#安装与呈现证据)。

imv仅在鼠标分支使用`pow(1.04, -dy * 0.05)`，直接调用浮点缩放接口；键盘和公共Host输入
不改。补丁结构、git apply正反检查、真实AArch64、项目OpenPGP包/仓库签名均通过。
独立包89344字节，SHA-256 `9892c9917de5617fa107d6d1728952cdc4889b977e50ae0f4ed1ad4156fb96a2`。
实际设备imv-wayland与workspace构建ELF逐字节相同，ELF SHA-256
`c9dc28cc1e5e546d766423362f8d0ea588ba4c7164723f2eec6ea39fa92c1b3f`。
编译工具：GCC16.1.0、Meson1.12.0、Ninja1.13.2、wayland-protocols1.49-1；冻结运行依赖
由本机配置的验签快照提供，工具版本与补丁回执随包记录。

客户端安装/启动/卸载规则固定在APK，当前按应用ID和精确版本下载唯一完整依赖合集；
安装、缓存与来源切换证据见[单应用合集](supply-2.md#单应用完整依赖合集安装)。

通过现有RuntimeProbeService结构化argv打开雪山JPEG，当前4032×2268图像在1600×900
Surface有真实像素；截图SHA-256 `6962c8a84dcdc05814badcb0a8558d49084e4c6aa03557111f22754b081cffbc`。
PixelCopy只证明Android实际Surface内容，不证明头显最终合成、完整缩放范围或鼠标舒适度。
管理员确认imv当前鼠标缩放灵敏度0.05已解决突然放大过快的问题，当前版本通过验证；反控偶发单格无可见缩放为管理员接受的当前使用表现。
当前供给应用及其版本的确认范围见[应用验收表](../../research/delivery/appcenter-direct-links-validation-20261004.md#当前应用验收)。
本节自动构建、安装与像素证据保持各自实际范围；Release另行验收。

复现：

```bash
AppCenterServer/apps/imv/build.sh 5.0.1
# 发布时在本机配置选未使用的新release ID，保持同一版本列表与冻结输入：
python3 AppCenterServer/scripts/build-release.py
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --app imv --mode cycle
scripts/launch-guest-app-linux.sh /usr/bin/imv <guest可读测试图片>
```

应用源/编译/sysroot/包在 `AppCenterServer/apps/imv/workspace/5.0.1/`，APK在标准Debug输出，
局域网配置与证书私钥只在项目忽略目录；目录/文件服务和已安装应用保留供使用。
Release未构建或安装，当前实验使用Debug。

## Chromium普通简介与独立红字提示

2026-10-14，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only。匹配wechat-center-20261014-r2签名供给及客户端清单1.0.32，最终Debug APK 842343657字节，SHA-256 `1ea8b843aead5054e28f1caf1651c55d63a457ee9409352b5124a0be27810d1a`；同签名覆盖安装并保留rootfs、home、账号和偏好，未重编或发布Linux应用合集。Chromium包153.0.8010.36-5及既有启动/审核状态保持。

普通description依[Chromium官方介绍](https://www.chromium.org/Home/)归纳为开源网页浏览器的用途和安全、快速、稳定的目标，不混入特供解码能力。按用户指定文案，在简介下方独立显示“特供版提升了解码能力，支持硬件解码”；中英文通过display.notice及客户端翻译同步。notice为有界可选文本，配方生成、APK解析、精确desktop/包身份合并及本地翻译完整传递，空值不显示；本地无关入口不继承官方提示，离线已安装入口保留本地文案。

详情使用与Slack社区客户端说明相同的StoreDetailNotice组件，字号14sp、颜色#925D60。最终Debug从正常应用中心工具分类进入Chromium详情，1760×1200的管理窗口PixelCopy确认普通简介与下方独立红字按序呈现；同一管理窗口进入Slack详情核对社区客户端红字样式保持。实际app_center_refresh输出确认Chromium的summary仍为网页浏览器，description与notice独立，全部20项包含19个下载入口及内置播放器。

31项配方测试、84项目录测试、99项app单测、模块边界及Debug构建通过；额外检查notice生成及256字符/类型边界，展示变化不改变软件包构建输入摘要。只复用管理窗口，未启动Chromium/Slack或执行播放、卸载、重置，不将展示更新作为新硬解/性能/GPU证据；本轮不安排Android Release。普通简介的资料访问2026-10-14，红字能力依据既有[特供版硬解验证](../browsers/frames.md#chromium特供版商城供给与硬解完成)。

本轮截图、目录结果、构建/安装日志只留在忽略的tmp/chromium-store-notice，设备cache副本已精确清理，管理页返回全部。PixelCopy证明实际Android窗口像素，头显最终合成仍由用户体验确认。

## 应用中心打开能力、全部顺序与文件选择对话框

2026-10-06，PICO Swan Android 16/API36、PICO OS 6.2.0、Arch rootfs 20260815，
客户端1.0.4 Debug APK SHA256为
`17f285636c47b105b00487f65007fbfff6a71afa80241d7dc949d12356b0f29f`。
同签名覆盖安装前确认无Linux窗口、生产停止结果STOPPED；安装后核对设备APK hash，
未清app数据/rootfs/home。Linux包与直链release保持vscode-moonlight-remmina-r2-20261006，
本次只修改APK动作/展示配置，不重编Linux包或覆盖已发布签名。

客户端storeOpenPolicies按desktopId及包身份独立控制中心打开能力，imv卡片与详情
显示禁用的“打开”；未安装项同时保留安装操作。策略不更改图形应用文件关联、启动argv、
窗口识别或审核状态。基础终端命令保留在系统环境，未收录有效desktop归其他应用。

已验证：

- 服务/配方54项测试、catalog 71项单测、客户端构建/JVM测试与模块边界检查通过。
  覆盖安装能力保留、离线策略、精确包身份、旧卡片拒绝及文件/窗口目录独立。
- Debug基础smoke16.7秒通过；当前完整16入口及全部图标实际解码/绘制核对通过。
- 真机实际libraryItems顺序以Thunar、Firefox开头，以QQ、Moonlight、Remmina结尾。
  imv为openFromCenter=false、launchable=false、action=NONE；调用实际StoreController.open
  返回Rejected:ENTRY，未创建Linux窗口。原有六个C源码测试文件保留。
- 原imv desktop保留Exec=imv %F及image MIME声明，文件关联未修改。本轮没有重新运行
  Thunar图片点击流程，沿用此前imv实图验证范围。
- 设备包及desktop枚举仅发现Thunar 4.20.10-1作为独立文件管理器，GTK3为1:3.24.52-1。
  未安装Nautilus/Nemo/Dolphin/PCManFM/Caja等其它文件管理器，也未安装xdg-desktop-portal。
  VS Code通过Electron原生文件/目录选择对话框接口打开文件夹，不是独立预装文件管理器；
  [Electron说明](https://www.electronjs.org/docs/latest/api/dialog)及
  [VS Code调用](https://github.com/microsoft/vscode/blob/main/src/vs/platform/dialogs/electron-main/dialogMainService.ts)
  支持接口关系。GTK具体后端由现有安装状态推断，本轮未追踪其内部调用栈。

当前无遗留测试窗口，不更改预装边界。头显卡片/详情中禁用按钮外观、未安装双按钮布局、
点击手感与图片“打开方式”完整操作仍待用户确认；Release未构建、安装或执行。

Debug复现（运行窗口正常关闭、会话安全停止后安装）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.4.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.4.json --mode audit --app imv
```

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release签名冲突需要卸载重装，会清除app数据、rootfs和Linux home，须重新准备
rootfs/overlay及应用。Release smoke仅断言无probe receiver、非DEBUGGABLE等静态项，
不覆盖实际打开/安装/卸载、文件关联、空间位置、透明边缘、清晰度或头显交互。

---

[前篇：USB 服务、公开仓库与目录切换](repositories.md) · [后篇：应用审核、入口与合集（2）](supply-2.md)
