# Wine初始化失败恢复实施Plan

[Linux 会话与 Windows 兼容](README.md)

依据[应用中心设计§5.5](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)，以公共启动器作为唯一初始化责任者：先将启动准备与游戏运行结果分离，补齐受管启动器APK原子交付和4013映射；再将原请求的确认、重新初始化及自动续启接入共用启动反馈；最后核对Shared/Full入口、静态构建和仅安装。Wine库与历史发布制品保持不变，不删除Prefix或识别应用存档，不新增校验。现场初始失败分支仍待用户操作验证，见[P6.3-045-I07](../../work/apps/games.md#windows-游戏与转译)。

## 实施与交接

2026-12-02：APK公共启动器保留既有运行时、用户、Prefix选择和DXVK自定义模块所有权保护。独立受监管准备命令等待真实Exit，专属退出78映射Host 4013；实际游戏进程仍走原LaunchOutcome，不把游戏退出码78当作初始化故障。以中断状态及逐DLL所有权记录保留新初始化和受管部署的真实进展，确认后对同一Prefix执行Wine11.21的`wineboot.exe --update`、Wayland配置和DXVK部署，再走正常启动。旧发布补丁和应用包均未改动，APK仅原子刷新明确受管的已安装入口。Shared与Full统一以StoreLaunches持有请求及确认状态，不涉及游戏名称、存档路径或游戏数据迁移。

差异、TODO、Python语法、APK启动器字节一致性、定向SpatialUI样式（0错误；入口原有两处警告）、模块边界、Debug组装与app规格源码编译通过；保留数据`--no-launch`安装成功，未运行单元测试、启动应用或执行Wine初始化。待用户手动验证原失败打开是否出现4013、确认后重新初始化并进入游戏、保存的用户数据是否正常，以及取消无副作用。用户若仍遇到普通失败则按实际退出码继续定位，不以本轮静态交付标原故障解决。

## 用户复验：Wine原生普通DLL被误判

已观察4013确认真实出现；用户确认后准备命令退出1。已有日志及必要文件元数据确认为旧中断Prefix内未生成注册表、Wine原生d3d11普通文件误判为自定义DLL。依据[设计§5.5](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#55-wine初始化失败与重新初始化)修订受管所有权识别，并将按钮改为「确认」，增加不含路径、参数或正文的阶段诊断。现有自定义模块保护保持；实际恢复运行待用户复验。

差异、246项TODO、Python语法、APK脚本一致性、定向样式（0错误，入口既有两处警告）、模块边界及Debug组装通过，已保留数据仅安装。未启动应用、执行Wine或修改Prefix；实际初始化和游戏运行待用户复验。

## 用户复验：Wine更新程序缺少核心DLL

2026-12-02用户两次确认仍失败；实际Guest错误为`c0000135`，wineboot退出53。运行库保留完整核心模块，残缺Prefix未生成核心DLL，普通显式wineboot在其逻辑执行前失败。按[Wine11.21源码证据](../../research/runtime/wine/integration.md#2026-12-02-首次wine配置中断后重开失败)仅对用户确认触发的更新命令启用其自身引导模式，通过完整系统路径和强制更新参数调用，后续普通注册表配置及游戏运行不继承。原数据、错误码、确认文案、所有权保护及正常启动保持不变。

差异、246项TODO、Python语法、APK脚本一致性、模块边界及Debug组装通过，已保留数据仅安装；未执行Wine或启动游戏，实际恢复待用户复验。

用户随后确认融合版已成功启动并关闭相关进程，原启动故障已通过用户复验。按明确授权恢复普通SpatialStudio原有主存档和花园存档，覆盖前快照及两文件读回一致，未再次启动游戏；游戏内存档显示和通用中断矩阵不由本次结果证明。

## 虚拟 Z 盘

依据[搜索设计](../../design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#wine-盘符与主目录搜索)和[主目录现场](../../evidence/development/extensions.md#vs-code-主目录文件枚举)，核对 Wine 11.21 的[前缀初始化](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/unix/server.c)、[路径转换](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/ntdll/unix/file.c)和[盘符管理](https://github.com/wine-mirror/wine/blob/wine-11.21/dlls/mountmgr.sys/unixlib.c)。从 261204 制作累积包，先以独立前缀验证 Windows 读写、盘符和 Linux 跟随遍历，保留自定义目标，再发布成品、切换 Debug 选择并通过原有能力事务升级。复验原前缀和不带盘符排除的主目录枚举，区分搜索耗时、原有坏链接和窗口长期性能。

2026-12-13 [完整补丁](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-wine-261213)已发布并切换选择，已移除 APK 自动生成忽略文件的实现。32 位和 64 位 PE、真机升级及原参数枚举结果见[真机记录](../../evidence/games/wine.md#wine-虚拟-z-盘)。已有安装按需升级，未改变应用最低版本，旧版用户不会仅因覆盖 APK 自动触发升级。

