# USB 服务、公开仓库与目录切换

[安装、应用目录与供给](README.md)

## Debug USB 与公开应用仓库切换失败

2026-12-10 19:36 用户报告安装Thunar提示「无法准备包服务」。只读现场：当前Debug进程仍运行，唯一package-service子进程存活，受管appcenter-source仍指向本轮USB测试 `uri-associations-20261210-r1`。公开`apps-2026-11-26`仓库19:30已生成spatial.db与Thunar4.20.10-1包文件，包事务日志无本次Thunar提交、pacman无当前锁。`StoreController.ensurePackageReady`在下载准备后进入`GuestProvisioner.ensureProjectRepositoryLocked`；该函数在旧source与目标不同且package-service仍存活时明确返回false。现场与源码条件吻合，本次为Debug混合来源下包服务生命周期未切换，非Thunar包损坏或USB断开。现有保护不能放宽；产品修复应在空闲包事务租约内正常停止旧包服务，切换受管仓库，再启动包服务，保留正在运行的其他Guest窗口与单一PRoot。临时可由用户保存工作后完全退出并重新进入SpatialStudio，再安装Thunar；本轮未重启、重试、修改运行代码或清理缓存，仍待复验。

用户要求永久修复后，已准入的包事务通过GuestAppLauncher持有包服务互斥，在GuestProvisioner现有包写入租约内停止准确匹配的旧服务、等待RuntimeSupervisor真实Exit、切换仓库并启动新服务；同源复用，初次供给与非事务GPU前置仍沿用原路径，禁止活服务切源及真实包检查保持。Debug 1.0.61组装、模块边界及保留数据仅安装通过，四款USB标记保持；未启动APK或执行动态复验。原Thunar公共路径及混合来源往返待用户手测。

## 应用中心安装进度提示原位更新

2026-11-15，用户手动安装应用时观察到主窗口应用中心的底部消息栏随每次进度文案更新反复弹出/收起，期望首次弹出后保持同一消息。静态确认StoreSnackbar把phase/message/error及检查/刷新状态列为LaunchedEffect键，每次变化取消现有show协程并再次dismiss/show；Full的ModelSnackbar随取消清空当前消息，ModelPanel因此重新挂载并重播进入动画。

