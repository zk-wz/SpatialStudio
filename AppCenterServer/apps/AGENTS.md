# 应用配方与客户端清单

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

- 每个软件包一份目录；办公套件可声明多个入口，内置终端不进入下载目录。
- `app.json` 定义本地安装/卸载包名与结构化启动策略；`versions/*.json` 固定repository/source/binary/builtin模式、来源、hash、
  架构和补丁；`client-versions/*.json` 选择某版客户端与分发目录的相同应用版本。
- 上架或更新时先读[应用属性协作说明](APP-ATTRIBUTES.md)，按精确 desktopId 逐项填写 `display` 和 `display.attributes`，有专属 Guest 适配时填写同一配方的 `guestSetup`，再核对生成的客户端配置。
- Vim、GCC、SSH、Make 等命令由 rootfs/guest-base 提供，用户在终端管理。应用中心收录实际桌面入口及注册的内置应用。
- `display[].attributes.openFromCenter` 控制中心打开。MIME 关联独立执行。`recommendationOrder` 写在客户端版本清单，文件管理器和主浏览器优先。
- 每款 `workspace/` 是唯一应用下载、解包、sysroot、编译及产物目录，Git 忽略。
- 源码修改使用可检查的 git patch，理由写在应用自身 patches/README.md；新版本必须判断
  需求是否仍存在。检查漂移时停止构建，不能自动模糊套用、删掉检查或静默跳过补丁。
- 构建结果只代表候选供给；具体版本的功能验证和管理员确认不能由脚本自行授予。
- 各款build.sh输出具名版本的逻辑完整依赖tar.gz与bundle-artifact.json，合集包括标准 pacman 包、仓库数据库、完整依赖和所需升级包、GPU 包及共享入口包。发布超限合集时按[制品管理](../../docs/guides/GITCODE.md)分卷，逐卷及整体校验、组装后才解包并本地安装。
- 从固定供给准备完整依赖闭包。客户端从独立 HTTPS 文件服务获取归档，启动命令来自 APK 编译时配方，应用审核状态取客户端版本清单。
- 客户端注册表从配方和版本清单生成。基础 rootfs 镜像、环境补丁及初始应用的准备方式见[初始环境供给](../docs/initial-apps-validation.md)。
- 应用专属AGENTS只概述补丁/特殊启动/事务的原因和边界，链接应用内细节；无例外不创建，通用流程统一在上级约定。


应用中心使用固定包服务执行普通卸载。配方的卸载声明只填写包事务所需的目标。
