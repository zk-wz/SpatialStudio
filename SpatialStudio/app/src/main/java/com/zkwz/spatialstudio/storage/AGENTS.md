# 本机文件访问

- Application 级 FileAccessController 经 AppGraph 注入；系统 Environment 权限是唯一授权事实，不保存“已授权”偏好。
- [首次授权提示](../../../../../../../../../docs/design/GUEST-IDENTITY.md#首次使用)在初始化完成后出现在首页。用户确认后与设置入口共用 Android 授权页。Activity 恢复后重读实际权限；不授权也能安装和使用 Linux 私有环境。
- 本目录只管理授权与反馈；SRT `/mnt/android` 及 `/mnt/shared` 由 runtime-supervisor 提供。所有 guest 共享真实 APK UID，映射不提升 DAC/SELinux 权限。
- 不扫描、记录或复制用户文件；无授权 Activity 时明确失败，禁止偷偷使用 adb/root 授权。
- JVM 验证授权变化与打开设置失败；实际产品 UID 的路径、操作和撤销须 Debug 真机验证，Release/头显由用户验收。
- 文件授权不启用公共缓存。旧版完整资源只在需要时按已有权限读取；下载和清理始终作用于[私有资源缓存](../resourcecache/AGENTS.md)。
