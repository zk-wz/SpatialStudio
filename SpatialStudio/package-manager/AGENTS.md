# :package-manager 模块约定

## 责任
Android LocalSocket 客户端：连 guest PackageService（`package.sock`），
把 Search/List/Plan/Commit 暴露给 `:app`。不解析 pacman stdout。

## 不得承担
- 不实现目录模型（那是 `:app-catalog`）
- 不直接依赖 `:app`
- 不在日常开终端路径上刷新 sync db

## 依赖方向
`:runtime-supervisor-api`、`:diagnostics`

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
