# 翻译控件、工具与快捷键（1）

[窗口翻译与输入焦点](README.md)

## 翻译主体扩展透明区与内嵌按键

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing供给不变。最终冻结APK SHA-256为55d085e39a115fc405a8c37cb9237ec4c07fcca1f6616e7d986d77c10151626a，覆盖安装后与设备base.apk一致；保留应用数据、rootfs及Linux home，没有卸载主应用。Android Release不在范围内，G0～G6及应用审核状态不变。

用户要求删除无选区提示，并将右上两个按钮从独立Augment改为主翻译子窗的一部分。现已删除中英文提示资源和NO_SELECTION错误类型；划词没有有效内容时保留空输入，仍显示所选翻译目标，既不设置错误，也不发送翻译请求。主翻译Augment实际外宽为主体宽+27dp，默认347dp；320dp主体内容及边距不变，28×56dp两键区域与主体重叠1dp，距顶边10dp，按钮下方的右侧窄条完全透明。按钮不再创建独立SDK窗口，主Augment关闭玻璃及系统圆角，主体和按钮各自在同一透明画布绘制白色圆角，共用旋转与帧更新。

侧栏定位继续只用会话中的主体宽度及8dp间距，不包含27dp扩展；右下缩放图形仍位于主体边缘，固定透明输入面保持45×45px。硬件frame-commit目标改为包含27dp扩展的实际SDK尺寸，避免因尺寸不匹配等待超时。重新读取官方中文llms索引（声明OS6.1）及同版[Augment接口](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)，采用其公开Adaptive尺寸、关闭玻璃和cornerRadius参数，未引入私有输入区域API；目标固件结果如下。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :translation:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`，translation11项、窗口173项、app132项，共315项JVM无失败/跳过；TranslationPanel样式检查0错误/0警告。更新空选区静默回归和实际共享根、透明像素、箭头偏移检查，没有增加镜像实现的测试。

本轮只运行一次TranslationResizeDeviceTest.resizingCommitsEachSizeAndHoldingPointerCannotOscillate，5.312秒、OK(1 test)，用一个自有文件源窗及其分离得到的一个独立翻译窗；没有开闭循环或图形矩阵。

| 检查 | 最终Debug结果 |
|---|---|
| 共用窗口 | 输入框、关闭、分离三个标记返回同一个实际SDK根；初始外宽694px、主体640px，仅扩54px |
| 透明与接缝 | 初始图中按钮下方y≥132px、x在最右54px范围逐像素alpha=0，主体/按钮相接两侧均为白色；实际主窗684×880px图已检查，呈右上凸出两键、下方透明的轮廓 |
| 箭头位置 | WindowManager实际offset=(616,0,224)px，与原320dp主体+8dp经20°旋转的位置一致；不按347dp外宽计算，没有将箭头移远 |
| 缩放与帧提交 | 微移2/2px外窗696×900；固定坐标三次保持；放大80/50为774×996；缩小−10/−8为684×880。45×45px输入根尺寸及系统offset全程不变，真实硬件frame-commit及正文持续显示通过 |
| 按键与复用 | 从主体内按钮坐标触摸分离正常，独立窗不再带两键；重复Alt+2保留根/尺寸，附属优先、独立复用和遮挡后聚焦继续通过 |
| 空选区 | Alt+1清空旧内容但failure为null，界面不再出现无选区提示；语言和尺寸保留 |

结束仅关闭本轮自有窗口、恢复临时语言默认值，清理测试APK、远端与本地图片及冻结安装副本，保留脱敏日志。上述像素与系统位置证明主体合成及箭头间距，未替代头显最终光学/空间射线命中验收；最小化后唤回、长结果滚动和全部语言服务仍按既有未证明范围维护。

## 翻译快捷键复用、贴边按键与语言默认值

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56、本地testing供给不变。首轮冻结APK SHA-256为fad8b40a1758061311426f3fa94ba650098472adb2d6d64b83a9c95283041eaf，覆盖安装保留应用数据、rootfs与Linux home。收尾时共享工程的另一次改动更新了构建产物及设备包，本轮保留该更新；最终设备base.apk与当前构建均为841798d38f12055663ab729e35a41a8994058279bd3033641e8ec6f1796057c6，补测前后摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户指出重复快捷键会清空整份UI状态并重置尺寸，要求优先当前附属翻译、其次已有独立翻译、最后新附属翻译；独立窗被遮挡或缩小后需要显现。本轮把创建窗口与替换翻译内容分开：清空旧输入/图像/结果并取消旧任务，保持已开会话可见、尺寸和语言选择；独立窗显现复用原id/tag的正式restore路径，不产生新的WindowId或resize调用。划词读取后、框选完成后才请求聚焦，迟到图片核对实际会话归属。官方中文打开/关闭WindowContainer页面明确非空tag为复用/调回前台，当前语料OS6.1，版本与目标设备边界见[实现依据](../../research/apps/translation.md#快捷键复用与语言默认值)。

缩放线标已直接绘制于主体右下角，原固定输入Augment保持透明，完全不画圆片；冻结位置/尺寸和硬件frame-commit逻辑沿用。关闭与分离改为一个28×56dp白底圆角贴边矩形，内部两个24dp按钮上下排列，关闭在上；距主体顶边10dp并重叠主体1dp，颜色与主体一致，独立窗口仍无额外关闭按钮。语言下拉与设置默认方向提供自动及20种语言，缺省两项自动（中英互译）；服务代码、DeepSeek目标及朗读voice随选择变化，未扩大中文/拉丁OCR能力。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :translation:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`；translation11项、窗口173项、app132项，共315项JVM无失败/跳过。新增用例覆盖尺寸/语言保留、选区先读后显现、旧任务取消、语言code/方向/DeepSeek指令、默认值兼容/原子保存失败。样式校验0错误、3条既有设置collectAsState生命周期建议，不引入Material控件。

