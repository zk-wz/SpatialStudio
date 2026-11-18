# :app-catalog 模块约定

制品策略：应用分发不签名、不验签；应用完整下载归档及其分卷使用服务随直链提供的SHA-256，下载完成或缓存复用后、解包前比较，不匹配则停止，不验证内部成员或已安装文件。通用/Wine补丁仍对照APK固定摘要；rootfs、字体、空间场景和内置组件不设摘要门槛。旧GitCode应用不重制、不重传，保留旧签名文件但不验证。Android APK签名及格式、路径、大小、依赖和版本检查保持。

## 责任
纯 JVM 应用目录：Desktop Entry 1.5 子集解析、`AppEntry`/`PackageRecord`/`LaunchInstance`
模型、随 APK 的启动兼容 manifest、已安装 `.desktop` 扫描与合并。Compose 只消费快照。

## 不得承担
- 不执行包事务（那是 `:package-manager` + guest PackageService）
- 不 launch guest 进程（那是 `:runtime-supervisor`）
- 任何 Android/PICO 依赖

## 依赖方向
`:runtime-supervisor-api`（错误码 7101/7102）。diagnostics 是 Android 库，纯 JVM catalog 不能依赖它。

## 约定
- `Exec` 结构化为 argv，禁止 `sh -c`、管道、重定向、未加引号的 shell 元字符
- Vim、GCC、SSH、Make等终端命令由rootfs/guest-base提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地desktop入口统一归“其他应用”，由实际desktop解析启动，不借用同包其它入口的分类或审核。
- 可启动项的 `Terminal=true` 包成 `foot -- cmd args`（受控 argv，不是 shell）
- Chromium/Electron GUI 启动由 `ChromiumLaunch` 消费配方生成的显示参数 `--ozone-platform=wayland`、
  `--use-gl=angle`、`--use-angle=vulkan`、`--disable-features=Vulkan`；
  共享显示适配不注入沙箱关闭选项，不忽略GPU黑名单；配方及用户显式参数保持。ANGLE Vulkan直接使用Turnip/KGSL，避免OpenGLES后端的GBM空显示初始化失败；独立的Chromium原生Vulkan/Skia仍关闭。Chromium Wayland使用上述ANGLE配置，不允许 native `--use-gl=egl`。禁止默认
  `--in-process-gpu` / `--disable-dev-shm-usage`（前者扩大崩溃域，后者绕过现有 shm）。
  按 argv0 白名单或同目录 `chrome-sandbox` / `chrome_crashpad_handler` 识别；若
  distro launcher 已有 SpatialStudio-managed `/etc/*-flags.conf`，该文件是唯一
  参数入口；Electron 和直接执行的二进制由 catalog 将同一组缺省参数合入 argv。
- 商店/发现视图不收录 AUR；yay 只作为终端预装工具出现
- Wayland 输入没有“已处理”回执；返回行为由应用配方编译出的共享输入能力清单
  或 desktop 扩展字段 `X-SpatialDesktop-BackBehavior` 显式声明。能力注册
  不得改变应用供给或审核状态；desktop/用户声明优先于注册表，全部缺失才回退
  `pico-system`。禁止根据标题、画面变化或超时猜测；`history-alt-left` 与
  `history-browser-back` 是通用能力值，不得在 Host 写应用名特判。
- 恶意 Exec / 路径穿越 / 超长字段必须硬拒绝（错误码 7101/7102）

- 商店启动必须经 resolveInstalledLauncher，在 IO dispatcher 刷新并使用同一锁内的目录
  快照核对卡片身份、可启动策略与精确 desktopId；禁止 appId 兜底或从 discover 取 argv。
  发现卡片的 OPEN 必须指向实际匹配的已安装 desktop；入口失效/歧义返回不可用。

- refresh（含 resolveInstalledLauncher 的刷新）通过注入 acquireRootfsUse 持有整个扫描
  期间的 rootfs 使用权；app 必须注入实际 RootfsManager，独占维护期间拒绝读取。
- refreshAfterRootfsChange先清旧本地安装状态并递增generation，保留APK静态官方条目再刷新；
  失败保持空目录与待刷新说明，不能将被替换系统树上的旧卡片当仍已安装。
  只刷新目录，不执行安装/包事务，不依赖 :rootfs-manager 的具体类型。

- 官方应用列表由编译进APK的客户端清单固定提供，浏览、搜索、分类和本地扫描不访问服务器；缺来源配置或离线期间仍展示 APK 条目。安装时按服务响应查找对应归档，下载或复用完整缓存后、解包前比较服务提供的摘要。包所有权来自实际pacman local files/desc；未知本地desktop动态归其他应用。APK兼容manifest提供启动策略及管理员确认的版本验证状态；未审核版本保持UNVERIFIED，服务器不能授予验证状态。
- APK精选入口必须有实际desktop才列为已安装；execOverride中的env或预置wrapper不能作为应用存在证据，卸载后须恢复安装动作并拒绝旧卡片启动。

- LibreOffice Writer/Calc/Impress 的 APK 启动策略只指向本地 lowriter/localc/loimpress wrapper，实际 desktop/包存在才列为已安装；验证状态逐入口读取客户端清单，卸载影响以同一 libreoffice-fresh 包完整计划为准。

