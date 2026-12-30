# 系统快捷图标实施 Plan

[首页、导航与工具](README.md)

依据[应用中心](../../design/desktop/experience/spaces.md#应用中心)和[PICO Space Pro（PICO OS 6.3.2）调查](../../evidence/home/activation.md#pico-系统应用库固定快捷方式)，本轮按用户要求使用独立启动器，取代仅指定发布包可用的系统固定请求。

1. 共用详情页底部并排显示添加和卸载，复用两种空间的名称编辑弹窗。以已安装的独立包判断重复，移除只影响启动器。
2. 构建无 Linux 依赖的启动器模板，显示名称和图标由本机生成。遵循 [Android APK 签名协议](https://source.android.com/docs/security/features/apksigning/v2)和[用户安装流程](https://developer.android.com/reference/android/content/pm/PackageInstaller)，不分发主 APK 的签名密钥。
3. 只传入口身份。复用工作台任务、窗口模型和应用中心打开事务。静态检查及 Debug 仅安装后，用户检查取消、更名、系统安装、重复添加、冷启动、热启动、最小化恢复、移除和重新添加。

2026-12-16 已使用与 AGP 同版本的 Google apksig 8.13.2（Apache-2.0）和设备本地 Android Keystore 实施 APK v2 签名，仅用于独立启动器，未改 Linux 应用制品规则。工作台声明 REQUEST_INSTALL_PACKAGES，安装须经系统确认。名称留空时沿用原名称。Debug 构建、模块边界及工作台仅安装通过，用户手测确认独立快捷启动器有效，未逐项反馈全部场景。

## 资源库图标重复打开

依据[应用中心](../../design/desktop/experience/spaces.md#应用中心)，保留独立启动器、冷启动交接和已安装入口解析。移除工作台按已有窗口提前返回和等待首窗的逻辑。入口提交后由应用中心管理启动状态。手动验收时，对同一应用分别从已有快捷图标和应用中心再次打开，比较多窗口与单实例应用的行为。

## 系统固定请求调查

2026-12-16 用户手测点击「添加快捷图标」后没有出现系统确认窗口，也未看到新图标。

2026-12-16 [PICO Space Pro（PICO OS 6.3.2）只读调查](../../evidence/home/activation.md#pico-系统应用库固定快捷方式)确认发布包限制，标准固定路径受限，停止重复请求实验。同包普通入口不能保证独立移除，独立启动器需要单独安装，本轮用户已选择实施。

