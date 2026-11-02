# 补丁构造与APK构建

本指南规定环境补丁的版本格式、构造内容、离线执行契约、APK补丁配置与构建校验。补丁配方位于[environment-patches/](../../environment-patches/)，APK构建必须提供[versions/environment-patches.json](../../versions/environment-patches.json)。

## 环境版本

环境版本、补丁目录名和补丁目标版本统一使用YYMMDD或YYMMDD-N，例如261102、261102-1。同日第一个版本使用日期，后续版本依次添加-1、-2。日期必须有效，附号为不带前导零的正整数。

比较时先比较日期，同日按附号的数值比较；无后缀版本在该日最前。例如：

```text
261102 < 261102-1 < 261102-2 < 261102-10 < 261103
```

所有配置与版本文件保存完整版本字符串。Python构建器使用environment_version.version_key，Kotlin使用EnvironmentVersion，以相同规则解析和比较。APK自身版本与环境版本分别管理；只有环境内容变化时才生成新的环境版本。

## 构造目录与固定输入

每个补丁使用独立目录，目录名等于其版本。脚本、固定输入、预期产物摘要、恢复约定和验证记录进入Git；下载、源码、编译缓存与产物放入本目录workspace/。

```text
environment-patches/
  261102-1/
    patch.json
    inputs.json
    build.sh
    install-plan.json
    progress.json
    recovery.json
    recipe-sources.json
    validation/
    workspace/
versions/environment-patches.json
versions/environment-patch-releases/
```

当前初始配方为[261102-1](../../environment-patches/261102-1/)。它以固定的官方rootfs为基础，使用inputs.json锁定的GitCode编译后组件、软件包、签名和数据库。基础镜像来源及原始摘要从versions/manifest.json读取；预装软件的下载地址、版本、大小、SHA-256和许可证从配方读取。

GitCode 输入的分类、发布命名、上传、引用和清理统一见[GitCode 制品管理](GITCODE.md)。

构建期允许下载固定输入。URL、版本或commit、输入摘要、编译参数和必要工具链必须锁定，下载校验失败立即中断。普通APK构建按配方组装已编译材料，项目自身代码按项目工具链编译；设备执行需要的程序、脚本和完整依赖都必须预先包含在APK中。

## 补丁元数据

patch.json至少包含以下字段：

| 字段 | 要求 |
|---|---|
| schemaVersion | 元数据格式版本 |
| id | 与目录名一致的日期版本字符串 |
| version | 补丁成功后提交的环境版本，与id一致 |
| supportedSourceVersions | 可直接执行该补丁的起始环境版本字符串列表 |
| supersedesVersions | 由该补丁完整替代的已发布补丁版本字符串列表 |
| artifactFormat | 归档格式与APK装配方式 |
| artifactSha256 | 经验证的完整产物SHA-256 |
| effects | 软件包、私有组件、配置及数据变换范围 |
| existingEnvironmentMigration | 是否支持已有环境迁移 |
| equivalenceEvidence | 替代已发布补丁时，绑定产物及全部支持起点的验证记录 |

install-plan.json中的id和version必须与patch.json一致。通用补丁提供apply.sh、verify.sh与payload/；初始配方以install-plan.json声明由APK执行器完成的操作。脚本只接受固定结构化参数，例如apply.sh 261102 261103、verify.sh 261102 261103，不接受服务端返回的命令文本。

## 操作与恢复要求

每个操作声明稳定的组件或包身份、固定目标版本、受管文件、依赖、配置保留范围、移除方法、失败恢复和后置检查。

1. 查询实际包数据库或组件清单，识别未安装、已达目标、需要替换及执行中断状态。
2. 已达目标时检查后置条件；需要替换时，使用完整签名依赖事务或受管组件切换，保留用户配置。
3. 未安装或完成必要移除后，离线安装目标内容并验证实际结果。全部操作与验证成功后才能提交环境版本。

私有组件使用独立受管范围，候选准备成功后原子切换；恢复所需旧内容保留到提交完成。软件包通过标准包管理事务替换，依赖按完整计划处理。用户HOME、非受管文件、个性配置和主动卸载的可选应用状态保持。

recovery.json说明各操作的恢复域：镜像暂存、单文件原子替换、完整软件包事务、私有组件前缀或幂等检查。进度分段不等于独立事务；可逆操作需要相应旧内容和验证依据，不可逆数据变换须明确声明并保留必要恢复步骤。

## 进度插桩

progress.json声明有序分段，格式如下：

```json
{
  "schemaVersion": 1,
  "steps": [
    {
      "id": "prepare-component",
      "zh": "操作说明",
      "en": "Operation description",
      "recovery": "managed-prefix"
    }
  ]
}
```

分段ID使用[a-z][a-z0-9-]{0,47}，补丁内唯一。每段对应一个有意义的大操作，耗时较长的操作适度细分。执行前调用begin(stepId)，实际操作及后置检查成功后调用done(stepId)，确认无须执行时调用skip(stepId)；支持字节统计的操作可调用bytes(done,total)。报告器绑定补丁版本和本次请求，失败不完成当前段，过期请求不再更新状态。当前类型化接口为InitializationReporter。

