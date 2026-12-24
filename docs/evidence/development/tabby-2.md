# Tabby 启动、依赖与配置（2）

[终端、编辑器与开发工具](README.md)

## foot终端提交限流导致退出

2026-10-23，PICO Swan / Android16/API36 / PICO OS6.2.0，固件build为20261013025840；设备APK为Debug、versionName=1.0、versionCode=1、targetSdk36，未用应用中心清单版本代替APK版本。已安装foot与foot-terminfo均为1.28.0-2，rootfs目录为20260815。用户报告终端闪退后启动被动监控，由用户触发一次故障；初始监控未创建、关闭或重建用户窗口，后续温和限流修复及安装范围见下文。本轮不涉及Android Release。

通过Debug当前窗口快照确认目标为内置终端，peer PID12425；持续采集应用JSONL、native JSONL、supervisor session stderr、相关Logcat及每5秒一次的同UID进程状态，不采集终端PTY、屏幕正文或按键正文。ADB最初查询超时，随后包装器启动服务成功，预检和四条日志流确认生效后才通知用户触发；不能把初次超时当作USB未连接的证据。

本次退出链路使用UTC时间，避免设备Logcat与开发机时区差异：

| 时间 | 直接证据 |
|---|---|
| 07:45:56.311 | 目标Host Surface销毁，native随后记录surface_detached；提交仍继续 |
| 07:46:11.213 | native发出client_protocol_error，错误码5004，detail为commit rate exceeded |
| 07:46:11.219 | 同一PID的client_disconnected明确记录wl_surface对象27的ProtocolError |
| 07:46:11.259 | supervisor记录目标guest_cmd_exit，exitCode=230；session stderr报Wayland Protocol error |
| 07:46:11.303 | Host关闭目标空间容器；同一宿主、PRoot与guest-init继续存活，另一foot及其SSH进程仍在运行 |

直接终止原因已确认：故障版本的合成器提交限流触发协议错误，断开该终端的Wayland连接，随后终端退出。退出后的Hangup属于后续日志，不能据此归因为SSH断联。旧策略把该客户端已归属窗口的toplevel、popup和subsurface提交合并计数，滑动一秒窗口超过600次即post_error；不是按显示帧数计数，也不是会话累计次数。原始监控没有逐次提交、surface构成或限流计数快照，尚未证明具体突发来源，也不能仅凭先前Surface销毁断定其造成提交突发。用户补充触发场景为持续输出或滚动终端。

[Wayland官方协议](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface)将frame回调定义为绘制与提交时机提示，wl_display.error为致命错误；600次阈值来自本项目自身策略，不能把合法提交突发当作协议错误。当前[commit处理](../../../native/crates/wayland-core/src/handlers.rs)保留完整协议状态及Smithay缓冲管理，已呈现窗口的超额重绘仅按根目标去重，由现有pacing timer读取最新surface树；首帧、关闭、隐藏、恢复及真实协议校验继续各走原有路径，帧回调仍完整归并并按节奏返回。[CommitRateLimiter](../../../native/crates/window-model/src/lib.rs)最多保留601个最新时间戳，每客户端限流诊断至多每秒一次，提交频率下降后自动恢复；不按应用名称放行，不再为超额提交发送post_error。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前运行架构 | 宿主与Linux主会话在目标退出后继续运行 |
| PRoot | 不改：本次证据不支持修改调用或信号语义 | Wayland协议错误与客户端退出有直接关联 |
| Linux公共环境 | 不改：不调整SSH或终端环境 | 另一终端及SSH继续存活，Hangup出现在错误之后 |
| 共享平台 | 修复：超额重绘合并到调度帧，保留连接 | 1201次提交、完整回调及最终像素通过 |
| 应用自身 | 不改：保留原版终端 | 合法提交突发不应被归为致命协议错误 |

采集入口为device_debug.py的preflight、windows与collect，以及经scripts/adb-linux.sh运行的被动日志流和进程快照；原始材料保留在本地tmp/spatial-device-debug/，不作为提交内容。达到一次复现的停止线后已停止监控并清理本轮诊断tail进程。随后用户要求改用温和策略并明确授权安装；覆盖安装会重启宿主及中断既有终端和SSH，不把初始监控的保留窗口范围当作后续安装事实。

