# LibreOffice 恢复与图像解码（1）

[办公、文献与桌面工具](README.md)

## LibreOffice恢复弹窗裁切与输入诊断

2026-10-16，用户报告当前LibreOffice弹窗无法点击；复用现有Debug窗口取证，未关闭用户窗口或清除配置。PixelCopy实际805×360画面显示文档恢复对话框，右侧说明与底部按钮被裁掉；这不证明应用主线程卡死。当前唯一有效Surface的peer仍为同一办公进程，恢复子窗口已通过显式parent迁入父容器。

事件显示父窗自然尺寸805×295、宿主最小高度360；子窗请求923×543后以临时溢出扩展父Surface至923×543，随后container_interactive重新应用父窗805×360边界，实际Surface缩回805×360。精确点击恢复列表复选框后，实际画面更新为未勾选；随后再次点击恢复原勾选，未执行恢复或丢弃，证明当前应用仍处理输入。共享宿主的迟到交互回调覆盖临时边界是已确认缺陷；修复后的实体点击与头显恢复流程已由用户确认正常。Android Release不在本轮范围。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前权限与窗口接口 | 现有容器可扩展至子窗所需尺寸 |
| PRoot | 不改：暂不修改调用和信号语义 | 当前没有Guest独有系统调用失败证据 |
| Linux公共环境 | 不改：保留套件及恢复数据 | 实际恢复界面已绘出 |
| 共享平台 | 修复：保留窗口所属的临时边界状态 | 溢出扩展后被交互回调恢复旧边界 |
| 应用自身 | 不改：不跳过文档恢复 | 尚未证明应用自身无响应 |

共享窗口层将自然约束与临时子窗目标分别保存在窗口所有者中，焦点回调、重复自然尺寸更新和Activity重建均消费当前有效边界；旧Surface尺寸与普通父窗resize不取消子窗扩展，只在合成器明确恢复时撤销。72项窗口模块单测（含三个临时尺寸事件顺序回归）、模块边界及Debug构建通过，匹配本机既有供给的客户端清单为1.0.42；修复APK SHA-256为a8b238b5ad93ebc5759f410bc88dbabd5064a75c4a239c74a17bfbb5a9ca84b5，用户授权后已同签名覆盖安装，dataReset=false，未清除Linux环境、配置或恢复数据。可复现入口为`python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.42.json --app libreoffice-writer --mode open`；共享回归为`bash scripts/smoke-device-linux.sh --apk tmp/libreoffice-dialog/app-debug.apk --full --quick --loop-count 1`。正常应用中心Writer入口重现恢复流程：先请求805×360，再为显式子窗扩展到923×543；迟到container_interactive仍应用923×543边界，当前Surface快照确认扩展尺寸保持。实际鼠标在12:40:16.777Z和12:40:17.874Z产生正常按下/松开事件，宿主与合成器按键去重均保留成对投递；随后恢复流程退出并进入正常Writer，期间未注入调试点击。恢复窗和Writer在抓取像素前均已由现场操作关闭，未取得本轮对应PNG；用户随后明确确认头显恢复弹窗已能正常点击并继续进入文档，原故障标已解决，不扩大为完整办公审核。最终固定APK的一轮完整Debug回归62/62通过，用时182.7秒，覆盖rootfs/overlay、单PRoot/Smithay、Mesa26.2.2 Turnip/Zink L1、方向、全屏、自然尺寸、显式parent、popup、subsurface及关闭，开闭循环为1；两次覆盖安装均未清数据，结束后实时窗口快照为空，自建窗口均已收敛。

