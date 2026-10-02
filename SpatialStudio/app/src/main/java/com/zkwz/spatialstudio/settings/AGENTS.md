# 设置持久化

- 单一 Application 级 SettingsRepository 经 AppGraph 注入；读写在 IO dispatcher，Mutex 串行。
- schema v1 只含有真实消费者的启动页/发现默认分类。未知字段保留，未知 schema 只读，坏字段逐项默认；加载不自动覆写文件。
- AtomicFile 替换后核对读取结果，写失败不发布新偏好；设置不触碰 rootfs/home/foot 配置。
- 用户选择保存到文件；当前导航/筛选仍由 SavedState 保存，下次新建应用中心状态才用偏好初值，不把“已保存”冒充当前页面已跳转。
- 日志仅固定错误类别，不含设置文件正文、路径或未知值。主机测 codec/并发/写失败，模拟器测实际保存与冷启动消费；不代替 W0/头显 Gate。
