# 升级、缓存与初始化故障

[环境安装、补丁与升级恢复](README.md)

## 工作台 1.1 升级至 261215

2026-12-16，PICO B3110，Debug，同签名覆盖 1.0 → 1.1，Spatial SDK 6.3.4。通用环境从 `261214` 增量升级；Wine 从未安装按需安装，重复请求返回已满足，未安装关联游戏。清理 234 MB 下载缓存后显示 0 B，宿主与客体两条版本记录均为 `261215`，会话正常，升级前的 1,341 份 HOME 文件逐项摘要一致。

在隔离包完成 `261214` 初始化和引导后，覆盖安装引用 `261215` 的候选包。Shared 首页首次弹「发现环境更新」，选择「稍后」未下载增量包，切页返回不重弹。「设置 → 关于 → 运行环境更新」再次暂缓仍可重试；同一进程确认后安装成功，入口消失。主包已达目标时，冷启动不弹窗，关于页无更新入口。Full 设置窗口与商店签名包不在这次验证范围内。

此前 B3110 迁移验证覆盖 12 次页面切换和 4 个终端；隔离包的新旧 Wine 前缀图形验证见 [Windows 兼容性](../../../research/runtime/wine-windows-compatibility.md)，不以本次安装成功代替应用运行验证。

## 私有资源缓存与旧版导入

