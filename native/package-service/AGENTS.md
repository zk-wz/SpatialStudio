# native/package-service 模块约定

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

## 责任
guest 内 libalpm 守护进程：Unix socket JSON（`protocol/package-schema/v5.md`）。
动态链接 rootfs `libalpm`（与 pacman 同一 ABI），不解析 pacman stdout。 进程启动时固定LC_CTYPE为C.UTF-8供libarchive处理Unicode路径，保留其它locale类别和全部包校验。

## 不得承担
- 不链接 Bionic / 不在 Android 侧直接调 glibc libalpm
- 不接受任意 shell；只接受枚举 op + 结构化包名
- 不把 AUR/第三方仓暴露给应用商店（商店只走精选 catalog）

## 依赖方向
构建同 gpu-probes：WSL aarch64-linux-gnu-gcc + Arch ARM sysroot。
产物经 `scripts/guest-base/build-package-service-in-wsl.sh` 进 `guest-bin-asset/guest-bin/`。

## 约定
- 监听 `/run/spatialdesktop/package.sock`；peer UID == 真实宿主 uid（PRoot fake getuid 不作比较）；协议 `v` 必须为 5
- 写事务单飞；ALPM lock 被外部 pacman 占用 → 7002，普通操作不删锁；只有用户在7002弹窗明确确认后，repair_lock才按默认方式释放未被同UID进程使用的遗留db.lck，不终止进程或修改数据库
- `plan_install` 与 `plan_sysupgrade` 刷新 sync db 后必须带完整 `alpm_sync_sysupgrade(0)` 进 plan（禁止只 -Sy 再装包）
- 刷新前删除 `/var/lib/pacman/sync/*.db`、`*.db.sig`、`*.db.part`、`*.db.sig.part`，规避 mtime 导致的假“已是最新”；不删 local、不删 pkg cache
- 签名与仓库包摘要验证关闭；禁止 partial upgrade
- NEEDED 白名单：libalpm + 其传递依赖（libarchive/libcurl/openssl/glibc）
- tx 使用内核随机源的 128-bit 不透明身份；不得用秒级时间/PID 回退。随机源失败时释放
  ALPM 事务并拒绝 plan，不能发出旧 tx。主机身份边界测试经 `test-package-identity-linux.sh`。

- list/search 每页最多 128 项；后续页校验 generation 与启动时随机 epoch，漂移返回 7003，
  不把固定缓冲截断包装成成功列表。UTF-8 字段截断必须保持完整 codepoint。
- `scripts/test-package-pages-linux.sh` 在项目 Arch 构建域用真实 libalpm 与合成数据库
  验证生产输出；该主机测试不替代 Android/PRoot 事务 Gate。

- 已准备 plan 的所有条目必须在 ALPM release 前复制；只在 AwaitingConfirmation 提供
  get_plan_page，身份与 generation 必须匹配。每页 128 项、总量 100000，不能忽略
  数组追加失败后返回可确认计划。取消/终态/新 plan 释放快照，不保留 ALPM 写锁。

- get_details 的 desktopFiles 按项数与转义后字节双重预算分页；保留完整合法 basename
  （255 bytes），不截断路径。仅直属 .desktop，游标按 qualifying 项计数。
- 通用 reply 在发送前检查 vsnprintf 所需长度，超限关闭连接且不发送任何部分正文；
  event 连接丢失不能因此取消事务。整数解析拒绝 null/字符串/小数/指数/溢出强制转换。

- local 包先检查 files 数据库文件可读且为普通文件，避免 getter 失败却返回空结构。
  同时校验 libalpm writer 的 FILES/BACKUP 分节 framing 与文件行数，拒绝损坏成功空列表。
  只验证结构，不自建包/backup 数据解析器或替代 libalpm 的输出；合法无文件包可为空文件。
  不因检查失败改写/清理数据库；不可读或结构损坏返回 7007。

- production main 在接受 RPC 前建立 local/sync 文件状态基线；比较目录、desc/files 与
  sync 条目的 inode/尺寸/mtime/ctime 等（忽略 atime 和 db.lck 引起的根目录时间变化）。
  变化后用公共 libalpm API 重建 handle、提升 generation；Awaiting plan 释放快照并保留
  原 tx 的 Failed 终态。无法扫描或重载不能继续输出旧缓存。
- 数据只读 RPC 每次短持 ALPM lock，响应后释放，不跨页或等待确认持锁；外部锁返回
  7002，读取及普通写入不删除；确认修复的独立repair_lock按上述规则执行。prepare/commit 拿锁后再次检查基线，迟到变化在应用目标前返回 7003。
- load_handle 新增配置时必须同步 reopen_configured_handle 与保留配置测试：签名策略、
  repository/servers/usage、缓存/gpg/log、sandbox、callbacks/context 均不得重载丢失。
- 回复用非阻塞 send + 单调 5 秒发送预算，进展不续期；超时关闭 peer、释放读锁。
  event peer 丢失只停止该连接投递，不取消真实事务；这不是整个 RPC 的耗时上限。
