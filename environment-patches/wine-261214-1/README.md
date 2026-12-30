# Wine 完整能力包 261214-1

本版为旧客户端的发布记录，不是[当前下载目标](../../versions/wine-patches.json)。当时只从未安装基线 260815 执行，用户确认后才下载，安装空间预算 2 GiB。先执行 wine-runtime，将离线运行库展开到受管暂存目录，检查成员路径、链接、大小、权限和运行库标记后就位。再执行 wine-launcher，保留用户自建入口，原子安装受管脚本并核对可执行状态。两步各有 apply 与 verify，Host 记版后刷新目录。安装不迁移旧版本，不修改用户前缀、存档或其他应用。

[来源清单](inputs/runtime-sources.json)和[许可说明](inputs/NOTICE.txt)记录 QEMU 10.0.13、Wine 11.21、Mesa 26.2.2、DXVK 3.1.1 及运行库来源。旧版制作脚本、加载包装和补丁保存在 Git 历史 `fbfab35`，不再作为新版本的制作输入。已发布的[制品描述](artifact.json)、安装合同与存量用户的入口保持兼容。

新版本使用[原生 ARM64 Wine 与 FEX 配方](../wine-261229-1/README.md)。