这些插桩分段在初始化和环境更新中用于进度展示。

## APK补丁配置

APK构建必须读取versions/environment-patches.json；文件缺失、字段缺少或内容无效时停止，不能默认推测补丁集合。配置格式如下：

```json
{
  "schemaVersion": 1,
  "versionFile": "etc/spatialdesktop/.environment-version",
  "baselineVersion": "260815",
  "targetVersion": "261102-1",
  "knownVersions": ["260815", "261102-1"],
  "selectedPatches": ["261102-1"]
}
```

baselineVersion是基础rootfs未应用补丁时的环境版本，targetVersion是本APK提供的目标环境版本。knownVersions包含可识别的已发布环境版本与当前目标，selectedPatches按目标版本顺序列出进入APK的配方目录。版本相同或更高的环境不执行降级补丁；全部受支持起点必须有可达目标的明确路径。

构建器只构造selectedPatches中的配方。重复、倒序、未知目录、非法版本、元数据不一致、支持路径缺失或覆盖证据不完整时停止。当前初始构造器支持一个初始配方，并要求目录、元数据、安装计划及目标版本相同。

## 构建与打包

从仓库根目录准备项目配置及工具链后执行：

```bash
bash environment-patches/261102-1/build.sh
bash scripts/build-linux.sh
```

每次APK构建先执行所选补丁的构造任务。初始配方输出workspace/output/patch.tar，采用固定条目排序、权限、所有者和时间戳的USTAR；归档包含payload/、install-plan.json、progress.json、recovery.json与recipe-sources.json。构建器核对固定输入、配方脚本绑定和完整artifactSha256，任何失败都中断APK构建。

校验成功后将运行负载装配到APK资产，并写入environment-patches/initial-software.json和progress-plan.json，记录日期版本及产物身份。允许复用校验过的下载和编译缓存，但每轮都执行所选构造及完整产物校验。下载失败、缺少依赖或摘要不匹配时，不得沿用缓存APK掩盖失败。

设备初始化及补丁执行只使用APK中的静态内容，不联网补齐、不现场编译。构建完成后核对APK包名、补丁选择、版本、静态负载、签名及来源绑定；安装与运行验证分别记录。

## 正式APK配置与补丁替代

每个经过实际验证的正式APK，在[versions/environment-patch-releases/](../../versions/environment-patch-releases/)保存一份不可变的补丁配置，结构与构建配置相同，文件名使用该APK的发布标识。复建时使用对应源码和版本锁，将该配置作为versions/environment-patches.json构建。

新补丁的覆盖验证以这些正式配置所代表的环境版本为起点，包括正式配置的基础版本、各所选补丁完成后的版本和目标版本，并覆盖相关用户配置与中断状态。未发布的实验目录不自动增加验证起点。验证记录绑定新补丁完整摘要、来源版本、参考执行链和实际后置检查。

例如已发布版本为261101、261102、261102-1、261103；新补丁261104若要替代261102至261103的内容，必须证明从每个支持起点直接执行261104，与完整参考链达到相同目标状态，并保留用户文件与配置。正式配置的某条路径无法完成等价验证时，保留必要补丁或补齐覆盖实现后再发布。

已发布补丁的版本和预期产物固定。新增内容使用新的日期版本；不能修改已发布摘要来接受不同字节。某配方无法重建时，可构造完整替代补丁，经所有正式支持起点验证后选择新路径。

## 环境版本文件与提交

Guest文件固定为/etc/spatialdesktop/.environment-version。文件及父目录须处于预期路径，文件必须是最多512字节的普通文件，不跟随符号链接。内容采用UTF-8、LF、无BOM，严格三行并保留末尾换行：

```text
请不要删除或修改本文件，否则将影响系统升级
Please do not delete or modify this file, otherwise system upgrades will be affected.
261102-1
```

第三行是与补丁元数据相同的日期版本字符串，按本指南的日期及附号规则比较。缺失、声明被修改、格式错误、未知版本或与Host记录不一致时，跳过全部更新，不补写或重置；正常启动供给与恢复也必须遵守该选择。

Host在Guest外记录上次成功版本和规范文件内容，识别合法版本字符串被人为替换的情况。每个补丁按记录执行状态、离线执行、后置验证、原子提交版本的顺序处理；失败保留最后成功版本。若执行中版本文件被修改或删除，不覆盖用户的选择。

版本文件使用同目录临时文件加原子替换；文件与Host记录通过受控日志协调提交。仅在能够证明本次执行状态时恢复中断，不猜测或重建被用户删除的文件。新建环境只在初始化事务成功时建立版本记录。

当前APK提供初始配方构造和离线初始化；已有环境顺序补丁执行、版本记录提交与覆盖门禁的实施范围见[Phase 8](../progress/phases/phase-8.md)。
