# 应用列表、设置与管理页（1）

[首页、窗口与系统协作](README.md)

## 首页最近文件固定宽度卡片

2026-10-29，按用户最终要求将首页最近文件改为固定500dp宽卡片，窗口缩放不改变宽度。默认主面板880dp，扣除左右各24dp及滚动条末端12dp后内容宽820dp，3/5为492dp，取整数500dp。卡片使用ManagementSurface背景、ManagementOutline的1dp细边框、10dp圆角和12dp横向/10dp纵向内边距；clickable与该卡片共用同一尺寸和裁切边界，右侧剩余空白不接入打开操作。

文件名单行使用TextOverflow.MiddleEllipsis，保留首尾；目录及时间仍为末尾省略，不截断真实guestPath，不改变既有GIO默认应用打开流程。依据[Android官方TextOverflow合同](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/style/TextOverflow)，中间省略在Android只支持单行或maxLines=1，当前实现显式使用maxLines=1；复用现有Compose依赖，无新增包。当前实际条目均能在500dp内显示，本轮未构造超长个人文件名或改写XBEL，因此中间省略的实现检查与实际超长文件头显观感分别记录。

Debug构建、124项app JVM测试及模块边界通过，同签覆盖安装保留应用数据、rootfs与home。复用主面板正常首页，仅查看当前文件卡片，没有点击文件、打开私人文件或新增Linux/媒体测试窗口，完整矩阵0次。目标设备Spatial density2.0，实际PixelCopy在默认1760×1200px、最小1560×960px和最大3840×2160px下，卡片左右边界均为x=48～1048px，含边框宽1000px，即500dp；三种尺寸背景和边界均已目视。默认尺寸下在首张卡片外x=1300、y=655点击一次，前后PNG字节一致、Linux窗口集合不变、无新增Linux窗口。随后保留首页并恢复默认880×600dp。

本次实际采样设备APK SHA-256为0ab137ac6c42386ba09d4aee588a44ede440df0953f7d9c9415b76fe014f4f2e；收尾本地标准输出APK摘要为e366da6f247f7a948e753154967375cdd968b43829f24f4afb5e271c47877f44，二者不一致，未将后者计为本轮已验证产物或为追平摘要再次覆盖设备。尺寸JSON、卡片外点击布尔结果及构建记录保留在忽略目录tmp/recent-file-cards；包含文件名的临时首页截图与设备截图缓存已精确清理，未保留文件正文或改写最近记录。G0～G6、其它应用审核及引导验收保持原范围，Android Release未构建、安装或验证。

## 主面板尺寸边界与搜索控件右对齐

2026-10-29，用户报告放大主面板后搜索框随剩余空间无限拉长，并要求搜索及“已安装”整体靠右、最窄两列与最宽五列应用。原布局给搜索容器weight(1f)，筛选紧跟标题；现将weight留白移到标题之后，筛选、固定240dp搜索框及刷新保持原顺序并靠右，搜索不随窗口拉伸。

计算沿用现有等宽瀑布流：卡片最大360dp、列间距16dp、管理页左右各24dp及滚动条末端12dp，n列最大窗口宽为48＋12＋360n＋16(n－1)。两列上界796dp、五列上界1924dp，向内取整为最小780dp与最大1920dp，对应卡片352dp与359.2dp；默认880dp为三列。高度取480～1080dp，默认880×600dp保持。边界集中于WindowContainerSpecs，主容器ContentSize与DefaultWindowContainer根节点windowConstraints共同约束实际窗口，不影响普通Linux首窗或非主面板窗口。

本会话无可用PICO专项skill；通过HTTPS读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[声明WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)，核对当前BOM6.1.9：windowConstraints是容器scope成员扩展，ContentMinSize仅采纳最小值，ContentSize才同时采纳最大值。实现使用公开scope接口，没有增加低层边界重试或独立窗口管理器。