- 扫描 guest desktop/存在性时，绝对软链接以 guest root 为根解释，最多16跳；相对父路径不得越出 root。不得用 Android File.isFile 直接判定 guest 绝对链接，也不得把源文件解析结果改成新的 desktop/包身份。

- 共享入口包通过 /usr/local/share/applications 的同 ID NoDisplay 标记隐藏辅助入口；用户 home 同 ID desktop 优先。不要以包安装原因或 NOTE 白名单过滤未知本地应用。

- OnlyShowIn/NotShowIn 按 SpatialDesktop/PICO 过滤并保留排除身份；扫描 TryExec 校验实际文件与执行位。已安装策略只按 desktopId，不借同包其它入口的验证状态。desktop Icon 保留到快照，纯 JVM 有界解析 guest/home PNG/JXL 和 hicolor/pixmaps；不得把未知本地程序按供给白名单删除。

- windowApplications 独立于商店可见列表，含有效 NoDisplay 条目，用于运行窗口命名；Hidden/已撤销 rootfs 不保留身份。窗口识别按 app_id/desktopId 或唯一 Exec/TryExec basename，歧义不任选，不能据名称推导关闭或输入能力。

- curated-catalog.json由AppCenterServer/apps/client-versions指定版本配方在Gradle构建中生成；本模块消费本地启动策略与presentations，不手写第二份名单，不从服务端接收argv。
- presentations按精确desktopId及包身份提供简短summary、详细description、可选notice（详情红字提示）、版本和usageInstructions；发现与已安装共用，目录离线时也保留本地文案。notice为空时不显示，语言翻译使用同一身份，不能授予硬件或兼容能力。展示配置不改变验证状态或启动/安装资格。
- 软件版本展示由presentations.softwareVersions按实际精确包版本映射，未知版本保留原值；StoreItemSnapshot.version始终保留包事务身份，softwareVersion只供UI展示。客户端clientVersion不用于应用版本，社区客户端使用真实上游客户端版本。
- 编译 `display[].attributes.openFromCenter` 后按 desktopId 和包身份控制中心打开。点击时重新解析实际入口。安装、卸载及文件关联分别使用各自的入口策略。

- 应用中心是SpatialStudio管理页的子模块。StoreLibrary保留供给、内置与本地入口来源；按精确desktopId及包身份合并已装动作，不合并共包不同入口。recommendationOrder只配置官方及内置入口顺序，本地应用按名称排序。“全部”汇总应用中心所有官方可下载入口及显式注册的内置应用（含SpatialStudio播放器）；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，并列于“全部”末尾。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。

- 展示语言由组合根注入并进入CatalogGeneration；刷新时重新解析APK翻译与desktop本地化字段，不缓存首轮语言。catalog-translations.json从应用配方的 `display[].translations` 按 desktopId 和语言生成；未知应用/语言保留来源文案。语言只改变名称与简介，不改变安装、启动或审核身份。


APK内置Host播放器与文件管理器通过客户端builtinApps显式注册为HOST_MEDIA及HOST_FILES，默认已安装并分别归影音和工具，离线仍保留。Host入口没有Linux Exec/desktop文件，不交给Guest launcher；目录解析只承载身份与分类，打开由app层类型化路由。

文件管理基础组件与其它BUILTIN卡片只提供打开，不展示卸载；操作层同时按来源和保留包身份拒绝移除。打开方式候选独立于商店可下载名单，只读取实际有效的已安装desktop及APK标准Host入口，选择时重新扫描精确desktopId，不能把UI提供的argv或文件路径当启动授权。

文件处理器与启动菜单可见性分离：NoDisplay但声明有效MIME的处理器保留，Hidden、OnlyShowIn/NotShowIn及TryExec拒绝仍有效。已安装处理器的结构化文件启动计划复用APK现有execOverride，文件或目录作为独立argv追加；未有覆盖的本地desktop交由标准GIO处理占位符。UI只接收稳定desktopId，默认关联排序不改变安装或启动授权。

应用中心只提供固定包服务的普通卸载，不实现清除应用数据、重置或卸载后额外删除HOME目录；已取消的数据清理策略不得重新进入配方、生成配置、产品UI或Debug操作入口。

APK可通过localLaunchers显式注册仅打开的本地入口，包含精确desktopId、本地化名称/简介、版本和分类，不包含argv、安装源或包事务。只有实际有效且无包所有权的本地desktop才授予OPEN，仍按标准Guest入口启动；文件缺失时保留不可用卡片，不提供安装或卸载，也不转授verified。注册项进入全部及指定分类，未注册本地入口仍归其他应用。游戏使用标准Game类别，界面显示“游戏”。

- 配方按[应用上架属性](../../AppCenterServer/apps/APP-ATTRIBUTES.md)维护。客户端按 desktopId 及包身份合并本地化启动提示与高开销标记，等待文案缺省空白；与详情notice独立，不改变安装/启动资格、审核或后端。首页、中心和详情打开沿StoreController使用该文案。SpatialStudio 文件打开按解析出的准确应用身份取得同一文案及高开销标记。
