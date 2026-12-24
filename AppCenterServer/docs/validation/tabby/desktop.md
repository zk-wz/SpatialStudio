# 终端部署、依赖与首次运行

[Tabby ARM64供给与运行核验](README.md)

2026-10-28，按用户要求新增安装默认配置，Tabby1.0.238-5与Debug客户端1.0.50已保留数据部署。官方程序和JS不变，安装钩子将serial追加至原配置黑名单一次，默认关闭硬件串口；其它配置和用户后续选择保留，真实事务及ARM9项检查通过。正常启动不再发现全设备枚举，按钮待用户复验，validation保持unverified，详见[修订5](#修订5的安装默认配置)。

2026-10-22，官方Tabby1.0.238 ARM64桌面程序已安装并加入应用中心开发分类，应用身份为tabby、包为tabby-terminal、入口为tabby.desktop。统一签名供给、Debug客户端1.0.46保留数据部署、实际窗口、主机指纹校验、密钥认证及SSH收发通过；用户随后报告顶部加号卡顿，正在核对窗口可见性与实际操作；实际图形为L0，GPU及管理员审核开放，validation保持unverified。

2026-10-27，客户端进一步修复共享PRoot将合法目录FD误转成祖先路径失败的问题；最终Debug保留数据覆盖、15项ARM契约与原主程序/三份JS摘要通过。常规快路径没有证明净收益，已撤回，只保留错误恢复；原始设备查询仍约20.4秒并返回真实权限错误，原卡顿和审核继续开放，应用供给未新增修订。

## ANGLE后端修复与供给边界

2026-10-31，已部署Debug客户端1.0.56修正Tabby的APK启动参数为use-angle=vulkan；普通应用中心入口实际取得1414×959首帧，GPU进程加载Turnip而非禁用GPU后备，原生最小化及同身份恢复后设置按钮点击有实际画面响应。官方1.0.238-5主程序及用户配置保持；传输仍L0，不据此通过L1导入、性能或完整应用审核。

根因为Chromium150.0.7871.250的[Wayland GBM构建](https://raw.githubusercontent.com/chromium/chromium/150.0.7871.250/ui/ozone/platform/wayland/gpu/wayland_gl_egl_utility.cc)向ANGLE传入GBM空显示；OpenGLES后端在当前KGSL环境初始化失败，精确参数无窗口对照重现，改ANGLE Vulkan初始化成功。当前APK采用既有Wayland及既定no-sandbox范围修正后端，未修改官方ELF/JS、SSH保护、用户配置或缓存。

候选1.0.238-6、[desktop补丁](../../../apps/tabby/patches/desktop-wayland-vulkan-license.json)、命令参数及1.0.57清单已准备，35项配方及13项厂商命令检查通过；主包已生成但签名时报No secret key，本机配置的项目OpenPGP签名目录不存在，故未发布或安装新Linux包，未切换默认清单、服务或公钥。当前已签1.0.238-5的包内desktop与/usr/bin/tabby仍有gles，APK正常入口修复不能代表它们已经更新。恢复原签名能力后再完成新包/profile/目录发布与原CLI实际复验；禁止覆盖已签旧版本或跳过签名验证。VSCode等历史锁定CLI亦按各自版本保持，不能由共享默认变化推定其已迁移。

## 修订5的安装默认配置

2026-10-28，用户明确要求将serial黑名单追加做进安装包。1.0.238-5保留官方ARM64主ELF、核心/本地JS及bindings-cpp原文件摘要；新增包内userDefaults策略、共享Python配置助手与libalpm PostTransaction安装/升级钩子。依据[libalpm hooks](https://man.archlinux.org/man/alpm-hooks.5.en)，仅事务完成后触发；runuser切换普通用户，追加原版pluginBlacklist的serial，默认关闭硬件串口，保留本地终端与SSH功能。

策略和助手hash由版本锁固定，运行依赖python3.14.7-1复用当前基线，python-yaml6.0.3-2及libyaml0.2.5-3逐项锁定并验签。助手只用[PyYAML表示树及位置标记](https://pyyaml.org/wiki/PyYAMLDocumentation)定位目标列表，原位置替换或追加，保留其它配置字节，不构造YAML对象、不输出正文。配置和一次性标记同目录，原子写入、私有权限；升级尊重用户之后重新启用，重置配置后可重新初始化。坏YAML、重复目标键、共享别名/合并、软硬链接与路径越界均拒绝，钩子失败不能冒称配置成功。

8项主机配置检查覆盖全新/已有/空列表、幂等、重新启用、重置、其它配置保留和失败保护；20项厂商、35项配方、3项浏览器策略检查通过，另7项浏览器环境检查跳过。新的不可变签名供给tabby-defaults-20261028-r1与匹配Debug客户端1.0.50已部署，默认构建选择亦更新；初始四应用与冻结底座保持匹配。

真实应用中心更新至1.0.238-5后，事务Completed、reindexFailed=false，实际包数据库、助手hash及一次性标记均核对。未手工修改当前用户配置：钩子执行后serial仅出现一次，非目标配置及其它黑名单指纹一致，rootfs/home目录inode及官方主程序/三份JS摘要保持。已安装的同一生产助手在独立临时HOME中，由普通Guest UID1000验证9项，包括新配置、已有列表、私有权限和用户重新启用后保留；临时目录已清理。

原配置经正常应用中心入口打开后，2085×1350窗口Focused、Surface有效、contentReady；启动观察未发现udevadm，全设备查询不被全局屏蔽。实际按钮回执尚待用户确认，卡顿项不据配置或出窗直接关闭；完整审核、串口硬件、GPU及Android Release不在本轮范围。

## 全设备查询的调用数量来源

2026-10-27，只读核对官方payload后确认，顶部加号调用openTab()，未传入配置时getDefaultProfile()等待getProfiles()，默认等待所有启用provider；串口provider调用bindings-cpp11.0.3的linuxList，先执行udevadm info -e全量查询，再在输出解析中筛选串口。该配置查询没有请求合并或结果缓存，原应用代码保持不变。

同一正常Debug、现有单会话下，独立原命令的计数为125155次statx、约11211个不同目标；/sys重复20020次，/和/sys/devices各约16300次。978个调用栈样本分别指向设备路径解析383个、父设备查找281个、uevent/子系统读取313个及配置路径1个，均经过systemd262的chaseat/xstatx_full。依据[固定版本枚举实现](https://github.com/systemd/systemd/blob/v262/src/libsystemd/sd-device/device-enumerator.c)与[逐段路径解析](https://github.com/systemd/systemd/blob/v262/src/basic/chase.c)，主要调用量来自全量设备枚举反复核实共同祖先，不据此宣称发现PRoot异常重试。

约54万停点是此前独立查询的计数，不能直接写成一次实体按钮的测量值；初版观察未归一化Android方括号进程名，结果作废，修正采样已通过已知子进程校准，按钮是否重复启动扫描仍待关联。独立计数库仅作用于诊断子命令，没有向Tabby注入、修改系统库或新增供给修订；两个子命令结束并清理自有缓存，保留真实343条权限错误分类。原卡顿、串口访问、GPU及管理员审核继续开放，不含Android Release。

## 平台文件查询耗时对照

2026-10-27，原版程序与三份JS摘要继续与官方一致，未新增应用包修订。Debug客户端在同一真实UID、SELinux、CPU及调度组下测得20000次目录打开/查询/关闭原生0.049秒、最小ptrace2.611秒、PRoot3.167秒；目录FD查询中两种追踪方式均产生40000次主动切换，支持大量扫描在追踪机制下被放大，而非只因设备权限等待。

平台路径复制候选在原扫描25.513/24.847秒的单次对照中没有CPU收益，已撤回；原命令仍返回相同权限错误，原操作长等待未修复。最终Debug保留数据覆盖，应用配置与原签名供给保持，性能、GPU与管理员审核继续开放；这些微基准不能替代原应用操作复验，也不能直接作为完整查询的原生倍率。

## 锁定来源与许可

| 项目 | 结果 |
|---|---|
| 官方发布 | https://github.com/Eugeny/tabby/releases/tag/v1.0.238 |
| 官方DEB | https://github.com/Eugeny/tabby/releases/download/v1.0.238/tabby-1.0.238-linux-arm64.deb |
| 原包身份 | tabby-terminal1.0.238，arm64，125550188字节 |
| 原包SHA-256 | a79e381455b8e1d9f4e253aa342323e2eb4d33ea204e7ec2d51dcd9dc7a137d0，与GitHub发布摘要一致 |
| 主程序 | opt/Tabby/tabby，AArch64 ELF |
| 主程序SHA-256 | 1632f6728c74ab8cf81eadee8965e0c1fb806eda7d42ed10bbf1eec2adc08eef |
| 项目许可 | [MIT](https://github.com/Eugeny/tabby/blob/v1.0.238/LICENSE)，固定文本SHA-256为ac295694b9f56e90dce3cf58313ed891d0bd9178adec02d8503a0c07d9d34c68 |

官方DEB中Electron及Chromium的许可原样保留，Tabby项目的完整MIT声明补充在desktop注释中，随软件分发。当前有效供给仅保留desktop适配、包内命令与许可补充，官方主程序、JS及原生模块保持；此前三份JS行为补丁已撤回。资源包含多平台原生模块，保留上游布局；实际Linux ARM64模块与未使用的其它架构文件分开判断，不将整个目录笼统标为纯ARM64。

## 启动与依赖

正常入口固定`/opt/Tabby/tabby --no-sandbox --ozone-platform=wayland --use-gl=angle --use-angle=gles --disable-features=Vulkan`。上游desktop本来就带no-sandbox，当前配置沿用现有宿主限制及授权范围；其余参数复用已有原生Wayland/ANGLE链，不关闭图形加速或SSH校验。[desktop补丁](../../../apps/tabby/patches/README.md)、命令入口和[客户端清单](../../../apps/client-versions/1.0.46.json)保持一致。

官方DEB声明gnome-keyring。冻结输入新增Arch Linux ARM官方签名包gnome-keyring1:51.1-1、gcr3.41.2-2、gcr-4 4.4.1-1，其余依赖复用匹配APK基线和既有签名快照；包、签名、源URL与摘要见[版本锁](../../../apps/tabby/versions/1.0.238-1.json)。不提供尚未核实的清除/重置数据能力。

内部标准包为tabby-terminal1.0.238-1，131402180字节，SHA-256为a4557f5dbbfcdd466603d3248650057438644cb19c551ad31a1a2f10cfb15d15。独立候选合集已成功求解150个包与302个成员；统一发布将使用同批签名数据库重新生成合集，候选合集不混入当前公开目录。

## 验证范围

服务器172项检查通过，7项按环境跳过；22下载入口的客户端资源生成通过。客户端与已签来源绑定检查、Debug构建、82项目录测试、102项app测试及模块边界通过。实际签名安装、来源/版本及512×512图标审计、普通入口画面、本地终端启动和SSH密钥认证/收发通过；SFTP、端口转发、密码/密钥环保存、实体键鼠、IME、长稳及管理员确认未验，GPU未通过。Android Release不在本轮范围。

统一批次tabby-20261022-r1已发布380个包与20个完整合集，22个下载入口，共12965160191字节；375个旧普通包与原签名字节逐项保持。构建时每份合集内部成员摘要及gzip完整性通过，复制后的公开合集摘要、基线及统一数据库检查通过。Tabby最终合集为tabby-1.0.238-1-bb8eea4cbf75f549-aarch64.tar.gz，641777786字节，SHA-256为dba1c85a9a034eb9b530294f3e275c611a3cb593be2d0aa24d26f423b9933ded，含150包和302成员。本地目录与独立HTTPS文件服务保持运行，未上传远端存储。

## Debug签名与数据保留

首次覆盖安装因当前构建环境使用了另一份Debug密钥而被Android拒绝，原应用、rootfs及Linux home未删除。核对到与设备证书一致的既有Debug密钥后，仅重新签署Debug APK；逐项比较全部非签名业务成员摘要保持，apksigner验签及最终覆盖安装通过。未使用正式Release密钥，也未卸载应用、清除数据或重装rootfs。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留Android证书一致性检查 | 不同Debug密钥不能覆盖既有应用 |
| PRoot | 不改：保留现有会话实现 | 拒绝发生在Android安装阶段 |
| Linux公共环境 | 不改：保留rootfs与home | 尚未进入Linux包事务 |
| 共享平台 | 修复：使用匹配的既有Debug密钥签署 | 最终APK业务成员不变，覆盖安装通过 |
| 应用自身 | 不改：保留官方Tabby程序 | 与Linux应用内容无关 |

## 首次运行

Debug客户端1.0.46通过应用中心签名安装tabby-terminal1.0.238-1，最终事务Completed，来源、实际版本、512×512 APK图标及列表审计通过；设备主ELF摘要与官方包一致。首次通过正常应用中心入口打开返回Command:TimedOut，同一进程已形成1000×750原生Wayland窗口，实际欢迎页、中文控件及四边画面可见，未重复启动。

会话输出记录ANGLE无法取得系统EGL显示、GPU进程初始化退出；同一窗口的frame_presented明确为L0，不能宣称GPU通过。未加入软件渲染开关，保留现有图形配置和待定位项。另有glasstron可选窗口特效初始化访问X11的`display is undefined`异常；当前原生Wayland环境没有X11显示，普通不透明窗口、本地终端及SSH仍正常，特效边界保持受限，不新增X11架构或伪造显示能力。安装输出含外部命令执行失败提示和日志目录权限差异，最终包事务成功；未把这些消息归因于Tabby功能缺陷，也未修改或吞掉错误。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留现有GPU与原生Wayland边界 | 系统EGL显示失败，实际呈现为L0 |
| PRoot | 不改：不以虚假设备或权限满足探测 | 当前证据未定位到PRoot语义缺陷 |
| Linux公共环境 | 不改：保持签名依赖与现有显示服务 | 依赖安装完成，窗口与SSH实际通过 |
| 共享平台 | 待查：公共Electron图形初始化路径 | 同类图形失败已在其它入口记录 |
| 应用自身 | 待查：可选特效的Wayland初始化分支 | 异常栈明确来自glasstron的X11调用 |

## SSH自检

使用临时Ed25519密钥和仅响应固定自检操作的受控SSH服务，不使用管理员账号或密码。初次自检配置误放在rootfs内未挂载的home，已按运行时绑定改为实际独立home；只更正测试夹具，没有修改产品路径。安排一次额外正常入口启动后，自检连接出现在实际配置列表，本地终端也已显示真实shell提示符。

Tabby实际显示主机密钥校验，指纹与测试服务公钥的SHA-256逐项一致。确认等待期间，临时Windows回环转发的30秒空闲限制关闭连接，界面显示SendError；未把该测试传输中断归因于Tabby或修改SSH保护。记录经核对的临时主机指纹后，在同一窗口重新连接成功，绿色连接状态、受控服务欢迎信息及密钥认证后的终端交互可见。

首次逐键调试注入间隔触发按键重复，随后在同一ADB请求内快速发送按下/释放，服务端准确接收自检操作并返回预期标记，实际SSH收发通过；不据此推断实体键盘重复设置异常。测试标签页、窗口、临时连接与主机信任、设备/开发机密钥、服务及专用USB转发均已精确清理，原配置的其它设置和用户数据保持，不会恢复临时SSH连接。

---

[下一节：查询耗时、响应与复验](performance.md)