Debug构建、模块边界及236项JVM检查通过（app124、spatial-window-host112，零失败/错误/跳过），同签覆盖安装未清应用数据、rootfs或home。真机PICO OS6.2.0、Android16/API36、Spatial density2.0：默认1760×1200px三列、最小1560×960px两列、最大3840×2160px五列的实际PixelCopy均已查看，筛选与固定搜索框靠右。最大窗请求4200×2400px后仍为3840×2160px；在同一新主面板Activity中，最小窗请求1400×800px后仍为1560×960px，证明上下界生效。中间曾被并行切页/缩放和主面板重建打断的采样未当作最小窗证据，仅补齐受影响检查，没有要求用户停止使用头显。

检查仅复用主面板，经既有Debug management_tap/capture及新增shell限定management_resize调用同一PICO尺寸API，没有新建Linux或媒体测试窗口，没有运行完整窗口/GPU矩阵。结束恢复默认880×600dp并显示应用中心；设备与本地APK SHA-256均为6b4e160e9dc232fd1996af2b2b0099ff7034afdf3b3d19742f67f305257ae03b。设备截图缓存精确清理，忽略目录保留脱敏尺寸JSON、实际PNG和构建记录；头显拖动手感与光学观感仍由用户确认，G0～G6及其它应用审核状态不变，本轮不含Android Release。

## 应用中心已安装筛选与默认上锁开关

2026-10-29，应用中心标题栏在搜索框左侧增加标准PICO Switch“已安装”，在分类和搜索之后按StoreItemSnapshot.installed过滤，不按可启动性、包名或来源推断安装状态。StoreController仅用Application内存StateFlow保存，切页及Activity重建保留，新Application默认false，不进入SettingsRepository或SavedState。设置→输入→防误触的“默认上锁”从选中按钮改为与“防误触模式”相同的文字加Switch行，仍通过原Repository保存。

本会话未提供PICO专项skill，已读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[Switch API](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_switch.md)，复用BOM6.1.9的checked/onCheckedChange/enabled合同。Debug assemble、122项app JVM测试和模块边界通过；并发构建期间曾出现DEX转换目录删除失败，旧安装产物另有SpatialWindowHost类缺失启动崩溃，最终产物已核验该类定义并实际正常启动，保留数据覆盖安装且未清rootfs/home。

真机1760×1200px管理主窗实图确认开关位于搜索左侧：关闭时包含未安装的LibreOffice三入口，开启后这些卡片隐藏，已安装的Thunar、Firefox、Evince等保留；切到首页再返回仍为开启且保持筛选。设置输入页实际显示两个同款Switch，点击“默认上锁”后Repository返回true，再点恢复原false，防误触原true保持；没有更改键盘模式、滚动速度或候选设置。检查使用既有Debug management_capture/tap/swipe与hand_protection_settings入口，截图后精确清理设备缓存，不新开Linux应用，不运行完整矩阵。最终本地与设备APK SHA-256均为`2997175ebb550aa00efca264ae6011aee5b215d4318396bb76e737066260162b`，clientVersion为1.0.51；测试结束恢复“已安装”为关闭。

当前还有两个运行窗口，按窗口保护约定未强制关闭或重启应用；新进程恢复未选中和Activity重建保留仅完成实现检查，未作本轮真机复验，头显观感仍待用户确认。G0～G6整体状态不变，Android Release不在本轮范围；有效供给仍为既有Debug本地testing配置。本次经用户明确授权暂缓环境迁移，不删除迁移文档或修改工具链配置。

## 设置紧凑侧栏与键盘联动

2026-10-28，设置与应用中心共用ManagementNavigationPanel以及同一个左侧Augment，130dp宽、按内容自然高度，行宽104dp、图标20dp、内边距及选中/悬停反馈一致。设置导航为通用、引导、输入、文件、关于；通用合并语言和文字大小，正文短距淡入/滑动切换，离开收起、返回保留选择。固定中文页面、分组、导航及弹窗标题检查35项，均不超过四字；文件访问、候选大小、管理权限等已缩短，动态应用名不截断。

本会话无可用PICO专项skill，已按有界回退通过HTTPS读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[Augment](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)与[SideNavigation](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_sidenavigation.md)，并核对锁定BOM6.1.9制品；在线语料声明OS6.1，实际目标为OS6.2.0/Android16/API36。设置入口复用已验证应用中心的左侧锚点、16dp间距和20dp圆角，不另建Linux会话或容器。

