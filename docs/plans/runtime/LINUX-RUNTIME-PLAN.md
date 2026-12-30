# Spatial Runtime 实施计划

[Linux 会话与 Windows 兼容](README.md)

终端提权、认证缓存和受限下载见[身份计划](GUEST-IDENTITY-PLAN.md#终端提权和受限下载)。

按[运行时的所有权与交接](../../design/platform/runtime/execution.md#运行时的所有权与交接)，以 [AArch64 musl](https://doc.rust-lang.org/rustc/platform-support/aarch64-unknown-linux-musl.html)、[Rust 核心库](https://doc.rust-lang.org/core/)和[裸函数](https://blog.rust-lang.org/2025/07/03/stabilizing-naked-functions/)替换 C。迁移装载、分派、文件、通信和宿主夹具，删除旧实现。两包对照加载段和依赖，保留数据升级，记录[真机结果](../../evidence/runtime/session.md#rust-srt-真机复核)。

按[文件系统语义](../../design/platform/runtime/identity.md#文件系统语义)、[线程身份](../../design/platform/runtime/lifetime.md#线程身份)和[派生规则](../../design/platform/runtime/execution.md#子进程与加载器)合并线程索引，隔离信号与大参数，去除重复查询。对照加载段大小、同机采样与内核结果，复查链接、权限、执行、信号和通信。

按[子进程与加载器](../../design/platform/runtime/execution.md#子进程与加载器)处理[WPS 主程序查找同目录库失败](../../evidence/office/wps.md#wps-启动无窗口)。将当前进程数字 PID 的 exe 链接读取与 self 共用同一客体路径及截断规则，保留其他进程行为。Debug 覆盖安装后复验已安装的 WPS。

按[子进程与加载器](../../design/platform/runtime/execution.md#子进程与加载器)处理[微信启动失败](../../evidence/communication/wechat.md#微信启动时找不到同目录动态库)。核对启动入口和 ELF 搜索路径，初始装载和子进程重执行共用主程序描述符反查，保留参数及 AppImage 描述符管理。覆盖安装 Debug 后由用户从应用中心打开已安装的微信，确认不再异常退出并显示登录页或主窗。

依据[运行与退出](../../design/platform/runtime/execution.md#运行与退出)和[验收](../../design/platform/runtime/execution.md#验收)，先独立安装，再用同一 ARM64 Linux 程序比较文件系统、元数据及设备遍历。参考[前期路线调查](../../research/runtime/proot-runtime-options.md)的进程内调度思路和 [Linux 6.12 过滤器接口](https://docs.kernel.org/6.12/userspace-api/seccomp_filter.html)，自行实现加载、调度和测试。后续依次处理动态程序与进程生命周期、已有补丁文件表示和身份、图形与 Wine，最后验证升级和回退。当前禁止把微基准当作应用验收。

按[持久主目录硬链接](../../design/platform/runtime/identity.md#持久主目录硬链接)处理 [DeepSeek Harness 会话故障](../../work/apps/README.md)。先对照[私有目录原生硬链接证据](../../evidence/runtime/filesystem.md#spatial-runtime-硬链接中断恢复)与挂载分派，再按解析后的挂载选择存储，复用现有名称事务、统计、读取和恢复逻辑。保留数据覆盖安装 Debug，不改环境补丁。由用户验证已有文件、新会话发送、关闭重开续写；同名冲突、并发、目录描述符、最后删除、跨挂载及旧版回退另验。

按[内存策略查询](../../design/platform/runtime/execution.md#内存策略查询)处理[校验器启动失败](../../evidence/development/extensions.md#next-扩展校验器启动失败)。在 Next 使用原入口检查退出码，再检查 SSH 扩展及依赖签名和安装结果，远端认证不在此项范围。

按[子进程与加载器](../../design/platform/runtime/execution.md#子进程与加载器)将[静态 ELF 程序头地址对照](../../evidence/development/chatgpt.md#codex-静态-elf-程序头地址对照)通过的地址换算合入共用加载器。构建并保留数据安装 Next Debug，由用户从应用中心打开 ChatGPT 复验组织设置读取。

按[子进程与加载器](../../design/platform/runtime/execution.md#子进程与加载器)对照可写页回收。在 PIE 和固定地址 ELF 中分别改写已初始化整页和 BSS，丢弃后核对原始字节、两端初始化值和零填充；再用不加环境开关的 [oh-my-pi](../../evidence/development/arm-native.md#oh-my-pi) 验证内嵌文件和终端输入。与普通图形应用及 Wine 的启动对照，不按程序名称分派。

按[子进程与加载器](../../design/platform/runtime/execution.md#子进程与加载器)隔离共享地址空间的短期子进程信号栈。针对[常驻后端启动失败](../../evidence/development/chatgpt.md#chatgpt-常驻后端启动失败)，先用相同 Next 系统和临时 HOME 对比修复前后的握手，再构建安装并检查原入口。

## 产品主线切换

依据[产品路线](../../design/platform/runtime/identity.md#产品路线)和[启动与会话](../../design/platform/runtime/identity.md#启动与会话)，采用[已有系统与 Wine 切换证据](../../evidence/runtime/session.md#spatial-runtime-系统回退和-wine)。先从原版提取融合版存档，再将普通构建和会话监管统一为 SRT，移除 Next 分支、设备 PRoot 构建、补丁及专用探针。实验包保留内核对照和独立用例。保留宿主开发工具与 .l2s 数据合同。检查模块边界和 Debug APK，原包名安装成功后按本次授权清空原应用数据，由用户手动首装和验证。历史记录不代表正式包已验收。

2026-12-13 已完成代码切换与调试包部署。普通版与实验包联合构建、模块边界和 APK 内容检查通过。原版仅安装，清空返回成功，未启动。用户数据提取与清除是此次单独授权的操作，不属于构建或安装脚本。桌面长期运行、原版真实初始化与 Release 待验。

## 实验入口

复用项目 ARM sysroot 中的 glibc、libgcc_s、systemd-shared 261.2-1，固定负载以内核直调作基线。仅本机 Debug 实验，未分发库或复制第三方运行时代码。参考 [systemd v261.2 chaseat 接口](https://github.com/systemd/systemd/blob/v261.2/src/basic/chase.h)统计真实解析结果。

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :runtime-lab:assembleDebug checkModuleBoundaries --console=plain
scripts/adb-linux.sh install -r SpatialStudio/runtime-lab/build/outputs/apk/debug/runtime-lab-debug.apk
scripts/adb-linux.sh shell am instrument -w com.zkwz.spatialstudio.runtimelab/.Compare
```

最后一行需要测试授权。可在 -w 后加 -e suite static 或 -e suite dynamic 单独运行。查看各子进程状态、结果和纳秒耗时，比较器忽略计时及切换数，保留真实结果差异。静态组比较 sysfs 错误分类，动态组报告退出状态和工作量。设备保留实验包以便继续开发，无常驻服务，结束实验后仅卸载实验包即可清理其数据。

## 应用验证

依据[应用兼容对照](../../design/platform/runtime/execution.md#应用兼容对照)，先扩展独立扫描的逐项核对，使用初始化补丁的 systemd 262.1-1 验证命令和库。使用 VS Code 1.140.0-8 的 rg 在固定目录重现 npm 项目发现，使用 Shell、find 交叉核对。随后通过原版应用程序排查依赖加载、线程、子进程和信号，分离无窗口用例与真实桌面交互。重点覆盖 Tabby、VS Code、Firefox、LibreOffice 与 Wine。应用图形交互、GPU 或音频的瓶颈需分别测量，不能从文件测试推算。

依据[子进程与加载器](../../design/platform/runtime/execution.md#子进程与加载器)验证普通 fork 后 exec、posix_spawn、子进程管道、线程与信号掩码。先复现 Tabby zygote 启动阶段退出，再验证相同程序与退出状态。独立运行使用固定测试资产，程序自身运行状态与用户界面分开报告。

依据[图形实验](../../design/platform/runtime/execution.md#图形实验)先测 Guest 共享内存棋盘格，再测真实桌面程序。实际应用加载使用本地固定制品组成的私有测试目录。无用户数据、不修改用户配置，命令行版本、交互、实际像素独立报告。

应用套件构建时在前述 Gradle 命令中加入 -PruntimeLabApps=true。依赖项目本机已准备的 261125 初始化补丁、Wine 261213-1、应用配方工作区和发行快照。只在独立实验包部署后准备桌面目录。初次安装先执行一次 apps 建立目录。

```bash
bash SpatialStudio/runtime-lab/prepare-desktop.sh
scripts/adb-linux.sh shell am instrument -w -e suite apps com.zkwz.spatialstudio.runtimelab/.Compare
tar cf - -C SpatialStudio/runtime-lab/build desktop | scripts/adb-linux.sh shell -T run-as com.zkwz.spatialstudio.runtimelab tar xf - -C files
tar cf - -C SpatialStudio/runtime-lab/build/base/usr/lib locale/C.utf8 | scripts/adb-linux.sh shell -T run-as com.zkwz.spatialstudio.runtimelab tar xf - -C files/lib
```

用 desktop 比较无窗口程序，checker 测合成器，gui-local-foot、gui-local-code、gui-local-firefox、gui-local-office、gui-local-tabby 分别启动私有桌面程序。Tabby 另有 gui-local-tabby-profiles 和 gui-local-tabby-terminal，限空白账户、英文欢迎页及 1920×1080。测按下到主体采样区域变化的时间，必须复核画面。一次只启动一项，手动复核实验包 files/lab-frame.png 后删除。设备清理由独立实验包卸载完成。不得导入用户目录或连接原会话。

使用 apps-burst 复现单一会话中并发五次设备查询，耗时为整批退出。prefix-local 只对实验前缀执行 Wine 的引导更新和 Wayland 注册表配置。前缀就绪后 gui-local-wine 使用同组前缀启动记事本。使用场景与实测限制见[设备记录](../../evidence/runtime/comparison.md#独立运行时应用对照)。[桌面复验](../../evidence/runtime/comparison.md#独立运行时桌面兼容复验)及[Wine 与应用复验](../../evidence/runtime/comparison.md#独立运行时-wine-与应用操作复验)已覆盖办公套件和客户端 GPU。剩余产品问题包括用户目录与链接语义、音频、完整补丁环境下的身份与文件表示以及原环境升级和回退。

按[本地通信路径](../../design/platform/runtime/execution.md#本地通信路径)复核 Impress 初始化时本地通信失败。独立短路径和长路径用例检查跨进程连接、同名占用、关闭后删除与再次连接结果。再以原始 soffice 脚本进入 Impress，检查首次配置与窗口。

按[图形实验](../../design/platform/runtime/execution.md#图形实验)在与应用相同的运行时使用已有 Vulkan 和 EGL 客户端，各自输出绿色，检查驱动名、实际像素和退出。应用自身 GPU 进程诊断单列，不能用探针通过代替。分别使用 gui-local-vk 与 gui-local-egl。

按[图形实验](../../design/platform/runtime/execution.md#图形实验)进一步验证 Wine 261213-1 已有本地补丁中的安装脚本、校验脚本和受管命令。仅在独立空白文件树内执行，用已有 4.1-2 安装资产，沿用原参数，止于启动界面。实验树没有产品应用的账户、音频服务、下载协议或存档，不代表 APK 版本升级验收。

补充用例为 gui-local-writer、gui-local-calc、gui-local-code-shell、apps-socketcase。准备桌面前需要本机已有项目构建的 GPU 探针。Wine 受管入口用独立空白目录，先按前述步骤部署基础桌面，再按下列顺序操作。游戏仅使用本地已有的用户提供资产，不发布。前缀初始化会执行显式更新，仅对实验目录使用。

```bash
bash SpatialStudio/runtime-lab/prepare-wine.sh
tar cf - -C SpatialStudio/runtime-lab/build/wine-lab . -C "$PWD/AppCenterServer/apps/pvz-fusion/workspace/4.1-2/package" opt/spatial-apps/pvz-fusion | scripts/adb-linux.sh shell -T run-as com.zkwz.spatialstudio.runtimelab tar xf - -C files
scripts/adb-linux.sh shell am instrument -w -e suite wine-package com.zkwz.spatialstudio.runtimelab/.Compare
scripts/adb-linux.sh shell am instrument -w -e suite wine-prepare com.zkwz.spatialstudio.runtimelab/.Compare
scripts/adb-linux.sh shell am instrument -w -e suite gui-local-game com.zkwz.spatialstudio.runtimelab/.Compare
```

按[信号处理期间的文件访问](../../design/platform/runtime/execution.md#信号处理期间的文件访问)使用 apps-signalcase，分别在全部信号被加入处理器屏蔽列表时访问文件，以及修改返回现场后访问文件，另核对 SIGUSR2 状态。通过后再复测受影响的游戏和子进程。

按[图形实验](../../design/platform/runtime/execution.md#图形实验)将 Firefox 测试改为加载本地固定 HTML，观察脚本生成的内容。使用 apps-watchcase 检查编辑器保存文件时的目录监控，要求两侧收到创建、写入关闭、同目录改名的配对事件和删除事件。游戏延长为最多 200 秒，仅在大量彩色采样出现后再观察十秒，人工区分加载页和菜单。

## 独立验证阶段记录

依据[产品路线](../../design/platform/runtime/identity.md#产品路线)和[文件系统语义](../../design/platform/runtime/identity.md#文件系统语义)，按下表推进，已通过项仅以真机记录为准。

| 版本 | 交付与退出条件 | 2026-12-13 独立 Debug 证据 |
|---|---|---|
| 0.1 | 分离原生核心和实验夹具，保持相同程序的系统调用与应用对照 | 已分离，Next 构建无 PRoot |
| 0.2 | 用 apps-pathcase 验证绝对、相对、父目录和末段链接，再对照挂载、硬链接表示、完整路径调用族与设备枚举 | 基本路径、嵌套挂载、硬链接互读通过，openat2 宿主受限，ENOSYS 已验，[跨挂载改名及硬链接](../../evidence/runtime/filesystem.md#spatial-runtime-跨挂载名称操作)通过，任意路径竞态待验 |
| 0.3 | 对照普通用户、受管安装、交互提权、文件所有权、子进程与信号继承 | 账户、su、归属和子进程通过，[线程身份](../../evidence/runtime/filesystem.md#spatial-runtime-线程身份)已测，额外信号策略与多身份对端仍有限制 |
| 0.4 | 在独立全量 Arch 树执行准备与补丁，验证包事务、Wine 及会话服务 | 首装 24/24、应用安装、Wine 和会话退出有实测 |
| 0.5 | 并存 SpatialStudio Next，验证首页、真实窗口、音频、输入、生命周期及独立存储 | Next 已并存。独立验证包完成桌面交互，音轨有帧推进，主观听感待验 |
| 0.6 | 对照真实工作负载、并发稳定性与回归，保留最小复现 | 已测枚举、搜索、并发创建子进程、硬链接中断及[五分钟持续运行](../../evidence/runtime/filesystem.md#spatial-runtime-持续运行)，桌面长期运行待验 |
| 1.0 | 可丢弃的已有环境升级、数据保留与回退通过后切换产品并移除产品对 PRoot 的依赖 | 临时包同数据切换和回退已测，普通版切换见上方产品主线切换 |

按[已安装的硬链接](../../design/platform/runtime/identity.md#已安装的硬链接)运行 apps-linkcase，先写入两个名称，再由独立进程读取并增删，复核 inode、链接数、内容和清理。对照新建硬链接与目标已存在的行为。

按[会话身份](../../design/platform/runtime/identity.md#会话身份)运行 apps-idcase，测试受管 root、普通用户、附加组、fork 后切换及 exec 后继承、辅助向量和 stat、statx、fstat。复核父进程身份未改变。此用例不读密码，实际交互认证单独验收。

```bash
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain
./scripts/install-linux.sh --configuration Debug --no-launch
```

按[本地通信身份](../../design/platform/runtime/identity.md#本地通信身份)以 apps-peercase 在父进程监听、子进程切换 UID/GID 并 exec 后互查身份。apps-pathcase 增加包管理器使用的带斜线 mkdir，并在独立首装中核对会话总线与真实包安装。

使用 apps-modecase 覆盖包管理器提取文件时的 fchmodat、fchownat、fchown 和 lchown，对普通文件检查实际模式，软链接不跟随时确认目标未被修改。Android 设备拦截的 [AArch64 调用 452](https://github.com/torvalds/linux/blob/v6.12/include/uapi/asm-generic/unistd.h) 用最小程序复现。

按[审计设备](../../design/platform/runtime/identity.md#审计设备)对比 apps-idcase 的两种身份，再检查 [runuser](https://github.com/util-linux/util-linux/blob/master/login-utils/su-common.c) 切换普通账户及新环境默认关联文件。

按[审计设备](../../design/platform/runtime/identity.md#审计设备)继续核对 PAM 可选模块触发的 keyctl。用无效操作编号验证拒绝结果，再实测完整会话切换。

按[文件系统语义](../../design/platform/runtime/identity.md#文件系统语义)对照 apps-modecase 的路径截断、扩展属性创建和读取、软链接与删除，复核描述符观察到相同变化。

按[文件系统语义](../../design/platform/runtime/identity.md#文件系统语义)用 apps-pathcase 从 /dev 描述符经相对路径、点和重复斜线访问嵌套的 /dev/shm，验证绝对和相对访问指向同一对象。独立验证阶段曾在同一应用 ID 依次覆盖安装 PRoot 和 Next 两个 Debug 版本，保留同一客户文件树，核对账户、默认关联、已安装程序和 Wine 前缀及 Z 盘实际读文件结果。

按[程序执行结果](../../design/platform/runtime/lifetime.md#程序执行结果)扩展 apps-processcase，在原进程验证无执行位和无效程序的 errno，继续跑创建线程、fork 和 posix_spawn 的既有用例。

按[会话收尾](../../design/platform/runtime/lifetime.md#会话收尾)在临时环境用 setsid 脱离父进程组，确认父命令先退、停止会话后无遗留，再执行 guest-init 受保护事务与失联测试。

按[会话共享内存](../../design/platform/runtime/lifetime.md#会话共享内存)对照 IPC_PRIVATE、有名段、创建冲突、权限、共享映射、删除后可访问性。原设备过滤对照见历史真机分册。

按[文件权限和归属](../../design/platform/runtime/identity.md#本地通信身份)对照 apps-modecase 的 root 到会话普通用户归属设置，再核对完整安装的包提取告警、普通用户可读配置与程序执行权限。

按[并发执行](../../design/platform/runtime/execution.md#并发执行)扩展 apps-processcase。四个线程在屏障后通过 posix_spawn 启动不同标记的子进程，逐一核对环境传递、标准输出、管道关闭和子进程回收。两个后端各执行一组，无窗口。

按[会话共享内存](../../design/platform/runtime/lifetime.md#会话共享内存)扩展 apps-shmcase。比较标记删除后旧编号读写、键复用、最后分离失效、子进程退出和 fork 继承保活。在独立包检查原有权限差异，记录计数精度和设备文件锁能力。

按[受限路径打开](../../design/platform/runtime/lifetime.md#受限路径打开)增加 apps-resolvecase，真机检查普通相对打开、BENEATH 的目录内和上级、IN_ROOT 的绝对与相对链接、NO_SYMLINKS 的中间及末段和 O_PATH。先确定宿主实际调用结果，原有 apps-pathcase 维持独立对照。

按[硬链接并发](../../design/platform/runtime/lifetime.md#硬链接并发)在 apps-linkrace 中从无硬链接的单个文件开始，两个子进程反复打开和读取稳定文件，父进程循环创建、改名和删除另一个名称。核对文件内容、inode、类型和链接计数，再对照 apps-linkcase 的跨后端读写。

按[硬链接中断恢复](../../design/platform/runtime/lifetime.md#硬链接中断恢复)执行 apps-native-link，在普通 APK 的实验目录测试系统 link 并对照 inode。随后在旧格式的计数改名和中间链接提交边界复现退出，验证下一个进程读取和增删，检查剩余受管条目。

按[硬链接中断恢复](../../design/platform/runtime/lifetime.md#硬链接中断恢复)补测首次交换后、暂存别名后、写入新计数后和原子发布后中断。核对原名称、inode、计数、后续再次创建和清理。用缺失目标目录验证首次发布失败后原文件可继续读写。

按[硬链接中断恢复](../../design/platform/runtime/lifetime.md#硬链接中断恢复)检查删除意图写入后、删除前、删除后及另一个文件覆盖同名目标后中断。复核失败改名、覆盖文件内容和被替换的已打开描述符，确认监控事件保持。

按[持续运行](../../design/platform/runtime/lifetime.md#持续运行)以 apps-soak 在一个独立 SRT 会话完成 5000 轮文件与共享段操作，每五轮启动一个子进程。按 60 ms 节拍执行，跨越 4096 个共享段槽位，分段报告描述符、映射数、常驻内存和实际工作耗时的中位数及 P95。只记录聚合值，结束时回收实验目录。首次异常或总时限到达即停止。

持续用例复用带应用夹具的 Runtime Lab Debug。设备测试需当前授权。子进程每 500 轮输出一次汇总。父进程对每轮生成的文件进行读回及清理，检查已删除共享段在最后一次分离后失效，并在结束时确认没有未回收的子进程。进程设 420 秒总时限。必要时在同一轮通过实验包自身 UID 读取 /proc 中对应受测进程的 smaps，只汇总 soak-peers 文件映射与其他映射的 Rss，不保存或输出逐行映射信息。

```bash
scripts/adb-linux.sh shell am instrument -w -e suite apps-soak com.zkwz.spatialstudio.runtimelab/.Compare
```

按[会话消息队列](../../design/platform/runtime/lifetime.md#会话消息队列)使用 apps-msgcase 对照 Linux 与独立 SRT。验证 IPC_PRIVATE、按键创建和冲突、顺序选择、缓冲区过小、截断、队列容量、非阻塞和跨进程等待、控制信息及删除。测试程序只输出状态和错误位置。另验会话共享内存不回退。

按[初始信号掩码](../../design/platform/runtime/lifetime.md#初始信号掩码)在消息用例验证新会话 SIGUSR1 可达，客户端 exec 后保留显式屏蔽，父进程恢复后阻塞接收被 SIGUSR1 中断。再核对应用附加策略、身份和既有信号处理。

按[会话信号量](../../design/platform/runtime/lifetime.md#会话信号量)以 apps-semcase 对照普通 Linux 与独立 SRT。测试按键创建、批操作中途失败及重复索引、等待零、等待资源、超时、删除、权限、退出恢复和控制命令。无图形窗口，首个失败处保留原错误。

按[跨挂载名称操作](../../design/platform/runtime/lifetime.md#跨挂载名称操作)在 apps-pathcase 中建立可丢弃文件，对照根目录、独立账户挂载及嵌套共享目录。覆盖目录描述符、符号链接跟随、源文件保留和挂载内改名，再复核 apps-linkcase。

按[线程身份](../../design/platform/runtime/lifetime.md#线程身份)增加 apps-threadid，先用原始系统调用让同一进程中两个线程持有不同身份，验证组、文件归属、衍生线程、fork 和 exec 的独立性。再通过 glibc 向多个线程同步身份。对照 apps-processcase、apps-idcase、apps-peercase 及相关 IPC。无图形窗口。

按[标准流与会话记录](../../design/platform/runtime/lifetime.md#标准流与会话记录)用 apps-peercase 独立子进程关闭标准流并 exec，验证三个位置的 F_GETFD 均返回 EBADF。再关闭继承的普通描述符并切换模拟身份，检查会话记录重新打开后不占标准流。复核原有禁止转储客户端的双向凭据。

按[调度栈使用](../../design/platform/runtime/lifetime.md#调度栈使用)处理 [Chromium 启动栈溢出](../../evidence/browsers/chromium-2.md#chromium-启动时路径解析栈溢出)。区分信号接收和内部工作，固定工作栈大小，复用现有派生子进程栈。扩展信号实验的文件访问，静态核对 ARM64 切栈与返回，构建 Debug 并仅安装产品包。Chromium 出窗交用户手测，小栈、并发和派生实验分别待验。

## 构建与清理

按[产品路线](../../design/platform/runtime/identity.md#产品路线)，由产品任务统一构建 SRT，Runtime Lab 复用其输出。产品 JNI 目录只同步任务产物，移除设备旧子模块、补丁、探针和临时应用配置。保留 Linux 宿主构建域和本地模拟器依赖。联合组装两个 Debug 包，核对模块边界、APK 库和独立实验包隔离，仅部署普通版。

## 未发布阶段的完整补丁

依据[完整补丁设计](../../design/platform/runtime/lifetime.md#未发布阶段的完整补丁)，用模板生成通用与 Wine 两份单基线配方，保留组件、来源和许可证，分离 Wine 运行库与启动器步骤。制作后按授权发布、核对匿名下载，再切换选择清单、实验室和维护入口，移除旧配方。按公共契约、APK 内清单和 Debug 构建检查格式。首次初始化、可选 Wine 安装、故障停止和应用刷新由用户手测。

2026-12-14 [通用 261214](../../../environment-patches/261214/README.md) 与 [Wine 261214-1](../../../environment-patches/wine-261214-1/README.md) 已发布并通过匿名完整下载核对。Wine 首次发布的 261214 直链返回 404，未选用，保留远端记录。通用声明 24 步，密钥环初始化和导入公钥沿用执行器按实际路径跳过的行为。Wine 声明运行库、启动器、目录刷新三步。已核对普通及独立 Debug APK 的清单与成品内的元数据、操作计划、进度一致。旧开发版不在支持起点内，旧设备应用保留，独立包已安装，运行未验。

## Shared Space 环境传输与恢复

依据[环境传输与恢复](../../design/platform/runtime/lifetime.md#shared-space-环境传输与恢复)。2026-12-14，设备 incremental 20261204022939，独立 Debug 首次下载在 12:10:25 引导容器转后台后约 5 秒失去联网放行，已收 258719466 字节，随后读连接失败且三个备用源解析失败。12:10:50 恢复放行时请求已经失败。先将系统网络调度与断点恢复接到公共下载器，再在本地步骤之间等待前台，区分下载错误与环境损坏并更新提示。依据 [Android UIDT](https://developer.android.com/develop/background-work/background-tasks/uidt) 和 [NetworkCallback](https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback)。手测失焦、实际进入后台、断网恢复、用户停止、前台安装、镜像错误和空间不足。系统是否允许后台持续传输须以目标设备复验。

按[普通应用网络接口发现](../../design/platform/GUEST-IDENTITY.md#普通应用网络接口发现)复用地址快照，在受管图形入口准备配方指定的观察库。WPS 主入口优先使用系统 libm 和 FreeType，复验首帧及进程存活。

按[临时文件发布](../../design/platform/runtime/identity.md#临时文件发布)修正名称事务挂载可声明的能力，在 WPS 实际配置目录用独立空文件复验厂商 Qt 的写入和提交。

