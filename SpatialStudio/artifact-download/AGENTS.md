# artifact-download

负责固定成品描述、有序分卷、HTTPS换源及续传、逐卷和整体SHA-256、私有缓存原子发布与真实字节进度。纯Kotlin/JVM，不依赖Android/PICO或其他产品模块；app、rootfs-manager、package-manager可消费。

parts是缺一不可的字节段，urls是同一段的备用镜像；所有字段来自APK固定清单或已验签目录。完整校验前不公开成品，不解包或执行；拒绝不连续offset、非法大小、危险路径和HTTPS降级。取消及期限贯穿读取/校验/组装，失败保留可验证缓存，不删除用户文件。协议见[分卷规范](../../docs/guides/GITCODE.md#分卷与下载清单)。

SharedArtifactDirectory负责受管公共目录的流式写入、读回核验、原子发布和快照释放，权限检查由平台注入。move只在共享副本核验成功、调用方确认空闲且私有文件仍匹配时删除源；复制失败、关闭及撤权不得先删源。ArtifactCacheAccess维护不持有I/O期间的线程锁，新消费者可等待自动迁移完成，默认非等待准入仍返回busy。
