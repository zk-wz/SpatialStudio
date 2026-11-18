# artifact-download

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

负责固定成品描述、有序分卷、HTTPS换源及续传、应用下载归档及补丁下载的逐卷和整体SHA-256、私有缓存原子发布与真实字节进度。纯Kotlin/JVM，不依赖Android/PICO或其他产品模块；app、rootfs-manager、package-manager可消费。

parts是缺一不可的字节段，urls是同一段的备用镜像；补丁字段来自APK固定清单，应用下载字段来自服务的普通JSON安装响应。完整校验前不公开成品，不解包或执行；拒绝不连续offset、非法大小、危险路径和HTTPS降级。取消及期限贯穿读取/校验/组装，失败保留可验证缓存，不删除用户文件。协议见[分卷规范](../../docs/guides/GITCODE.md#分卷与下载清单)。

可注入WritableArtifactCache与只读本地成品流，顺序为私有完整缓存、可写共享缓存、只读预置流、原HTTPS流程；本地流按实际长度边复制边记录，只在匹配后原子发布私有成品。缺失、超长、截断、摘要错误或读取失败回退原下载，取消不得回退，未验证临时文件清理；不信任路径名或提供者身份，不在本模块引用Android、ContentProvider或调试包名。本地导入进度使用Importing，不能伪报网络下载。

allowNetwork=false时只允许私有完整缓存和完整本地流，未命中抛ArtifactLocalUnavailable，在建立连接或调用URL策略前停止；默认true保持其他消费者原行为。Debug与Release环境资源均在本地未命中后使用正常HTTPS来源；显式预置迁移使用false，缺少材料时跳过，不联网。

取得完整成品后尝试写回可写共享缓存，已有私有缓存命中也可写回；可选存储的I/O或授权失败不丢弃已校验文件，取消仍须传播。ArtifactCacheAccess保护本机传输与显式维护准入，不宣称跨进程互斥下载；共享实现由app注入，本模块不识别Android目录或调试包。

SharedArtifactDirectory负责受管公共目录的流式写入、读回核验、原子发布和快照释放，权限检查由平台注入。move只在共享副本核验成功、调用方确认空闲且私有文件仍匹配时删除源；复制失败、关闭及撤权不得先删源。ArtifactCacheAccess维护不持有I/O期间的线程锁，新消费者可等待自动迁移完成，默认非等待准入仍返回busy。

网络传输通过可选diagnostics回调发布artifact_transfer合同，核心仍不依赖Android或日志模块。事件以本进程download_id、成品SHA、卷号和来源序号关联，仅在准入/连接、响应、重定向及终态发布，不按数据块输出；记录当前阶段、原始/有效host、HTTP状态、长度、请求偏移、实收字节和单调耗时。禁止输出完整URL、query、Location、请求头、正文、异常message或私有路径；异常只序列化有界类名链、根因类别、最多4帧代码位置及标准证书原因，Android errno由平台桥补充。产品调用方将事件送统一StructuredLog，连接/响应INFO、失败WARN，初始化错误以download_id关联run_id。

换源保留每次原始IOException及不可变传输上下文；耗尽后维持完整性优先、全缺失与普通不可用的既有分类，以同类代表失败作为cause，其余失败放suppressed。取消继续直接传播，不因新增诊断重试、放宽HTTPS/Range/ETag/SHA或改变缓存发布；回调只同步提交日志，不做额外网络或磁盘I/O。离线缓存迁移不产生网络事件，已有共享缓存准入协议不变。
