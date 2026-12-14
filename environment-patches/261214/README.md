# 通用环境 261214

[选择清单](../../versions/environment-patches.json)只从固定 260815 初始化。完整包携带 Guest 基础系统、共享字体、Mesa 26.3.0 rev19、XKB、中文输入法、凭据服务和离线预装仓库。Firefox 157.0.1-5、imv、Mousepad 和应用入口逐项安装、核对并保护，完整 24 步见[进度声明](progress.json)。不提供旧开发环境升级。

制作机在本目录 workspace/output/payload 保留独立组件输入。基础系统归档和清单、字体、驱动归档和供给说明、键盘、输入法、凭据及 initial-apps 均为当前组件，应用来源和版本由其 manifest.json 与应用配方记录，许可证随组件和软件包保留。初始应用变动时同步维护离线仓库、安装目标与保护名单。制作入口会装入公共保护脚本并生成与当前版本匹配的步骤契约。

```bash
bash environment-patches/261214/build.sh
```

[发布清单](artifact.json)记录本包直链。关联的[覆盖记录](validation/coverage.json)保留待真机验证状态。普通 APK 构建无需制作机输入。
