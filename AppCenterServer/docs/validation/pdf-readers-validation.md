# PDF阅读与文献管理应用接入

[应用验证](README.md)

## Zotero 11 自用版目录

2026-12-31，[官方 Linux ARM64 归档](https://download.zotero.org/client/release/11.0.1/Zotero-11.0.1_linux-arm64.tar.xz)为 112441568 字节。主程序为 AArch64，Gecko 153.9.0。对照 10.0.7-4，归档内 ELF 直接引用的外部动态库名称集合未变。新版[多主窗与构建标识](../../apps/zotero/patches/README.md#zotero-11-多主窗)保留共享对话框集成和应用中心受管更新策略。启动脚本、原有配置目录和文献库未修改。

[供给清单 1.0.73](../../apps/client-versions/1.0.73.json)选用[11.0.1-1](../../apps/zotero/versions/11.0.1-1.json)。基于 `app-refresh-20261216-inputs` 和实际安装基线重新求解，完整桌面入口审查通过 83 项。最终合集 642933447 字节，共 148 个包。直接读取归档确认主包版本、架构和 AGPL 许可，`spatialdesktop-app-entries 1.0.73-1` 记录了正确主包、图标及入口路径。`zotero.desktop` 使用 `/usr/bin/zotero -url %U`，保留官方 `zotero` 协议、RIS、BibTeX 等关联。功能及管理员审核保持 `unverified`。

[GitCode 批次 apps-2026-12-31](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-12-31)只上传一份 Zotero 完整合集。[附件回执](../../bootstrap/gitcode-apps-2026-12-31-assets.json)和[恢复清单](../../bootstrap/gitcode-apps-2026-12-31.json)均已生成。匿名完整下载与清单大小和 SHA-256 一致，归档结构检查通过。

从服务目标 `1.3` 读取工作台 `1.3.0` 线上目录，保留其他 22 个入口、20 份合集及其顺序。Zotero 更新入口版本、启动配置中的包版本、显示版本映射及下载记录。[远程 Debug 目录](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.3.0-debug)的上传和匿名读取均返回 200，目标均为 `1.3.0-debug`。回读 23 个入口、21 份合集，正文与候选内容一致，ETag 和 Content-Digest 匹配，使用该 ETag 的条件请求返回 304。另行回读正式目录与默认目录，均与发布前一致。

## Zotero 11 正式目录

2026-12-31，自用版发布后按用户要求，将下列目录里的 Zotero 从 `10.0.7-4` 更新至 `11.0.1-1`。各目录分别以原有线上内容为准，保留显示版本、其他入口、合集及顺序。`releaseId` 更新为 `apps-2026-12-31`，复用同一份 GitCode 完整合集。各版本均更新 Zotero 的包版本、软件版本映射和下载记录，只有工作台 1.3.0 的目录含需同步的 `profile.version`。

| 工作台请求版本 | 服务目标 | 目录显示版本 | 入口数 | 合集数 |
|---|---|---|---:|---:|
| [1.3.0](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.3.0) | 1.3 | 1.3.0 | 23 | 21 |
| [1.2.0](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.2.0) | 1.2 | 1.2.0 | 23 | 21 |
| [1.1.2](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.1.2) | 1.1.2 | 1.1.2 | 23 | 21 |
| [1.1.1](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.1.1) | 1.1.1 | 1.1.1 | 21 | 19 |
| [1.1](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.1) | 1.1 | 1.1.0 | 21 | 19 |
| [1.0](https://shop.v50to.cc/v1/store/catalog.json?workbenchVersion=1.0) | 1 | 1.0.68 | 20 | 18 |
| [无版本参数](https://shop.v50to.cc/v1/store/catalog.json) | default | 1.0.68 | 20 | 18 |

工作台 1.0 源码快照 `f046f73a` 的 `ProjectRepository` 支持单文件直链。合集要求最低 APK 版本码 1、环境 261214 和基础镜像 20260815。GitCode 匿名范围请求返回 206。部分请求在 TLS 握手时中断，回读确认对应目录未变后重试。七份目录上传和公开读取均返回 200，服务目标、目录修订值、正文、ETag 和 Content-Digest 均与预期一致，条件请求均返回 304。另行确认 1.0.0 和 1.1.0 分别命中 1 和 1.1，`1.3.0-debug` 目录及修订值未变。本次未在设备上执行升级或运行验收。

## 早期接入

2026-10-28按用户指定接入Evince、Okular、Papers与Zotero。应用审核保持unverified；签名供给、安装事务、实际阅读和管理员确认分别记录。

## 来源与版本

| 应用 | 固定包版本 | 来源与许可 | 运行路径 |
|---|---|---|---|
| Evince | 1:48.4-1 | Arch Linux ARM官方签名包，GPL-2.0-or-later | GTK 3原生Wayland |
| Okular | 26.08.1-1 | Arch Linux ARM官方签名包，GPL-2.0-or-later与LGPL-2.0-or-later | Qt 6原生Wayland，显式安装qt6-wayland |
| Papers | 50.3-1 | Arch Linux ARM官方签名包，GPL-2.0-or-later | GTK 4/libadwaita原生Wayland |
| Zotero | 10.0.6-1 | Zotero官方Linux ARM64归档，AGPL-3.0-or-later | 保留厂商Gecko程序与原生Wayland启动脚本 |

上游功能资料：[Evince](https://help.gnome.org/evince/)、[Okular](https://apps.kde.org/okular/)、[Papers](https://apps.gnome.org/Papers/)、[Zotero安装](https://www.zotero.org/support/installation)与[内置阅读器](https://www.zotero.org/support/pdf_reader)。Zotero提供官方Linux ARM64制品，本轮固定[10.0.6归档](https://download.zotero.org/client/release/10.0.6/Zotero-10.0.6_linux-arm64.tar.xz)，SHA-256为`0df2782926a70d2744286640262c9d3e81725bc68182c0d752d855a2b620ea60`；未执行安装脚本、浏览器插件安装或账号登录。

现有冻结依赖为Qt 6.11.2与Poppler 26.08.0。当前滚动镜像的部分新包已使用Qt 6.12或要求Poppler 26.10.0，因此采用[2026-09-21归档镜像](https://pkgmirror.sametimetomorrow.net/aarch64/repos/2026/09/21/extra/)保存的官方原包与原始签名；字节相同且仍在当前镜像的包从当前镜像取得。归档托管不是重新构建来源，所有包仍需通过项目现有Arch Linux ARM信任链；版本、来源、大小、许可与包/签名摘要逐项固定在配方中，不将社区托管等同于官方服务可用性保证。

## 供给与边界

新仓库应用通过固定主包及附加依赖扩充已签输入；旧包版本、架构和包/签名字节保持。输入准备保留既有厂商包并接纳固定来源的新厂商包；源码/厂商重封装包使用项目签名信任，官方原包继续使用官方信任链。未重编译的官方原包与厂商程序允许在相同APK基线、运行时和架构下重组已签依赖，保留原快照溯源与主包签名；源码重建仍要求编译输入兼容，最终完整依赖必须由真实libalpm求解。厂商构建器增加tar.xz输入，沿用固定根、资源树映射、AArch64主ELF摘要、越界及链接校验。Zotero仅生成结构化命令入口和desktop，不运行其shell安装器；包内脚本来自固定归档，用户文件参数保持argv。

四款均使用完整依赖合集与本地HTTPS供给。上架不授予管理员审核，也不代表Android Release或GPU/性能Gate；运行失败按具体机制记录，不以安装成功替代可用结论。

## 本轮结果

已签发布`pdf-readers-20261028-r1`，匹配客户端清单1.0.51，包含537个包与24个完整合集、26个下载入口；382个旧普通包的版本、架构和包/签名字节逐项保持。四款完整合集的真实依赖求解、成员摘要及gzip CRC检查通过，PipeWire主包与冻结库均为1:1.6.9-1。主机185项检查通过，7项按环境跳过；匹配Debug客户端已部署，四款均经应用中心真实下载、签名安装及精确版本、图标审计；应用功能和管理员审核独立维护，审核状态均保持unverified。

配方适配说明已纠正为实际原生Wayland会话，不宣称入口自动创建独立D-Bus；重新生成三款仓库制品回执后，官方包与原始签名摘要均保持，生成的客户端身份/策略与已测安装包逐字节相同，已发布合集保持不可变。

## Gecko窗口归属与受管程序更新

当前适配选择Zotero10.0.7-3及客户端清单1.0.55，固定官方10.0.7 ARM64归档，主ELF、Gecko共享对象与原始启动脚本保持。10.0.7-1仅修改设置入口，用户随后确认插件窗口仍独立；新修订撤销菜单补丁，在公共Gecko启动入口加载同一[共享创建上下文模块](../../apps/zotero/patches/README.md)，应用界面和业务脚本全部与官方一致。公开创建器只对明确dialog补依附关系，已有父对象优先，否则仅使用仍在分派的可信chrome事件来源；普通主窗及独立阅读器保持。

已发布10.0.7-2生产模块曾把初始about:blank文档unload误作窗口关闭，隔离复验仍独立，未升级用户环境。10.0.7-3改由标准domwindowclosed清理，并更新真实App BuildID使旧缓存自然失效；13项运行时边界与200项供给检查通过（7项环境跳过），实际隔离复验插件/设置/第二主窗辅助在首映前30/19/6毫秒声明准确父，未建独立容器；第二主窗有独立容器，辅助准确归它，实际父Surface像素通过。已发布gecko-window-context-20261030-r2，24个完整合集与26个入口校验通过，537个包仅Zotero与入口包变化，冻结基线保持；Zotero合集639024141字节、SHA-256=7c1df66402313e93027cd5b5b9037723a8c406aa9dcc20d7f5bb1a2f6b41571f。正常用户环境签名更新、运行前后资源hash与数据inode保持通过；原插件/设置菜单首映前25/44毫秒归父、独立容器0，实际父Surface像素与关闭保留主窗通过；不据此标完整审核通过。

设备原生更新器曾把10.0.6-2资源替换为10.0.7，而包数据库仍记录旧版；当前包按Gecko标准DisableAppUpdate策略将程序更新交给应用中心签名事务，保留同步、扩展及其它保护。归档、共享模块、启动入口及INI均锁定前后hash，发布不覆盖旧版本；独立主窗、无声明及无有效来源的窗口不使用应用名、标题、PID、焦点或时间规则猜测。应用全功能和管理员审核仍为unverified。

