# Codex、DeepSeek Harness 与应用入口

[终端、编辑器与开发工具](README.md)

## Codex官方桌面应用兼容核验

2026-10-15，PICO Swan、Android16/API36，固件增量20261013025840，现有Debug APK、Arch Linux ARM 20260815、单PRoot与Smithay运行域。官方Linux桌面应用当前名为ChatGPT并包含Codex，ARM64 Deb版本26.1007.71326；固定来源、下载hash、主ELF及新增libusb依赖见[配方版本锁](../../../AppCenterServer/apps/codex/versions/26.1007.71326-2.json)。官方[Linux桌面说明](https://learn.chatgpt.com/docs/linux/linux-app)明确支持ARM64与Arch，原生Wayland仍为实验性支持；这些上游支持不等于Android普通应用UID可用。

### 实际启动与命令隔离

完整官方资源树在独立临时目录经现有Debug的结构化LAUNCH_ARGV入口、Guest uid1000启动，参数为原生Wayland及独立临时用户目录。主进程约501毫秒后以信号5退出，明确报`No usable sandbox!`，并有DRM枚举权限拒绝；未产生可供核验的应用画面。先前精简夹具只报告缺少Electron应用资源，已补齐后才得到上述有效启动结论，不能将精简夹具结果作为兼容判断。

独立执行包内`codex sandbox linux -- /usr/bin/true`，返回`error building bubblewrap command: cannot establish app-server socket mount isolation`，未执行目标空操作。该错误证明此版本的命令隔离准备失败，尚未定位其具体调用及根因，不将其单独解释为内核未编译某能力。官方[沙箱说明](https://learn.chatgpt.com/docs/sandboxing?surface=app)要求Linux bubblewrap或具备非特权user namespace的辅助程序；[已有宿主隔离核验](../../research/apps/application-compatibility-audit.md#底层对照与可解决性)来自先前固件，应区分证据版本。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留真实权限边界，原图形配置受限 | 原程序明确报沙箱不可用，已有运行域未提供相应隔离 |
| PRoot | 不改：不伪造namespace或setuid成功 | 路径和身份虚拟化不能授予宿主内核权限 |
| Linux公共环境 | 不改：保留原命令链接及签名依赖 | 原主程序已运行至图形沙箱检查 |
| 共享平台 | 不改：现有证据不指向窗口或输入错误 | 失败发生于出窗之前，未取得Surface |
| 应用自身 | 修复：按接受范围仅关闭本应用图形沙箱 | 用户已接受，图形启动不代表命令隔离恢复 |

### 当前交付边界

[配方](../../../AppCenterServer/apps/codex/app.json)保持原程序、现有chatgpt命令链接及原生Wayland，仅按2026-10-15用户明确授权在图形入口关闭Electron沙箱，Codex命令保护保持；[客户端清单1.0.33](../../../AppCenterServer/apps/client-versions/1.0.33.json)新增一个开发分类入口，名称为“ChatGPT”，unverified，使用说明为空。本地testing供给codex-center-20261015-r1包含375固定包、20下载入口及18完整合集，全体签名、依赖、基线与成员校验通过，细节见[供给核验](../../../AppCenterServer/docs/validation/codex-validation.md)。

最终Debug构建、模块依赖检查、应用模块99项与目录模块84项测试通过；同签名覆盖安装、API36/arm64/Debug入口及rootfs基础检查通过，dataReset=false，未清rootfs、home或已装应用。应用中心真实下载1052519430字节合集并完成签名安装，实际软件包26.1007.71326-2；安装状态、开发分类、APK收录身份及512×512图标核对通过。正常产品入口实际出窗，早期仅显示加载标志，随后现有同一窗口进入登录页；登录页PixelCopy为1363×950、SHA-256为`4d4242a7bb3228d04562ef286d2137571a03afb04303267f9c24d88def2ca274`。早期账号路由查询超时不再作为持续启动阻塞，未证明其最初超时原因。

### 登录按钮与默认浏览器

用户报告点击登录未跳转；当前Guest uid1000中，HTTP、HTTPS和默认网页浏览器查询均意外返回chatgpt.desktop。有效用户HOME为独立绑定的files/linux/home，其mimeapps.list仅显式设置codex回跳，缺少网页默认项；官方desktop又声明HTTP/HTTPS处理能力，未配置默认浏览器时回退选中ChatGPT自身。外部登录链接因此重新启动未带应用中心图形参数的原始入口，日志再次出现沙箱不可用。既有Chromium脚本与配方摘要一致，已具备被接受的Wayland及图形参数，本次无需改浏览器程序或增加保护降级。XDG默认选择规则见[默认应用规范](https://specifications.freedesktop.org/mime-apps/latest/default.html)。

当前用户执行`xdg-settings set default-web-browser chromium.desktop`成功，随后HTTP与HTTPS默认均为chromium.desktop，codex回跳仍为chatgpt.desktop。此项是当前用户的持久配置修复，未修改公共rootfs默认值，未证明新建空HOME的浏览器选择。修复后在当前登录界面点击一次Continue to sign in，既有Chromium窗口新增认证标签，实际PixelCopy确认请求已到达OpenAI认证服务。1971×1378截图SHA-256为`7b40c04e6ab96c54ad9f2119da5f2491d3b5e00bddae5ee41154e49491a501b1`；页面返回`unsupported_country_region_territory`及`Country, region, or territory not supported`。浏览器未打开的问题已解决；当前认证受服务区域限制，未完成账号登录或回跳，不把网络策略拒绝当作应用启动故障。本文不记录认证链接参数或凭据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留现有Android权限和网络边界 | 浏览器已收到认证服务的明确响应 |
| PRoot | 不改：保持现有路径与进程语义 | 标准默认浏览器查询和设置成功 |
| Linux公共环境 | 修复：当前用户网页默认设为Chromium | 原默认误选ChatGPT，修复后按钮实际跳转 |
| 共享平台 | 不改：保持正常窗口与输入路径 | 同一窗口点击后认证标签正常显示 |
| 应用自身 | 不改：保持官方认证和回跳处理 | 当前剩余失败由认证服务明确返回 |

本轮最小原配置启动及命令隔离检查各一次，按接受配置正常入口启动一次，登录修复后单次点击复验，复用用户现有Codex和Chromium窗口，未运行完整矩阵或关闭用户窗口。临时原程序、诊断目录与传输文件按精确路径清理；固定来源、构建回执及脱敏证据保留在忽略的应用workspace和项目tmp。登录完成、本地项目修改、命令隔离、GPU、头显与管理员审核仍未验证，Android Release不在本轮范围；不扩大为关闭Codex命令保护。

## DeepSeek Harness官方源码桌面端接入

2026-10-15，目标固件20261013025840、Android API36、arm64-v8a，使用Debug1.0.37及deepseek-harness-20261015-r2本地testing供给；同签名覆盖安装dataReset=false，rootfs20260815与Linux home保留。固定官方0.2.1-alpha.3源码适配包0.2.1.alpha3-2完成376固定包、21下载入口、19完整合集核验，应用中心真实签名更新及全部22项通过；183项客户端单测和模块边界检查通过，当前应用保持unverified。

原开启图形沙箱的入口和标准4755权限对照均在辅助程序归属检查阶段退出；普通Guest中的文件uid1000无法提供真实root归属，对照结束恢复0755。用户随后授权现有及未来应用有沙箱开关、且开启无法正常使用时使用关闭参数，无需逐款确认；修订2据此固定--no-sandbox及Wayland参数，应用中心与包内desktop统一经过专属启动器。原图形隔离仍受限，未伪造能力。

最终正常应用中心入口实际显示750×958中文欢迎页，应用名称为DeepSeek Harness；添加API Key进入配置页，空输入时保存禁用，返回登录入口可见。欢迎页实际Surface SHA-256为4c0d01cd5fd86683b87493777b0d991df8bdb063d4e21b9764f4a996b00ee4c4，配置页为7da1d1b44da3c2675196dff487a30a69e61df4b14e7da55d6715ccd355c2d49a。未输入或读取凭据，登录、模型请求及实际智能体任务未验证。

普通Guest uid1000下，Node24.21.0、Koffi及node-pty模块加载通过；捆绑Python3.12.14、NumPy2.3.5和Pandas3.0.1导入及数值运算通过。修订2将运行时移出虚拟ASAR路径，官方模块默认路径的隔离探测返回full，原ENOTDIR路径错误已解决；这不代表命令执行已通过。

按上游只读与工作区写入配置分别启动shell，均返回125和exec failed: Permission denied；相同UID不经隔离启动器的同一shell返回0。未执行到文件操作，未证明读写边界通过；实际拒绝位置待定位，不能据此认定内核没有Landlock。PRoot加载器来自APK原生库目录，其与授权路径的兼容关系仅是待核实方向。完整来源、签名和分层建议见[适配记录](../../../AppCenterServer/docs/validation/deepseek-harness-validation.md)。

ChatGPT名称修订3保持，当前已安装版本26.1007.71326-3；修订3与修订2的4128个非.PKGINFO成员类型、权限、链接及摘要一致，仅更正名称和包元信息。本轮未重测ChatGPT登录及任务。

原带沙箱入口及权限对照各一次；本轮两次误用前台服务调用触发Android超时，crash日志明确为ForegroundServiceDidNotStartInTimeException，修正为项目既有普通startservice后完成参数检查一次及最终正常入口一次。诊断调用错误导致过宿主退出，未作为应用故障修复或能力结论。窗口串行取证，自有检查窗口和临时目录已清理，用户profile保留；头显目视、完整GPU矩阵及Android Release不在本轮范围。

### 主页面连接状态反复切换

2026-10-15，修订2及Debug1.0.37下，用户报告左下角连接状态循环；固定源码确认该提示对应界面与本地后台的Connection状态。稳定后台上30秒观察有30次WebSocket异常关闭，码1006、无关闭原因，约每2000毫秒成对发生。短时底层观察进一步记录EFAULT，没有应用主动终止或WebSocket协议错误。

独立普通Guest对照使用同一Electron内嵌Node24.21.0：本地连接单写2字节、合并写2字节与1字节分别成功收到2和3字节，合并写2字节与空Buffer报EFAULT，Node错误字段syscall=write。同版ws空载荷Ping同样失败，1字节Ping收到Pong。结合上游每2000毫秒的空载荷心跳实现，确认空缓冲写入失败导致连接关闭与自动重连；尚无内核调用追踪，Electron/Node、PRoot与宿主的责任边界待定位，当前安装包未修复。完整对照与分层建议见[连接诊断](../../../AppCenterServer/docs/validation/deepseek-harness-validation.md#主页面本地连接反复重连)。

原窗口采样被一次APK覆盖更新中断，该事件晚于用户报告；之后正常入口补充一次取证。一次错误字段诊断脚本的变量引用错误另外导致后台退出，已停止该诊断并恢复正常入口，新后台运行已确认。检查器已关闭，自有测试进程与设备临时目录清理；未读取凭据、消息或用户画面，未修改供给或启动参数。图形沙箱与受保护命令结论保持独立，本轮未构建安装APK或执行Android Release。

### 空WebSocket帧发送修复与复验

2026-10-15，修订3及Debug客户端1.0.38采用与原供给一致的冻结Linux基线，实际覆盖安装dataReset=false，rootfs20260815、Linux home及用户配置保留。应用中心执行0.2.1.alpha3-2至0.2.1.alpha3-3签名升级，结果Completed且重建索引成功；实际包数据库及已安装壳归档摘要核对通过。供给deepseek-harness-20261015-r3的376包、19完整合集和21入口核验通过，公开目录SHA-256为19474e0cbde1bb9a81f710ae6d1f408ccd7588e8ed29c17c72b30a220ff2851b；原32批次保留，扩容后实际服务加载33批次。

修复覆盖后台ws8.22.0及桌面壳ws8.21.3，空载荷只发送完整帧头，保留空消息、Ping/Pong和Close的协议字节与回调；不改变两秒心跳、超时检测、认证或命令保护。两份依赖各20组协议检查、31项配方检查、20项服务检查及183项客户端单测通过，最终壳归档和生产运行时完整性均核验通过；来源、固定摘要和打包目录处理见[修订3记录](../../../AppCenterServer/docs/validation/deepseek-harness-validation.md#修订3空帧发送修复)。

正常应用中心入口打开原工作区，窗口一次；后台同一PID上只读观察60秒，2条连接保持存活，58次Pong、0次关闭、0次底层错误。独立真实双向空Ping/Pong、双方各两条空消息及空Close均通过；关闭码1005表示正常未携带状态码，未见1006或EFAULT。图形启动器实际保留--no-sandbox，原反复重连问题已解决，命令权限问题和应用审核仍开放。

设备恢复前台后取得1600×1025有效Surface；实际左下角区域没有重连提示，稳定连接时上游隐藏指示。PixelCopy原图SHA-256为c1609d32c932a401f18efebccfc4fd441053eaec39ef8a3a397b6a7cce928d87，仅核对状态区域，原图和临时区域图已删除。观察器、检查器端口、自有进程及设备临时目录已清理，用户应用保持打开；未读取凭据或网络正文。未扩展模型任务、完整GPU矩阵、头显目视或Android Release验证。

## DeepSeek Harness商店圆角图标

2026-10-28，用户报告商店图标为直角。原APK素材来自固定官方源码的`apps/desktop/resources/icon.png`，白色底板本身无圆角；现改用同一commit的[官方Windows圆角版](https://raw.githubusercontent.com/deepseek-ai/deepseek-harness/2fbf4359b82fb94c03dcce0b831660d87f12ea5c/apps/desktop/resources/icon-windows.png)。原1024×1024透明PNG随APK原样保留，商店drawable以Lanczos等比例缩放至512×512；原始SHA-256为`12064ff340e65872715cb18e56cfa9d3afe294fed98c81807d39e230a030d972`，输出为`f6f48f1e28a1bc0fde00fc04a861115c0492d6204be11c8666cc17b3bf2d955e`，来源及许可同步到sources.json和NOTICES.md。仅改APK商店素材，不变更已锁定的Linux应用包及签名供给。

主机执行`:app:assembleDebug :app:testDebugUnitTest checkModuleBoundaries`通过，112项app JVM测试无失败；最终APK实际打包的drawable为512×512，四角透明、白色底板圆角像素检查通过。按默认1.0.50客户端清单构建，Android包versionName仍为1.0，Debug APK SHA-256为`a269129601548bba56b0068f59d8b87706c1a49cc433fcbadba92b7c2b7c1833`。使用`./scripts/install-linux.sh --configuration Debug`同签覆盖安装到PICO OS6.2.0，设备APK摘要与本地相同；未卸载、未清数据，rootfs及Linux home目录inode前后一致。

验证预算为一次既有管理窗口检查、零Linux窗口、零完整矩阵。Debug目录检查成功，DeepSeek商店条目存在；当前为未安装下载项，现有icon_audit只绘制已安装项，因此未把该调用算作DeepSeek图标实际绘制通过。管理页PixelCopy成功但停在首页，窗口外PICO导航不在截图及现有调试入口可达范围，已请用户切到应用中心；DeepSeek卡片实际像素及头显圆角观感待验证。应用审核、命令隔离限制及G0～G6状态保持，Android Release不在本轮范围。设备端本轮请求JSON和捕获PNG已精确删除。

---

[前篇：VS Code Remote SSH 与扩展](extensions.md) · [后篇：ChatGPT 后端、登录与麦克风](chatgpt.md)
