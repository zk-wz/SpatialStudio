# 初始软件补丁 a1

基础类是独立的官方 Arch Linux ARM rootfs。本配方将编译后的初始软件材料从固定 GitCode 附件组装为补丁，不包含 rootfs，不向滚动仓库重新选包。版本及来源以 inputs.json 为准，选择以 versions/environment-patches.json 为准；此配方只用于初始系统材料，不承担已有环境迁移。

在项目根目录执行 `bash environment-patches/000001-initial-software/build.sh`，产物位于本目录 workspace/output/patch.tar，完整摘要必须匹配 patch.json；APK 构建自动执行同一构造与核验，再展开至现有离线安装器使用的资产路径。inputs.json 同时保留原始基础软件包与签名归档的位置，以及开发机使用的固定 ARM 目标库位置；后二者不进入 APK。

| 输入组 | 内容 |
|---|---|
| base | foot、Git、base-devel、PulseAudio、yay、字体、AppStream 及精确依赖，包含匹配的 ALPM 本地记录 |
| desktop | Firefox、imv、Mousepad 及完整离线依赖、包签名、仓库签名和公钥 |
| components | 共享 Noto 字体与许可、Mesa、键盘数据、中文输入法、私有凭据组件；不含用户密钥或保险箱 |
| originalPackagesArchive | 基础软件原始编译包与官方签名、yay 具名版本归档及包身份/许可清单，供维护恢复 |
| buildSysrootArchive | 编译项目自身 Guest 代码所需的 ARM 头文件和目标库，不随构建更新 |

安装计划见 install-plan.json；目前由生产初始化的既有 rootfs-manager、runtime-supervisor 和签名包事务执行，不是任意 shell 执行器。旧环境禁止重新覆盖 guest-base/包数据库；后续更新使用独立定向补丁，并按[规范](../../docs/guides/PATCH-AND-APK-BUILD.md)验证替换、配置保留、中断恢复与覆盖等价。a1 未声明覆盖任何旧补丁，也未声明可以降级用户环境。

已发布材料保持不变。需要调整预装版本、组件源码或初始软件选择时，应生成新修订、发布新的具名附件并提交真实预期摘要，不能覆盖同名远端文件、改旧摘要或自动接受本机构建字节。初始软件目标版本与 APK 的默认应用版本必须一致，否则构建失败。

a1的私有输入法和凭据组件同时包含当时构造的项目适配助手；修改 scripts/guest-ime/helper.py 或 native/credential-keyring/service.c 等此类组件源码时，需构造新组件及新补丁修订才能进入APK，不能期待普通APK构建自动改写已冻结组件。Android/JNI、PRoot/Smithay及独立Guest工具仍按项目构建任务编译。