真机范围为一个自有文件源窗和分离产生的一个独立翻译窗；三项串行专项均使用同一个目标Android测试方法，未运行图形矩阵或开关循环。首轮完整缩放与复用5.568秒、OK(1 test)；发现尚需实际转移焦点证据后，仅补聚焦路径4.871秒、OK(1 test)，通过`-e translationChecks routing`跳过已通过的缩放注入，不重复该范围。随后发现安装包被共享工作更新，仅在最终841798d3包补一次相同routing检查5.458秒、OK(1 test)且前后包摘要不变，没有覆盖安装回旧包；缩放微移数值证据来自首轮fad8b40a包，最终包的透明输入、贴边按键、尺寸保留及遮挡后聚焦均重新通过。

| 检查 | 最终Debug证据 |
|---|---|
| 固定输入与缩放 | 输入根45×45px、系统offset在DOWN→UP不变；微移2/2px为642×900，固定坐标三次停住保持同尺寸，放大80/50为720×996，缩小−10/−8为630×880；每项真实硬件frame-commit，输入和草稿持续显示 |
| 主体标记与贴边按键 | 主体630×880px实际View图右下可见线标，卡片左/上/右各16px；输入根整图alpha逐像素均为0；两键共享同一个56×112px根，实际按钮坐标触摸分离通过，独立窗无额外附属动作根 |
| 当前附属复用 | Alt+2清空旧草稿，原主面板根对象和630×880px尺寸保持；未重新挂载 |
| 独立窗复用与聚焦 | 分离保留草稿；主动将源窗调前并断言源窗有焦点、独立窗无焦点，再从源窗触发Alt+2，原独立Activity/DecorView/WindowId和尺寸保持，草稿清空且实际hasWindowFocus变true |
| 附属优先 | 独立窗已有草稿时，通过源窗工具栏真实业务回调建立自身附属翻译，Alt+2只清空该附属输入，独立草稿保持；此处不作为空间射线命中证据 |
| 划词复用 | 没有有效源选区时Alt+1清空原独立草稿并给出NO_SELECTION，尺寸/语言保持；有效选区填充及过期取消由本轮JVM和既有PRIMARY专项覆盖，本轮未重跑Linux选区 |
| 默认语言 | 临时保存ja→fr，新附属图实际显示日语/法语，分离及多次复用保持；finally恢复原默认。设置codec/失败不发布由JVM覆盖，未逐一点击所有语言菜单或联网验证所有语言 |

