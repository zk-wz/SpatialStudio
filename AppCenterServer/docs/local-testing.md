# 本地直链测试环境

目录服务只发链接；安装包在 `downloads/appcenter/packages/`，由独立Python HTTPS进程
读取。原始已验签快照在 `downloads/appcenter/snapshots/`，不属于目录服务数据目录。
当前使用schema v2，release `note-apps-catalog-20261004`，NOTE.md 的九个 Linux GUI 入口均为 candidate；foot 与 Host 播放器继续由 APK 提供。版本见 APK candidate-apps.json。

## 配置和启动

维护gitignored `spatialstudio.local.toml`（参考根example）：

- `[appcenter]`：目录监听/设备URL、仅元数据data_dir、release与APK固定公开公钥。
- `[appcenter_files]`：独立文件监听/设备HTTPS URL、packages目录、本地TLS证书/私钥。
  两个数据目录必须分离、端口不同。本段只用于开发机，生产目录部署不需要它。

```bash
python3 AppCenterServer/scripts/init-local-files.py
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/device.py
# 两进程一起重启/停止：
python3 AppCenterServer/scripts/service.py restart
python3 AppCenterServer/scripts/service.py stop
# 仅目录进程（不读取安装包）：
python3 AppCenterServer/scripts/service.py start --role catalog
```

当前参考端口目录14221、文件14222；真实值来自本机TOML。真机两个USB reverse把回环
地址分别接到WSL，不碰模拟器/Windows防火墙。USB或ADB重启后重跑device.py。
本地文件HTTPS证书仅在Debug回环域受信；证书更新后重建Debug APK，禁止TrustAll/insecure。

## 构建/发布

已有快照可封装为直链目录（必须在TOML选择尚未使用的新release ID）：

```bash
python3 AppCenterServer/scripts/publish-links.py \
  --from-release downloads/appcenter/snapshots/releases/note-apps-catalog-20261004 \
  --signing-key tmp/appcenter-first/private/catalog-private.pem
```

现有release禁止覆盖；复验时无需重新发布。后续要变更直链，在TOML选择新release ID，
给发布工具传 `--download-url 'https://实际公开附件直链'`。URL被签名，不在客户端写死GitCode
路径或密钥。不提供用户真实GitCodeURL时继续用本地HTTPS，不猜测公开链接能否匿名访问。

从真实包基线重新求解使用build-mousepad.py；默认只提供Mousepad；--with-chromium 加浏览器，--with-note-apps 构建九入口完整集合：

```bash
python3 AppCenterServer/scripts/build-mousepad.py --with-note-apps \
  --baseline tmp/appcenter-first/device-pacman-local.tar \
  --signing-key tmp/appcenter-first/private/catalog-private.pem \
  --gnupg-home tmp/appcenter-first/private/gnupg
```

输入基线/签名目录在项目忽略路径。工具每次清理独立solve-root，从固定基线求完整升级，
验证官方ARM包和实际DB后签署目录；原包无需从源码重编。任一 APK 固定候选版本漂移时停止，
不能自动给新版授予profile。已发布版本不可覆盖；现有测试直接启动服务即可。
发布工具需要本地构建存储，目录服务部署只需要catalog.json/catalog.sig和公开目录公钥。

复用当前已验签、固定版本且 base/overlay 一致的完整升级快照，可在选择新 release ID 后
重新制作带共享入口包的集合，无需再追随 rolling 镜像：

```bash
python3 AppCenterServer/scripts/build-mousepad.py --with-note-apps \
  --from-release downloads/appcenter/snapshots/releases/note-apps-catalog-20261004 \
  --signing-key tmp/appcenter-first/private/catalog-private.pem \
  --gnupg-home tmp/appcenter-first/private/gnupg
```

## 下载与安装

