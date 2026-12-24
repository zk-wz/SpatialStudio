# 用户身份与凭据密钥环

[Linux 会话、账户与文件系统](README.md)

## Zotero密钥环解锁提示识别

2026-10-31，用户报告每次打开Zotero都要求密码，并询问是否与包签名密钥相同。只读检查既有窗口确认Zotero与独立gcr-prompter同时存在，提示框640×360；仅检查顶部150像素，实际标题为Unlock Keyring、说明为Authentication required，未捕获密码输入区域、未输入密码或点击对话框。它是Linux凭据密钥环解锁界面，与开发机缺少的OpenPGP包签名文件无关，亦不能据此认定为Zotero账户密码。

该次只读识别没有确定请求方和解锁生命周期；未读取密钥环条目/秘密、未删密钥环、未设空密码或关闭凭据保护。后续定位与修复以[自动解锁复验](#凭据密钥环初始化与自动解锁)为准。

## 凭据密钥环初始化与自动解锁

2026-11-01，PICO Swan、Android16/API36、固件6.2.0、Spatial SDK BOM6.1.9、客户端清单1.0.56；本轮使用Debug与本地testing，Android Release不在范围内，G0～G6和应用整体审核不变。[设计及接口](../../research/runtime/credential-keyring.md)记录固定GNOME Keyring51.1、GCR3.41.2与libsecret0.21.8.2依据；APK离线私有组件约1.1MiB，不修改冻结底座或包数据库。

原故障在共享总线上取证：默认密钥环Locked=true，正常应用中心启动Zotero后捕获Unlock(default)和Prompt(空窗口标识)，请求连接的真实PID与新Zotero窗口peer一致。监听仅匹配解锁与提示方法，没有监听秘密读写或捕获密码输入；独立提示窗来自gcr-prompter。GNOME原接口可接收父窗口标识，但此次调用为空，不能按应用名或当前焦点猜父关系。PRoot共享D-Bus未接入登录解锁，关闭提示不会使保险箱解锁；本轮没有证明旧版本每次重锁的所有可能机制。

实现由Host在noBackupFilesDir封存每次安装独立的随机密钥，Android Keystore执行AES256/GCM，固定SKR1同UID连接交付内存密钥；Guest经libsecret加密会话创建/解锁本机保险箱。初始化正式准备、会话RUNNING及普通GUI使用同一入口，密钥不在镜像、argv、环境、日志或Guest明文文件中。旧默认锁定时明确返回LEGACY_LOCKED并保持默认；正常解锁后复制并核验条目、检查源变化，再切换默认，原保险箱保留。

105项runtime-supervisor JVM（含4项版本/状态/截断/密钥记录边界）、4项初始化脚本安全检查、Debug构建与模块边界通过。独立测试UID的真实Keystore检查通过：重建对象可恢复同一密钥，96字节封存记录不含明文随机密钥，篡改密文和丢失Keystore密钥均失败且保留原密文；首轮测试运行器缺失未执行，补齐依赖后实际运行通过。

独立Debug验证安装从ABSENT执行正式rootfs和初始应用事务，未覆盖既有验证安装或用户环境。初轮PREPARE_FAILED暴露创建调用的完整D-Bus接口名错误，并核对libsecret在默认别名缺失时返回NULL的语义；两处修正后，只重置本轮尚无凭据的空保险箱并升级验证APK，正式prepareExisting进入SUCCEEDED且实际READY，不重跑无关大包事务。该范围证明修正后的空保险箱创建与初始化准备恢复，不将初轮记为一次性冷初始化通过。

`python3 scripts/keyring_device_gate.py --id initialization.credentials`在同一独立验证安装通过16项无图形窗口检查：标准libsecret写入/读取固定假凭据，锁定旧保险箱时不切默认，解锁假旧保险箱后迁移及读回，原有受管凭据保留，实际强停并重启本轮验证会话后自动解锁，两类凭据继续可读，源加密保险箱保留，无gcr-prompter窗口，固定假凭据清理通过。未枚举或输出用户秘密；验证安装与Keystore测试包已卸载，既有验证安装保持。

最终正式包名Debug APK SHA-256为3f77a8493b62b5570d019d4829403ca79ceb1c3df5e50f31943964100dce356a，覆盖安装保留原rootfs、HOME与配置。部署后原默认真实返回LEGACY_LOCKED，正常Zotero入口再次产生原解锁框；用户在头显完成最后一次旧密码解锁后，实际返回READY且提示窗消失，新旧两份加密保险箱均保留。最终版本重建会话也记录credential_keyring_ready。旧环境复开验证期间，同包被并行覆盖安装并多次因start/finished instrumentation强停；最终APK的Zotero已走真实启动命令，但首帧观察被并行仪器测试中断，原应用无提示复开尚未闭合，不把独立假凭据检查冒充原故障已解决。已有环境的后台检查不再主动新开会话，首次安装复用原准备会话，后续实际会话和GUI启动仍强制准备。用户随后要求交手动验证，本轮不再追加开窗；交接目视操作为正常关闭重开Zotero及重启Linux会话后再次打开，确认均无密钥环提示。

## 普通用户HOME与账户数据库统一

2026-10-29，P6-032；用户报告普通用户显示为alarm，环境HOME为`/home/spatialdesktop`，而账户数据库仍指向`/home/alarm`。固定20260815官方Arch Linux ARM归档实际包含`alarm:x:1000:1000::/home/alarm:/bin/bash`，安装器另追加同UID/GID的spatialdesktop条目；因此环境变量与UID查询会给出不同HOME。依据[passwd字段定义](https://man7.org/linux/man-pages/man5/passwd.5.html)及[getpwuid接口](https://man7.org/linux/man-pages/man3/getpwuid.3.html)，修复归rootfs身份供给，不改用户名、UID/GID、登录shell或PRoot绑定。

RootfsManager在安装READY前及已有环境每次新会话启动时，只将alarm与spatialdesktop条目的第六字段统一为`/home/spatialdesktop`；按原权限原子发布，已一致则不重写，畸形条目或链接拒绝继续，不吞失败。本地模拟器从APK导入的独立初始化流程同步相同字段规则。持久HOME和旧`home/alarm`文件均保留，不建立旧路径别名、不自动搬移或覆盖内容；官方归档的三个shell初始文件仍在原目录，但没有旧HOME字符串，也不再由账户记录选择该目录。

已搜索项目源码、脚本、文档及配方工具，并流式扫描rootfs与guest-base归档全部普通文件内容：修改前源码没有`/home/alarm`硬编码；官方rootfs仅`etc/passwd`含该字符串，guest-base没有引用。运行时HOME、工作目录、PRoot绑定、测试素材和应用供给原已使用`/home/spatialdesktop`，无需替换；`[alarm]`软件仓库名及alarm系统函数不是目录引用。冻结rootfs及overlay内容、hash保持不变，修正由解包后供给承担；未扫描不可达设备内的用户自建配置，不能声称这些文件均无旧路径。

主机验证：`source scripts/lib/linux-common.sh`、`configure_java_proxy`后执行`bash SpatialStudio/gradlew -p SpatialStudio :rootfs-manager:testDebugUnitTest :runtime-supervisor:testDebugUnitTest checkModuleBoundaries --console=plain`，75项rootfs和90项supervisor测试及模块边界通过；覆盖含出厂alarm的新安装、已有双账户升级、无末尾换行、其它字段/用户/权限和文件保留、幂等不换inode、链接与畸形条目拒绝。`bash -n scripts/benchmark-emulator-linux.sh`通过，抽取实际初始化Python代码，以官方passwd运行后核验两账户、其它字段、重复执行不重写和错误输入拒绝通过；没有重置或运行用户模拟器。

`bash scripts/build-linux.sh --skip-bootstrap`完整Debug构建及后置Gate通过，产物为`SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。目标真机入口`bash scripts/adb-linux.sh devices`失败，配置的ADB服务不可达；未安装、未启动会话、未清除数据或创建空间窗口。后续仅需一次新安装/升级身份检查，核验普通用户`$HOME`、`getent passwd alarm`、`getent passwd spatialdesktop`、`getent passwd 1000`及Bash的`~alarm`/`~spatialdesktop`和实际持久目录一致；如需终端画面检查最多一个自有窗口一轮，不跑完整矩阵，达到证据即停止。当前运行未验证，G0～G6状态不变，Android Release不在本轮范围。

## Guest 用户身份重构

2026-11-26，Debug，目标设备 build 6.3.0、API 36；APK SHA-256 `bf91fe630edf0e56d0a8617d968d40a3e89e8901c820fbbc913003df303a036a`，固定 rootfs 20260815，通用补丁 261125，Wine 261112-3，测试应用目录 guest-identity-261125-r1。用户明确授权本地测试及在修改完成后清除应用数据；先构建并部署 Debug APK 和独立本地资源缓存，再执行一次主应用 pm clear。没有远程上传或 Release。

通过 Debug 首次安装入口使用随机测试密码创建 Tester42，未输出或保存明文凭据。环境 261125 提交成功，初始应用完成标记存在，UID 1000 只对应一个普通账户；实际 HOME /home/Tester42，物理 HOME 存在，wheel/video/render/input/audio 均包含新用户名。普通 Guest 启动实际 id、USER、LOGNAME、HOME、当前目录及 getent passwd 的结果一致，预装 Firefox 默认 HTTP/HTTPS 关联存在。新 Chromium 153.0.8010.36-8、Tabby 1.0.238-7、融合版 4.1-2 实际在 ALPM 记录完成，Tabby 配置标记及 serial 禁用值存在。融合版先从本地完整缓存正常核对并安装 Wine 261112-3；状态等待遇进程重建，合成快捷方式干扰目录判定，删除该测试文件并刷新后针对性重试成功，未运行游戏画面。

标准 usermod -l/-d/-m 与 groupmod 返回 0，passwd 显示 renamed42 及 /home/renamed42，Tabby 配置标记迁移。第一次会话停止请求与命令结束重叠而未实际停止，随后后台启动被 Android ForegroundServiceStartNotAllowedException 拒绝；重新置前台并实际确认新的 RUNNING 会话后，普通 Guest id、USER、LOGNAME、HOME、cwd 和迁移配置均通过。所有自建运行断言文件及合成快捷方式已清理，测试数据及应用留在设备，不进行第二次清除。首次创建弹框的实际输入、交互 su 密码认证、图形应用视觉与 Release 均未验证，Gates 与应用审核状态不变。

---

[前篇：sudo 认证、权限与缓存](sudo.md) · [后篇：启动恢复、会话保留与虚拟化边界](recovery.md)
