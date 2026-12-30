# VS Code Remote SSH 与扩展

[终端、编辑器与开发工具](README.md)

## VS Code Remote SSH扩展签名校验失败

2026-10-27，用户报告打开SSH入口时自动安装扩展失败。设备为PICO Swan、Android16/API36，固件增量20261022070807、rootfs20260815、Debug APK、code1.140.0-7；设备日志为UTC2026-10-26、当地2026-10-27。保留原窗口、rootfs、home与用户设置，没有构建或换装APK，Android Release不在本轮范围。

原sharedprocess.log显示Remote SSH0.128.0、SSH配置编辑0.87.0和Remote Explorer0.5.0均取得Manifest并进入安装，随后签名校验返回`UnknownError`、`Internal Code: 137`、`Executed: true`，持续约44～185ms；renderer报告`SignatureVerificationInternal`。故障发生在扩展签名校验阶段，未进入SSH连接或远端Server安装。

在既有单PRoot会话经Debug RuntimeProbeService执行原厂校验器，帮助命令也返回137，stderr明确为`GC heap initialization failed with error 0x8007000E`与`Failed to create CoreCLR`。仅为该进程设置`DOTNET_GCHeapHardLimit=10000000`后，帮助命令进入正常参数处理并返回3；随后对上述三个缓存扩展及各自原签名逐项执行verify，全部返回0。对独立副本修改一个字节后，原厂verify返回30并拒绝该副本。该因果对照确认校验器.NET GC初始化配置触发本次失败；未追踪失败mmap，不能认定物理内存耗尽或进程被系统杀死。

