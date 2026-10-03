# 本地直链测试环境

目录服务只发链接；安装包在 `downloads/appcenter/packages/`，由独立Python HTTPS进程
读取。原始已验签快照在 `downloads/appcenter/snapshots/`，不属于目录服务数据目录。
当前使用schema v2，release `mousepad-links-20261004`，Mousepad 0.7.0-1仍为candidate。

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

本轮直接复用先前141包已验签快照，构建完整依赖ZIP并签署新的直链目录：

```bash
python3 AppCenterServer/scripts/publish-links.py \
  --from-release downloads/appcenter/snapshots/releases/mousepad-20261004 \
  --signing-key tmp/appcenter-first/private/catalog-private.pem
```

现有release禁止覆盖；复验时无需重新发布。后续要变更直链，在TOML选择新release ID，
给发布工具传 `--download-url 'https://实际公开附件直链'`。URL被签名，不在客户端写死GitCode
路径或密钥。不提供用户真实GitCodeURL时继续用本地HTTPS，不猜测公开链接能否匿名访问。

从真实包基线重新求解仍使用build-mousepad.py（baseline/签名私钥/OpenPGP目录都在
仓库忽略路径）；它先验证官方包/DB，再调用相同ZIP/直链发布逻辑。原包不需要从源码重编。
发布工具需要本地构建存储，目录服务部署只需要catalog.json/catalog.sig和公开目录公钥。

## 下载/安装与迁移

当前目录约78KiB，ZIP为506616167字节（约483MiB），含完整升级/共享依赖/141包，
不是Mousepad本体大小。服务返回artifact.url/size/hash，客户端直连该HTTPS URL，支持
Range续传、缓存复核、完整ZIP验hash及严格成员展开，再由libalpm完整计划/签名提交。
下载预取仍在确认计划前；精细进度/取消、空间准入/故障矩阵仍开放。

从旧schema/release迁移后，若已启动旧包服务，运行中换源会被拒绝。请先重启应用/会话
（不卸载APK、不清rootfs/home），再安装。旧已装应用可离线列举/卸载；内置终端直接打开。
卸载软件前关闭其所有窗口；卸载不会主动删除home文档。

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
scripts/test-package-transactions-linux.sh
python3 scripts/appcenter_device_gate.py
```

本轮Debug安装没有数据重置。Release没有本地testing配置/开发CA，仍由用户按正式签名
规则验证；正式构建、签名冲突清数据、静态smoke和未覆盖项见 [报告](../../docs/research/appcenter-direct-links-validation-20261004.md)。

## 测试与旧服务停用

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
python3 scripts/test_project_config.py
```

16项真实发布/HTTP/HTTPS测试和11项配置校验通过；客户端测试覆盖跨进程直连、TLS拒绝、
续传/缓存修复、HTTPS重定向/降级拒绝、危险ZIP与签名/兼容/重放拒绝。真机完整安装管理
循环及基础smoke通过；流量观测证明目录未承载ZIP，不代表真实GitCode/CDN已验证。

旧ArtifactStore配置/证书、本地developer-key/签发副本/known_hosts/相关锁与缓存已删除，
旧入口禁用。[远端停用未确认及控制台命令](../../ArtifactStore/docs/retirement.md)。