2026-10-16联网读取[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[尺寸接口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_调整-windowcontainer-的尺寸与材质背景.md)及[生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)，索引声明PICO OS6.1语料，项目SDK仍6.0.0。官方资料只证明像素尺寸接口和交互生命周期，不证明OS6.2.0实际回调排序；本次排序与裁切结论来自当前Debug真机事件和PixelCopy。未新增或替换SDK接口。

## LibreOffice启动链与历史配置复核

2026-10-14，按用户要求实施启动修复，先在Debug客户端1.0.30及供给libreoffice-startup-20261014-r1完成签名升级，后与微信部署合入Debug客户端1.0.32及供给wechat-center-20261014-r2；LibreOffice26.8.0-3（主程序仍为26.8.0.3）、GTK3 1:3.24.52-1、Glycin2.1.5-8、入口包1.0.30-1和rootfs20260815。同签名覆盖未清数据，安装记录保持；应用中心标准签名升级Completed且reindexFailed=false。用户接受此前必需的内部沙箱关闭，当前PNG/SVG后端未恢复原namespace依赖，也未替换系统bwrap。正常办公验证范围在本节末尾维护。

历史成功配置来自Git中的24b4cfc预检及8376585的父版本：早期26.2.5-2和后来26.8.0-2均选择`SAL_USE_VCLPLUGIN=gtk3`、`GDK_BACKEND=wayland`，普通Guest UID1000，中文环境`zh_CN.UTF-8`。Writer、Calc、Impress分别传`--writer`、`--calc`、`--impress`，包装器直接执行`/usr/lib/libreoffice/program/soffice.bin`，收到退出81时至多重试一次。旧公共Glycin包装替换bubblewrap并直接执行loader，跳过其namespace隔离；这不是LibreOffice自身的`--no-sandbox`参数。当前GTK3/Wayland和三个入口参数仍保留，10月7日兼容复核部署撤回了直启及旧图像沙箱绕过；Git在8376585中保存该变更。

| 检查 | 初始26.8.0-2诊断结果 | 结论范围 |
|---|---|---|
| 应用中心目标包装器 | `/usr/local/bin/lowriter`、`localc`、`loimpress`均不存在，主包已安装 | 初始结构化入口指向缺失程序；修复后正常入口另见后文 |
| 上游入口及实际文件 | `/usr/bin/libreoffice`为指向Guest绝对路径的软链接；目标soffice脚本6621字节，主程序67720字节 | 宿主`test -f`跟随该链接失败，不是Guest主程序缺包 |
| 原启动器版本查询 | `/usr/bin/libreoffice --version`退出1，报`/proc not mounted` | 还未到办公界面、图像解码和空间呈现 |
| 不显示启动图的版本查询 | 增加`--nologo`仍退出1，报告同一错误 | 该参数不能修复挂载检查 |
| 主程序版本查询 | `soffice.bin --version`退出0，输出26.8.0.3 | 仅证明主程序可加载和查询版本，不证明GUI可用 |
| 同一真实UID的宿主与Guest对照 | 两侧均拒绝`/proc/version`；Guest stat为EACCES/13；两侧`/proc/self/stat`元数据可访问 | 拒绝不是PRoot单独产生，不能靠虚拟root补权限 |
| 真实procfs检查 | 宿主和Guest的`statfs(/proc)`均成功，类型`0x9fa0` | `/proc`真实挂载；单个受限节点不能代表未挂载 |

包装器丢失归公共供给检查：`GuestProvisioner.stageAppWrapper`在宿主对拼接的Guest路径使用`File.isFile`和长度检查；改为检查`/usr/bin/libreoffice`后，其Guest绝对软链接被按宿主根目录解释，检查失败后删除小包装器。修复按Guest根目录解析真实目标并处理链接边界，保留卸载后清理和存在检查。当前公共检查通过GuestProgramPath解析绝对/相对链接及PRoot本rootfs链接，拒绝循环、越界、缺失和不可执行目标；以非空可执行文件替代4KiB体积阈值。五项路径回归与完整supervisor模块单测通过，最终Debug三个包装器均存在且版本查询退出0。

原启动器的第二处错误归LibreOffice检查语义。[26.8.0.3上游start.c](https://raw.githubusercontent.com/LibreOffice/core/libreoffice-26.8.0.3/desktop/unx/source/start.c)用`stat("/proc/version")`判断proc挂载，所有失败都报告未挂载并退出；检查位于启动主程序前，`--nologo`和`--headless`不抑制它。补丁以真实procfs类型检查替代该节点存在检查，保留检查失败、非procfs和真实权限错误的反馈，以及原启动器的Java初始化、单实例转发、信号转发和退出码重启。这是应用源码的机制修复，不需要伪造`/proc/version`、在PRoot吞EACCES或只提供直启参数；该补丁已编译、签名并经标准事务安装；实际检查函数的有效挂载、缺失、拒绝和错误类型四项主机检查通过，最终Debug仍拒绝version节点但三个上游包装均成功查询版本。

沙箱问题单独判断：旧配置关闭的是Glycin loader保护；当前2.1.5-8已为PNG/SVG配置真实宿主隔离后端，其共享验证见[公共隔离解码](#公共隔离解码与运行边界)。最终Debug的三入口已显示实际界面与工具栏图标，Impress模板缩略图也正常，没有恢复旧bwrap直执行shim；其它格式和完整办公功能仍按各自证据判断。若实际仍依赖此前的沙箱关闭，按本轮用户接受范围恢复并记录具体作用域；不能误套Electron的`--no-sandbox`，也不能把保护状态改变当作已补足宿主namespace能力。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不从普通应用授予受限proc或namespace权限 | 宿主和Guest同样拒绝version节点，procfs真实存在 |
| PRoot | 不改：不伪造version节点的元数据或成功 | 原生同UID对照复现拒绝，无Guest独有错误 |
| Linux公共环境 | 不改：保留已安装套件及共享解码供给 | 主包存在，主程序版本查询成功 |
| 共享平台 | 修复：按Guest语义核验启动软链接目标 | 宿主检查失败删除三个实际入口包装器 |
| 应用自身 | 修复：用真实procfs类型判断挂载 | 上游将单节点EACCES等同未挂载 |

源码归档固定官方26.8.0.3，SHA-256为42116e256933aa575974e420ffa04f7cd7096f4b7ca5d0907ddeaf2a07f68f94；编译器为aarch64-linux-gnu-gcc16.1.0-1，仅重编同版本上游oosplash并保留Java、pagein及启动图。安装包SHA-256为aa44902c4a9fac2456eb4a787e4f8986aa1f37cfbadb7e2d98db965db9361efa；与原包逐成员比较，11663个文件或链接不变，仅启动器、包元数据和构建记录改变。最终设备oosplash摘要1fcef39d8fa13e2e15965515a4acb334a97cdda512d8a1f2677dad34e859cd9f与构建产物一致，bubblewrap仍为真实ELF。

初次1.0.30 Debug APK SHA-256为43cc1ba3de84a246a9d55f405c916e14bc973534c9888f356d01598b42c24473；构建243项任务与模块边界通过。供给包含372包、16个完整依赖合集和18个下载入口；CLI仍由普通Guest UID1000执行，三个包装器退出0。HTTPS文件服务启动校验343个历史合集约205GB，初始健康等待未就绪，未重启或跳过校验，完成后两个服务健康及标准USB转发通过。

三个正常应用中心入口的调试同步回执均为Command:TimedOut，随后仍创建有效Surface；不将等待超时当作启动失败。Writer在1.0.30完成独立测试文档编辑、ODT保存、新进程重开及PDF导出；ODT含测试标记，PDF头尾及8568/12387字节文件检查通过。1.0.32正常Writer入口、中文样本呈现、保留中文并追加合成标记后另存为均通过，未覆盖共享原始测试素材。用户明确所有现有输入均为可关闭的测试内容。

临时版本检查脚本、Guest回执及ADB staging已清理；初始诊断结果位于项目tmp/libreoffice-startup-analysis，当前编译、供给和运行证据位于tmp/libreoffice-fix。所有本轮办公窗口均已关闭，独立测试文档目录、临时输入脚本及重复源码子集已清理；未清套件配置、rootfs或原始共享测试集。版本查询、安装和共享消费者证据不扩大为完整办公审核。

最终1.0.32 APK SHA-256为fe8c98f87fa823217e595d65c8b6c31ce73b5196dfddd5c007f0bc34d1560e90；已安装oosplash摘要保持，三个包装器仍可执行，bubblewrap仍为真实ELF。Calc初次启动检查受到并行同签名部署重启影响，只补本入口启动一次；最终正常入口、19+23=42及ODS保存通过，实际ZIP内同时保存公式和数值42。Impress正常入口、图像模板选择及ODP另存通过；播放窗初次采样时目标消失，未将该次写为通过；补核保存后的ODP，新进程显示中文页面，F5播放的1249×789实际Surface正确，Esc返回编辑窗通过。后台visibility=0时PixelCopy曾取到旧帧，通过既有窗口管理显示Writer后当前中文页面更新正确；未把旧帧当作文档加载失败。Calc重开后实际1120×660 Surface显示42；最终受影响工作流取证完成。

本轮只覆盖上述受影响工作流，没有完整窗口/GPU、安全或性能矩阵；中文IME完整流程及头显最终合成待单独验收，三个入口保持unverified，未安排Android Release。用户随后明确继续自行操作并停止功能检查，此后不再执行设备操作；上述取证和自建测试清理均已在该回复前完成。

## 公共图像隔离实现与验证

2026-10-08，PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815。当前公共PNG/SVG后端在Android isolatedProcess内解析，GIMP3.2.6-2正常启动、图标及绘画已在真机观察，管理员确认正常使用。应用问题只保留[新建对话框父子关系](images-2.md#gimp-新建图像对话框的迟到父子关系)。

共享隔离边界独立维护：宿主未提供user/PID namespace，原生unshare user为EINVAL，mount/PID/network为EPERM，不能由PRoot虚拟身份补齐。当前PNG/SVG使用明确的Android隔离合同，原bubblewrap保留给其它格式；不替换bwrap、不选择NotSandboxed、不伪造封印或删除接收检查。这是当前平台实现和真实能力边界，不列为GIMP现存故障或额外兼容目标。

上游依据：[Glycin2.1.5沙箱编排](https://raw.githubusercontent.com/GNOME/glycin/2.1.5/glycin/src/sandbox.rs)、[bubblewrap0.13.0](https://github.com/containers/bubblewrap/blob/v0.13.0/bubblewrap.c)、[Android真实隔离进程属性](https://developer.android.com/guide/topics/manifest/service-element#isolated)。

### PRoot过滤语义与共享内存验证

同源Android原生和Guest动作对照确认：原生ERRNO拒绝、TRAP(0)和TRAP(85)分发实际SIGSYS，KILL_PROCESS终止子进程；旧Guest在ERRNO、TRAP(0)及叠加规则下仍模拟创建共享对象，带标记TRAP和KILL则保留。具体缺陷是tracee/event.c把零si_errno作为宿主来源，sysvipc扩展随后模拟并写回成功；普通ptrace的SYSCALL_ENTER_START也可在内核过滤前产生副作用。RET_DATA不是来源身份，内核按动作优先级选择TRAP而非较弱ERRNO；不能强行改成errno来兼容。[Linux seccomp说明](https://docs.kernel.org/userspace-api/seccomp_filter.html)。

PRoot0008让内核先对原始调用号、架构、参数和指令地址作决定，再执行公共模拟；拒绝路径不进入扩展。跟踪prctl/seccomp安装结果、fork/线程/exec及TSYNC；安装在途保守关闭零标记兼容，缺少安全中介的旧次序或NO_SECCOMP返回EOPNOTSUPP，不假成功、不使用用户态BPF解释器。无法判断来源的TRAP保留真实信号；这不产生namespace，也不承诺所有ALLOW可模拟。

主机原生与PRoot各18项通过，覆盖两个安装入口、零/非零标记、叠加、条件参数、exec、TSYNC及listener；真正启动前继承的宿主TRAP也保持较强动作。ARM64产品会话18项均完成且无残留对象，普通Linux期望10/18通过；其余8项受Android外层TRAP影响，不能记绿。实际失败项调用194、tag=0、处理器1次、errno=EPERM且无创建副作用，符合内核优先级。当前已安装PRoot ELF SHA-256为c110d9baa9cc9bb0aae3d70555d8d49ae5532a6e701ac54ce4f7671e9752ed33。

libandroid-shmem0001修复实际无界等待：原库在无权写入的/data/local/tmp反复创建key链接，PRoot阻塞等回复。修复改用已有可写临时目录、传播真实错误并限制竞争重试，恢复IPC_CREAT/EXCL及尺寸语义，避免持锁连接自身死锁。Android直接链接库的11项检查和产品会话18项完成，无卡死；不能将此共享库缺陷归因于过滤器或靠放宽规则解决。

### 公共隔离解码与运行边界

当前配置为Debug1.0.13、Glycin2.1.5-8和入口包2.0.5-8；本轮同签名覆盖保留rootfs/home。共享XML包含及CSS优先级修复后，GIMP3.2.6-2经正常应用中心入口打开，2151×1219实际Surface的工具箱和面板图标恢复；新建1920×1080画布及画笔操作出图，用户反馈基本使用正常。Thunar800×646工具栏图标恢复，进入Downloads并点击后退返回home通过。GIMP当前只保留新建对话框父子关系问题。

当前候选图像解析只在真实Android isolatedProcess中执行，不初始化应用图、PRoot或空间窗口。Binder仅接受同应用真实UID，0600 SOCK_SEQPACKET端点校验真实SO_PEERCRED；不传路径或命令，输入输出必须有四项内核封印及准确长度、尺寸、步长。Host私有文件内容及元数据、网络/Unix、向父进程发信号和继承FD边界通过，服务缺失、崩溃、超时或合同拒绝失败关闭。实际身份与[bindIsolatedService实例规则](https://developer.android.com/reference/android/content/Context#bindIsolatedService(android.content.Intent,int,java.lang.String,java.util.concurrent.Executor,android.content.ServiceConnection))均由目标设备验证，不能当作原namespace机制完整等价。

Guest代理是受原seccomp限制的单线程Tokio字节传输，避免实际触发TRAP的glibc set_robust_list调用99；此处没有单独区分每个拒绝过滤器的来源，不概括为内核缺少该调用。PRoot虚拟化Guest对端UID时，代理用内核对端PID的宿主procfs有效UID锚定实际身份，不用虚拟root或硬编码UID。Parent检查封印、RGBA8布局和确切长度后只读映射并复制到应用私有缓冲，保留上游转换；明确存在CPU复制，不宣称零拷贝。

FD协议v1支持静态8位PNG、无外部文件/网络资源的SVG、RGBA8及有界缩放；不能表示的ICC/HDR/方向元数据、动画、16位PNG、裁剪和未实现包含操作明确拒绝。SVG增加UTF-8 base64 XML data URI的XInclude子集，仅parse=xml、完整根元素及嵌套包含，保留命名空间、外层CSS和内层SVG视口；不支持文件/网络引用、XPointer、fallback或文本包含，抑制xml:base/lang修正。累计原始及包含字节32MiB、展开结果32MiB、累计节点100000、包含深度8、最终XML深度128；输入/输出封印和工作进程保护保持。其它格式仍用原始loader和保护，缺宿主能力时失败关闭。依赖固定为png0.18.1、resvg/usvg0.48.1、roxmltree0.21.1、base640.23.1；usvg固定公开crate及通用作者CSS优先级补丁，由manifest和准备脚本管理，不编辑注册表缓存。

Guest默认PNG/SVG像素已通过；Parent临时故障配置返回未封印FD或错误长度均拒绝，恢复签名代理后成功。该接收检查在库8中保持；临时故障配置结束后清理。原语和传输不能替代应用可用性。

当前生命周期修复将隔离worker限定为至多32次请求、累计CPU达到1秒、空闲10秒或任何失败即回收。内核CPU软3秒/硬4秒和额外地址空间256MiB仅安装一次，不因复用提高或重置。代理等待D-Bus断开并设置父线程死亡信号；Glycin8在真实Guest独立配置中正常PNG/SVG后退出及父进程SIGKILL两项均确认无代理残留。GIMP纹理PNG、画笔SVG及Adwaita缺图SVG三种已安装图标实际加载成功且代理退出，这些是共享模块的定向验证；Debug1.0.13有界复用后的保护11项、传输6项及异常/生命周期11项均通过；33次真实PNG解码487ms，前32次同PID后回收，实际内核CPU3/4秒和地址空间硬限制不变，约5235ms超时、崩溃、空闲回收及恢复通过。以上26项为既有隔离与生命周期证据，本轮未重复全套；新包含操作继续受同一保护约束，不新建隔离架构。

缺图机制落到GTK3.24.52的gtk_icon_info_load_symbolic_svg：它用XInclude data:text/xml包装原SVG并施加主题CSS，原实现忽略包含内容，等价包装在真实Guest返回透明成功；画笔原图72个非零alpha像素，旧包装为0。该包装由上游机制构造，未截取实际GIMP请求；本轮进一步通过真实gtk_icon_info_load_symbolic调用验证，避免把等价输入当成所有实际图标的直接证据。[GTK上游](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gtk/gtkicontheme.c)、[XML包含规则](https://www.w3.org/TR/xinclude/)。缺口归SpatialStudio共享解码实现，并非宿主缺少权限。按命名空间及数据字节展开后再交SVG库解析；同时修正usvg将同一作者来源的important规则错误反序的问题，不重排输入样式或按图标名特判。主机11项像素/预算检查通过；真机产品socket11项通过，含真实调色像素及封印、外部包含/DTD/损坏XML/过深嵌套拒绝和拒绝后恢复。

真实Guest使用已安装的标准库8，通过GTK API加载画笔、橡皮和Adwaita后退三个符号图标，两套绿色/红色前景共6种结果均success、symbolic=true，分别72/91/62个非零alpha像素且每个可见像素颜色正确；stderr为空。画笔原图与等价包装均72个非零alpha像素，包装不再透明。临时程序只提供正常产品Wayland环境及明确测试颜色，不覆盖库、主题配置或保护；结果在tmp/glycin-device/xinclude-gtk-result.json。GIMP正常实际工具箱及Thunar工具栏截图补足真实消费者证据。

供给修复包括共享入口包同名不同字节的防护：2.0.5-7仓库包与旧缓存SHA不同，Guest GPG认可仓库包，PackageService对旧缓存返回7004，拒绝正确；改用2.0.5-8并在构建检查全部已发布快照，未关闭签名或删除错误。候选真机复验另揭示嵌套crate补丁被上层Git工作区静默跳过，构建已改为独立Git根及正反检查，新增复现此目录情形的回归；未通过候选不作为正常安装或运行证据。

正常签名Glycin8包SHA-256为51272886cdabc7db3674b88b832309945559fca87438f84ee18e8d9787f9a855；客户端1.0.13匹配目录SHA-256为553f0475e4ab141e1ede94c203cff2a7b36c93ddd784ee03b707e212c7eb7221。本轮Debug APK SHA-256为69bdb2c82e8b323c7023c4b91faa3dafea58148172c7e61b4cde8e0179fbb0a1，APK原生库经同一NDK strip后与当前产物一致，SHA-256为42695b0053b9c67abbc4133826a87c752db83c320342a06397c4dd78621a3a80；已安装库和代理摘要仍匹配修订8。构建及模块边界检查通过，新增解析主机11项、产品传输11项及GTK六种调色通过；原隔离/复用26项复用既有证据，本轮未重跑完整GPU/窗口矩阵。

GIMP证据为tmp/spatial-device-debug/20261008-180701-153343-capture/的工具箱、180902新建对话框、180925画布、181027画笔及181032-454753-collect/的日志；Thunar证据为181417工具栏、181706目录及182154-541977-capture/后退采样。本轮GIMP、Thunar各正常打开一次，GIMP最多主窗与一个必要对话框；看到用户绘画后停止干预GIMP，不丢弃用户内容，18:11:35随后收到窗口关闭且启动包装退出码0。本轮创建的Thunar窗口及Guest临时程序结束后按自有路径清理，应用默认配置及正式供给保持；该共享实现不授予原namespace能力，APK Release未安装。

Android Release未在该范围验证，当前实验使用Debug。

---

[前篇：WPS 启动、中文、滚轮与弹窗](wps.md) · [后篇：LibreOffice 恢复与图像解码（2）](libreoffice-2.md)