- 空计划再次 prepare 后无 add/remove 时按 no-op 完成，不调用尚未进入 PREPARED 的
  alpm_trans_commit；仍核对 tx/generation/hash、拿锁再检查数据库，保留原 tx 终态。

- 请求 framing 共用 request-frame.h：正文最多 65534 bytes + LF，拒绝原始 NUL、
  非法 UTF-8、部分 EOF 和超长输入；不重置缓冲执行超长正文尾部。保留 LF 后已收帧。
- 普通连接共享单调 5 秒输入预算，最多 32 个请求；busy control 每批最多 8 peers
  共享 200 ms 输入预算。字节/帧/peer 进展不续期，接纳的业务不被硬抢占或取消。
- request-frame-test 用真实 socket 验证输入；request-service-test 链接真实 libalpm
  验证生产 serve_client/pump_control。后者在非 fake-root 的主机 PRoot 中跑以保持
  SO_PEERCRED 与 host /proc uid 一致；不替代 ARM PRoot 事务 Gate。

- package-request.h 只实现 v5 的平面、已知类型请求 schema；完整解析并校验 op 所需
  字段后才拿锁/修改事务。禁止 strstr 定位字段、截断字符串/目标数组或接受重复键。
  key 按解码后名称比较；Unicode 转义遵循 surrogate pairing，拒绝 U+0000。
- packages 1～16 项、每名最多 63 bytes；整数必须为 int32 JSON lexeme。字段未知/
  无关、嵌套、错误类型/边界失败不影响 tx/plan/phase/event fd。请求 schema 增改须同步
  protocol v5 与 PackageClient；不以通用 JSON 解析器的宽松接受扩大业务权限。
- id 最多 79 解码 bytes 且无控制字节；所有 id formatter 至少容纳最坏转义结果，
  不允许 json_str 的截断/去控制字符改变合法 request identity。

- local-database-integrity.h 在首次数据访问及缓存重载时受 ALPM lock 保护，先用
  openat(O_NOFOLLOW|O_NONBLOCK)/fstat 检查所有 desc，再触发 lazy libalpm getter。
  desc 必须普通文件，NAME/VERSION 与目录及公共 cache 身份一一对应；非法/重复目录
  不允许被忽略后返回完整列表。失败不写/删 metadata，不发布旧缓存。
- local-desc-metadata.h 只校验 writer framing/身份，不替代 libalpm 数据解析；可选/未知
  section 允许，重复 section、NUL、部分行/section、身份缺失/不符均拒绝。
  每行正文最多 1022 bytes、64 sections、每 desc 2 MiB、整库 128 MiB/100000 包，超限
  返回 7007。已验证基线不在每页重读正文；stat 漂移仍按数据库重载契约处理。

- alpm_initialize 前检查 ALPM_DB_VERSION 为非空普通文件，防止空库缺文件时被自动
  重建；初次初始化缺失则启动失败，运行中丢失返回 7007，检查不承担数据库修复。

- 受管安装只注册 Host 从可信目录固化的 file:/// 项目仓库，数据库与包签名均 Required；缺失来源不注册外部仓，允许读取本地/卸载，禁止镜像回退。事务仍沿用 v5 的完整升级和 generation/planHash 保护。

应用中心安装事务成功（包括确认无须重装的空事务）后，按实际安装的显式目标包名检查排除规则，缺少时追加到/etc/pacman.d/spatialstudio-ignore.conf的标准IgnorePkg，并在默认及项目pacman配置的options中Include；保留用户原规则、注释及通配符，不把传递系统依赖全部加入名单。名单写入失败返回7007并说明包已安装，不伪报全部成功，不自动卸载或回滚；普通卸载不移除排除项。

每次计划/提交用pacman-conf只读解析默认配置的IgnorePkg/IgnoreGroup（包括Include和通配符），同步到libalpm；handle重载保留两项，planHash绑定有效名单，确认期间修改名单返回7003。sysupgrade跳过受管应用，只有本次plan_install明确列出的目标可更新；依赖/冲突准备牵连其他被忽略应用时返回7009，保留真实依赖约束，不强行升级/移除它们。终端用户主动指定包、修改名单或强制安装不由本服务拦截。

确认修复按/proc描述符链接与锁的内核路径识别持有，不对无关socket/匿名FD/设备执行stat或因其权限错误返回忙。O_PATH只定位模式0000的目标锁且从扫描中排除自身引用，不chmod、不杀进程；读取占用失败与实际占用分别返回7007/7002及固定detail，前端必须显示真实原因。

提交前alpm_trans_prepare错误按真实分类返回，不标已部分提交；7005只用于空间，7009用于依赖/文件或现有忽略应用变更冲突。安装后升级排除写失败保留原tx及显式目标，get_tx报告PostProcessingFailed，retry_postprocessing只按该有界记录补写规则；同tx已Completed时幂等返回，记录缺失不得猜测或重装。新plan使旧收尾记录失效，确认释放锁和已有7006处理不变。