真机管理窗口为1760×1200px，应用中心侧栏260×904px、设置侧栏260×592px，即设置130×296dp；两页切换实际复用同一附属视图根并按条目数缩高。实际点击输入/关于改变正文，回首页侧栏消失，返回设置保持关于，最终停在通用；PixelCopy确认通用同时包含语言和文字大小，顶部SegmentControl已移除。附属视图截图为View树来源，主窗为PixelCopy，均不扩大为头显最终光学合成或实体悬停审核。

键盘和输入法共用InputMethodSettings策略，UI禁用、保存拒绝和旧配置读取一致，切换键盘与输入法写入同一事务，失败保留原值；读取旧standard+内置/英文归一化为系统且不自动写文件。

| 键盘选项 | 可选输入法 | 切换处理 |
|---|---|---|
| 显示虚拟键盘入口 | 仅系统 | 原内置或英文自动转系统，两者禁用 |
| 隐藏虚拟键盘入口 | 系统、内置、英文 | 保留当前选择 |
| 使用全功能键盘 | 内置、英文 | 原系统转内置，系统禁用，显式英文保留 |

新增3项事务/旧配置/失败回退检查，本轮app120与window-host93共213项JVM、Debug构建和模块边界通过。最终Debug在设备实际验证内置→普通入口、英文→普通入口均成为system-only，内置/英文保存请求被拒绝且原值不变；全功能默认内置且拒绝系统，隐藏入口三项均可选。测试结束恢复原standard/system、候选大小100%，未改字体中档125%。同签覆盖安装未清数据，设备base.apk与本地产物SHA-256一致：dc1f7d28a59ebebe4393cba16d8056ca4d230c71ada0235c83c7cc677d1f7024。未重复完整窗口矩阵，未执行Release；实体悬停和头显观感由用户确认。

## 设置层级与主窗口正文样式

2026-10-28，用户要求管理窗口统一标题位置、文字层级与灰色正文，简化设置说明和成功反馈；后续指出原修改仍遗漏最高级标题，明确要求页面标题纯黑加粗且大于子页标题。本轮统一六个页面的最高级标题栏：同一24dp窗口内边距、56dp固定行高，标题32sp/40sp行高、纯黑Bold；首页也显示“首页”，高级页去掉重复“高级”。应用列表搜索与详情状态均不改变标题栏高度或左侧位置。

ManagementTypography、ManagementBody、ManagementSectionHeading和ManagementSubheading集中定义分组24sp/32sp行高、小标题18sp/26sp、正文16sp/24sp及统一ManagementCaption灰色，覆盖首页、应用中心/详情、窗口管理、下载更新、设置和高级。按钮与导航标签保留组件的选中/禁用色，不继承正文固定颜色；错误/危险操作保留原语义。截图的透明背景不包含系统毛玻璃材质，不把PNG显示背景当成头显实际底色。高级页的运行架构、主要能力、主要限制、Guest root与联系均归分组层级，直接复用设置子页的ManagementSectionHeading（24sp半粗体），不再使用18sp小标题。

输入页依次为键盘、输入法、触控板，触控板下以“滚动速度”为小标题。候选大小与滚动速度共用减小/数值/增大/恢复默认行；候选每次10%、50%～200%，滚动每次10%、10%～200%。候选大小和Ctrl＋空格Tips仅选择内置输入法时渲染，选择系统或英文时整段移除；删除键盘长说明、候选大小解释与重复的触控板说明，保留全功能禁选系统的简短原因。

SettingsRepository成功提交只发布新偏好并清除旧错误，不保存“已保存”消息；实际文字大小变化通过无重放事件短暂提示“重启应用后生效”，重复点击当前值、加载和失败不提示，失败仍保留错误。新增JVM覆盖实际值变化、重复保存、普通设置静默、失败不发成功事件和加载不重放；本轮app117与window-host93共211项通过，Debug构建和模块边界通过，同签覆盖安装未清数据。

真实管理窗口已观察字号大档切换成功、出现304×112px临时通知层并自行移除，随后恢复中档125%；不把已消失通知层的晚到抓图错误当成产品失败。输入页实际点击全功能后偏好为full/builtin且systemSelectable=false。最终标题版在设备实际窗口截图确认纯黑标题像素，首页标题字形边界为(52,75)～(170,132)px；六页共用固定标题栏是当前实现合同，不把单页截图扩大为六页头显审核。最终Debug与设备base.apk的SHA-256一致：7109a3079f06a5613c01320aa9043fe814e26b224243558d9e6e5a08bf67658f，保留rootfs/home及偏好；最终32项Android输入连接检查通过。

