# 应用中心来源匹配与列表恢复

[构建、安装与分发](README.md)

2026-10-07，PICO Swan / PICO OS 6.2.0 / Android 16/API36，Debug。

## 故障与边界

设备客户端1.0.4绑定尚未发布的remmina-rdp-20261007，目录服务仍提供vscode-cli-20261007。
请求的不可变发布路径不存在，客户端按契约拒绝安装来源；discover为0，全部仅剩已安装的Firefox。
分类按官方供给身份过滤，终端及本地入口仍分别存在。未发现单包压缩格式丢失应用的证据。

修复使用已发布的vscode-cli-20261007和匹配1.0.5清单，同签名覆盖保留数据。
Debug来源资产生成先验签发布目录，再核对完整应用身份、版本、profile及APK rootfs/overlay基线；
未发布或不匹配的配置在构建阶段被拒绝。服务构建草稿不作为正在部署的来源。
供给准备和客户端部署需使用各自冻结的本机配置，显式传入同一--selection/-PappCenterSelection。

## 已验证

- 76项服务端主机测试通过，其中4项新增来源契约检查覆盖身份/版本/profile、缺应用、基线漂移及展示文案独立。
- 客户端catalog单测、模块边界和Debug构建通过；未发布来源的实际构建被拒绝，匹配来源构建成功。
- 修复APK为837724340字节，SHA-256 `37f35f6f2c51213641dc5e0e46127d6c584ef1dad120c06c85f24d4181a1a9ca`。
- Debug实际刷新恢复catalogAvailable=true、discoverCount=14、全部14个官方入口，已安装Firefox与终端保留。

- Debug实际imv安装Completed、appInstalled=true、reindexFailed=false；共享入口安装后辅助项隐藏，全部保持14入口，Firefox与终端保留。

最终基础smoke 16.6秒通过，rootfs/overlay READY 20260815；报告为tmp/smoke-device-20261007-013813/report.md。Release未构建、安装或验收，头显列表与点击目视由用户复核。
证据位于项目忽略目录tmp/appcenter-repair-device/，构建与主机检查日志为tmp/appcenter-repair-build.log和tmp/appcenter-repair-server-tests.log。

## 复现

保持目录与HTTPS文件服务提供已发布来源，使用匹配的本机配置和客户端清单：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json :app-catalog:test :app:assembleDebug checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app imv --mode install
```

并行供给维护时，使用项目内冻结本机配置，通过既有SPATIALSTUDIO_CONFIG_PATH选择；不要将未发布release写入正式APK。

Release由用户在正式公网来源配置完成后使用正式keystore验证：

```bash
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签需卸载重装，会清除应用数据、rootfs和Linux home，须备份并重装环境。
Debug本地目录及开发CA不进入Release。Release smoke仅检查无探针及非DEBUGGABLE等静态项，
不覆盖公网安装、头显画面、分类切换、点击交互及应用功能。

