# 本机文件访问

- Application 级 FileAccessController 经 AppGraph 注入；系统 Environment 权限是唯一授权事实，不保存“已授权”偏好。
- 设置中的授权按钮走同一 Android 设置 Intent；Activity 恢复刷新，拒绝/撤销不阻止 Linux 私有文件使用，不自动重启会话。
- 本目录只管理授权与反馈；PRoot `/mnt/android` 及 `/mnt/shared` 由 runtime-supervisor 提供。所有 guest 共享真实 APK UID，映射不提升 DAC/SELinux 权限。
- 不扫描、记录或复制用户文件；无授权 Activity 时明确失败，禁止偷偷使用 adb/root 授权。
- JVM 验证授权变化与打开设置失败；实际产品 UID 的路径、操作和撤销须 Debug 真机验证，Release/头显由用户验收。
