# 初始软件补丁构建

本目录读取强制提供的versions/environment-patches.json，以日期版本选择初始配方，构造并核对完整补丁产物，准备APK资产和固定交叉编译目标库。rootfs由官方来源脚本提供，软件输入从配方锁定的GitCode编译后材料取得；不改宿主包数据库。

目录、补丁元数据、安装计划和目标环境版本必须一致，所有环境版本按日期及附号规则解析比较。progress.json声明与执行器对应的大操作，产物包括progress/recovery/recipe-sources及运行负载，校验失败中断APK。

软件包身份、签名、许可证和用户配置范围保持。源码及组件助手变更须进入对应配方的固定输入与校验，项目自身代码仍按正常工具链编译。维护规则见[补丁构造与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)。

GitCode 固定输入的上传命名、引用和清理统一按[GitCode 制品管理](../../docs/guides/GITCODE.md)执行。
