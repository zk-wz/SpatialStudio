# 应用兼容改动复核

[应用与系统工具](README.md)

本次复核覆盖已做部署或代表性测试的应用：按GIMP、Chromium、QQ、LibreOffice Writer/Calc/Impress、VS Code顺序查初始错误、历次改动、当前实现与底层替代，再检查Firefox、Mousepad、Thunar、foot、mpv、imv、Moonlight、Remmina及历史清单中其它已测入口。包可安装、进程出现、管理员对旧配置确认，均不等于原生安全机制或GPU路径完整兼容。

应用兼容依据真实宿主能力、已实现的保护合同和管理员接受的配置判断，不以假成功或软件渲染冒充原生隔离及GPU。真实Wayland后端、受管Turnip/Zink分派、必要D-Bus会话、完整签名依赖与协议正确性修复，需分别审核机制依据，不与保护降级混为一类。工作区已有其它会话改动保留，本次不提交或push。

## 当前支持范围与处理决定

2026-10-08按更新后的故障处理规则重新判断，以当前真实权限、实现合同及已接受配置为边界；不把旧配置能启动当作兼容目标。具体版本与真机结果以[共享运行边界](../../evidence/office/libreoffice.md#公共隔离解码与运行边界)及应用审核为准。

|范围|本轮决定|当前证据或停止线|
|---|---|---|
|宿主原namespace能力|受限，停止该原配置路线|user/PID未启用，原生调用及proc读取被拒；不伪造权限|
|共享PNG/SVG隔离解码|修具体生命周期及本次授权的解析缺口|签名库8、既有26项及本轮11项；原权限保护保持|
|GTK符号图标|共享解析责任，补有界包含和CSS优先级|真实GTK六种调色、GIMP/Thunar图标及对应操作通过|
|Thunar与Firefox旧图标断言|共享责任已修并完成正常入口复验|目录导航及浏览器界面已证；Firefox调用99失败独立待定位|
|LibreOffice原启动器检查|公共Guest路径与应用挂载检查均已根因修复|26.8.0-3签名升级，Debug正常三入口和实际图标通过|
|VS Code原SUID/user隔离|原能力受限；用户接受的关闭内部沙箱配置保持|旧修订6项目/终端通过；当前Debug1.0.15修订7正常CLI提示已解决，图形复验开放，见[当前范围](../../evidence/development/vscode-2.md#vs-code-正常命令的额外提示)|
|Chromium|维持用户已接受的限定关闭内部沙箱配置|其GPU/硬解限制独立记录，不推广至其它浏览器或Electron|
|QQ、Mousepad及未复验GTK消费者|不假定与某个已知失败相同，不自动开窗补测|无当前版本完整证据时保留待定位或待验证|
|公共输入、真实供给、图形协议及Host呈现|属于平台已有能力的具体缺陷，按责任层维护|分别复用所属任务证据，不用应用倍率或软件路径掩盖|
|Guest硬解等缺失接口|受限，不从应用故障自动新增架构|已接受软件播放只覆盖原配置；已授权Host硬解另按任务维护|

## 逐款清单

|应用|初始错误与当前改动|判断|当前复核状态|
|---|---|---|---|
|GIMP|当前3.2.6-2使用公共Wayland/D-Bus和库8隔离后端，上游应用二进制保持|当前正常使用由管理员确认；父关系已提供，呈现迁移由共享窗口层承担|共享窗口呈现迁移已修复并通过实际新建/取消复验，详见[实际父子关系](../../evidence/office/images-2.md#gimp-新建图像对话框的迟到父子关系)|
|Chromium|应用中心使用原生Wayland、ANGLE/gles与显式no-sandbox；共享全屏和Mesa修复保持|内部隔离关闭；现有多进程窗口GPU所需GBM/DRM受限，浏览器未接入宿主硬解|启动契约chromium-wayland-unsandboxed-v3，包153.0.8010.36-1；Debug1.0.12基本播放通过，用户确认全屏有效；软件呈现及卡顿限制保持|
|QQ|官方ARM64 payload保留，借Electron sibling marker复用ChromiumLaunch参数|复用了沙箱降级，缺少独立无降级对照；不能认为QQ从未改源码就没有绕过|已查93ba2a7与厂商包来源/ELF；未发现独立无降级初次失败日志，继承的保护关闭已撤回|
|LibreOffice三入口|旧包装直启soffice.bin、GTK3/Wayland及退出81重试；旧Glycin绕过也影响套件|当前供给检查按宿主根解释Guest绝对软链接而删除包装器；原启动器另把节点EACCES误判为未挂载|2026-10-14两层修复已部署，正常三入口及图标通过；共享隔离解码可用，无需旧全局绕过，办公范围见[启动链复核](../../evidence/office/libreoffice.md#libreoffice启动链与历史配置复核)|
|VS Code|GUI继承Electron沙箱/GL参数；修订4的包内code CLI也注入相同参数|补齐pacman管理的命令入口与沙箱降级是两种不同改动；必须核对包内CLI而非只改Host默认值|修订7保持用户接受的内部沙箱关闭及原主ELF，仅以锁定文本修正WSL信息来源和CLI参数类型；正常CLI提示已解决，当前图形复验开放|
|Firefox|内容沙箱/sealing禁用；Utility外音频临时偏好已撤回，PRoot SIGSYS两处修复并真机通过|SIGSYS修复有机制及回归证据；共享内存只读重开与父/子能力判据不一致已定位，完整隔离仍未成立；关闭保护不是源码修复|原始启动argv已恢复；SIGSYS真实修复保留，最新157.0-2与库8已显示浏览器，子进程调用99及信号31失败，网页/GPU未通过|
|Mousepad/Thunar|GTK Wayland/D-Bus wrapper；共享bwrap被替换|受全局Glycin隔离绕过影响，不仅GIMP；原程序未改不能证明安全未降级|共享绕过已撤回；Thunar正常目录导航及符号图标恢复已证；Mousepad未复验，两款仍unverified|
|foot|离线包、字体与自然首窗配置|目前未发现沙箱/渲染绕过，已核对历史入口及配置|历史/当前实现已核对，未发现专属保护绕过；详见下文|
|mpv|受管GPU配置与hwdec=no；历史软件WSI包装器已删除|无Guest硬解是能力缺口；需核对当前真实GPU路径及历史软件回退是否仍残留|历史、当前入口与对应证据已核对；未授予新配置功能通过|
|imv|滚轮指数乘0.05的源码补丁|Host小增量下限确实放大分数输入；0.05是应用补偿，修订4恢复上游算法，平台去除下限，整格倍率仍待复核|历史、当前入口与对应证据已核对；未授予新配置功能通过|
|Moonlight|真实AVC/HEVC跨域硬解接入，GPU rev16修正A840清屏分支，既有共享修复保留|缺失弹窗及原添加弹窗频闪已复验通过；真实GPU和原材质保留|Debug1.0.15/Moonlight6.1.0-9本机自检出帧，管理员确认不再频闪；串流未配对，仍unverified|
|Remmina|补齐FreeRDP运行依赖；共享图形供给恢复；互联阻断输入仍待机制诊断|依赖补齐/源版本匹配不同于绕过；不得将断开互联的操作建议写成底层修复|历史、当前入口与对应证据已核对；未授予新配置功能通过|

## GIMP当前配置与公共隔离

GIMP3.2.6-2保持上游二进制，通过公共Wayland与D-Bus入口启动；PNG/SVG在共享Android隔离服务内解析，Glycin库8保留代理seccomp、FD封印、身份及返回布局校验，其它格式保留原loader保护。当前图标、新建画布和绘画正常，管理员确认应用可用；相关平台实现和保护证据见[共享运行边界](../../evidence/office/libreoffice.md#公共隔离解码与运行边界)。

新建对话框的迟到父子呈现已由共享状态机修复：按准确set_parent迁移实际渲染归属，目标帧成功后退役旧Host端点，保留Guest生命周期。Debug实际新建表单嵌入及一次取消后主窗保留通过，通用设父/换父/清父和resize/recreate像素也通过；不改应用偏好或按应用身份猜测，当前不保留其他GIMP问题，证据见[父子关系修复](../../evidence/office/images-2.md#gimp-新建图像对话框的迟到父子关系)。

## 初始部署及当前处置

|应用|初次可追溯证据|错误、解决与归因|当前处置及底层边界|
|---|---|---|---|
|GIMP|当前3.2.6-2；库8公共后端|上游二进制、标准Wayland/D-Bus和有界隔离解析|管理员确认当前正常使用，父子关系由共享窗口层修复并通过Debug实际复验|
|Chromium|应用中心使用原生Wayland、ANGLE/gles与显式no-sandbox；共享全屏和Mesa修复保持|内部隔离关闭；现有多进程窗口GPU所需GBM/DRM受限，浏览器未接入宿主硬解|启动契约chromium-wayland-unsandboxed-v3，包153.0.8010.36-1；Debug1.0.12基本播放通过，用户确认全屏有效；软件呈现及卡顿限制保持|
|QQ|93ba2a7，3.2.34-53644|厂商ARM64 Deb封装、完整依赖和ELF hash核验通过；初次没有独立无降级对照日志，不能虚构曾遇到的特定崩溃；直接继承Electron无沙箱配置|保留厂商程序与包依赖，移除共享默认安全绕过，新profile待确认。当前设备没有该包，不为重复测试安装QQ或接触帐号|
|LibreOffice Writer/Calc/Impress|24b4cfc保存26.2.5.2预检；当前26.8.0-3|旧直启避开oosplash误判，旧Glycin绕过避开GTK断言。当前公共路径和上游检查已修复，Glycin8共享PNG/SVG隔离后端及实际图标、模板缩略图通过|保留原启动链与正常重启语义，无需用户传参。用户接受此前必需的沙箱关闭，但本次未恢复旧全局绕过；办公及审核范围见启动修复记录|
|VS Code|f803246修订2，64dd511修订4|微软payload未改；GUI共用无沙箱配置。终端code缺失来自Deb postinst未在Arch执行，补齐包管入口正确；修订4又把关闭沙箱/忽略黑名单固化进CLI，是额外绕过。原厂脚本/proc/version警告是WSL检测grep失败，不等于CLI致命错误|当前修订7保持原主ELF、包管入口与argv，CLI文本补丁锁定前后hash；用户接受的--no-sandbox保持，正常CLI零额外输出已证，当前图形复验开放，原宿主隔离仍受限|

Chromium使用原生Wayland、ANGLE/gles与显式no-sandbox入口，内部隔离关闭。[Wayland SurfaceFactory](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)规定图形后端及浏览器Vulkan约束；共享参数、Mesa无fd初始化和浏览器能力边界见[启动与GPU实现](../../evidence/browsers/chromium.md#chromium-启动配置与-gpu-实现)，实际浏览器GPU以运行证据判断。

[LibreOffice26.8 oosplash](https://raw.githubusercontent.com/LibreOffice/core/libreoffice-26.8.0.3/desktop/unx/source/start.c)的system_checks实际调用stat而非读取/proc/version正文，失败被笼统当作/proc未挂载；原来的“读取/proc/version”记录需要收窄为metadata访问错误。原启动器还负责child spawn、Java环境和重启等职责，直启soffice.bin不是等价实现。[官方VS Code CLI](https://raw.githubusercontent.com/microsoft/vscode/1.140.0/resources/linux/bin/code.sh)的/proc/version grep仅用于WSL检测；受包管理的命令入口可以保留，不需要伪造该文件。

## 其余已测应用与共享配置

|范围|核对结论|处置|
|---|---|---|
|Firefox|内容沙箱和sealing关闭是真实保护降级；允许Utility外解码的偏好此前已撤回。PRoot0005修复真实SIGSYS语义，有独立处理器/errno/fork/线程证据|恢复原厂启动argv，保留0005。旧“内容沙箱启用”媒体样本只证明Firefox配置及seccomp路径，PRoot曾伪造namespace成功，不能表述为完整真实隔离已成立|
|Mousepad/Thunar|24b4cfc有GTK/Glycin隔离失败及加载断言，后续共享wrapper。D-Bus/Wayland正确，bwrap共享替换同样降级|共同撤回，旧文件编辑/导航确认不授予新配置通过|
|foot|APK离线供给、字体和1280×800自然首窗是部署/UX配置，未发现关闭保护或软件渲染强制|保留；PRootfake身份与AndroidUID仍是平台共有边界，不宣称root安全隔离|
|mpv|原有软件WSI包装器已在RootfsManager退役；当前gpu-next/Turnip Vulkan及L1有真实设备证据。hwdec=no记录Guest缺少硬件解码接口，未宣称硬解已修复|保留真实GPU配置及能力限制；明确硬解是未实现的宿主接口，不用软件解码通过硬解Gate|
|imv|d39a6ac将鼠标缩放指数乘0.05，修订3舒适度确认不证明平台单位正确。Host48倍转换与16下限会放大分数格输入|修订4不应用补丁，原始算法恢复；公共输入删除16下限，宿主测试证明10次0.1与一次1具有同样总距离。当前按用户要求试用8连续单位/格，v120同步按8换算；实际图片Surface未验，更小增量的v120量化仍需评估，不将局部修复写成全部输入完成|
|Moonlight|实际memfd名称特判已撤回并验证；共享硬解桥提供AVC/HEVC真实输出，原弹窗异常来自A840清屏后残留旧色|保留公共合同修复；GPU rev16使用已有GPU blit清屏，94/94源帧及完整回归通过，管理员确认原弹窗不再频闪；串流及应用审核未完成|
|Remmina|f803246后补齐FreeRDP及实际库依赖，RDP/VNC实际dlopen与共享GPU供给匹配是依赖/版本根因修复；互联焦点/输入问题另有证据|保留依赖修复；断开互联只作对照/操作建议，不写成底层修复，不扩大到长稳或全部输入|
|mkinitcpio共享hook|GuestProvisioner曾用exit 0脚本替换包文件，掩盖没有生成initramfs；PRoot Guest不启动独立内核，不等于该命令真的完成|撤回，仅恢复当前安装包mtree匹配的备份；无可核验备份须明确修复包，不能恢复旧版本或报成功|
|pacman项目源|GuestProvisioner曾生成DisableSandbox；此项与签名校验是独立保护，Required签名不替代下载进程隔离|停止在产品配置中写入DisableSandbox；真机受管配置已刷新为不含DisableSandbox且签名Required；局部包事务另按实际结果记录。WSL构建域中的相同参数按运行域另审，不用宿主工具配置证明Guest安全|
|GCC/Make/Vim/SSH等工具|标准签名包/CLI入口及原生文件权限使用；未发现为单项测试修改编译器或SSH保护的产品逻辑|保留基础供给；fake guest uid/capability不授予Androidroot或其它应用私有访问能力|

Evince、Okular、Inkscape、Krita、Audacity、Geany、Kate、File Roller及Blender当前阶段仍是未完成候选，未发现与本批已测入口对应的产品绕过；不把预留清单当作实际已测。首批历史测试覆盖旧mpv/imv/LibreOffice/Chromium、随后Thunar/Mousepad/GIMP，以及上述新供给和基础CLI。

## 当前验证边界

旧设备基线的无界面实验得到setns(-1)=0；unshare mount/net返回0但namespace链接未改变；网络子进程仍可访问原宿主监听端口。这直接证明旧PRoot的namespace假成功，不代表Android已允许隔离。0006撤回相关返回值覆盖与clone标志删改；mount/chroot路径虚拟化仍不是安全隔离，不能据0006宣称完整沙箱实现。

原生宿主、PRoot加速及普通ptrace的信号、namespace、memfd套件已通过，均核对父进程完成标记。ARM64真机namespace五项、SIGSYS七项与新增memfd四项通过。bwrap及mkinitcpio迁移只恢复当前包SHA匹配的原件；旧备份/缺备份/用户文件/符号链接、幂等及脚本恢复单测通过。公共滚轮分数守恒检查通过，尚未替代实体滚轮和完整输入Gate。

新供给使用客户端1.0.7、共享入口包2.0.5-6、VS Code1.140.0-5、imv5.0.1-4。受影响GTK、浏览器、Electron、办公和imv重新标unverified，旧冻结包/签名字节不覆盖；新的启动profile独立标识新配置。三次成功Debug同签名覆盖均保留rootfs、home和数据，最终完整签名PackageService事务同时升级VS Code、imv和共享入口包，Completed且目录重新索引通过；不以包事务完成授予新配置功能确认。底层对照无GUI，完整共享窗口矩阵0次，未安装Release。


## 底层对照与可解决性

|机制|当前Debug真机证据|可解决性与停止线|
|---|---|---|
|真实namespace|撤回假成功后setns(-1)返回EBADF；unshare user返回EINVAL，mount/PID/network返回EPERM，内核namespace对象保持原样|当前普通Android应用UID未获得所需隔离。PRoot修正能如实反馈，不能授予内核权限；完整bubblewrap原生隔离需要具备真实namespace能力的运行域；当前内核未编译user/PID namespace，其它namespace拒绝规则尚未逐项证明|
|GIMP/Glycin|库8及共享解析已部署，符号图标、画布和绘画通过，管理员确认正常使用|共享窗口层已修复迟到父关系的实际呈现，Debug新建/取消复验通过，I06已解决|
|LibreOffice|同UID宿主和Guest均拒绝/proc/version，statfs(/proc)均返回真实procfs；原始--version及--nologo对照均退出1，直接主程序版本查询成功|应用可修挂载检查语义，公共平台可修导致三入口缺失的Guest绝对软链接检查；不需要在PRoot伪造权限，也不是仅靠普通启动参数解决。两处修复已实施并经正常三入口验证，图标与模板加载通过；办公及审核范围见[分层依据](../../evidence/office/libreoffice.md#libreoffice启动链与历史配置复核)|
|memfd/sealing及Qt|普通及JITCode:/opcache_lock/lib/apk/exec/名称四项均创建真实memfd、添加封印成功且写入被EPERM拒绝；普通和Qt名称RX共享映射均成功|原先按名称强制EACCES在当前设备没有能力依据，0007撤回。单个对象能力通过不证明全部JIT、全部Qt功能或Firefox跨进程共享内存协议正确|
|Firefox共享内存|memfd创建及封印存在；只读/proc/self/fd重开失败与父/子后端判据不一致见[独立根因记录](../../evidence/browsers/sandbox.md#firefox-共享内存崩溃根因与沙箱边界)|可研究统一可信父进程选择与传递后端，以及不依赖只读重开的封印方案；临时ENOSYS因果干预不是产品修复。0005信号修复保留，默认关闭content/sealing撤回；完整保护与残余SIGSYS仍开放|
|公共滚轮/imv|撤回应用0.05补偿，修订4实际安装；Host删除16单位下限，分数守恒主机检查通过|已部署8单位/格试用Debug，v120同步保持格数；imv实际图片Surface、实体手感及微小输入量化仍待验；不能把局部守恒写成所有单位正确或实体滚轮完成。Wayland连续距离不由协议规定为固定10，Weston15的10单位参考策略见[上游实现](https://raw.githubusercontent.com/wayland-mirror/weston/15.0/libweston/libinput-device.c)|
|完整包升级与合集校验|原始只读计划精确包含code5、imv4、共享入口包6；两个合集已分别验签解包，旧客户端仅认当前合集而拒绝另一应用成员。共享校验修正后同一PackageService完整升级事务Completed|只能重验同一签名目录精确版本的已缓存合集，逐项复核版本/摘要、重叠成员及签名；缺缓存/未知包/漂移仍拒绝，不取消完整sysupgrade、不改逐包强装。跨应用未缓存合集准备策略单列P6.1-024，不宣称该范围完成|

mkinitcpio旧exit0假成功已移除；当前设备没有原命令，不能据此声称内核hook已运行。项目源配置实读不含DisableSandbox且SigLevel=Required；WSL构建域及仅local的模拟器诊断配置仍有独立下载沙箱降级，不打包到产品，也不作为Guest安全验证。mount/chroot/fake UID依旧只是PRoot路径与身份虚拟化，不是完整安全容器。

