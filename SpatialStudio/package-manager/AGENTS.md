# :package-manager 模块约定

制品策略：应用制作、上传、下载、缓存、解包和安装不签名、不验签、不比较文件哈希；旧应用包与签名文件兼容读取但不验证，不重传既有GitCode应用。只有通用/Wine补丁下载完成后与APK固定摘要比较；其余资源不设摘要门槛。Android APK签名保持，格式、路径、大小、依赖和版本检查保持。

## 责任
Android LocalSocket 客户端：连 guest PackageService（`package.sock`），
把 Search/List/Plan/Commit 暴露给 `:app`。不解析 pacman stdout。

## 不得承担
- 不实现目录模型（那是 `:app-catalog`）
- 不直接依赖 `:app`
- 不在日常开终端路径上刷新 sync db

## 依赖方向
`:runtime-supervisor-api`、`:diagnostics`、`:artifact-download`

## 约定
协议 `v=5`（`protocol/package-schema/v5.md`）。错误码 7001–7008；generation + planHash 提交前必须再校验。
`plan_install` / `plan_sysupgrade` 在 guest 侧刷新 db 时必须带完整 sysupgrade。
commit 可读多行 event；无真实 percent 时不得匀速假进度。
commit 连接中断后必须按原 tx 轮询 `get_tx`；服务端保留终态到下一次 plan，客户端只有在
匹配 tx 的明确终态后才能把未知结果收敛为成功、失败、恢复或取消。
所有响应在解析前校验协议版本与 requestId；commit event 额外校验 tx，禁止把串线事件
分发给 UI 或把其它请求的响应当成功。
响应按 UTF-8 字节限长（65534-byte 正文 + LF），拒绝部分 EOF/非法编码；get_tx 必需字段
严格校验，禁止缺失 busy 默认 false 导致未知事务被判为已完成。
JSONObject 前必须非递归检查单根对象、括号配对和最多 32 层结构；字符串/转义不计入深度。
协议不接受单引号、注释等 parser 宽松扩展，避免主机与 Android parser 行为差异绕过边界。
JSONException 摘要固定化，禁止记录 exception message（Android 可能在其中包含整条响应）。

list/search 按最多 128 项的 v5 页面读取，整批持有 mutex 并绑定 generation/epoch；
完成后才发布，失败不返回部分列表，拒绝不推进的 cursor 与超过 100000 项的结果。

plan 操作先返回 v5 首页，再以 tx/generation/planHash 读取只读 get_plan_page；
三种操作数组合计每页最多 128 项，校验完整计划总项数和字节总计一致。
只有全部页成功才能向 app 发布 PkgPlan，不能确认或提交缺项计划。

get_details 用 generation/epoch 与完整元数据绑定分页；desktopFiles 最多 128 项/页，
字节预算不足可提前换页。必须达到 totalFiles 才发布，保留合法文件名转义、不截断路径。

commit 单连接累计解析预算为 64 MiB（含所有行 LF、终态），最多投递 100000 个事件；
非 commit 单行连接预算为 65535 bytes。超限关闭连接后按原 tx 查询，不取消或重发 commit。
这是客户端资源策略，不改变 v5 wire schema；不等同总事务耗时/设备吞吐证明。

操作持有 mutex 后启动单调截止点，分页复用它；RPC 在连接前建立预算，
连接返回、请求写入/flush 后及响应消费都检查，事件/字节进展不能重置它。
补充缓冲前将 socket timeout 缩到剩余时间（向上取整且至少 1 ms），读取/解析后再检查；
超时关闭连接并沿用原 tx 恢复。恢复轮询单独共享总预算，延迟与查询按剩余时间缩短。连接/写入超过预算时
拒绝迟到结果；同步阻塞能否及时返回仍依赖底层实现，不能据主机测试声称硬抢占。

Android 连接先用 inputStream getter 创建 FD，再把 SO_TIMEOUT 设为剩余单调连接预算；
该选项同时设置内核接收/发送超时，连接重试与 sleep 不续期。androidTest 的真实
AF_UNIX 队列满/读写停滞测试独立于 PRoot，不替代 ARM 包事务或整个调用硬耗时 Gate。

- ProjectRepository 独立负责有界分发元数据和可续传私有文件缓存；不提供远端 argv，也不依赖 catalog。testing 入口由 app 仅在显式 Debug 配置中创建。版本或运行时错误撤销本次下载授权，不能影响APK固定展示列表，缓存复用只检查文件存在与大小。访问异常以固定类型上报“尝试访问应用服务失败”；应用/所需版本/HTTP404或410以独立缺失类型上报“应用缺失”，避免混同归档或格式错误。其它应用版本或契约不匹配只记录警告并不授予下载资格，不阻断匹配目标。

- 目录协议v6按应用ID和版本返回逻辑完整依赖tar.gz的有序parts，各卷及整体大小进入普通元数据；旧SHA字段忽略，单卷同结构；客户端兼容v5旧单文件来源，不读取签名，不将未声明parts的元数据当作分卷。全部下载、校验、组装后才解包，HTTPS最多5次重定向，不转发认证或降级，拒绝目录origin作为包宿主。
- 每款应用提供一个逻辑完整依赖tar.gz，按[分卷契约](../../docs/guides/GITCODE.md#分卷与下载清单)取得全部字节，不比较整体摘要，再按平面USTAR清单安全解包；内部包与DB按实际结构处理后交固定file仓库。提交前检查完整计划；需要其他应用成品时优先复用同一目录的缓存，缺失时取得其全部卷并组装合集，核对重叠成员。未知包或版本错误、缺卷或目录漂移拒绝提交，不进行逐包网络回退。拒绝扩展头、链接、重复/未知/越界成员及解包超限。
- 本地开发证书只通过Debug指定下载域网络配置提供；禁止TrustAll、hostname bypass或Release继承测试信任。
- testing只接受由apps/client-versions清单经Gradle生成的APK candidate-apps.json中的入口身份、精确版本与desktop/profile；允许LibreOffice三入口共包，禁止重复appId/desktopId。服务不能下发启动参数或为新版授予兼容，版本漂移即失败。用户展示文案由catalog消费本地生成配置，不在包元数据中拼接测试状态。

- 应用中心供给固定共享 spatialdesktop-app-entries 包身份/版本；每款合集必须包含其包，不要求签名。安装目标由 APK 注册表返回主包、配方锁定的附加运行包与共享入口包，不接受远端安装命令。

应用供给与APK以rootfsVersion和environmentVersion匹配基础镜像及日期环境版本，并继续校验runtime、架构和精确应用契约；不得比较开发机生成的rootfs/overlay或补丁归档摘要来判断兼容。远程下载的目录、合集及原始成员不验证签名或SHA-256，保留归档边界处理。

应用中心安装成功后的标准IgnorePkg维护由Guest包服务承担，客户端不追加Shell命令或靠应用标题识别包。计划只放行本次显式目标，其他排除应用不可被系统升级或冲突处理顺带改变；排除名单改变使旧planHash失效。后处理写入失败仍按真实7007错误呈现，不把包已安装和排除已完成混为一项成功。