微软[同码问题记录](https://github.com/microsoft/vscode/issues/249427)确认此错误可来自GC初始化失败；[GC配置文档](https://learn.microsoft.com/en-us/dotnet/core/runtime-config/garbage-collector#heap-hard-limit)说明该变量按十六进制解释，为进程初始化时生效的GC堆及簿记提交上限，本次值为256MiB。宿主权限和PRoot没有修改，公共Guest环境没有设置全局.NET限制；目前证据支持先对该校验工具作局部运行配置适配，无需修改签名判定或伪造/proc信息。正式供给尚未加入此适配，不能把本次安装恢复推导为普通GUI安装和后续更新已经修复。

本次通过原厂CLI安装Remote SSH，变量只存在于该CLI及其子进程，不写入shell配置、用户设置、全局启动器或产品默认值。安装命令退出0，cli.log逐项记录三个扩展的`Success`、`Internal Code: 0`、`Executed: true`及`Extension installed successfully`，扩展注册清单和安装目录均存在且版本正确。未关闭扩展签名验证；CLI依照[固定版本安装路径](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/code/node/cliProcessMain.ts)调用原扩展管理服务。

复现类别为当前Debug的正常SSH入口安装；以下为Guest命令类别，原厂校验工具位于`/usr/share/code/resources/app/node_modules.asar.unpacked/@vscode/vsce-sign/bin/vsce-sign`。校验对照只操作自有临时目录及既有公开扩展缓存，CLI使用当前用户的Code配置与扩展目录。

```bash
/usr/share/code/resources/app/node_modules.asar.unpacked/@vscode/vsce-sign/bin/vsce-sign --help
env DOTNET_GCHeapHardLimit=10000000 /usr/share/code/resources/app/node_modules.asar.unpacked/@vscode/vsce-sign/bin/vsce-sign verify --package <扩展包> --signaturearchive <原签名归档>
env DOTNET_GCHeapHardLimit=10000000 /usr/bin/code --user-data-dir=/home/spatialdesktop/.config/Code --install-extension ms-vscode-remote.remote-ssh@0.128.0
```

诊断结束后删除自有临时副本、探针输出与下载的诊断归档，保留已安装扩展。实际远端SSH连接和扩展激活未验证；若运行中的窗口尚未识别扩展，先保存工作再重启VS Code。原故障的当前扩展安装已恢复，普通GUI安装/更新的正式适配仍开放，应用审核与其它Gate不变。

本机构建前置检查执行`./scripts/build-linux.sh --skip-bootstrap`，配置及早期检查通过后因缺少全局Zig停止；`pico-cli knowledge list`和`graphify --version`均为command not found。迁移未通过，保留MIGRATION.md及引用；本轮未清理已有构建缓存或开展客户端代码修改。

### 修订8的 Debug 下载供给

2026-12-12 23:49 用户从 VS Code 界面尝试 SSH 连接。sharedprocess.log 记录 Remote SSH、SSH Config Editor 和 Remote Explorer 均进入签名校验后返回内部码 137，renderer 报 SignatureVerificationInternal。未进入远端认证，未取得本轮校验器 stderr 或编辑器异常退出证据。依据上述真机 GC 对照，[修订8](../../../AppCenterServer/apps/vscode/versions/1.140.0-8.json)只给原厂 vsce-sign 的执行环境提供 256 MiB GC 堆上限，GUI 与 CLI 使用同一个包内入口。

2026-12-13 头显通过 Debug 目录 vscode-20261213-r8 取得 code 1.140.0-8 安装信息，HTTPS Range 返回 206，Content-Range 为 bytes 0-0/787136703。Debug 客户端清单 1.0.63 保留其余五款本地供给。APK 保留数据仅安装通过，未操作 Guest 包、安装扩展或连接服务器。待用户安装后复验图形界面安装和远端登录。

### Next 扩展校验器启动失败

2026-12-13，Swan Android 16 增量 20261204022939，SpatialStudio Next Debug，code 1.140.0-9。用户打开 SSH 后，11:33:59 的 sharedprocess.log 中 Remote Explorer、SSH Config Editor 和 Remote SSH 均报 UnknownError、Executed: false，无数字内部码。包内 vsce-sign 入口和原厂程序均可执行，入口仍为子进程设置 DOTNET_GCHeapHardLimit=10000000。

经 scripts/adb-linux.sh 和 RuntimeProbeService 在已有 SRT 会话以普通用户调用一次原入口 --help，零窗口。标准错误记录 external SIGSYS nr=0236 data=00000，Bash 报错误的系统调用，状态 159。按 [Linux 6.12 调用表](https://raw.githubusercontent.com/torvalds/linux/v6.12/include/uapi/asm-generic/unistd.h) 对应 get_mempolicy。当时 SRT [信号分派](../../../native/crates/spatial-runtime/src/dispatch.rs)没有为该调用返回 ENOSYS，本次进入未处理信号终止分支。PRoot 的 默认处理（`upstream/proot/src/tracee/seccomp.c`） 对进入该分支的宿主受限调用返回 ENOSYS。此次未在 PRoot 重跑。微软模块只在收到数字退出码时设置 didExecute，信号终止与界面日志一致。直接复现确认校验器启动受阻，未取得原 GUI 子进程的信号现场，未验证修复、扩展安装或远端连接。已清理临时脚本、输出及目录，未改用户配置，Release 不在范围内。

### Next 扩展校验器修复复验

2026-12-13，同台 Swan Android 16 增量 20261204022939，Next Debug 保留数据安装，本地 testing 的 code 1.140.0-9 未更换。按[内存策略查询](../../design/platform/runtime/execution.md#内存策略查询)处理宿主拒绝，保持校验器 GC 配置与原厂签名验证。原入口 --help 从信号终止变为返回 3。普通用户通过 /usr/bin/code 的 --install-extension 安装 ms-vscode-remote.remote-ssh，CLI 退出 0。11:45:26 的 cli.log 中 Remote SSH 0.128.0、SSH Config Editor 0.87.0、Remote Explorer 0.5.0 各自签名均为 Success、Executed true、内部码 0，三个安装目录存在。

从应用中心打开 VS Code，命令报告 TimedOut，实际 Surface 显示三个已安装扩展，SSH 详情明确当前工作区未受信任而禁用。保留原信任设置，关闭该窗口后由 /usr/bin/code --new-window 打开空白窗口，左下角远程菜单出现 Remote-SSH 的 Connect to Host，点击后出现 SSH 主机选择输入框，11:48:51 的扩展宿主日志确认激活。两个窗口串行关闭，截图及临时输出已清理，保留已安装扩展。未从 GUI 全新安装或更新，未连接远端、改动原版或测试 Release。

### VS Code 主目录文件枚举

2026-12-13，Swan Android 16 增量 20261204022939。用户反馈主目录工作区打开越久系统越慢。设备 code 1.140.0-8 已有 Wine .rgignore，VS Code 子进程的 rg --files 查找 **/package.json 时同时传入 --no-ignore 和 --follow，与[上游 npm 任务发现](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/extensions/npm/src/tasks.ts#L178-L186)一致。进程持续超过 3 分钟，文件描述符指向系统库和 pacman 数据库，主目录发现受管 Wine 盘符指向根目录。经授权单独停止该次枚举。未证明全部系统延迟均由该扫描产生。

临时调试版 1.0.64 使用 VS Code 修订 9 对主目录搜索加盘符排除，原 npm 参数加排除后约 1.8 秒结束。该对照只用于定位，未保留专用搜索补丁和测试清单。长期体验、自然可见切窗及远端登录未验。通用修复及无排除命令的结果见[Wine 虚拟 Z 盘](../games/wine.md#wine-虚拟-z-盘)。

---

[前篇：编辑器安装、终端与字体（2）](vscode-2.md) · [后篇：Codex、DeepSeek Harness 与应用入口](agents.md)