高级分组修正版仅调整公共标题组件调用，Debug构建及模块边界通过，同签保留数据安装；设备实际打开高级页，截图确认运行架构/主要能力/主要限制使用同一24sp分组样式，正文保持公共16sp灰色。设备base.apk与本地产物SHA-256一致：f46838b771b9b8a659104992a2432583e1b1d49aad1e404eae15f1113c62d39a。本次纯标题样式修改未重复单测或窗口矩阵。

验证期间管理页多次被切到其它页面，已暂停坐标点击并请求一分钟操作窗口，未将候选按钮/条件隐藏/滚动调节记为实际交互通过。候选专项的Mousepad先出现恢复提示，选择恢复保留既有资料后，指定空白测试文档已就绪且有真实光标，但Android窗口焦点始终不在该测试窗；没有绕过焦点保护注入文字，因此本轮8dp候选间距尚无新的运行几何证据。源码已从16dp改为8dp，原输入引擎证据保留，头显按钮交互、六页观感及新间距仍开放。未重复完整窗口矩阵；Android Release不在本轮范围。

## 应用中心侧栏悬停与等宽瀑布流

2026-10-26，应用中心保留PICO Spatial SDK BOM6.1.9的原生SideNavigationItem与TabBar。分类即时弹性悬停已由用户确认可见；TabBar公开入口没有悬停时长参数，按用户要求保留原生等待时长，不复制SDK组件或修改全局动画token。

已读取[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)与[SideNavigation](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_sidenavigation.md)，访问日期2026-10-26；索引声明OS6.1语料，不能据此认定OS6.2实际观感。本会话无可用PICO专项skill，直接核对官方文档与锁定6.1.9制品公开API。

分类通过SDK的spatialHoverEffect与spring即时缩放到104%、上移2dp，退出后恢复。卡片按稳定条目ID分别持有SpatialHoverEffectGroup，卡片整体缩放到101.5%、上移2dp；图标响应同一卡片的悬停组，额外缩放到106%、上移4dp，使图标比文字和按钮浮得更高。进入无额外等待，退出回到原位；不影响布局占位或安装/打开操作。