修复版Debug使用客户端清单1.0.46、tabby-20261022-r1本地testing供给及匹配的冻结overlay，SHA-256为9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db。默认资产及默认清单与该供给不匹配时构建按合同拒绝，显式选择匹配冻结输入后assembleDebug、全部JVM测试及模块边界通过，共948项JVM与65项window-model测试；后者覆盖十万次突发的内存上限、诊断频率和静默后恢复。复用原安装证书对应的既有Debug密钥重新签署，非签名APK业务成员摘要逐项保持。最终APK与设备base.apk的SHA-256均为4acfa6acadb7eb52e776f5a954f8972aa5c47741abdae960ab527e02ffdb0d46，未卸载、清除数据或重装rootfs，普通终端启动与已有环境仍可用。

定向验证逐项执行，最多一个自有测试窗口：

- 新增guest-window-probe的commit-burst模式，在实际Surface就绪后点击发送1200个合法frame-only提交，再用独立缓冲提交最后一帧及回调，总计1201次；native明确记录client_commit_throttled、action=coalesce_render，未发生该客户端协议错误或断连，1201个回调全部返回。2151×1210的实际PixelCopy画面从四象限变为完整青色，最终PNG SHA-256为184b2db1fcd13bfc40f519a402f84164e27c2402e3211691d313f058ef32c4a5；稍后再次点击收到recovered回调，探针正常关闭。运行前按既有smoke流程将APK内同摘要探针部署到已有rootfs，避免旧探针缺少新模式。
- 通过正常launchTerminal入口启动foot，执行30秒合成持续输出，期间滚动，结束后Ctrl+C。六次进程采样均存活，2148×1200实际画面可见输出、终止标记及恢复的shell提示符，PNG SHA-256为1228c7bc0e38a5cae4b41fe8884eeb24669f67f0e620453d930207a2ef50c6e8；该窗口没有client_protocol_error，随后正常关闭。此场景未触发新限流诊断，超额分支由前一项独立证明；不把30秒合成输出等同于长时SSH或头显体验验收。

共享GPU与窗口回归未通过。复用当前安装包，未重复安装；rootfs、单PRoot、Smithay socket及Mesa rev17资产检查通过，但新探针没有获得有效Surface，Vulkan、EGL、方向和全屏映射检查失败，233.8秒后中止，未到后续完整窗口和开闭循环验证。日志有container_opened及container_size_requested，缺少surface_attached/toplevel_mapped；旧入口的失败重试累计了未映射申请，随后出现window_cap_reached。期间没有对应client_commit_throttled或client_protocol_error，不能将前置失败写成GPU、像素或新限流分支通过，也尚未证明具体宿主原因。

按本轮自有WindowId逐项停止9个探针，进程确认退出；恢复管理Activity前台后仅补一次方向探针准备检查，取得有效Surface，但该目标同时有window_cap_reached，随后准备关闭检查缺少正常收敛证据。补测立即停止，未再次执行整套矩阵；恢复前台不足以证明前次失败根因已解决。确认同UID只剩宿主、PRoot、guest-init和PulseAudio后，重启宿主清理本轮残留准入状态，保留持久数据。此问题保留在P6-011共享回归范围，不计为终端限流修复验收。

修复状态与终端完整审核分开，P6.3-001保持开放，长时SSH输出及管理员当前版本体验待确认；本轮不安排Android Release，不扩大既有G0～G6通过范围。原始专项材料及报告保留在本地tmp/commit-throttle-fix/，不提交。

## Tabby ARM64安装与SSH自检

2026-10-22，PICO Swan / Android16/API36 / PICO OS6.2.0；Debug客户端1.0.46、targetSdk36、rootfs20260815、runtimeId为arch-arm-20260815-overlay-v1。官方Tabby1.0.238 ARM64重封装为tabby-terminal1.0.238-1，应用中心开发分类可见，validation保持unverified；来源、许可、启动参数和完整签名供给见[供给记录](../../../AppCenterServer/docs/validation/tabby/README.md)。本轮不涉及Android Release，G0～G6状态不变。

