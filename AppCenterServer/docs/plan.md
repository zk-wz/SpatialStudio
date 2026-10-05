# 应用中心签名直链服务设计

> 版本：4；更新：2026-10-04；本地直链模式已实现，GitCode实链/生产发布尚未验证。
> 本项目独立于Android；任务状态唯一入口为 [TODO.md](TODO.md)。

## 1. 目标与边界

应用中心服务器**只保存并发放签名目录、预编译应用直链与校验信息**，不存安装包、不代理
下载、不从GitCode取包再转发。客户端点击安装后取得固定版本的HTTPS直链，直接从文件
宿主下载；目录请求仍有小量服务流量，但安装包不经过该服务器。

正式软件仍只提供经过审核的版本。启动方式固定于APK的launchProfile，服务器没有argv、
环境、shell或远端执行字段。终端由APK默认离线提供，不进入下载安装目录，也禁止商店
卸载。当前 NOTE.md 九入口作为 testing 候选提供；精选审核仍按 Phase 6.3 逐款验收。
不设计应用中心UI、账户、支付、消息推送或云编译。


## 2. 三方责任

|对象|负责|不负责|
|---|---|---|
|开发/审核机|选择/必要时编译ARM包、真实libalpm完整求解、验证来源/签名/许可、生成ZIP与签名目录、应用审核|在小服务器/头显编译或保存开发者下载凭据到APK|
|目录服务|只读签名元数据、固定版本/profile/runtime、HTTPS直链、size/SHA、目录切版/撤回|存包、代理/转发、GitCode认证上传、执行启动命令|
|文件宿主|响应客户端直接下载；正式计划用GitCode，本地用独立Python HTTPS文件夹|决定应用是否已审、提供新的信任根|
|Android/guest|验目录签名/runtime/profile/序列，直链下载与有界展开，libalpm完整升级/安装/卸载，按本地策略启动|自行从各官网/ARM镜像补包、接受远端脚本、要求终端先下载|

用户没有提供实际GitCode附件URL，本轮不登录/上传GitCode，也不承诺其链接永久有效、
匿名访问、Range或文件配额已经满足。后续以用户给出的公开直链做独立验收；私有仓库
账户token不能放进公开目录或APK。

## 3. 保持 pacman/libalpm 包管理

包本体仍采用Arch Linux ARM aarch64/any的已编译签名包；改动过的应用才在独立构建域
重编译。根基线保持用户指定的官方rootfs/hash。快照覆盖实际APK base/overlay的全部
受管升级、应用依赖、provides/conflicts和hook条件，不以递归包名估算作为发布输入。
完整系统升级与目标安装保持同一事务，禁止partial upgrade、关闭签名或外源补缺。

为符合“一个安装直链”，本地将完整依赖集合封装为**扁平ZIP**：ZIP内为包、分离签名和
项目仓库DB/签名。包已经压缩，本轮使用ZIP_STORED，不复制rootfs，不改变包字节。
目录签RSA-3072/SHA-256准确字节；项目DB和官方包继续OpenPGP验证。ZIP hash不是替代
这些签名。正式多应用共享依赖/增量ZIP可后续优化，不能因此混入未知版本。

## 4. 当前 schema v2

沿用有界的app/runtime/release/版本/序列/有效期/文件与包元信息，新增：

```json
{"artifact":{"url":"https://文件宿主/固定版本.zip","format":"zip","size":123,"sha256":"64位小写SHA-256"}}
```

URL也是签名内容；不从服务器新公钥建立信任，不依赖跨语言重序列化。客户端拒绝错签、
重复/未知字段、旧序列、过期目录、错runtime/资产hash/架构、未知profile或版本。当前
APK candidate-apps.json 固定九入口的身份/精确版本/profile，最多九项且拒绝重复；LibreOffice 三入口允许共包。
新版/未知profile拒绝。Chromium复用APK本地Wayland启动策略并明示沙箱禁用；
固定九入口注册已实现；通用版本范围/stable/轮换仍未完成。

目录最大1MiB，签名384字节；ZIP最多4GiB，文件表最多2048项、单文件1GiB、展开合计
4GiB。文件名受限、必须含spatial.db及签名。HTTPS允许最多5次重定向（含CDN），禁止
HTTP降级、账号URL和目录origin承载安装包，不携带开发者认证/cookie。GitCode实链的
过期/CDN行为须实测，不能把本地测试通过继承给公网。

## 5. 下载与安装流程

1. 客户端取得目录并验证签名与全部兼容字段，绑定固定release/profile/runtime。
2. 直接请求artifact HTTPS链接，Range续传.part；完整size/SHA正确才发布ZIP缓存。
3. 根据签名文件表有界展开；拒绝目录、未知/重复/穿越成员，逐文件核对size/SHA。
   全部完成才注册app私有rootfs里的固定file仓库。
4. libalpm准备完整升级/目标包计划，用户确认后验证包/DB签名并提交，重新列举实际
   .desktop与包所有权。GPU/keyring使用同一固定集合，不重写为镜像。
5. 已安装列表与卸载不要求在线目录；卸载不删除home文档。运行中的应用先正常关窗。

