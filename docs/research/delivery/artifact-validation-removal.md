# 制品校验全面清理记录

[构建、安装与分发](README.md)

2026-11-12。用户要求只有通用/Wine补丁下载后与APK固定摘要比较；普通应用制作、上传、目录加载、下载、缓存及安装均不签名、不验签、不比较文件哈希，旧GitCode应用不重传。

初筛在Android及制作工具中找到827行相关命中，涉及143个文件；这包含字段、注释和历史标识，不能当作检查次数。再按真实调用链归并为55组执行路径，其中54组包含不符合新规则的检查或签名要求，已按下表移除；保留1组APK固定补丁下载摘要比较。本统计按功能路径分组，不声称每个if或共享函数调用各算一次。扫描另覆盖原生包服务、Rust、JS/MJS和辅助脚本。

| 编号 | 执行路径 | 原机制 | 当前处理 |
|---|---|---|---|
| 01 | 补丁下载（ArtifactDownloader.obtain / RemoteEnvironment.prefetch） | APK固定补丁各卷及整体摘要 | 保留；仅此路径显式启用摘要比较 |
| 02 | 基础rootfs下载（RemoteEnvironment.downloadRootfs） | 下载文件SHA-256 | 移除；普通下载模式 |
| 03 | 应用单文件下载（ProjectRepository.download） | 整包及续传缓存SHA-256 | 移除 |
| 04 | 应用分卷下载（ArtifactDownloader.obtainVerified） | 非补丁卷及整体SHA-256 | 移除；默认不比较 |
| 05 | 本地资源导入（ArtifactDownloader.importLocal） | 非补丁完整流SHA-256 | 移除 |
| 06 | 共享缓存读取（SharedArtifactDirectory.open） | 读取缓存内容重新计算摘要 | 移除；只读存在和长度 |
| 07 | 共享缓存写回（SharedArtifactDirectory.publish） | 写回读回摘要比较 | 移除 |
| 08 | 共享缓存启动恢复（SharedArtifactDirectory.recover） | 所有完整文件重算摘要 | 移除 |
| 09 | 旧SAF缓存读取（LegacyDocumentArtifactCache） | 共享文件SHA-256 | 移除 |
| 10 | 私有缓存迁移（ResourceCacheController） | 迁移前重算摘要 | 移除 |
| 11 | 空间环境加载（SpatialEnvironmentController.begin） | Bundle缓存SHA-256 | 移除 |
| 12 | 共享字体供给（SharedFontProvisioner.ensureInstalled） | 已装字体及复制流SHA-256 | 移除 |
| 13 | 输入法组件展开（GuestImeSession.prepareComponent） | ZIP成员SHA-256 | 移除 |
| 14 | 凭据组件展开（GuestCredentialSession.prepareComponent） | 组件ZIP成员SHA-256 | 移除；凭据加密保持 |
| 15 | 初始应用仓库暂存（InitialApplications.stage） | 仓库及软件包成员SHA-256 | 移除 |
| 16 | 初始应用公钥（InitialApplications.key） | 公钥文件SHA-256 | 删除该入口，不读取公钥 |
| 17 | GIMP系统配置（RootfsManager.ensureGimpWindowDefaults） | 原厂配置SHA-256白名单 | 移除；尊重已有显式配置 |
| 18 | GIMP会话配置（RootfsManager.ensureGimpSessionDefaults） | 原厂会话SHA-256白名单 | 移除 |
| 19 | 旧兼容程序恢复（CompatibilityBinary.retirePackageShim） | 备份文件对照mtree摘要 | 移除；保留真实包归属和文件格式处理 |
| 20 | 应用目录读取（ProjectRepository.refresh） | 目录RSA签名 | 移除；不请求catalog.sig |
| 21 | 目录状态记录（ProjectRepository.refresh） | 相同序号目录SHA-256及防回退摘要 | 移除；不维护摘要高水位 |
| 22 | 安装信息读取（ProjectRepository.installRow） | 安装响应RSA签名 | 移除；不请求install.sig |
| 23 | 安装信息绑定（ProjectRepository.installRow） | catalogSha256及响应SHA字段相等 | 移除；仅按实际应用身份和下载布局处理 |
| 24 | 应用合集解包（ApplicationBundle.extract） | 各解包成员SHA-256 | 移除 |
| 25 | 合集数据库绑定（ProjectRepository.validateManifest） | 数据库及签名数据库SHA-256 | 移除；旧签名成员可缺省 |
| 26 | 提交前安装材料（ProjectRepository.validatePreparedPlan） | 缓存及待安装包摘要、强制.sig成员 | 移除；只要求实际包文件 |
| 27 | 启动准备（prepareStoreLaunch） | 包签名密钥准备成功后才启动 | 删除密钥准备阶段 |
| 28 | 初始包事务密钥（GuestProvisioner.ensureKeyring） | 强制初始化及填充PGP密钥环 | 删除入口 |
| 29 | 应用仓库信任（GuestProvisioner.ensureProjectRepository） | 导入发布公钥与lsign | 删除密钥导入，仅准备普通仓库配置 |
| 30 | 包服务启动（packageServiceCommand / runManagedPackageCommand） | gpg-agent就绪及包裹执行 | 移除gpg-agent依赖 |
| 31 | Guest包服务（package-service.c load_handle） | libalpm强制验证包和DB签名 | 改为不验签 |
| 32 | Guest包内容验证（package-service.c / unsigned-database.h） | 旧DB摘要重新触发libalpm校验 | 私有DB副本删除SHA256SUM/MD5SUM/PGPSIG，不修改旧归档 |
| 33 | 包计划身份（package-service.c hash_plan） | 计划内容DJB哈希比较 | 改为不透明事务标识，排除策略直接比较 |
| 34 | Wine运行时安装（steps.py verify_tree） | 安装后逐文件摘要 | 新261112不比较；旧成品不作为当前选择 |
| 35 | Wine入口及标记（steps.py main） | 入口文件及manifest摘要后置检查 | 新261112改为版本和实际文件状态 |
| 36 | Wine启动DLL（launcher.py main） | 每次打开比较DXVK/builtin摘要 | 新261112改为受管版本标记和实际文件归属 |
| 37 | Linux通用下载助手（linux-common.sh download_file） | 所有来源统一sha256sum门槛 | 移除 |
| 38 | Python成品传输（lib/artifact.py download/materialize） | 非补丁分卷、缓存和整体摘要 | 移除；补丁显式启用固定摘要 |
| 39 | 开发机rootfs取得（fetch-rootfs-linux.sh） | 原始归档对照固定SHA | 移除；固定来源记录保持 |
| 40 | 应用构建输入（recipes.py input_snapshot / build_app.py） | 源包及本地产物SHA | 移除；普通包身份和版本处理保持 |
| 41 | Windows载荷制作（build_windows.py / uncompress-unityfs.py） | 原ZIP、PE、转换输出及逻辑流摘要 | 移除比较；不改变PE和资源处理流程 |
| 42 | 厂商文本及ZIP修订（build_vendor.py） | before/after摘要及强制SHA字段 | 移除；保留唯一文本片段、格式及路径处理 |
| 43 | 应用主包制作（build_app.py / Chromium入口） | GPG签署及包验签 | 移除；新包无.sig |
| 44 | 仓库数据库制作（repository-in-arch.sh / update-bundle-db.sh） | DB签署、嵌入和核验PGP签名 | 移除 |
| 45 | 目录制作与源读取（publish-links.py / build_bundle.py） | 目录/安装信息RSA签署及输入验签 | 移除；只写JSON |
| 46 | 服务端目录加载（service.py load_release） | 启动前RSA验签 | 移除；不要求公钥文件 |
| 47 | 服务端安装信息（service.py verify_install） | 逐应用安装响应RSA验签 | 移除 |
| 48 | 本机恢复供给（bootstrap-local.py） | 发布者指纹、公钥、合集及成员摘要 | 移除；兼容旧归档 |
| 49 | 上传和续传发布（upload-gitcode.py / publish-artifact.py） | 普通应用附件匿名整文件摘要比较 | 移除；不重新下载旧应用核验 |
| 50 | Debug资源包封装（debug_artifact_cache.py package_splits） | 源归档、缓存APK额外摘要及证书比较 | 移除额外检查；Android实际APK签署保持 |
| 51 | Debug资源包部署（debug_artifact_cache.py prepare_shared_environment） | 已安装APK与本机APK逐个摘要比较 | 移除；按正常Android安装结果交付 |
| 52 | 本机分发信任准备（local_setup.py signing_key） | RSA私钥存在、位数及公私钥匹配门槛 | 删除密钥生成和准备入口 |
| 53 | 构建及诊断助手（scripts / proton / test-cases） | 辅助下载、GPU采样材料、运行时拷贝等SHA门槛 | 移除；来源摘要可保留为说明，不参与成功判定 |
| 54 | 补丁解包成员（RemoteEnvironment.prepare） | 补丁归档解包后再比较各成员摘要 | 移除；只保留下载成品固定摘要 |
| 55 | Gradle分发取得（gradle-wrapper.properties） | 额外distributionSha256Sum门槛 | 移除；Gradle版本及URL保持固定 |

