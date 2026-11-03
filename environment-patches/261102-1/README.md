# 261102-1 初始环境补丁

本配方支持260815基础环境，目标为261102-1。patch.json、安装计划和目录版本一致；APK通过versions/environment-patches.json选择，下载元数据见[artifact.json](artifact.json)。最终成品为workspace/final/environment-patch-261102-1.tar，包含payload/、patch.json、install-plan.json、progress.json和逐成员大小/SHA-256清单members.json。

## 本机制作方法

本机准备完整payload后显式打包；构造目录及编译产物留在workspace/，方法和安装约定由Git维护。下列组件入口可供维护者按需要重新制作材料，不作为其他开发者构建APK的前置条件：

| 内容 | 维护入口 | payload中的目标 |
|---|---|---|
| guest-base、签名包及包数据库 | scripts/fetch-guest-base-linux.sh、scripts/guest-base/build-in-wsl.sh | guest-base.tar.zst、guest-base-manifest.json |
| Mesa与GPU组件 | scripts/build-mesa-linux.sh、upstream/patches/mesa/ | gpu-mesa.tar.zst |
| 共享字体 | scripts/fonts/prepare.py | shared-fonts/ |
| 输入法组件 | scripts/guest-ime/prepare.py | chinese-ime/ |
| 凭据组件 | scripts/guest-keyring/prepare.py | credential-keyring/ |
| XKB数据 | native/crates/rootfs-transcode的XKB打包入口 | xkb.tar.zst |
| 初始应用及完整签名file仓库 | AppCenterServer/scripts/initial-apps.py的--selection及--output入口 | initial-apps/ |

将本机确认的上述文件准备到workspace/output/payload/后，检查包身份、依赖、许可证、签名与安装范围，再执行：

```bash
bash environment-patches/261102-1/build.sh
python3 AppCenterServer/scripts/publish-artifact.py --file environment-patches/261102-1/workspace/final/environment-patch-261102-1.tar --tag patches-261102-1 --descriptor environment-patches/261102-1/artifact.json --patch-version 261102-1
```

其他本机payload目录通过build.sh的--payload参数指定。脚本记录实际成品摘要；下载方以发布清单核对传输字节，不要求重新制作相同字节。内容修改时使用新日期版本，不能覆盖同版本成品。APK构建直接读取已发布清单，不执行这些制作入口。

## 安装约定

progress.json声明15项顺序操作。设备完整下载并校验成品、成员和结构后，使用本地签名仓库及公钥安装；不执行-Sy/-Su/-Syu或联网取钥。rootfs本地解包期间可预取成品，安装阶段只读已验证文件，失败停止并保留用户状态，不自动回滚。基础rootfs始终为20260815原始镜像，补丁单独定义定向软件与组件修订。

流程见[补丁制作与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)，实际构建及交付范围见[网络初始化交付记录](../../docs/research/network-initialization-20261103.md)。
