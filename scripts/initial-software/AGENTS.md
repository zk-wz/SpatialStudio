# 环境补丁制作与APK清单装配

本目录维护显式调用的本机补丁制作工具与APK下载清单装配，两条入口独立。制作过程读取environment-patches/中的脚本和安装计划，产物留在对应workspace/；不修改宿主包数据库，不要求为其他开发者发布中间材料或建立字节复现门禁。

APK构建读取versions/environment-patches.json及所选配方内artifact.json，只校验日期版本、支持路径、最终直链、字节数、SHA-256、分卷连续性和覆盖证据，并生成下载清单。已有发布清单直接复用，不调用补丁制作、不下载归档、不将rootfs或任何补丁运行负载打入APK；缺少有效清单时指出缺项并停止。

最终成品包含安装脚本或固定执行计划、progress.json及完整运行依赖。制作方法、安装范围、许可证和后置检查进入Git；最终成品直链也必须随配方提交。GitCode仅发布最终成品或其分卷，规则见[制品管理](../../docs/guides/GITCODE.md)。

基础rootfs固定为versions/manifest.json记录的20260815及其原始SHA-256，APK只携带国内镜像下载清单。制作新补丁或升级APK均不替换、重制或滚动更新该基础镜像。下载调度、设备顺序执行和版本规则见[补丁构造与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)。