列表使用Compose原生LazyVerticalStaggeredGrid；卡片最大布局宽度360dp，保留16dp横纵间距及12dp右侧滚动条预留，按可用宽度向上取整列数，不再限定三列。各列等宽、纵向独立衔接，维持自然卡片高度；1280dp网格可用宽度为四列、1673.5dp为五列，属于布局公式核对，并非真机多宽度画面验收。共享滚动条消费瀑布流可见条目位置，首尾位置由真实可滚动状态约束。布局依据为[Android Compose瀑布流文档](https://developer.android.com/develop/ui/compose/lists#lazy-staggered-grid)。

最终Debug构建、105项app JVM测试、模块边界与本轮代码差异空白检查通过，应用清单1.0.47及既有冻结guest-base供给保持。默认构建证书与设备不一致时，使用已有匹配Debug证书重新签名，706项非签名ZIP成员摘要前后一致；未卸载、未清数据。最终APK SHA-256为fb6db5593d70bf1b00fea01447316178bb62a0586329dc881835e55a38846451，设备安装摘要一致，rootfs与home目录inode/修改时间保持，原rootfs READY状态保留。此前不含卡片分层动效和宽度上限的安装版取得2026×1224及3347×1542应用列表画面，显示不同高度卡片列内衔接；不将其作为最终增列或动效验收。

针对性检查只使用现有管理窗口，不创建Linux测试应用，不跑完整应用矩阵；安装与启动不替代目标功能验收。尝试通过受限Debug语义入口切换窗口外TabBar，返回tab_control_unavailable；补查同token的Android窗口仍无法识别后停止，临时导航扩展已删除，未通过任意坐标点击绕过。最终版已安装启动；实际宽屏增列、卡片/图标分层悬停及移出恢复仍待头显确认。分类悬停的用户确认不扩展为卡片验收；G0～G6及应用审核状态不变，Android Release不在本轮范围。

复现构建：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.47.json -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db :app:assembleDebug :app:testDebugUnitTest checkModuleBoundaries --offline --console=plain
```

## 高级说明页与管理窗口统一滚动条

2026-10-15，PICO Swan、Android16/API36、PICO OS6.2.0，Debug应用中心清单1.0.38，沿用deepseek-harness-20261015-r3与冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`。最终APK SHA-256为`42d49fb0671be426acf8189c327441854857a7354e6325aa7d98c5675263ac2a`，同签名覆盖安装且未清数据；不修改应用包、Guest身份、PRoot启动或已有GPU路径。

主窗口新增“高级”标签，采用用户审核的中文文案，配套英文资源：介绍PRoot/Arch Linux ARM与Wayland架构、分行编号的三项能力和限制、Guest root的`su -`/初始密码/`passwd`/`exit`操作，以及应用提议、PR贡献说明和独立的邮箱/GitHub占位文字。页面仅展示说明，点击不执行命令或切换身份，不生成虚假联系链接；本轮没有执行su或修改Guest密码。

公共`ManagementScrollbar`统一覆盖首页、应用中心分类/网格/详情、窗口列表、下载更新、高级、设置左右栏和顶部横向导航。样式为4dp圆角位置滑块、28dp最小滑块长度，滚动时显示，停止900ms后以180ms动画淡出；内容没有溢出时隐藏，绘制层不捕获输入。首页与下载更新同时具备纵向滚动容器；运行列表支持LazyListState，应用网格支持LazyGridState，其余正文与侧栏使用ScrollState。顶部标签为横向样式，并对齐最右侧设置标签下划线。

主机验证：最终Debug构建、99项app JVM测试、模块边界、23项中英文新增资源一一对应与XML解析通过；已有导航测试自动覆盖ADVANCED的保存/恢复与非应用详情约束。包含公共滚动条的前一份APK基础smoke用时17.6秒，targetSdk/ABI/Debug入口/rootfs/overlay检查通过；最终只调整设置标签的8dp对齐，重新构建/单测并保留数据安装，未重复完整GPU/窗口矩阵。

真机实际画面：1760×1200管理窗口中，中文高级页介绍、运行架构、三项能力/限制、root命令区及底部联系占位可读，段落自动换行。高级ScrollState、应用LazyGrid和分类侧栏都取得滚动中及静止后的PixelCopy；滑块所在列的最大alpha由189变为0，静止后该列非透明像素由854变为0。最终APK的应用网格滚动、分类侧栏滚动、设置页面及顶部标签对齐已取证。空窗口列表和未溢出的设置栏无滚动条；不额外创建Linux窗口来制造溢出。

证据范围：高级正文、命令/联系区和普通ScrollState的画面来自同轮前一份APK `671f165a5a4e5eb25bccf4f28b4d5d3b64fb6720508ce78539d1541b3220c517`，该部分代码与最终版相同；最终版补验网格/分类侧栏及设置导航。现场页面后续发生切换，且主窗口曾返回`Window doesn't have a backing surface!`，恢复前台后继续取证；英文切换未取得可靠运行证据，不记通过，不继续干扰现场界面。英文资源已编译检查，窗口列表溢出、顶部横向溢出、头显实体手感及最终光学观感未覆盖；Android Release不在本轮范围。

通过Debug既有`management_capture`、`management_tap`和`management_swipe`在当前管理Activity内串行取证，设备JSON/PNG在拉回后逐项清理。原始透明PNG及为阅读而叠加浅底的`*-on-light.png`保存在忽略目录`tmp/advanced-page-session/`；浅底图是分析视图，不是PICO Shared Space最终合成。没有新建Linux测试窗口、安装Linux包、修改文件授权或执行root操作。

构建使用项目内工具链与匹配的供给输入：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :app:testDebugUnitTest checkModuleBoundaries -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.38.json -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db --console=plain)
bash scripts/install-linux.sh --configuration Debug
```

---

[前篇：共享空间首页与入口](home.md) · [后篇：应用列表、设置与管理页（2）](manage-2.md)