按[Compose副作用合同](https://developer.android.com/develop/ui/compose/side-effects#rememberupdatedstate)修订：提示归属只由包事务/启动反馈及其request编号决定，内容通过rememberUpdatedState读取最新状态。同次事务的进度、阶段、检查状态和终态原位更新，包事务终态4.5秒/启动结果3.5秒的既有独立收起逻辑保留；检查/取消/刷新按钮直接执行原业务操作，不先结束消息自身。Shared和Full共用调用方修复，不改变包事务生命周期，也没有新增或调整操作准入校验。

用户继续指出Shared提示位于窗口内，Full却显示在窗口外。静态确认Full的WorkspaceSnackbarHost使用BOTTOM外接锚点，中心Y为-parentHeight/2-height/2-bottomGapM，整个消息位于窗口底边外。现仅为Full消息设置既有ModelPanelPlacement：父窗Bottom与消息BottomCenter对齐，按当前密度向内偏移16dp；Scene继续按实时父窗与消息测量尺寸计算，阶段换行及窗口尺寸变化无需重开消息。保留面板动画、输入及退役路径，其余外接工具栏仍使用原BOTTOM契约。实现复用锁定BOM 6.1.9中的公开类型；2026-11-15读取的[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)属于6.2语料，[Augment合同](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)仅用于核对锚点/自身对齐/偏移语义，不作为固件动态结果。

Debug打包、模块边界及app/spatial-window-host回归源码编译通过，未执行测试；定向样式检查零错误、一项原有collectAsState警告，244项TODO及差异检查通过。94310556字节Debug经项目安装器保留数据`--no-launch`安装成功。Agent未启动应用、发起安装事务或注入输入；待用户手动检查Shared/Full连续下载与安装进度不重播弹出动画，Full消息留在主窗口内部底部、换行和调整窗口尺寸后仍向内留边，阶段及按钮变化原位显示，取消结果与完成/失败提示按既有计时收起。运行未验证，Release及完整安装/索引Gate不提升。

## 应用中心仅保留普通卸载

2026-11-01，目标B3110、PICO OS6.2.0、Android16/API36，默认客户端1.0.56及Debug。已删除数据清理/重置和卸载并清理的UI、确认状态、事务分支、APK生成策略、Debug入口、HOME清理工具和配方字段；只保留固定包服务的普通卸载，不新增用户数据处理。85项目录、78项包管理、128项app与82项rootfs共373项JVM、213项供给/服务（206通过、7项宿主条件跳过）、23项配置检查、Debug构建和模块边界通过；样式检查0错/3条既有生命周期提示。

最终Debug保留数据安装，已安装APK摘要0c5f9a64f75fe16fd15d5b2af3b24d8a25ed63b65aa4dab68ed563db627922f0与构建产物一致。通过既有管理Activity的导航状态进入已安装imv详情，PixelCopy实际图像1736×1200显示唯一“卸载”按钮，清理、卸载并清理、重置按钮均消失；没有执行卸载或新建Linux窗口，未读取用户文件正文，近期崩溃缓冲未见本应用新崩溃。图像为绑定管理视图的证据，不代表头显光学体验或完整卸载故障矩阵，后者继续按P6.1-008维护。

设备实际Tabby包为1.0.238-5，主ELF与本机已签标准包一致；当前24合集及独立Typora已上传GitCode，Blender排除，见[发布核对](../../../AppCenterServer/docs/releases/gitcode-release-audit-20261101.md)。数据清理字段不参与Linux构建输入，移除后所有现有主包输入摘要不变；公共平台分离为已固定的后续方向，当前v4仍保留数据库一致性校验。PAT、签名密钥和TLS统一采用.secrets持久路径，未重新生成或替换原签名信任。Android Release不在本轮范围。

## 应用服务空仓启动与错误反馈

2026-11-01，本轮默认客户端清单1.0.56、Debug及本地testing来源；APK条目保持固定，版本/包缺失与服务访问失败分开反馈，访问失败统一为“尝试访问应用服务失败”。78项包管理、133项app JVM测试、完整Debug构建和模块边界通过；服务器空仓、逐行警告、GitCode仅下载imv及原进程提供新增目录/HTTPS Range通过，详见[主机证据](../../../AppCenterServer/docs/releases/bootstrap-validation.md)。

本轮计划仅覆盖安装前的缺包和服务不可达反馈及恢复，不需要创建Linux应用窗口。执行项目标准入口`scripts/adb-linux.sh devices`报告当前配置ADB服务不可达，未获取设备build、安装新APK、操作应用中心或采集新崩溃/画面证据；设备运行未验证，P6.1-030保持进行中。没有修改设备数据或既有窗口，Android Release不在本轮范围。

## 应用中心本地服务与设备连接恢复

2026-10-29，用户从应用中心安装微信时提示未连接服务器。首次检查目录与HTTPS文件服务均未就绪，两份PID记录对应进程均不存在，目标设备已连接但ADB reverse列表为空。当前Debug使用开发机本地供给，APK编译清单可离线显示，不能据此判断安装服务在线；本轮先恢复既有服务和端口映射，不修改应用、信任或签名，不清数据、不换装APK。

诊断与验证预算为一次前置状态检查、恢复后一次微信安装路径检查，完整矩阵零次，最多复用一个管理窗口、不新开Linux应用窗口；原故障通过或出现新的确定性错误即停止同配置重试。目标设备固件6.2.0，现有Debug客户端清单1.0.51，供给为`pdf-readers-20261028-r1`，微信4.1.13.26-2；客户端开始检查为未安装。

恢复执行`python3 AppCenterServer/scripts/service.py start`及`python3 AppCenterServer/scripts/device.py`，后者按既有配置恢复Windows回环透传与双端口reverse，不改防火墙、TLS、目录或包签名。目录服务很快就绪，文件服务需逐个校验84个保留合集、合计约51.1GiB，超过启动脚本45次轮询的等待窗口；脚本报未就绪时，文件进程仍正常计算SHA-256，未重复启动或绕过校验，随后两项health均返回`ready=true`。首次PID记录不能证明进程何时或为何退出，不能把WSL重启写成本轮已查明原因；开发机环境重启和USB/ADB断开均需分别恢复服务或映射。

通过现有Debug的`app_center_install`调用相同StoreController安装路径，仅提交一次微信安装请求。目录服务记录一次安装链接请求，HTTPS服务发送785515412字节，与签名清单的微信完整合集大小一致；客户端最终返回`phase=Completed`、`appInstalled=true`、`error=null`及`catalogError=null`，原安装连接失败已复验解决。探针结果文件已精确删除，服务与设备连接保留供用户使用；rootfs、home及既有应用数据未清除，未打开微信或读取聊天内容，微信其它功能与管理员审核不因本轮安装通过而完成。Android Release不在本轮范围，既有G0～G6不变；恢复入口见[应用中心指南](../../guides/APP-CENTER.md#检查与维护)。

## Debug应用中心固定发布路由恢复

2026-10-08，用户报告应用不在分发服务中。本轮初始Debug应用中心返回catalogAvailable=false、discoverCount=0，USB目录和文件reverse均存在。GIMP尺寸修复交付APK固定glycin-owner-r8-20261008；目录服务已选择vscode-nosandbox-r6-20261008，实际HTTP检查旧固定catalog为404、新固定catalog为200，旧已签目录与12个合集仍在且可验签。服务入口只加载配置选中的单个发布，因此切换默认批次会撤销仍被客户端固定引用的路由；不是安装包被删除，也无需修改PRoot或应用启动配置。

服务从同一公开信任下加载最多64个保留的已签发布，各自继续提供固定catalog及精确应用版本install路由；/v1/testing/别名才跟随当前配置。启动完整验签和元数据核对，坏签名、符号链接、超限及不存在的选定发布拒绝；未知ID或版本仍404。客户端的固定ID、签名、有效期、本地身份和HTTPS校验未变，不改用最新别名，不跨发布混合依赖。

本轮未执行APK换装或数据清除。当前设备实际为Debug1.0.13，APK SHA-256为beda1242e8cd57c5108e1379399844241a53a08a2de42b878539ee1c1421785e，内置来源vscode-nosandbox-r6-20261008；GIMP修复APK与当前APK来源分别核对，不凭同名clientVersion推断为相同构建。只重启catalog进程，文件进程及USB映射保留。设备刷新恢复14个可下载入口，再经正常StoreController安装一次imv5.0.1-4：HTTPS实际传输491601700字节，签名事务Completed、appInstalled=true、reindexFailed=false，未打开应用测试窗口。旧、新两个发布各30个固定元数据路由及12个合集的HTTPS HEAD/大小/ETag通过，19项服务HTTP/签名/路径/切版测试通过。证据在tmp/appcenter-debug-repair/before.json、before-endpoints.json、installed-config.json、after-endpoints.json、installed.json、result.json及service-tests.log。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：设备网络映射及Debug访问能力正常 | 两个USB映射存在，刷新及真实下载通过 |
| PRoot | 不改：错误发生在Host目录请求阶段 | 旧固定目录HTTP404，未进入Guest安装事务 |
| Linux公共环境 | 不改：不重装rootfs或逐款补包 | 已签目录和完整合集仍保留 |
| 共享平台 | 修复：保留已签版本的固定服务路由 | 单发布加载在切版时撤销旧固定路径 |
| 应用自身 | 不改：保留原安装与启动契约 | imv正常签名安装完成，其他应用接口可访问 |

当前所有开发、诊断及安装实验使用Debug和本地testing来源，9个项目skill及其默认prompt、根规范与脚本规范已同步；自动Release换装交接要求与未执行的交接模板已删除。已实际执行的历史Release事实保持原范围，Android Release不在本轮验证和授权范围。本次不证明各应用完整功能或头显最终显示；只验证目录、合集可访问及一次真实签名安装。

## 应用中心USB访问链路恢复与启动检查

2026-11-03，用户报告从应用中心安装Thunar 4.20.10-1显示“尝试访问应用服务失败”。此前只读检查确认目录和HTTPS文件服务均ready=true，所选a1来源包含Thunar且合集存在、大小匹配；客户端配置的两个origin均为设备回环地址，ADB reverse列表为空，Windows回环转发进程存在。恢复映射后只确认映射记录，没有重试安装，不能记为故障已解决。用户确认电脑与头显不在同一局域网，保留本地调试USB访问，要求服务启动时验证设备实际可达性并自动修复失效链路。

本轮授权仅检查和修复USB应用服务链路，不启动客户端或Guest应用、不代用户安装Thunar；无需开窗。受影响检查为目录健康、签名目录及版本安装响应、HTTPS合集的有界Range读取；修复后执行一次故障恢复检查，达到证据立即停止。Android Release不在本轮范围。

实现：service.py start/restart先检查主机，再调用device.py恢复映射和Windows回环，并从目标头显的系统curl执行实际请求；status只检查不修复，host-only明确只管主机。启动失败返回非零并保留USB守护等待恢复。守护通过项目锁保持单实例，失败退避，映射存在但网络不通时只重建一次本项目链路；TLS/HTTP业务错误不会反复作为USB故障重试。未改APK、URL、目录签名、包字节或信任，未开放网络防火墙。

检查：13项USB恢复与启动路由回归、24项目录/HTTPS传输检查及测试供给脚本路由检查通过。真实头显获取HTTP目录及HTTPS健康、当前签名目录和版本安装响应通过，返回字节与已验签本机发布一致；可用合集Range返回206、1字节和匹配总大小。随后仅删除本项目两个反向端口并停止自有Windows回环转发，未重跑修复命令；守护在40秒预算内自动生成新转发进程、重建双端口，并再次通过头显HTTP/HTTPS及供给检查。其它转发与用户窗口未操作，临时公开CA已清理，服务和自动恢复守护保持运行。此次模拟链路丢失证明自动恢复，不等于已拔插实体USB测试，也不证明Android普通应用UID安装事务；Thunar原安装操作仍交用户确认。

依据：[ADB官方命令说明](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/user/adb.1.md)定义reverse的列举、创建及按端口移除；映射记录和主机health不能独自证明端到端可达，本轮以头显真实HTTP/HTTPS响应为准。清理守护用python3 AppCenterServer/scripts/service.py stop；该命令停止本项目服务，不清理用户应用数据。

2026-11-04，用户再次报告尝试安装应用时显示“尝试访问应用服务失败”，未指定应用。只读检查确认目录、HTTPS文件服务及USB守护均未运行，两个主机端口未监听；旧服务进程记录早于本次主机启动。由此判断当前直接阻塞为主机重启后本地供给未恢复；此前守护恢复USB映射的证据不包含主机重启自动启动，也不能证明本次具体进程的退出方式。已执行service.py start --host-only恢复双服务，启动就绪响应均为ready=true；按现有validated配置恢复Windows回环转发和本项目两个USB映射，保留environment-261103-20261103签名目录、证书及应用数据。未启动USB请求守护，未从头显发起HTTP/HTTPS请求、未启动应用或Guest、未执行安装或主机/设备测试；端到端连接和原安装操作待用户手动复验，故障保持待验证。主机重启自动启动及长期稳定仍未实现，不形成新的设备Gate结论，Android Release不在本轮范围。

---

[前篇：软件包中断与恢复](transactions.md) · [后篇：应用审核、入口与合集（1）](supply.md)