统一供给为tabby-20261022-r1，380包、20完整合集及22下载入口。服务器172项检查通过、7项环境跳过，客户端82项目录测试、102项app测试及模块边界通过；首次APK签名冲突被拒后，复用与设备匹配的既有Debug密钥重新签署，全部非签名业务成员摘要保持，最终覆盖安装成功，未卸载、清除数据或重装rootfs。

通过实际应用中心安装请求完成HTTPS单合集下载及签名事务，最终Completed；目录来源、实际版本、512×512 APK图标和本地列表审计通过。设备主ELF SHA-256为1632f6728c74ab8cf81eadee8965e0c1fb806eda7d42ed10bbf1eec2adc08eef，与官方包一致。正常入口产生1000×750原生Wayland窗口，欢迎页、中文控件、四边及本地shell提示符实际可见；Command:TimedOut只表示命令持续运行，不替代画面证据。

第一次正常启动核对界面，自检配置从未挂载目录移到实际独立home后，再进行一次定向正常入口启动；最多一个Tabby窗口，内部使用本地终端和SSH两个标签页。SSH主机指纹与受控服务公钥摘要一致，保留主机校验并用临时Ed25519密钥认证成功，终端输入由服务端返回预期标记。逐键慢速调试注入触发重复，改为同一ADB请求内快速按下/释放后收发通过，未修改产品输入。实际终端PixelCopy PNG为1000×750，SHA-256为9ad3d4cd505208ae005c0e106d5939b2dd1e73357afef6eef060c343d08cd426；此证据不证明头显最终合成或实体键鼠。

ANGLE系统EGL显示初始化失败并退出GPU进程，frame_presented明确为L0；本轮没有添加软件渲染参数，不能通过GPU Gate。glasstron可选窗口特效初始化访问不存在的X11显示并报错，普通窗口与SSH仍通过；不扩展X11架构或伪造显示。SFTP、端口转发、密码/密钥环保存、实体输入、IME、性能长稳及管理员头显体验未验。

临时转发在等待主机确认时因30秒空闲限制中断，修正测试前提后同窗重连通过；所有自检窗口、连接配置、主机信任、设备与开发机密钥、SSH服务及专用ADB reverse已清理，标准应用中心目录/HTTPS服务和USB转发保持。用户其它配置、rootfs和Linux home保持，应用审核仍需管理员确认当前版本。

复查当前安装与正常入口：

```bash
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.46.json --mode install --app tabby
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.46.json --mode open --app tabby
```


### Tabby顶部加号与隐藏暂停诊断

2026-10-22，沿用Debug1.0.46与Tabby1.0.238-1，用户报告顶部“＋”卡顿；复用现有窗口，没有新开空间窗口、重装或清数据。初始界面为模板选择弹层，Escape可取消；设置页点加号创建本地shell。随后本地终端点加号、再点设置标签，截图持续相同，宿主已完整投递按下/释放，进程存活；不能由futex等待或静止画面认定线程死锁。

同窗当时visibility=0，宿主为focused=false、onstage=true、sighted=false，公共合成器对隐藏窗口暂停帧回调并发送Suspended。通过既有Debug入口短暂固定Visible，未增加点击，先前新增标签和设置页一起可见；PNG SHA-256为ddd43da0c877bfc2d4f2af648b1d2c899ad38221c78210b8a63abaf14eb01af1。固定在finally中精确撤销，后续正常可见状态画面亦显示结果；两个自建本地测试标签随后正常关闭，恢复原有标签与设置页，用户连接和配置保留。本对照只能解释此次Debug静止画面，正常头显可见状态下的原操作仍需同步证据，用户报告保持待定位，未修改产品代码、应用包或GPU默认配置。

本次访问[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[容器生命周期和状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)，访问日期2026-10-22，索引声明PICO OS6.1语料，项目使用SDK BOM6.0.0与设备OS6.2.0。官方分别定义焦点、完整可见及部分可见；文档不能独自证明本固件瞬时状态及其与用户卡顿的因果关系。详细分层建议见[应用运行记录](../../../AppCenterServer/docs/validation/tabby/performance.md#顶部标签按钮卡顿)，G0～G6及应用审核未提升。

---

[前篇：Tabby 启动、依赖与配置（1）](tabby.md) · [后篇：编辑器安装、终端与字体（1）](vscode.md)
