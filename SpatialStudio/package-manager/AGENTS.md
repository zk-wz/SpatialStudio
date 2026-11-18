# :package-manager 模块约定

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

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
协议 `v=5`（`protocol/package-schema/v5.md`）。错误码 7001–7009；generation + planHash 提交前必须再校验。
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

- ProjectRepository负责按应用ID取得服务目录中的下载链接、下载合集并交固定包服务安装。APK配置只提供来源地址和目录路由，不包含系统/环境兼容白名单；目录及合集中的rootfs、environment、runtime、最低APK版本、时效、序列和旧目录/成员摘要字段不作下载准入。服务应用版本用于请求其实际下载链接，不与APK固定版本作相等比较。

- 本地APK决定名称、desktop、启动策略及安装包目标，不执行目录中的命令或展示文案；服务中未知的应用没有本地卡片，不能据此拒绝已有应用下载。不要因目录多字段、启动profile变化、未审核状态、共享入口包版本或合集环境版本拒绝下载。包管理器按实际仓库生成依赖计划并报告真实安装错误，不增加另一层APK精确版本比较。

- 应用及合集不签名、不验签；完整下载归档和分卷必须按install响应中的SHA-256比较，缓存命中与完整续传暂存同样在解包前比较。摘要缺失或错误停止，不提交包事务，错误摘要可沿用户确认的重新下载流程处理；内部成员和旧签名不做摘要/验签检查。现有HTTP/HTTPS、续传、有序分卷、归档解析及路径/成员边界处理保持。新校验或收紧条件必须按根目录开发校验决策取得用户确认；其余已有逻辑不可因本次删除授权自行改变。

- 服务不可达显示“尝试访问应用服务失败”，目标或HTTP404/410显示“应用缺失”，实际JSON/下载布局解析错误保留独立提示；上述错误不移除APK固定卡片。

应用中心安装成功后的标准IgnorePkg维护由Guest包服务承担，客户端不追加Shell命令或靠应用标题识别包。计划只放行本次显式目标，其他排除应用不可被系统升级或冲突处理顺带改变；排除名单改变使旧planHash失效。后处理写入失败仍按真实7007错误呈现，不把包已安装和排除已完成混为一项成功。

repairLock仅通过固定repair_lock RPC请求释放当前数据库遗留锁，不传路径或Shell，只由用户确认后的应用流程调用；普通读取、plan和commit的7002不会自动触发释放。协议沿用v5公共响应，成功不代表应用安装完成。

7005只作空间不足，7009表示依赖/应用更新范围冲突。get_tx支持PostProcessingFailed，retryPostprocessing仅向原tx补规则写入，不重提commit；未知提交只接受同tx且非busy的明确结果。ProjectRepository按传输、来源、归档和空间分类异常；用户确认后discardFailedDownload仅清本次失败安装包与私有分卷，不删其他应用、已安装数据或home，不验证内部成员或已安装文件摘要。