当前目录177964字节，ZIP为915458574字节（约873MiB），含完整升级/共享依赖/324包，
是共享集合大小，不是单个应用的下载大小；本地文件为`downloads/appcenter/packages/note-apps-catalog-20261004.zip`。服务返回artifact.url/size/hash，客户端直连该HTTPS URL，支持
Range续传、缓存复核、完整ZIP验hash及严格成员展开，再由libalpm完整计划/签名提交。
下载预取仍在确认计划前；精细进度/取消、空间准入/故障矩阵仍开放。

切换 release 前须关闭当前会话，包服务运行时禁止修改其来源。新Debug重启后先从当前
目录完成一次在线安装，再执行离线循环。已有全部候选时，先卸载一款、停止Linux会话并
重启应用，再重新安装该款，把共享入口包纳入同一事务；之后其余已安装应用也使用该规则。
无需卸载APK或清除rootfs/home。已安装应用可离线列举和卸载，内置终端直接打开。
卸载软件前关闭其所有窗口；卸载不会主动删除home文档。LibreOffice 三入口共包，删除/重装按套件处理；启动 wrapper 只在真实 soffice.bin 存在时提供，gtk3/Wayland 并有限处理首次退出 81。

每款安装计划同时包含主应用包和 `spatialdesktop-app-entries 2.0.0-1`。共享包只安装
16个标准NoDisplay覆盖和完整供给审查/许可文件，不含二进制、服务或安装脚本。
发布前扫描base/overlay/所有依赖的desktop及软链接，未知可见入口或公开项缺APK图标
阻断发布。默认公开NOTE九款、内置终端、Vim，完整分类见[验证报告](../../docs/research/appcenter-direct-links-validation-20261004.md)。
原依赖文件与包签名保留，共享包受保护，离线/卸载规则保留；用户home同ID可覆盖，
未知本地应用及PNG/JXL图标继续发现，不用候选白名单筛选运行时列表。规则修改须上调版本。
当前分发只用于 Debug testing，Release 没有该测试源。

NOTE 应用图标内置于 APK，不等待目录/rootfs/网络，十款公开 SVG 生成 512px PNG（含终端和Vim）；imv 使用项目图片查看器矢量。原 SVG、作者、许可和 hash 随 assets/store-icons 分发。打开准备期间相同入口按钮禁用，切页共享状态，终态恢复。
Chromium使用既有Ozone Wayland/ANGLE OpenGLES启动策略，PRoot下浏览器沙箱禁用，
卡片明示该限制。本轮实际Surface为L0，GPU初始化有错误；只证明基础网页可用。
中文输入、媒体、WebGL、浏览器文件下载及头显体验尚未通过完整审核。

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
scripts/test-package-transactions-linux.sh
python3 scripts/appcenter_device_gate.py --app chromium --mode cycle
# 可选 thunar/gimp/mpv/imv/libreoffice-writer/libreoffice-calc/libreoffice-impress；默认 Mousepad
python3 scripts/appcenter_device_gate.py --app libreoffice-writer --mode cycle
# 同一包对应 Writer/Calc/Impress，卸载任一项移除整个套件；open只请求实际商店启动：
python3 scripts/appcenter_device_gate.py --app chromium --mode open
python3 scripts/appcenter_device_gate.py --app mousepad --mode open-twice
```

Release没有本地testing配置/开发CA，仍由用户按正式签名
规则验证；正式构建、签名冲突清数据、静态smoke和未覆盖项见 [报告](../../docs/research/appcenter-direct-links-validation-20261004.md)。

## 测试

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
python3 scripts/test_project_config.py
```

20项真实发布/完整入口审查/HTTP/HTTPS测试和11项配置校验通过；客户端测试覆盖跨进程直连、TLS拒绝、
续传/缓存修复、HTTPS重定向/降级拒绝、危险ZIP与签名/兼容/重放拒绝。真机完整安装管理
循环及基础smoke通过；流量观测证明目录未承载ZIP，不代表真实GitCode/CDN已验证。
