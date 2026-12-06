# 本机文件访问

- Application 级 FileAccessController 经 AppGraph 注入；系统 Environment 权限是唯一授权事实，不保存“已授权”偏好。
- 首次引导的开始按钮及设置的授权入口使用同一 Android 设置 Intent。首次引导从设置返回后刷新实际权限并继续。Activity 恢复后重新读取权限，未授权可继续使用 Linux 私有文件。
- 本目录只管理授权与反馈；PRoot `/mnt/android` 及 `/mnt/shared` 由 runtime-supervisor 提供。所有 guest 共享真实 APK UID，映射不提升 DAC/SELinux 权限。
- 不扫描、记录或复制用户文件；无授权 Activity 时明确失败，禁止偷偷使用 adb/root 授权。
- JVM 验证授权变化与打开设置失败；实际产品 UID 的路径、操作和撤销须 Debug 真机验证，Release/头显由用户验收。

- 本机文件访问授权同时供共享资源缓存使用；Activity恢复刷新后通知Application级ResourceCacheController，按设置决定自动迁移，不追加目录选择器或存储授权。授权状态不写偏好，资源开关沿SettingsRepository持久化；数据边界见[资源缓存](../resourcecache/AGENTS.md)。