测试结束关闭仅本轮自有源窗和独立窗，恢复默认方向，卸载本轮测试APK并清理远端/本地图片、冻结APK与临时脚本；保留脱敏结果和几何日志。实际最小化后的唤回、原头显鼠标/射线及系统hover最终形状、贴边矩形空间接缝、所有语言网页服务/voice与完整设置交互仍待验；已证明被遮挡后的真实焦点恢复，不将其扩大为全部头显体验或网络服务通过。

## 翻译面板缩放反馈与紧凑控件修正

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Android Debug APK SHA-256为7add493a198d8ca5f15370ba85e25db8412aea0df46bd2bf8a21aa082e1b139f，已与设备base.apk一致性核对，覆盖安装保留应用数据、rootfs及Linux home；没有卸载主应用。Android Release不在本轮范围，G0～G6及应用审核状态不变。

用户报告微移或长按时缩放抽搐，要求恢复左右语言按钮各自高亮、消除过大的右边距、缩小并贴近附属按钮、独立窗去掉额外关闭。代码检查定位到旧输入换算读入正在变化的主面板root.height：事件与布局不同步时，固定坐标可导致H_next=C−H_current的两点回跳。此前合成输入每次按最新布局修正坐标，未覆盖该不同步条件；本轮没有用户原始射线事件的逐帧记录，不能认定这是唯一可能原因。确定性反馈项、数值例子和Android官方坐标契约见[实现分析](../../research/apps/translation.md#缩放抽搐的原因与修复)。

修复将22.4dp圆形拖柄放入独立Augment。DOWN冻结该输入窗相对源窗的位置和真实尺寸，MOVE只用固定局部坐标计算主面板目标，UP/CANCEL后才跟随新右下角；尺寸合并与硬件frame-commit保留，面板内容持续显示，没有加入拖动期间隐藏UI的降级。独立窗口的尺寸边界通过正式WindowContainerScope.windowConstraints下发，与300～900dp宽/240～1200dp高的内容限制及透明frame一致，删除额外Compose sizeIn层。

样式同步改为：附属关闭/分离24×24dp、距顶边2dp、白底深色图标，关闭系统玻璃；独立窗口不再挂载额外关闭按钮，保留系统窗口关闭和Back/Escape。语言栏左右各自使用独立圆角hover，输入整卡仍按原生组高亮；内容左/上/右统一10个内容dp，滚动条只覆盖既有右侧留白，不额外占一列。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`，窗口171项/app131项JVM全部通过；样式检查0错误/0警告。只执行一个目标Android用例TranslationResizeDeviceTest.resizingCommitsEachSizeAndHoldingPointerCannotOscillate，4.177秒、OK(1 test)、无跳过；没有附加开关循环或图形矩阵。自有file-manager源窗通过已注册Host入口打开，Alt+2呼出后以实际Mouse MotionEvent投递固定拖柄，分离再产生一个独立翻译窗；结束清理全部自有源窗/附属窗/独立窗和测试APK，没有关闭用户窗口。

| 操作 | 主面板实际尺寸px | 拖柄实际尺寸/系统位置 |
|---|---|---|
| 起点 | 640×896 | 45×45，记录初始WindowManager offset |
| 微移dx=2、dy=2px | 642×900 | 45×45，offset与起点完全相同 |
| 同坐标停住再投递3次 | 四次观测均为642×900 | 45×45，offset每次相同 |
| 放大dx=80、dy=50px | 720×996 | 45×45，offset相同 |
| 缩小dx=−10、dy=−8px | 630×880 | 45×45，offset相同；UP后才解除冻结 |

每项等待实际尺寸并取得真实硬件frame-commit，父窗高度不变，编辑器一直isShown且草稿一致；实际主面板View图已检查，630×880px抓图中卡片左/上/右白边均为16px。两枚附属按钮实际宽48px，新分离按钮触摸正常；独立窗口没有关闭/分离/拖柄附属根，保留原草稿，Escape正常关闭。当前证据证明移除了代码尺寸自反馈且真机注入的微移、停住和双向缩放稳定；原头显实鼠/射线的全过程、原生hover最终形状、外部按键光学配色及大段结果下的滚动体验仍待用户复验，不扩大为全部抖动或性能问题已解决。临时图片、设备缓存、冻结安装副本和测试脚本均已清理，保留脱敏构建/测试结果。

## 紧凑翻译面板、外置按钮与独立窗口

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1，客户端目录1.0.56及本地testing供给未变。最终冻结APK SHA-256为c90a15eb21cb3075b3ab758df4244fe1dae8aaa45cb176f48cdde1846347938f，已与设备base.apk核对一致；覆盖安装保留应用数据、rootfs和Linux home，没有卸载或换签。Android Release不在本轮范围，G0～G6及其它应用审核状态不变。

用户报告滚动条侵入卡片且太短、输入/语言/拖柄高亮形状不协调、侧栏翻译按钮再次点击不能关闭，并要求默认缩小、服务默认折叠、右上外置关闭与分离。现将默认面板改为320dp宽/源窗80%高，内容尺寸、字体和图标同步缩至原80%；三服务首次均折叠，实际提交后展开结果。滚动条独占右侧20个内容dp的留白，使用原生scrollingMarkSize至少72个内容dp且随视口加长；输入整卡及语言栏用原生Trigger/Responder统一圆角高亮，服务标题先裁圆角，拖柄hover/命中同为22.4dp圆形。侧栏翻译按钮明确开/关切换，Alt+2仍执行输入翻译。实现与版本化官方接口见[翻译设计](../../research/apps/translation.md#紧凑布局外部按钮与分离)。

关闭与分离各为32×32dp的独立SDK Augment，位于面板右上方，不占内容区；分离通过新的translation Planar容器/TranslationActivity及HOST_TRANSLATION身份接管同一ViewModelStore。输入、图像、已得结果及进行中请求不经Bundle复制或重发；源窗关闭不会释放独立会话。成功打开后解除源Activity引用，失败同步迁回，独立窗关闭清理会话；旧源Activity退役不能释放新端点。窗口管理支持该来源，未新增应用中心卡片或Guest会话。

主机通过`:app:assembleDebug :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`：窗口171项、app131项，共302项JVM，无失败/跳过；样式检查0错误/0警告。新增用例覆盖工具栏开/关、初始320dp/默认折叠、整store转移保留进行中请求、关闭源窗隔离、旧端点释放拒绝及独立会话取消。

真机范围限定为一个文件源窗及分离产生的一个独立翻译窗，附属翻译和两枚按键为必要SDK小窗。首次专项在工具栏第二次悬停时，合成Move被Compose归为Enter，命中既有“缩窗后必须新移动”门控，检查在分离前停止并清理；未改产品门控，按真实新移动补齐注入后只补一次针对性验证。最终经应用中心正常打开文件管理器，逐项得到：

| 检查 | 最终Debug结果 |
|---|---|
| 初始尺寸与折叠 | 源窗1200×1120px，附属翻译640×896px，对应320×448dp；三服务expanded为空，实际View图显示三条收起标题 |
| 右上独立按键 | 两个64×64px独立窗口，系统材质为1、20°/Y负轴，顶部offset.y=−464px；内容面板材质为0、20°/左缘，侧栏offset=(616,0,224)px |
| 侧栏开/关 | 实际按钮坐标触摸第一次打开，真实新移动重新进入后第二次点击关闭，visible/attached均false；随后用Alt+2打开供分离 |
| 分离保留内容 | 输入固定19字符测试草稿，不发网络请求；实际分离按钮触摸后，源窗附属面板退役，独立窗沿用原草稿与折叠状态 |
| 独立存活与输入 | 独立主窗688×944px，含24px透明边框，内容320×448dp；关闭源窗后独立编辑器仍可接收23字符固定草稿 |
| 独立关闭 | 实际外置关闭按钮触摸后Activity退役、独立记录移除；本轮全部源窗/附属窗均清理，无用户窗口关闭 |

已检查紧凑附属面板及独立窗口的实际View画面，临时图片与设备抓图缓存已清理。该范围没有重新验证三家网络、OCR或朗读，也没有在此次专项证明溢出内容下滚动条的实际滑块、原生系统高亮或最终光学合成；滚动条右侧布局/长度与高亮组/圆角已按官方接口实现，最终头显协调感、真实射线拖柄和连续缩放仍待验，不能由普通View抓图推导通过。

## 翻译面板折角与侧栏跟随

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9；实际Android Debug versionName=1.0/versionCode=1，客户端目录仍为1.0.56、本地testing供给未变。最终APK SHA-256为702bb393185769adb2ecf2f95d4f6d99f3264133a2f62580dba41dfbb236eb73，已与设备base.apk核对一致。覆盖安装保留应用数据、rootfs、Linux home和Key，没有换签或卸载；Android Release不在本轮范围，既有G0～G6状态不变。

翻译Augment通过公开rotation3D绕左边缘向使用者折入20°；侧栏从同一源Activity的可见性和实时宽度计算X/Z偏移并采用相同朝向。用户报告初版仍复用原窗口12dp内嵌距离、箭头被不透明面板遮挡，现改为沿面板右缘向外8dp；关闭翻译后恢复原窗口−12dp/0深度。侧栏新增翻译工具，复用Alt+2的TranslationAction.INPUT，打开时高亮；总开关关闭时隐藏入口，点击继续检查总开关及快捷键录入隔离。Host窗口点击时才创建原有控制器，不要求先按快捷键；最多四项工具共用原生hover与点击就绪门控。实现及固定版本的官方接口、图标许可见[翻译设计](../../research/apps/translation.md)。

最终通过`:app:assembleDebug :spatial-window-host:testDebugUnitTest checkModuleBoundaries`，168项窗口JVM全部通过，样式检查0错误/0警告；几何用例覆盖20°方向、右侧8dp间距、关闭复位、增宽后的空间距离及四项工具尺寸。本次动态验证使用三个串行自有源窗：初版折角一次；新增按钮首次检查发现Host控制器延迟创建、入口缺失，在呼出前停止并修复；最终版本一次针对性复验。未做反复开关或其它图形矩阵，全部自有源窗及附属窗均已清理，未关闭用户窗口。

最终复验经正常应用中心StoreController打开一个内置文件窗口，以实际侧栏hover/就绪和按钮坐标投递Android触摸，翻译面板从隐藏变为已附着；工具active从false变为true。只增宽一次、Escape关闭一次，再关闭源窗；关闭后active=false。`dumpsys window windows`读取系统已提交的SpaceWindowAttributes，density=2时得到：

| 状态 | 翻译实际尺寸px | 翻译旋转 | 侧栏系统offset px与旋转 |
|---|---|---|---|
| 点击翻译工具打开 | 800×1120 | angle=20、rotAxis=(0,−1,0)、rotPivot=(0,0.5) | (767,0,279)，同为20°/左边缘 |
| 拖柄增宽后 | 916×1252 | 仍为20°/左边缘 | (876,0,319)，仍为20°/左边缘 |
| Escape关闭后 | 已退役 | 无 | (−24,0,0)，0° |

源窗保持1200×1120；翻译状态从400dp宽变为458×626dp，侧栏箭头真实48×80px窗口跟随。初版实际View画面已检查白底/卡片、品牌图标及拖柄，临时图片与设备抓图缓存已删除；最终侧栏PixelCopy未取得有效图片，不补记图标像素或最终光学验证。系统属性和Android注入不能替代Shared Space最终光学合成：8dp是否彻底消除头显遮挡、20°舒适度、真实射线命中/拖动、连续放大/缩小/停指仍待用户确认。不从一次增宽推导原连续缩放故障已解决，完整翻译网络、总开关动态交互和其它Host窗口仍未重验。

## 翻译面板样式与缩放修订

2026-10-31，沿用Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9及1.0.56 Debug。按用户Pot参考图重做白底/浅灰圆角输入与结果卡片，删除面板键盘入口和翻译按钮；输入Enter提交、Ctrl+Enter换行，服务标题仅品牌图标与名称，可收为单行，输入和输出左下角均为朗读/复制图标。首页及全部管理页撤除翻译挂载和快捷键，仅内容窗口支持；设置保留普通Key标签、标准TextField与校验按钮，成功验证后显示首四位/八星号/末四位，不提供长说明、常驻未配置提示或移除按钮。

已取得的设备证据：一个自有内置文件窗口内，实际EditText的Enter取得DeepSeek和Bing译文；Ctrl+Enter令长度11→12、实际行数1→2且不发翻译请求。Google仍为当前网络NETWORK。Bing网页语音返回MP3并进入MediaPlayer真实playing状态，再次停止后active/playing均false，未证明头显听感。Alt+3真实框选识出16个中英字符，含图片、ocrOnly=true、expanded和results均为空；真实点击Bing栏仅该服务展开/返回，DS与Google没有结果，点击收起正常。服务卡片及输入/朗读/复制图标实图已检查。

Key专项两项Android测试真实执行、非跳过：原有加密文件逐字节保留，既有Key脱敏回填与离开/重入一致；固定无效测试Key被拒绝且不替换原Key。首页Alt+2不再打开附属编辑器的专项通过。上述结果来自终版输入回调改动之前的Debug，相关业务代码保持；不能据此声称终版全部设备验证通过。

缩放诊断发现Compose拖拽在首次窗口重排后不再消费后续MOVE。DirectDecor原生端点原型曾取得800×1120→820×1160→860×1200→900×1240→860×1200的连续实际尺寸，停住三次MOVE保持900×1240、父窗尺寸不变；但它的退出用例触发SDK getParentDepthMeasureSpec的AttachInfo异常。AndroidView原型仍有重排中断/尺寸反馈，均未作为交付验证通过。终版改为公开AndroidX DialogWindowProvider的所属Window.Callback，只接管本面板右下角开始的完整触摸流；没有新增DecorView子View，退役/根脱离时精确恢复仍属于自己的委托。锚点为CenterLeft/(1,0.5,0)，固定父窗中心坐标按两倍垂直位移改变高度，合并目标并等待实际尺寸硬件frame-commit。

此前样式修订因用户指出反复呼出/关闭干扰使用而停止动态用例，307项JVM及Debug构建通过；当前Window.Callback实现已随上节折角修订部署，并取得一次实际增宽证据，连续放大/缩小/停指、居中光学效果、面板/父窗关闭及完整设置操作仍未闭合。不能把局部增宽写成连续缩放已修复。测试APK与旧临时图片、冻结安装副本已清理，未触碰用户参考图；旧安装期间一次流式传输超时后，非流式覆盖成功，应用数据和原Key保留。Android Release不在本轮范围，既有G0～G6及其它应用审核状态不变。

---

[前篇：翻译面板与独立窗口（2）](translation-2.md) · [后篇：翻译控件、工具与快捷键（2）](buttons-2.md)
