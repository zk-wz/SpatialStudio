# osu! Linux ARM64 安装包

[制品与发布核对](README.md)

应用中心展示版本为2026.1005，包版本为2026.1005-2，客户端选择清单为1.0.56。程序来自osu!上游2026.1005.0-lazer源码的Linux ARM64 self-contained构建，沿用已确认的程序负载；它不是上游官方ARM64二进制发行版。源码、构建参数及固定依赖见[版本锁](../../apps/osu/versions/2026.1005.json)，身份与管理目标见[应用配方](../../apps/osu/app.json)。

## 成品与公开来源

[GitCode apps-2026-11-12](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-11-12)仅新增osu!完整安装合集，文件为osu-2026.1005-2-e0eea8fc4211c1d5-aarch64.tar.gz，652289047字节、89个软件包、90个平面归档成员，采用单附件，无需分卷。最终成品的固定直链及长度见[发布描述](../../bootstrap/gitcode-apps-2026-11-12-artifact.json)，附件回执及完整恢复清单分别为[本批回执](../../bootstrap/gitcode-apps-2026-11-12-assets.json)和[恢复清单](../../bootstrap/gitcode-apps-2026-11-12.json)。[默认恢复清单](../../bootstrap/gitcode-app.json)已登记本包，原有应用的直链复用，没有重新上传旧合集。

应用上传使用通用最终成品发布入口publish-artifact.py的apps类别；现有upload-gitcode.py的旧批量路径仍强制读取已移除的应用sha256字段，未为上传恢复该门槛或重传旧应用。本批只校验上传结果、匿名可访问性、长度及归档/依赖结构，应用不验签、不比较下载hash；描述中的旧hash字段只作兼容记录。

## 安装与启动约定

安装包相对固定 20260815 rootfs 及 261105 环境基线求解完整递归依赖，已发布归档中包含 alsa-plugins 和 pulseaudio-alsa 1:1.2.12-6，保持原字节。游戏的 BASS 使用 ALSA 默认 PCM；当前会话将它接入 PipeWire，不需要运行 PulseAudio。程序安装于 /usr/lib/osu-lazer，启动器仅为该进程设置同目录 LD_LIBRARY_PATH，不修改系统图形驱动、音频服务或用户音量。首次 framework.ini 不存在时创建 Windowed、1366×768 和 Limit2x 默认值，已有设置不覆盖。

继续使用精确desktop ID osu-arm64-trial.desktop，以保留已确认的游戏分类和官方图标映射；该ID只是内部兼容身份，显示名称为osu! lazer。原本机受管试用快捷方式在内容精确匹配后移到备份目录，旧试用程序和用户游戏目录不删除；新包使用标准/usr/share/applications入口。应用中心安装目标为osu-lazer及共享入口包，普通卸载目标仅为osu-lazer，不提供数据清除功能。

包内保留osu! MIT许可证、原名称/图标归属、BASS等第三方条款来源，以及.NET运行时的完整LICENSE和THIRD-PARTY-NOTICES。不包含用户谱面、账号、设置或诊断脚本。默认构建可从固定源码重新编译；本批通过显式--reuse-publish导入本应用workspace内已验证的ARM64发布目录，构建回执记录复用来源。

## 本地供给与验证范围

本地testing目录发布为apps-osu-261112，新增osu条目并保留已有入口及原下载路由；文件服务保存本份完整合集。新目录/安装响应为普通JSON，不携带运行命令。宿主服务和头显HTTP/HTTPS健康、实际目录、osu版本安装响应及新合集1字节Range/总长度通过，未借此宣称完整下载或安装成功。

接入时修正共享device.py的健康检查：旧版读取顶层url，当前schema6使用parts；现在兼容旧单文件和新parts，检查全部卷是否本地可用，并按首卷真实大小核对Range。修复后完整链路检查通过，不引入应用名判断。制作时的合并工作区客户端注册表生成28入口，Debug构建、模块边界及保留数据仅安装通过，未自动启动应用。用户已确认此前同版本程序流畅且有声；本份正式包经应用中心下载、安装和标准入口启动仍交用户手动验收，Android Release不在本轮范围。

