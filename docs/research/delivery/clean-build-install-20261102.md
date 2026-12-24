# 清空项目产物后的 Debug 构建与仅安装验证

[构建、安装与分发](README.md)

2026-11-02，按用户要求删除旧APK、应用数据及项目中间产物后重新获取输入并构建。用户随后将范围明确限定为编译、安装及应用中心服务连通性；本轮没有启动SpatialStudio，没有初始化新rootfs，也没有执行任何图形或应用功能测试。运行与首次初始化交由用户验证。

## 清理范围与保留项

设备上的com.zkwz.spatialstudio、.initialization及.test均先清除数据再卸载，未使用保留数据的卸载选项。项目内删除全部Android构建目录、生成资产、Gradle/Kotlin项目缓存、native/target、工具/sysroot/交叉库、upstream构建物、补丁workspace、初始化下载缓存及tmp实验树。应用配方工作目录清除源码、解包树和编译中间文件，保留9129个安装包、签名及配套制品元数据；downloads/appcenter的原安装包、快照、目录及全部持久密钥保留。未提交源码和文档原位保留并另存差异，未重置上游源代码补丁。

构建开始前核对旧APK、native/target、rootfs与a1下载、a1输出及ARM sysroot均不存在。保留全局SDK/NDK/JDK/Rust等已安装工具，本轮Gradle和Cargo使用新建的空缓存，Gradle构建缓存关闭；项目Zig缓存重新创建。测试所需的Cargo工具代理路径显式保留，未复制旧项目产物。

## 冷构建中修复的问题

- 隔离Cargo下载缓存后缺少cargo-fmt代理入口：属于本次验证环境设置，补回全局已安装工具代理的PATH后继续，未改变产品源码来忽略格式检查。
- Ubuntu隔离Arch工具链首次缺少wayland-scanner：GPU探针构建先安装所需宿主包，再检查命令；目标ARM运行库继续使用a1固定归档。
- Arch原生命名空间入口依赖已存在的/work：bootstrap显式创建项目内挂载点，两个真实命名空间用例通过。
- Mesa主机回归曾依赖旧源码缓存：独立fetch-mesa-source-linux.sh按统一配置获取并核对原源码；APK驱动仍来自a1预编译材料，19项实际源码边界检查通过。
- Windows回环服务曾硬编码已清除的tools/zig-linux/zig：改为发现全局Zig，从空项目工具目录重新编译并建立USB转发。
- 安装入口增加--no-launch，两个回归确认仅安装不触发任何应用启动，默认安装启动行为保持。

## 构建结果

完整bash scripts/build-linux.sh --skip-bootstrap重试后返回BUILD OK，包含真实libalpm、PRoot、Rust、模块边界、JNI/ABI/ELF与APK资产检查。768项JVM测试通过；应用供给/服务213项检查通过，7项按既有环境条件跳过。原镜像与a1运行材料均从空下载目录重新取得，补丁完整SHA仍为dd1ca7d8b326807fd7beaed2391f683b37535b5a80a68e48e528c2c8de91bfe3。

最终APK为SpatialStudio/app/build/outputs/apk/debug/app-debug.apk，Android版本1.0（1），应用中心选择清单1.0.56；大小2074045576字节，SHA-256为9aea308f583867422e945cf76f9874b62928fc9ed16d25118ca7016ba25dc985。已逐一核对442个固定载荷、rootfs/overlay本轮配对、补丁身份、Debug签名及新的应用中心公钥/来源；guest-base元数据按设计绑定本轮rootfs转码摘要。修改本地供给配置后，仅重新生成相关Debug资源与APK，模块边界检查通过。

## 仅安装与本地服务

使用install-linux.sh --configuration Debug --no-launch完成正常包名的Debug安装。安装完成时PackageManager显示stopped=true、notLaunched=true，未发现应用进程；随后交接前只读复查发现进程已存在、这两个标记为false。本轮没有执行启动命令，也没有停止或干预后续进程；运行和初始化仍由用户测试。安装时未恢复旧rootfs、HOME或已装软件。

应用中心新testing供给为initial-a1-20261102-r1。旧供给绑定不同overlay，重新使用实际a1包数据库对24个合集执行离线libalpm规划，核对GPU及共享入口依赖均在相应合集；仅重封装基线身份和签署新的本地目录，原软件包/数据库及签名字节均核对保持。旧来源的目录私钥不在本机，因此新来源使用独立本机目录密钥和独立目录数据根，旧公钥、旧目录和旧安装包保留；这不表示旧应用在新底座上已完成运行审核。详情见服务项目自身的供给记录。

目录及HTTPS文件服务均ready=true，24个合集文件齐备；当前APK基线、注册表和新目录签名匹配。通过头显系统curl取得健康响应、签名安装信息和HTTPS包Range响应206/1字节。该检查没有启动SpatialStudio或安装Linux应用。Android Release不在本轮范围。

## 可复用入口

前提是已按docs/guides/CONFIGURATION.md配置本机工具链/ADB，并按docs/guides/APP-CENTER.md准备当前本地供给。versions/environment-patches.json提供所选初始配方；无需额外手工复制任何本地初始化产物。

```bash
bash scripts/build-linux.sh
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
bash scripts/install-linux.sh --configuration Debug --no-launch
```

