# 261222 终端管理员授权

从通用环境 261215 增量更新，配合具备[受管文件身份与原生 sudo](../../docs/design/LINUX-RUNTIME.md#受管文件身份与原生-sudo)支持的 APK 使用。依赖既有 guest-base 的 Arch Linux ARM [sudo](https://archlinuxarm.org/packages/aarch64/sudo)、PAM、Python 和 Bash。离线脚本不分发第三方程序，软件许可沿用已安装的发行版包，预留 1 MiB 安装空间。

仅在原有 sudoers 使用默认 root 授权、引入 /etc/sudoers.d 且目录为空时新增 0440 的 20-spatialstudio-wheel。wheel 成员按系统策略使用本人密码认证。已有自定义规则、已移除的 sudo、账户、密码、HOME、应用数据和 Wine 均保留。授权由 sudoers 控制，脚本不增加组成员。安装后在终端运行 `sudo id -u`，通过认证显示 0，返回终端运行 `id -u` 仍显示 1000。

在仓库根执行 `bash environment-patches/261222/build.sh`。本地归档位于 `workspace/final/environment-patch-261222.tar`，配套发布数据见同目录 artifact-local.json。[公开成品](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/patches-261222/environment-patch-261222.tar)已匿名回读，并已登记至[制品清单](artifact.json)和[通用环境选择](../../versions/environment-patches.json)。隔离目录的[真机结果](../../docs/research/device-validation-phase6.md#原生-sudo-交互认证)不代替设置页升级或首装验收。
