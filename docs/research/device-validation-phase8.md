# Phase 8：环境安装、补丁与升级恢复

## 公共执行入口、补丁模板及稍后继续使用静态交付

2026-11-05，P8-002。针对下述两个用户问题完成代码修订：初始应用、GPU及本地脚本补丁共用ensureProvisionSession，在actor gate内核对RUNNING、真实PRoot存活及控制输出连接后复用唯一会话；保留维护租约、真实退出与逐包提交，不以重启或改版本号绕过。脚本补丁对维护准入、会话、事务开始、暂存、apply和verify分别记录固定阶段及结果，异常诊断不写命令或文件正文，工作流不再将普通准备异常一律归因为默认应用未装完。

“稍后”改为CONTINUING_EXISTING，只读复核更新询问时的已提交旧版本、刷新目录并再次核对，然后进入UPDATE_DEFERRED允许继续使用；引导直接打开管理页，窗口恢复及前后台切换不重新询问。本次进程内保留暂缓决定，主动检查或新进程才再次询问。原始未完成初始化基线、异常版本或中断事务不因此获得继续使用资格，暂缓分支不下载或执行补丁、不调用新目标完成断言、不将更新标为SUCCEEDED。新增规格覆盖旧版本继续使用、未初始化基线拒绝、版本变化拒绝及迟到/重复确认。

配方构造增加scripts/new-environment-patch.py和environment-patches/templates/local-script-v1，固定身份、起点、apply/verify参数及双语进度；未填写实现显式失败且制作工具拒绝打包。scripts/initial-software/contract.py由制作与APK装配共用，核对版本、离线/保留规则、effects与operations、双语步骤及顺序。offline-initialization保留固定完整Host阶段，local-script-v1保留增量操作体；生命周期与记版由公共APK代码承担，不复制进各补丁。设备执行前将已校验成品内三份元数据与APK清单进行结构比较，忽略对象键顺序但保留操作/步骤数组顺序。两份已发布成品的元数据均与当前配方一致，未改成品、发布清单或基础rootfs；无需重制261103。

静态检查包括共用配方校验、两份现有最终归档内元数据核对、模板JSON解析/Python编译/Bash语法、Python源码编译、TODO和差异格式检查；全部通过。Debug assemble、checkModuleBoundaries及app/runtime-supervisor的测试源码编译通过，未运行JVM、Python或设备测试。构建曾遇到工作区并行修改未完成的WorkspaceEnvironmentMode引用及Kotlin增量缓存异常，最终使用-Pkotlin.incremental=false编译通过，没有修改其他任务的源码。引导样式检查为0错误0警告，继续使用现有PicoTheme、BasicAlertDialog、Button、Text及窗口背景，既有OnboardingSuccess固定颜色保留，没有增加组件、颜色、材质或悬停行为。

项目BOM为6.1.9，联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[WindowContainer生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)，核对ON_RESUME会随前台恢复触发，因此不能作为重新询问暂缓更新的依据；本轮移除该业务监听，沿用已有导航API。在线知识不能替代OS6.2目标固件交互证据。

最终交付[Debug APK](../../downloads/apks/SpatialStudio-environment-patch-and-defer-fb8ad5b648a92d19-debug.apk)为94203230字节，SHA-256为fb8ad5b648a92d1971847c56e1b77b82d2207e486bd05401a1015c68e273c3d2。APK环境清单/负载排除检查通过，经scripts/install-linux.sh --configuration Debug --apk指定固定快照并以--no-launch保留数据安装，设备安装APK摘要一致。有效供给为既有Debug本地testing及固定rootfs/补丁成品清单；未启动或重启应用、运行Guest、发起更新、注入输入、截图或清数据，没有Release构建/部署。

安装收尾只读发现，既有JSONL在UTC08:03:01接受261102-1，08:03:02.766468记录261103/upgrade-exclusions完成、耗时1404毫秒，08:03:03.507301记录catalog完成、17/17项。此时Host和Guest均为261103。Agent没有发起该更新，日志未绑定最终交付APK身份，因此只记录已有事务完成，不把它提升为最终交付版的复验。已有环境无需清数据或重跑；“稍后”原交互、窗口/前后台恢复不重复提示，以及全新初始化链仍待用户在适当环境手动确认。两项原问题保持待验证，G0～G6及Release验收状态不变。

