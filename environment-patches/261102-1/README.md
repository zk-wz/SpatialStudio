# 261102-1 初始基础组件

本配方以260815基础环境为起点，目标环境版本为261102-1。目录名、patch.json和install-plan.json的版本一致，APK选择由versions/environment-patches.json提供。

inputs.json锁定GitCode编译后组件、软件包、签名、数据库及许可；原始rootfs从versions/manifest.json指定的官方来源取得。设备离线安装静态内容；项目自身程序在APK构建期编译。

```bash
bash environment-patches/261102-1/build.sh
bash scripts/build-linux.sh
```

产物为workspace/output/patch.tar，包含payload/、install-plan.json、progress.json、recovery.json和recipe-sources.json，使用固定USTAR条目及元信息。构建严格核对输入、配方脚本和完整artifactSha256后才装入APK。

progress.json声明操作分段，用于初始化和更新进度。recovery.json规定镜像暂存、文件原子替换、软件包完整依赖事务和受管组件的恢复范围。初始化成功及后置条件确认后才可提交日期环境版本；已有用户环境的版本与文件选择须按更新契约处理。

完整规则见[补丁构造与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)。
