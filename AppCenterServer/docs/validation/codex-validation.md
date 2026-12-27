# Codex官方桌面供给核验

[应用验证](README.md)

## 26.1218.51550 语音浮窗

2026-12-27，[官方 ARM64 稳定索引](https://persistent.oaistatic.com/codex-app-prod/linux/deb/dists/stable/main/binary-arm64/Packages.gz)和官方当前下载的 Deb 包头均给出 `chatgpt 26.1218.51550 arm64`。[版本锁](../../apps/codex/versions/26.1218.51550-1.json)使用官方池的精确文件地址。实际 Deb 为 526155894 字节。主程序为 AArch64，Deb 依赖和主程序所需动态库与上一供给版本一致。保留 `chatgpt.desktop`、`chatgpt %U`、原有 MIME 声明、图标、命令链接和专有许可记录。

对照 26.1007.71326、26.1209.32027 和 26.1218.51550 的主进程脚本，[资格变化条件](../../apps/codex/patches/README.md)各有一处。新版渲染端按会话决定是否注册，主对话可见性和焦点参与显示资格计算。主进程在失去资格时直接或延时切换位置，注销窗口也调用同一回退函数。补丁只改失去资格的条件。打包暂存区与官方原包对比，只有一份 JS 多出 27 个字符，语法检查通过。仅去掉对应的预编译缓存及一条索引，保留 7 个外置原生模块。静态对照不代表真机通过。

使用 `app-refresh-20261216-inputs` 冻结仓库和[供给清单 1.0.72](../../apps/client-versions/1.0.72.json)构建。83 项桌面入口审查通过。最终合集基于 rootfs 20260815 和环境 261214，共 147 个包。直接从合集读回 `chatgpt-26.1218.51550-1-aarch64.pkg.tar.xz`，语音条件已写入且脚本语法检查通过。`spatialdesktop-app-entries 1.0.72-1` 中 `chatgpt.desktop` 的来源、路径、图标与实际主包一致。

GitCode [apps-2026-12-27](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-12-27) 只上传一个完整合集，1111879998 字节。[附件回执](../../bootstrap/gitcode-apps-2026-12-27-assets.json)与[恢复清单](../../bootstrap/gitcode-apps-2026-12-27.json)指向同一文件。通过公开地址完整下载，长度和分发摘要均匹配。旧版批次保留。发布后用户反馈语音切窗复验正常。整款应用仍为 `unverified`。

工作台 1.3.0 目录上传和匿名回读均为 HTTP 200，目标为 `1.3`。公开正文与候选目录内容一致，ETag 与 Content-Digest 均匹配。带旧 ETag 请求返回 200，带新 ETag 请求返回 304。保留 23 个入口及图标、21 个合集。仅 ChatGPT 入口及对应归档变更，WPS 保持 `12.1.2.26885-3`。

## 26.1007.71326 早期供给

2026-10-15，使用OpenAI官方Linux ARM64 Deb 26.1007.71326，真实包名chatgpt、desktop身份chatgpt.desktop，桌面应用包含Codex。来源、下载hash与主ELF摘要固定于[版本锁](../../apps/codex/versions/26.1007.71326-2.json)；公开latest入口变化时，构建通过hash拒绝静默升级。版本号与主程序架构已经dpkg-deb及ELF头核对；Deb附带的copyright描述Electron许可，不代表整个专有桌面应用采用MIT，产品许可保留LicenseRef-OpenAI-Proprietary。

静态扫描保留payload中的34个AArch64 ELF，另有硬件插件附带的5个ARM32与6个x86-64预构建模块；相同插件同时提供Linux ARM64 HID、串口及控制模块，不删除厂商多平台资源，也不将未测试硬件功能标为可用。Deb从官方HTTPS获取并固定hash，本轮未核验OpenAI仓库的独立签名；重封装包与数据库使用项目签名。

[配方](../../apps/codex/app.json)保留完整厂商payload，不执行Deb维护钩子，原有usr/bin/chatgpt相对链接保持；2026-10-15用户明确接受仅在本应用图形入口关闭Electron沙箱，Codex命令保护保持原配置；图形采用原生Wayland与ANGLE/GLES。新增libusb1.0.30-1保持Arch Linux ARM原签名，验签通过；其余依赖复用既有冻结输入，未升级既有包。

签名标准包与单应用完整依赖合集按修订2生成；统一发布保留现有冻结依赖和已签包字节，新增chatgpt与libusb，不混用不同签名数据库的候选合集。

[客户端清单1.0.33](../../apps/client-versions/1.0.33.json)保留原19个下载入口，新增一个开发分类入口，生成注册表共20个下载入口；商店名称“ChatGPT”，官方图标取自同一Deb，usageInstructions为空，validation保持unverified。本地testing目录与文件来源已切换到codex-center-20261015-r1。

原程序在当前Debug设备的图形沙箱检查阶段退出；用户已接受的修订2配置已由应用中心完成真实下载、签名安装及正常入口启动，取得登录界面实际像素。独立Codex命令隔离检查仍失败，未关闭命令保护；账号登录完成、本地项目执行及管理员审核未证明。供给核验不授予应用审核通过。

构建命令为`AppCenterServer/apps/codex/build.sh 26.1007.71326-2`；客户端声明生成使用`python3 AppCenterServer/apps/tools/generate_client.py --selection AppCenterServer/apps/client-versions/1.0.33.json --output tmp/codex-client-1.0.33`。官方平台要求见[Linux桌面说明](https://learn.chatgpt.com/docs/linux/linux-app)及[命令沙箱说明](https://learn.chatgpt.com/docs/sandboxing?surface=app)。

统一发布codex-center-20261015-r1包含375个固定包、20个下载入口和18个完整合集；全体合集及内部成员、统一数据库与基线核验通过，总下载制品11491604156字节。Codex合集为codex-26.1007.71326-2-fa08757037dbc5e5-aarch64.tar.gz，1052519430字节，SHA-256为`cc00552ed098b3a8cc90bae73000acb753b5b6623407a1b8d5ea8cd0b1204560`，含146包及294成员。

文件服务启动核验全部保留的历史合集，超过管理脚本默认45轮等待；等待同一进程完成后，catalog与files健康检查均返回ready=true。未反复重启、删除历史路由或关闭校验；Debug客户端同签名覆盖安装与rootfs基础检查通过，未清应用数据。应用中心真实下载1052519430字节并完成签名安装，包版本、20下载入口、开发分类、APK收录身份及512×512图标核对通过；正常入口取得登录界面。

当前用户默认浏览器曾回退选中chatgpt.desktop，点击登录重新启动原应用并失败；通过标准默认浏览器设置改为chromium.desktop后，实际按钮已打开Chromium认证标签，codex回跳关联保留。认证服务返回地区不支持，未完成账号登录或回跳；本地命令隔离与管理员审核仍开放。最初修复为当前用户配置；后续浏览器包已加入缺省初始化及选择保留，见[默认关联规则](browser-defaults-validation.md)。

2026-10-29核对修订3的配方、版本锁与封装工具：没有浏览器调用源码补丁、BROWSER覆盖或强制Chromium的调用方包装；上述Chromium选择是当轮标准用户关联，不是本应用持续施加的策略。更换默认浏览器沿标准XDG选择生效，既定Electron图形参数属于本应用运行条件，不决定外部浏览器。历史认证按钮结果不自动证明当前登录、认证地区或回跳已通过。

2026-10-15，按用户要求将应用中心中英文名称统一修正为官方名称ChatGPT；Debug客户端1.0.35同签名覆盖安装，设备应用中心刷新结果确认name=ChatGPT，dataReset=false，rootfs和Linux home保留。该修改只涉及客户端展示名称，复用既有签名供给。

名称修正的Linux包修订3已生成并验签；逐成员对照修订2，4128个非包元信息成员的类型、权限、链接及文件摘要完全一致，仅.PKGINFO更正名称、包修订及构建元信息。官方程序、命令入口、图形参数与Codex命令保护保持原有字节与配置；软件版本仍为26.1007.71326。修订3已随deepseek-harness-20261015-r1供给及Debug1.0.36部署，实际签名升级通过；应用中心返回名称ChatGPT、包版本26.1007.71326-3和软件版本26.1007.71326，数据保留。