## 范围与证据

缓存名称和旧协议中的sha256字符串仅可作历史标识，不读取文件重算后比较；planHash仅作不透明事务标识。Android要求的APK签名、HTTPS及登录/凭据加密不属于应用制品签名。tar/gzip/ZIP格式处理、路径和长度、实际依赖与版本、事务归属继续处理，不将它们冒充哈希验证。

当前生产源码针对Signature.getInstance/initVerify、gpg --verify、openssl -verify、SigLevel=Required及sha256sum -c/--check的定向扫描无命中（排除测试、构建产物和第三方缓存）。Python208份源码语法检查通过；Debug、模块边界及受影响规格源码编译通过，未执行本轮单元测试或设备运行测试。最终Debug已通过项目脚本以--no-launch保留数据安装；未启动或执行设备运行测试，不将旧检查结果转授新策略。

Wine261112的205363200字节成品已发布并按固定摘要完整下载比较；当前安装脚本及启动器不再比较文件/DLL摘要。融合版4.1-1完整合集920870075字节，包含87个软件包及普通数据库、0个签名文件，已上传GitCode并完成HTTP可访问性检查，不进行应用包匿名整文件哈希比较。原有26个应用条目复用原来源，没有重传旧应用；新目录为普通JSON，不生成catalog.sig/install.sig。

客户端参见[制品检查规则](../../guides/ARTIFACT-VALIDATION.md)、[Wine交付](../runtime/wine/README.md)、[下载器](../../../SpatialStudio/artifact-download/src/main/kotlin/com/zkwz/spatialstudio/download/ArtifactDownloader.kt)、[目录客户端](../../../SpatialStudio/package-manager/src/main/kotlin/com/zkwz/spatialstudio/pkgman/ProjectRepository.kt)与[包服务](../../../native/crates/package-service/src/alpm.rs)。服务端规则见[分发规则](../../../AppCenterServer/docs/distribution-policy.md)，游戏成品见[公开回执](../../../AppCenterServer/apps/pvz-fusion/published/4.1-1.json)。

最终Debug的新Wine安装、再次点击安装游戏、从应用中心打开和旧应用安装兼容仍由用户手动验收；本轮不启动游戏、不清数据、不修改已上传旧应用、不开启namespace，不构建Android Release。