2026-12-16，B3110，隔离 Debug 包。旧版取得文件权限后会把「极简黑」场景移到 `Documents/SpatialStudio/Resources-v1`。新版覆盖安装后可离线只读导入，撤销权限仍可使用。分别在有权限和无权限时重新下载，文件都只落在私有目录；清理未删除在用资源和个人文件。系统媒体库查询未发现该包的记录，不能据此判断文件管理器使用了哪种索引。见[现行缓存规则](../../../guides/PATCH-AND-APK-BUILD.md#私有资源缓存)。

## 下载逐源诊断与错误链静态交付

2026-11-08，P8-002/P8-008。用户指出下载失败缺少原始日志违背既有约定，要求直接补齐。现已在共享ArtifactDownloader补全阶段诊断与原始错误传播，接入环境镜像/补丁、空间环境及应用合集的共享分卷下载入口；离线缓存迁移不新增网络行为，不改动旧版单文件目录传输实现。

统一事件artifact_transfer按进程内download_id、成品SHA、卷号、来源序号、原候选host及当前请求host关联连接、响应、重定向与终态；记录阶段、HTTP状态、声明长度、请求偏移、实收字节和单调耗时。阶段/响应为INFO，失败为WARN并沿既有统一日志及时落盘，不按读取块刷日志。headers的ok仅表示收到响应；complete的ok表示该来源文件已通过卷SHA并发布，不代表整个环境已安装。

每次失败保留原始IOException及不可变上下文；候选耗尽后保持完整性优先、全部缺失及普通不可用的原分类，以匹配分类的代表失败作为cause，其余失败放suppressed。初始化失败事件增加run_id、download_id及错误类别链，可回到对应来源；包下载公共包装同样保留cause。取消直接传播，不增加安装重放、换源次数、兼容特判或校验降级。

诊断仅记录host、状态、长度、偏移、字节数、异常类链、独立根因类、最多4帧代码位置及标准证书原因；Android桥补实际errno与名称。异常链有界且根因另存，避免统一字段长度截断把深层类别一并丢掉；不输出完整URL、签名query、Location、请求头、响应/文件正文、异常message或私有路径。使用原StructuredLog/JSONL，无新日志线程、磁盘链路或第三方依赖。

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :artifact-download:compileTestKotlin :app:compileDebugUnitTestKotlin :package-manager:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

Debug构建、共享下载/app/package-manager回归源码编译、模块边界及42项JNI检查通过，未执行测试。新回归源码覆盖多源耗尽后的完整原因保留、分类代表原因/优先级和签名输入不进入诊断字段；不以模拟异常用例代替设备DNS/TLS/HTTP结果。静态检查确认新诊断类型、平台桥及事件已进入APK，固定rootfs身份/候选与261105选择未变。

最终APK96036186字节，SHA-256 `2752bf1b6d0aa970696e388b2b2ad54115633d7a30874c8b76a5fdd14af9e8fb`，经既有Windows ADB桥调用项目安装助手，allow_data_reset=false/start=false；设备base摘要与成品一致。保留数据，不启动应用、初始化、Guest或模拟器，不运行设备测试或清理用户失败现场；未做Release或提交。

下一步由用户手动打开并点击一次开始/重试，失败后保留页面，不再清数据；Agent只读取得本轮artifact_transfer与带download_id的工作流事件，按实际异常确定设备传输责任。日志增强与原环境故障解决分别验收：新日志运行可用性、原下载故障、已有环境升级是否同因及完整初始化均尚未证明。

## 环境准备失败定位为设备 DNS 不可用

2026-11-08，P8-002/P8-008。用户在诊断Debug内手动触发初始化并明确要求验证“卸载重装”，Agent只做只读日志、设备网络探测、一次同包卸载重装及该轮最小复现。安装包为Debug，SHA-256 `2752bf1b6d0aa970696e388b2b2ad54115633d7a30874c8b76a5fdd14af9e8fb`，设备PICO OS 6.3.0。以下结论限于基础镜像获取前的域名解析，不覆盖补丁执行与Guest。

| 运行 | 候选 | 阶段 | 耗时 | 偏移/实收 | 异常链 |
|---|---|---|---|---|---|
| 12:57:36 UTC | mirrors.nju.edu.cn | connect | 10017ms | 0/0 | UnknownHostException > GaiException |
| 12:57:46 UTC | mirrors.bfsu.edu.cn | connect | 10011ms | 0/0 | 同上 |
| 12:57:56 UTC | mirrors.hit.edu.cn | connect | 10010ms | 0/0 | 同上 |
| 12:58:06 UTC | gitcode.com | connect | 10011ms | 0/0 | 同上 |
| 13:15:12 UTC（卸载重装后） | 同上四个候选 | connect | 各约10010ms | 0/0 | 同上 |

失败点为`Inet6AddressImpl.lookupHostByName:156`，未产生HTTP状态、TLS或字节传输；两次运行均以`initialization_progress`的IMAGE/base-image/FAILED、0/24及`environment_version_check`的ArtifactUnavailable结束。卸载重装前后失败位置、耗时和候选顺序完全一致，下载私有缓存为空、rootfs为ABSENT，不存在可续传的`.partial`或etag。

设备侧只读核对：wlan0已连接且VALIDATED，DHCP DNS仅局域网网关，private_dns为off、无VPN、无http代理；`ping 223.5.5.5`正常（34ms），但`ping www.baidu.com`及四个候选域名均unknown host；向局域网网关的 53 端口的UDP查询超时无响应、TCP 53拒绝，同网关TCP 80可连；向`223.5.5.5:53`的同一查询返回正常响应，四个候选域名均可解析。系统logcat同时段其它进程报`EAI_NODATA`，故不是本应用UID、权限或数据问题。

卸载重装仅删除当时61K应用私有文件（rootfs ABSENT、Linux home为空），未涉及用户数据；重装后应用已启动并再次失败，未进入解包、补丁或Guest。

按用户授权改为设备静态DNS：在系统WLAN设置把当前 Wi-Fi 由 DHCP 改为静态，保留原地址、网关与前缀、DNS1 223.5.5.5、DNS2 119.29.29.29，其余不变；专用DNS保持关闭。adbd无root，`ndc resolver setnetdns`被拒，`cmd wifi`无DNS参数，专用DNS指向数字IP时netd收到空tlsServers，均不能替代该设置。保存后`DnsAddresses`为223.5.5.5/119.29.29.29，`ping gitcode.com`及三个镜像域名全部解析成功。

修复后在原进程重试（download_id=2）：nju的connect耗时459ms，headers收到HTTP 200及829367415字节；base-image下载完成后SHA校验通过，13:47:26 rootfs进入READY并由admission接受260815。随后261105成品下载1422919680字节、解包校验后24个进度段全部DONE（overlay、configuration、session、repository、keyring、trust、四个默认入口的install/protect、GPU、tools、credentials、upgrade-exclusions及catalog），13:52:45 completed_steps为24/24，environment-version.json记录261105，rootfs/usr/bin中存在firefox、imv、mousepad与foot。本轮未启动Guest应用或检查窗口，默认入口的实际运行仍待用户手动验证。网关DNS恢复后可把该网络改回DHCP；当前静态地址与原有DHCP地址相同。

## 旧环境升级与清数据后初始化重复失败

2026-11-08，P8-002/P8-008。用户报告此前多次暂缓更新，本次同意后出现“环境安装或升级失败”，数次自行清数据重装仍失败，并说明问题早已存在，不归因于窗口修订。初读时数据已空、没有对应日志；随后用户选择手动触发、Agent只读日志，并完成一次触发。以下新证据只覆盖这次全新初始化，原先已有环境升级的失败步骤不能反推。

安装包仍为Debug，SHA-256 `abb161d1abd9f8e1631598dc7029da3d03c108fef7ba9022f9b6ddc5af5caded`。本次JSONL共14条；UTC12:07:34记录rootfs_state=ABSENT，UTC12:08:16.577992记录initialization_progress的stage=IMAGE、segment=base-image、state=FAILED、completed_steps=0/total_steps=24、elapsed_ms=40055；随后environment_version_check记录step=INSTALLING、reason=ArtifactUnavailable。下载私有缓存为空，未进入rootfs提取、任何补丁步骤、Guest会话或版本提交，不能归为261105脚本失败或已安装Linux树损坏。可选Debug缓存包不存在是正常网络回退条件，不是本次错误。

源码定位到ArtifactDownloader.obtainVerified：网络获取依次尝试四个候选；任一完整成功即可继续，完整性失败及全部404/410有独立分类，其余IO失败耗尽候选后归为ArtifactUnavailable。各镜像IOException被丢弃，汇总异常无cause；RootfsInstallWorkflow又只记录异常类名，因此本次现存日志无法区分DNS、TLS、连接超时、HTTP拒绝或传输读写失败。EnvironmentFailureRecovery对多个失败阶段共用恢复标题，不表示清数据可修复，也不应据该标题判断rootfs损坏。

静态比对最终APK内assets/environment-patches/downloads.json，rootfs artifact与versions/rootfs-download.json完整一致，大小829367415及固定SHA-256未变，候选仍为南大、北外、哈工大及GitCode保底。应用INTERNET权限已授予，设备有活动默认网络；Debug信任配置只对127.0.0.1指定开发CA，未把该CA全局套到公共HTTPS。应用日志未保留相关网络异常或镜像逐项原因；系统DNS转储没有提供对应查询记录，以上不能证明设备当时连接成功。

主机匿名有界GET（Android风格User-Agent、Accept-Encoding: identity，每源最多读取512字节后关闭）结果如下，**不是目标设备下载或完整SHA-256证据**：

| 候选主机 | HTTP | Content-Length |
|---|---|---|
| mirrors.nju.edu.cn | 200 | 829367415 |
| mirrors.bfsu.edu.cn | 403 | 未取得归档长度 |
| mirrors.hit.edu.cn | 200 | 829367415 |
| gitcode.com | 200，经重定向 | 829367415 |

261105补丁公开直链的主机匿名GET也返回200及1422919680字节长度，但当前失败尚未到补丁下载/执行，不能拿该结果替代rootfs获取证据。HEAD返回401而GET成功，不能把HEAD当成制品不可下载的结论。三个补丁起点的覆盖仍pending；历史261103重复启动PRoot缺陷及修订不用于本次归因。

当前结论：这次重装明确卡在基础镜像获取层，重复清数据只会再走同一路径；不能说已定位设备侧具体网络原因，也不能说所有镜像下架、包已损坏或放宽校验即可修复。旧版丢失的逐源异常无法从该现场恢复；现已交付[保留原因的诊断Debug](#下载逐源诊断与错误链静态交付)，待用户手动触发再读取，不自动重试、清数据、修改版本、关闭TLS/摘要校验或重制rootfs。

初轮Agent仅静态读取、Windows ADB只读状态/日志及主机有界HTTP读取，没有实施运行修复；后续日志增强的代码、构建和仅安装证据见上节。用户原手动初始化失败保持归档；原升级失败、最终设备传输原因、完整初始化与Release/G0～G6仍未证明。

## 旧补丁远端附件下架与唯一新包核对

2026-11-05，P8-001。用户在已知旧两包尚未下架及新包已发布的前提下，明确要求删除另外两个补丁及对应GitCode链接、当前APK只使用新包。本轮范围固定为CookedMelon/SpatialStudioApp的patches-261102-1和patches-261103两个上传附件；删除前完整列出文件、版本、字节数、公开直链、已发布SHA-256、无当前消费引用及无登记正式APK保留配置的依据，并按本轮明确授权执行。未盘点或删除其他类别、附件、Release或Tag。

| Tag | 附件 | 附件ID | 字节数 | 已发布SHA-256 | 结果 |
|---|---|---|---|---|---|
| patches-261102-1 | environment-patch-261102-1.tar | 290063 | 1422909440 | f830c21020f1ed185b2e7d13c0caf894ed66d40ace05f11de88ff573351adb13 | API删除成功，公开链接404 |
| patches-261103 | environment-patch-261103.tar | 291056 | 20480 | 44e7ef3ade45056e1cfdf8fb466cf80a2e63e9fc741406034345f9dcb5ad80cb | API删除成功，公开链接404 |

删除前逐项重新核对远端附件ID、名称、字节数与固定直链，两个目标分别收到204；删除后Release附件列表均不再包含对应文件，两个旧公开下载地址均返回404，共移除1422929920字节。旧发布页说明改为附件已下架并指向261105，不删除发布页、Tag或自动源码归档。删除接口按[官方附件API](https://docs.gitcode.com/en/docs/apis/delete-api-v-5-repos-owner-repo-releases-tag-attach-files-attach-file-id/)核对；未把删除Release当作删除单附件的替代操作。

新包261105继续保留，远端附件ID296743、1422919680字节，公开直链与artifact.json一致，完整SHA-256沿用本轮构造发布时已完成的匿名全量核验。当前选择及固定Debug APK都只引用261105；另只读拉取设备当前base.apk，直接读取其下载清单确认唯一补丁也是261105，唯一制品摘要为3db51fabb5d18447a84771af39731d4a42cfcb088bc29b7ed5d820f262397f7a，无两个旧附件的下载引用。261102-1/261103仅作为已安装环境的兼容版本号保留。

本轮仅远端制品清理、清单核对及文档更新，没有构建/重新安装、启动应用、执行Guest、更新环境或运行测试；覆盖包的三个起点和用户变体仍待用户手测，Release和G0～G6状态不变。未修改其他会话的暂存范围。

## 单包261105构造与逐目标保护

2026-11-05，P8-001/P8-002。用户明确要求合并两个补丁，在每个预装应用安装后立即写入pacman更新排除，当前APK只引用一个新包，并要求构造后先不提交。现已从offline-initialization模板生成261105，支持260815的initialize路径及261102-1/261103的protect-installed路径；原始rootfs保持20260815及固定字节身份。已有环境不重铺覆盖层、不补装用户主动卸载的应用；版本异常或中断事务仍拒绝更新。

完整成品包含初始覆盖层、共享字体、Mesa、XKB、输入法、凭据组件、Firefox157.0.1-4/imv5.0.1-4/Mousepad0.7.0-1及共享入口的完整签名file仓库，以及managed-upgrades小型运行目录。原第三方软件包、签名及组件字节保持，本次只增加公共保护脚本和执行契约；保护名单增加覆盖层中的foot及foot-terminfo，保留既有受管应用、定制glycin和pacman范围，不将全部系统依赖加入排除。

完整路径按24个进度段执行：overlay、configuration、session、inspect、repository、keyring-init、keyring-populate、trust、protection-bootstrap，随后依次为firefox、imv、mousepad及spatialdesktop-app-entries执行install/protect两个段，再执行gpu-inspect、gpu-runtime、gpu-files、tools、credentials、upgrade-exclusions和catalog。每个目标只在缺少时安装，pacman -T与对应desktop校验成功后立即写入标准IgnorePkg，再分别执行apply和verify确认两份配置的有效排除，成功才处理下一目标。脚本受同一包写入租约和唯一PRoot监管；runtime只复制约数KiB的脚本目录，不重复暂存完整环境负载。中断或保护失败保留真实已安装结果并停止，不提交环境版本、不回滚或自动重放。

已有完整环境仅执行upgrade-exclusions及catalog，其余22段明确跳过。该路径按实际已安装包补全名单和Include，检查成功后才提交261105；不调用初始安装、GPU供给或凭据准备。两条路径均使用同一成品、结构化来源模式和公共会话复用，APK下载元数据和归档内三份声明保持一致。IgnorePkg保护系统升级的语义及Include配置方式按[pacman.conf官方手册](https://man.archlinux.org/man/pacman.conf.5.en)核对，版本满足查询按[pacman官方手册](https://man.archlinux.org/man/pacman.8.en)核对；没有引入联网包事务。

新模板与build-combined.py统一派生逐目标安装/保护段、校验payload实际目标并装入保护脚本；独立verifyTarget检查应用desktop但不提前写整组完成标记。覆盖记录绑定新成品摘要且保持pending，没有伪造真机等价证据；按本次用户要求先切换单包Debug，Release构建的prepare和preReleaseBuild均要求全部支持起点的实际passed覆盖。未执行Release构建、主机回归或设备测试。

最终成品[artifact.json](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-261105)为1422919680字节、452个归档成员，整体SHA-256为3db51fabb5d18447a84771af39731d4a42cfcb088bc29b7ed5d820f262397f7a；GitCode的patches-261105已上传且匿名完整下载核验通过。当前selectedPatches仅261105，旧两份受Git管理配方已删除；旧本机制作材料移入忽略的downloads/retired-environment-patches，两个远端旧附件已按用户后续明确授权下架，结果见本页清理记录。旧版本号只作为兼容来源保留，历史验证记录不改写为新包验证结果。

静态检查覆盖新归档大小/整体摘要/成员数、三份元数据及保护调用契约、Python编译、Bash语法、选中路径与24段映射、APK单包清单及环境负载排除；TODO和diff格式检查通过。Debug assemble、模块边界及app/runtime-supervisor/rootfs-manager的回归规格源码编译通过，未执行用例。最终Debug APK（`downloads/apks/SpatialStudio-environment-combined-261105-a020ea2025eb43da-debug.apk`）为94250558字节，SHA-256为a020ea2025eb43da042b75dfd1802a499f891171cbd76336b4134d93c165e98b；经正式入口保留数据--no-launch安装。有效应用供给沿用既有本地testing，rootfs及唯一补丁按固定公开成品清单；没有Agent启动、Guest命令、更新、清数据、开窗或截图。

待用户在适当环境手动验证全新初始化逐目标保护、已有261102-1/261103升级时不重装或恢复卸载应用、用户配置与较新版本保留、写入失败/中断停止及稍后继续使用。静态构造和发布不代表这些设备路径通过，覆盖包验收及G0～G6保持未验范围。

---

[下一节：补丁制作、安装与 Wine 隔离](patches.md)