## 稍后更新返回欢迎页并重复询问

2026-11-05，P8-002。用户报告发现更新后点击“稍后”返回使用前的起始页，随后仍出现更新弹窗。静态确认OnboardingPage在UPDATE_DEFERRED时将started清为false并将step重设WELCOME；EnvironmentUpdatePrompt的ON_RESUME观察器又对UPDATE_DEFERRED调用prepareExisting，重新生成同一更新询问。暂缓更新被错误绑定到重跑引导及前台恢复，而非继续使用已安装环境。本轮尚未主动复现，既有用户反馈与源码足以开始修正。

已按上节静态交付修正暂缓分支；用户反馈与旧代码明确对应，原交互尚未取得修订版复验。未授权Agent运行测试，不能将构建、安装或其它既有更新日志当作“稍后”交互通过。

## 清数据后初始化在261103补丁前失败

2026-11-05，P8-002。用户报告清空应用数据后重新安装，两次尝试均显示“环境安装或升级失败”。定位阶段仅经scripts/adb-linux.sh读取用户操作留下的JSONL、安装包身份、版本元数据及存储余量，没有启动或重启应用、执行Guest命令、重跑初始化或清数据；后续静态修订及仅安装见上节。定位时现存日志只覆盖清数据后的最近一次初始化，不能据此声称已取得两次独立失败记录。

目标为PICO Swan、Android16/API36、PICO OS6.2.0，build为20261030112520。普通应用com.zkwz.spatialstudio为Debug，versionName=1.0、versionCode=1、targetSdk36，已安装base.apk的SHA-256为8b697d871762728802359e0aad3d4e43965dc54fba81ad03b368d14236954520；独立initialization.networktest包的旧日志不用于本次结论。固定基础rootfs为20260815，目标环境链为260815→261102-1→261103。

设备JSONL的UTC时间07:28:34记录基础rootfs安装成功并进入READY；261102-1的overlay、configuration、默认应用、GPU及credentials步骤随后完成。07:30:34.851930开始261103/upgrade-exclusions，.852195～.852539出现一次session_start，.852869立即记录该步骤FAILED，累计约138.8秒、完成15/17项；没有该补丁的bash启动事件。261103成品已经过导入和安全解包，故障位于执行前。Host与Guest环境版本均为261102-1，没有pending事务或runtime/environment-patches目录，已激活负载仍为261102-1；存储余量超过800GiB，不支持将本次失败归为下载或空间不足。

源码与日志相符：GuestProvisioner.applyEnvironmentPatch无条件调用RuntimeSupervisor.startSession，返回false即终止；前一补丁的ensureInitialApplications已经启动唯一PRoot并保持RUNNING。SessionStateMachine.onStartRequest只接受STOPPED/FAILED，已有活进程或RUNNING状态会拒绝重复启动，prepareStartLocked因此返回空，startSession返回false。执行器将“已有会话，不能重复启动”误当成“无法准备会话”，尚未进入beforeWrite及补丁脚本就报告失败。重复从空数据走同一安装链仍会命中该逻辑。底层拒绝第二个会话符合单PRoot约定，责任在补丁执行器的复用判断。

工作流还将普通异常折叠为“基础环境已安装，但默认应用尚未准备完成”，并建议关闭包管理任务重试；本次默认应用已完成，该提示无法解释真实失败。修复应在补丁入口复用现有RUNNING会话，仅在需要时申请启动，并保留维护互斥、受保护命令退出检查和逐包版本提交；不得通过重启会话、吞掉失败或直接改版本号绕过。失败诊断应区分会话准入与补丁执行阶段，不记录命令或文件正文。

公共入口已完成静态修订并仅安装，见本页交付记录；安装收尾的既有事务日志及版本已为261103，不能继续将261102-1写作当前状态。完整初始化与最终交付版的原操作仍待用户复验，不清数据、不自动重放。Android Release不在本轮范围，G0～G6状态不变。
