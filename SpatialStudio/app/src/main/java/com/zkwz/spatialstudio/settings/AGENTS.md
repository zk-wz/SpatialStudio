# 设置持久化

- Application级SettingsRepository通过AppGraph注入；IO读写，Mutex串行，AtomicFile提交后核对。
- 产品偏好仅保留linux.fontSize，三档小100%/中125%/大150%，未设置默认为中。
  linux.uiScaleRevision=2；旧值兼容读取，加载不改写，未知schema只读，未知字段保留。
- 保存失败不发布新值，不触碰rootfs/home；运行中应用保留启动快照，新应用由公共launcher消费。
  设置不改变文档格式、系统输入法或PICO外框。
- saveLinuxFontSize同步单飞，awaitFontSave等待提交完成并拒绝失败后的重启。
- 管理页导航、应用搜索和分类只由SavedState保存，不作为持久设置。
- 日志只写固定错误类别，不含文件正文或路径；主机覆盖持久化、并发和失败边界，真机及头显分别验收。
