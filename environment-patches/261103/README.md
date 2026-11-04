# 261103 定制适配升级保护补丁

本补丁接在261102-1之后，向标准pacman配置补齐已安装应用、共享定制运行库和包服务ABI提供包的升级排除。全新环境按260815→261102-1→261103安装；已有261102-1环境只执行本补丁，不重装基础rootfs或预装应用。261102-1已发布成品保持不变。

## 安装内容

[protected-packages.json](protected-packages.json)记录客户端1.0.56的应用主包、显式附加运行包、共享入口包、定制glycin及提供libalpm的pacman。只为实际已安装包补IgnorePkg，未安装或用户主动卸载的应用不安装、不预先排除；后续商店安装仍由PackageService按真实显式目标维护名单。私有GPU、输入法及凭据目录不属于发行版同名包，不扩大到全部传递依赖。

[apply.sh](apply.sh)与[verify.sh](verify.sh)顺序调用[protect.py](protect.py)，仅执行本地pacman -Qq和pacman-conf查询。脚本保留已有配置、注释及排除规则，将缺项追加至/etc/pacman.d/spatialstudio-ignore.conf，并确保/etc/pacman.conf和/etc/spatialdesktop/appcenter-pacman.conf的options引用该文件；之后核对两份配置的有效IgnorePkg。路径重定向、缺失配置、查询或写入失败即停止，不执行安装、升级、联网、回滚或用户数据清理。

本补丁依赖261102-1已安装的Bash、Python和pacman，不提供新的第三方二进制。脚本及名单由本仓库维护；执行和验证入口及全部新增负载随最终成品交付，APK只固定下载清单。版本文件异常时仍由公共准入拒绝更新，不在脚本补写版本。

## 制作与发布

```bash
bash environment-patches/261103/build.sh
python3 AppCenterServer/scripts/publish-artifact.py --file environment-patches/261103/workspace/final/environment-patch-261103.tar --tag patches-261103 --descriptor environment-patches/261103/artifact.json --patch-version 261103
```

产物留在workspace/。发布需核对全部公开字节，来源和制品登记见artifact.json；运行验证由用户手动执行，构建和静态核对不代替实际升级验证。
