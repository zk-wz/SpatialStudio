# 环境补丁制作与APK清单装配

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

本目录维护显式调用的本机补丁制作工具与APK下载清单装配，两条入口独立。制作过程读取environment-patches/中的脚本和安装计划，产物留在对应workspace/；不修改宿主包数据库，不要求为其他开发者发布中间材料或建立字节复现门禁。

contract.py是两条入口共用的配方静态准入，校验完整初始阶段或增量操作与双语进度的一一映射、离线及用户数据保留规则。配方由../new-environment-patch.py选择统一模板生成；完整包的来源模式及逐目标安装/保护段由清单派生，build-combined.py核对最终payload并装入公共保护脚本。未填充的实现禁止制作成品，脚本不拥有Host会话或版本记版。APK清单同时携带成品的progress声明，设备执行前对照实际已校验元数据。覆盖记录pending不伪造通过，Debug构造可引用未验包，Android Release装配必须加--require-verified-coverage核对全部来源的实际验收。

APK构建读取versions/environment-patches.json、versions/wine-patches.json及所选配方内artifact.json，只校验日期版本、支持路径、最终直链、字节数、SHA-256、分卷连续性和覆盖证据，并生成下载清单。已有发布清单直接复用，不调用补丁制作、不下载归档、不将rootfs或任何补丁运行负载打入APK；缺少有效清单时指出缺项并停止。

最终成品包含安装脚本或固定执行计划、progress.json及完整运行依赖。制作方法、安装范围、许可证和后置检查进入Git；最终成品直链也必须随配方提交。GitCode仅发布最终成品或其分卷，规则见[制品管理](../../docs/guides/GITCODE.md)。

基础rootfs固定为versions/manifest.json记录的20260815及其原始SHA-256，APK只携带国内镜像下载清单。制作新补丁或升级APK均不替换、重制或滚动更新该基础镜像。下载调度、设备顺序执行和版本规则见[补丁构造与APK构建](../../docs/guides/PATCH-AND-APK-BUILD.md)。

wine_manifest.py只生成独立Wine下载及进度清单，不取得或安装负载。Wine补丁复用local-script-v1模板和日期比较，身份以wine-前缀隔离；初始系统清单及下载队列不自动加入Wine。生产成品仍只在显式制作命令中生成。