初步实现仍在确认计划前预取完整集合，最多20分钟共享预算；精细进度、取消、真实低空间
准入/中断恢复仍开放。重新使用缓存核验全部hash；坏成员可用已验证ZIP修复，不必重下载。
换release时若旧native包服务驻留，拒绝配置混用；当前需要先重启应用/会话，不能强杀
写事务或清数据来绕过。完整运行中切版/恢复仍为后续Gate。

## 6. 本地测试环境与数据布局

```text
downloads/appcenter/catalog/releases/<id>/  # 仅catalog.json/catalog.sig，目录服务data_dir
downloads/appcenter/packages/<id>.zip       # 独立本地HTTPS文件夹，大文件不入Git
downloads/appcenter/snapshots/              # 离线构建输入快照，不是目录服务数据
tmp/appcenter-files/                       # 本地TLS/进程日志；private下私钥不入Git
```

Python目录进程只提供health、`/v1/testing/catalog[.sig]`及
`/v1/releases/<id>/catalog[.sig]`，repo/ZIP/代理请求均404。另一个本地Python进程只读
`/files/<id>.zip`，提供GET/HEAD/Range/If-Range/ETag/304/416，无目录枚举/上传。
二者的进程、端口、数据目录与配置分开；生产目录配置不需要appcenter_files段或包文件夹。

端口/机器环境从validated的gitignored TOML读取，公开默认例子在参考配置。真机通过
统一ADB入口建立两个USB reverse；下载链接实际为设备可达的HTTPS URL，不是头显无法
访问的开发机file:///路径。本地证书仅在Debug回环域受信，保持TLS名/链验证；生产和
Release不继承该证书。guest只用已验证file缓存，不需要把Host的开发CA复制进guest。
本地链路不是LAN或GitCode/CDN网络验收。命令见 [本地使用](local-testing.md)。

## 7. 发布、存储与运维

开发机核对完整输入→生成不可变ZIP→将ZIP放入文件宿主（本轮本地，后续GitCode）→
核对真实URL/size/hash/可匿名下载→签署目录→原子发布新元数据。改URL/版本都生成新
签名发布，不覆盖旧release。目录服务仅持公钥，不保存发布私钥或文件宿主上传凭据。

开发机磁盘用于构建、ZIP 和缓存，应检查实际峰值。目录服务器
只保留小元数据/日志，限并发与请求预算；包下载失败不会回退代理下载。

保留旧签名目录和可用外部链接可帮助重装，但不承诺文件宿主永远保留附件或设备原子
回滚。失效链接要可解释，离线已装功能仍可用；换URL后重签新目录。撤回停新安装，
不自动删除已安装应用和文档。共享依赖升级仍须应用回归。

```json
{
  "schemaVersion": 1,
  "clientVersion": "2.0.0",
  "channel": "testing",
  "apps": [
    {"appId": "viewer", "recipe": "viewer", "version": "2.4.0-1", "recipeVersion": "2.4.0"}
  ],
  "entryPolicy": {
    "packageName": "spatialdesktop-app-entries",
    "version": "2.0.1-1",
    "buildDate": 1791072000,
    "entries": [],
    "visibleEntries": []
  }
}
```

- `clientVersion` 必须与文件名一致，不能用一个全局名单表示多个客户端版本。
- `apps` 中每个入口分别保存 `appId`、配方名称和支持的安装包 `version`。
- `recipeVersion` 仅在源码/配方版本与安装包版本不同时填写，用于选择版本锁文件。
- 套件入口各自列出，版本必须一致；构建时按软件包合并，不重复生成套件包。
- `entryPolicy.entries`保存辅助入口隐藏规则，包含desktopId/name/exec/reason/packageName/version；
  `visibleEntries`保存内置入口显示规则，包含desktopId/iconResource/reason/packageName/version。
  每条规则明确版本，发布时核对冻结包或内置配方。规则包自身的version是独立的包修订号。

客户端生成工具校验清单和配方，输出 `package-manager/candidate-apps.json` 与
`app-catalog/curated-catalog.json`，将安装身份、精确版本、名称/描述和本地启动策略交给
客户端构建工程。完整清单是构建输入，运行时资源只输出消费者需要的字段。
生成输出目录由参数指定，生成过程中不下载、编译或上传应用；集成工程将资源纳入对应模块。

## 9. 官方依据与未证明

2026-10-04读取 [GitCode发行版附件下载接口](https://docs.gitcode.com/docs/apis/get-api-v-5-repos-owner-repo-releases-attach-files-file-name-download/)
与 [发行版操作](https://docs.gitcode.com/docs/help/home/org_project/project_manage/release_management/release_operations/)。
资料证明存在附件发布/下载能力，不证明用户具体链接无需token或长期有效。
[Python TLS](https://docs.python.org/3.11/library/ssl.html)、
[ZIP](https://docs.python.org/3.11/library/zipfile.html) 与
[Android域级网络信任](https://developer.android.com/privacy-and-security/security-config) 为本地实现依据。
包管理仍按 [pacman.conf](https://man.archlinux.org/man/pacman.conf.5.en) 与
[repo-add](https://man.archlinux.org/man/repo-add.8.en) 保持上游签名。实际本轮结果见
[应用中心真机证据](../../docs/research/appcenter-direct-links-validation-20261004.md)。
