# Chromium 视频卡顿与独立复现

[浏览器与网页视频](README.md)

## Chromium小红书视频卡顿待定位

2026-10-12 r12（153.0.8010.36-4）全量编译、导出及标准包签名完成，完整商城供给和正常入口已验证。独立候选已在Debug真机复用原登录资料复测；恢复时现存会话为一个小红书标签页，不清数据、不修改设备权限。P6.3-010-I08保持待定位，短时指标与正常入口通过不替代头显体验、长稳及所有网页验收。

真实小红书视频此前已确认MediaCodecVideoDecoder及平台解码属性，Android端有QTI硬件解码配置；硬解并非仅用于B站。此前720×1271视频在10.5秒墙钟内仅推进约2.86秒，存在缓冲，不能将其约8.9次非丢弃帧/秒当作解码吞吐上限。当前卡顿现场无video元素，说明整页卡顿还涉及媒体解码之外的路径。

r9非官方优化构建虽然is_debug=false，固定版本build/config/dcheck_always_on.gni仍默认启用DCHECK_ALWAYS_ON及EXPENSIVE_DCHECKS。细分计时的真实页面12秒样本中，图层划分约0.83秒，图层内容更新约4.40秒；ContentLayerClientImpl在每次更新中无条件构建绘制块及display-item调试JSON。临时图层合并参数和动画提示未证明产品收益，不进入正式配置。

固定本地页面的对照具有相同612个DOM节点、506个绘制块、6个输出图层、相同窗口和DPR；原诊断基线与去除逐帧调试JSON开销的候选分别采样12秒。图层内容更新总耗时6.256/0.493秒，渲染进程CPU约0.993/0.547核，页面生命周期更新P95约13.96/5.59毫秒。该对照证明无用快照序列化带来显著开销，不代表真实网页或头显显示已经稳定60fps。

r11最终有效实现为0006-verbose-paint-chunk-debug-data.patch：保留原即时调试快照，只在本模块VLOG级别达到3时收集，未收集时省略paintChunkContents字段；绘制失效、显示列表、几何和重叠判定及断言保留，不保存旧绘制缓存引用，不识别站点，不关闭页面动画。已固定源码与补丁摘要、正反适用检查，并接入新增配方版本的源码检查器和编译/导入入口。完整r11编译、导出及标准包签名完成；原四层硬解/呈现补丁保持，0005媒体诊断和临时SpatialPAC计时均未进入该产物。

用户当前小红书首页的r11样本具有1192个DOM节点、69张图片及一个动画，无视频元素。12秒内TaskDuration约10.71秒、ScriptDuration约1.08秒、样式与布局阶段约4.12秒；生命周期更新P95约14.35毫秒，BeginMainFrame P95约18.18毫秒，脚本长任务最大约339毫秒。实际切换视频分类的EventTiming记录响应约592毫秒，click排队约77.7毫秒、处理约414.9毫秒；该指标截至浏览器呈现边界，不含PICO最终合成。网页类别切换会改变资源及DOM，不用于与旧页面做严格帧率比较。详细源级采样仍不足以确定剩余开销的主要函数；普通UID下simpleperf因perf_harden拒绝，未修改设备属性或申请root。

r12采用上游面向用户的构建配置显式设置dcheck_always_on=false、enable_expensive_dchecks=false，保留CHECK、编译器加固、Host身份/长度/格式校验及既有沙箱支持边界。对应153.0.8010.36-4配方、args-r12.gn、compile-r12及导入脚本已锁定；独立Consumer全量构建约9351秒，归档SHA-256为0b4f6dc2e19ed61ea95c717e2fe858397c2e37a5030157af1440c460a058ad0e，ELF为f0dcb2efa6d8b6368fedf6fa121d9cd63687753ace2099bef428336852e2589a。APK仍为Debug；Android Release、设备系统控制、root及头显最终合成不在本轮范围。

同机r11/r12真实小红书推荐页12秒采样分别为1194/1188个DOM节点、67张图片，无视频；TaskDuration为9.774/2.631秒，生命周期更新P95为13.16/2.22毫秒。同一推荐→视频分类的原生Debug点击EventTiming为576/200毫秒，click排队60.8/7.5毫秒、处理369.5/129.1毫秒。网页资源存在少量动态差异，不能作为固定负载严格benchmark；指标直接表明本次现场主线程与点击响应改善，不证明所有页面或最终显示帧率。数值证据位于忽略目录tmp/chromium-server/xhs-20261012-145930、xhs-20261012-150318，未保存原始trace或页面正文。

r12候选真实小红书视频为1280×720 H.264 High SDR，Media属性为MediaCodecVideoDecoder、kIsPlatformVideoDecoder=true。18.752秒内媒体时间推进18.752秒，总计558帧、丢21帧、非丢弃28.64帧/秒，readyState=4且无错误；源约30fps，该样本不能用作60fps证据，也未与r11同视频做解码吞吐对照。实际Surface已查看，诊断截图及含私有地址的元数据及时删除。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前普通UID及可用硬件接口 | 未修改CPU调度、perf属性或系统权限 |
| PRoot | 待查：仅在有具体调用差异后评估 | 暂无本轮特定调用错误的因果证据 |
| Linux公共环境 | 不改：保留原包依赖及资源基线 | 页面可以加载，故障主要在浏览器运行阶段 |
| 共享平台 | 待查：浏览器修复后核对实际呈现延迟 | 浏览器EventTiming不覆盖最终空间合成 |
| 应用自身 | 修复：减少绘制诊断开销并重编优化配置 | 快照与优化构建现场指标改善，正常入口待验 |

补丁正反摘要检查、真实源码准备检查器集成、两版客户端资源生成及6项源码打包测试通过，相关目录/包管理单元测试通过；供给配方测试29项中一项既有断言失败，来源为原chromium-codec-r9精简清单缺少终端展示入口，未因本轮新增清单引入。TODO校验146项通过；本轮改动未提交，既有暂存改动保留。

数值证据仅保存在项目忽略的tmp/chromium-server/有界汇总，不入库原始trace、网页正文、输入或私有URL查询。临时样式/动画改动已恢复，旧测试标签页已清理；本轮恢复的是设备现存一个用户小红书标签页，登录资料保留，并按用户要求为该profile启用恢复上次会话。候选诊断已优雅关闭保存会话，连接与forward清理；正常商城入口已交付，临时本地调试端口不进入默认配置。

最终Debug客户端1.0.20使用项目原Debug密钥同签覆盖，未卸载或清数据；签名密钥不匹配的首次安装被拒绝后，核对项目内ANDROID_USER_HOME并重新构建，同签安装成功。供给chromium-spatial-r12-20261012-r1包含368包、12完整合集；Chromium合集653646994字节，SHA-256为ec2b8c9777ddffcd921764bd9fbad733c43df803963d5d984b07d32c1df21452。商城app_center_update签名事务Completed，实际pacman版本153.0.8010.36-4；正常app_center_open后实际/usr/lib/chromium/chrome摘要匹配r12，SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，原profile及会话恢复，未带remote-debugging、vmodule或图层合并参数。启动回执Command:TimedOut但进程、Surface与功能已实际成功，不能单凭回执判启动失败。

最终正常入口1971×1378实际Surface有正确视频内容；本轮Host v2配置c2.qti.avc.decoder.low_latency、hardware=true、1280×720、cpu_yuv_copy，关闭该视频时frames=1877。原生Debug点击关闭视频、推荐→视频分类并检查实际页面改变通过；截图已查看后删除。正常运行不启用诊断连接，旧r11/r12独立运行目录和过期DevToolsActivePort已精确删除，保留商城用户窗口。新版本validation保持unverified，I08待用户头显复验；软件Viz/L0、内部沙箱、长稳、稳定60fps及Android Release边界未改变。本轮未提交或push。

2026-10-12用户复验r12仍有明显网页动画与点击延迟，视频不是当前主要故障。现存小红书无视频、三个CSS动画；12秒TaskDuration约2.633秒、生命周期P95约2.66毫秒，但10秒有5个181～224毫秒长任务，动画回调最长间隔200毫秒。LoAF归因到公开脚本c4a1036f72a59a66faa6f3db3ef2377c.js的同一回调（offset20613），脚本耗时177～246毫秒，forcedStyleAndLayoutDuration=0；此证据不等于已定位浏览器底层缺陷，也不以屏蔽站点脚本为修复。普通刷新及临时HTTP缓存绕过都仍有该类长任务，绕过样本153～182毫秒；未删除Cookie、站点存储或磁盘缓存，缓存开关已恢复。

分类点击的浏览器trace显示DirectRenderer::DrawFrame单帧最长503.5毫秒；另一分类切换的DoDrawQuad聚合显示普通瓦片1714次共343.89毫秒（最长2.40毫秒），RenderPass图层43次共1800.30毫秒（最长61.47毫秒）。两次网页资源不同，不混作同一严格基准；均说明静态主线程均值不能代表过渡动画和点击送画成本。下一项为有界软件RenderPass候选：保留滤镜、遮罩、混合、裁剪和原始颜色，细分计时并只对无滤镜/遮罩图层比较直接图片绘制与原shader路径；成功证据为同窗口原操作延迟降低且实际像素正确，失败则回退，不新增站点特判或关闭动画。官方libyuv接口已核对，固定Chromium/Skia源码依据153.0.8010.36源锁及服务器匹配摘要；网页原始正文和trace不保存。候选未验证，不替换商城或标已解决。

背景滤镜细分候选（默认仍执行原算法）在同页分类切换确认所有慢RenderPass均有背景模糊：56次amount=85，另4次约14.86；BackdropFilter总耗时1998.66毫秒，Capture仅42.16毫秒，DrawFrame最长561.77毫秒。因此无滤镜直接绘制及零模糊跳过均不覆盖原故障，未发布。用户进一步确认滚动、悬停、按钮及详情动画都卡顿，按同一I08继续处理。

固定Skia版本4f574af2444846ceca4d277a8095c5d4229d175f的Raster8888BlurAlgorithm支持FilterResult::rescale，原maxSigma=135；本轮有界ARM64候选比较中间阈值，保留实际blur参数、裁剪、采样、透明及原窗口/DPR。固定自有8区域页面的原阈值/32阈值DrawFrame P95约722.80/500.47毫秒，仍明显慢；静态1971×1378内容区域像素通道MAE约0.0503，P99=1，最大差异2/255。该候选未达到流畅停止线，继续比较较小中间阈值，不作为完整修复或头显验收。实际页面Script长任务另行保留，未屏蔽站点脚本或修改缓存/登录数据。

中间阈值方案未达到停止线：环境变量8及编译期ARM64常量8的固定页面DrawFrame P95约469.72/463.67毫秒，BackdropFilter P95约74.18/60.84毫秒，仍有明显慢帧；各次进程、后台网页及调度状态不同，不能把此前32样本的差值作为已证明的稳定因果收益。原r12绘制路径和固定Skia源码已恢复，临时优化不进入商城。当前页面DPR=2而实际窗口与CSS宽度比约1.25，共享wl_output为整数2且尚无分数缩放协议；下一项仅以诊断缩放参数回答额外绘制密度是否改变瓶颈，窗口几何、字号和实际像素必须一起核对，不以降清晰度或改变网站内容冒充修复。

共享分数缩放复验：强制Chromium DPR=1.25的独立试验产生内容缩小及黑边，性能数字无效，参数已撤回。当前Debug共享合成器接入标准wp_fractional_scale_v1并沿用wp_viewporter，旧客户端整数wl_output保持兼容；r12未改启动参数，实际可见小红书页面DPR=1.25、逻辑视口1578×959，PixelCopy 1971×1378铺满且未见黑边。分类点击有界采样DirectRenderer::DrawFrame P95=182.06毫秒、最大187.94毫秒；此前整数密度采样约500毫秒，各次内容和调度不同，不能视为稳定同条件倍率收益，当前慢帧仍明显超出流畅预算。Debug编译及64项window-host、9项compositor-host单元检查通过；详情、旧客户端及resize/recreate输入回归尚未完成，I08保持待定位，不宣称动画卡顿已解决。复测后Surface失效，详情采样未取得有效画面，不将该轮计入性能证据；登录和用户标签页保留，Release不在本轮范围。

最终应用中心正常入口已重新出图，1971×1378内容铺满；最后快照为用户新标签页状态，未继续注入操作或改动用户输入。独立诊断参数和临时Guest绘制候选目录已移除，正常窗口不启用远程调试。剩余详情/旧客户端/重建回归及网页脚本阻塞、CPU背景模糊优化仍未完成。

### Chromium 本地动画复现素材

用户已接受动画体验并取消继续优化，自有动画素材、对应标签页和采样器已清理；未确认其完全等价于真实站点卡顿，不继续提出布局或绘制补丁。期间发现的共享窗口缩放和Android后台CPU退出问题按平台职责保留，不作为Chromium附加代码。

系统退出证据：ApplicationExitInfo记录两次宿主退出reason=9 EXCESSIVE RESOURCE USAGE、subreason=7 EXCESSIVE CPU USAGE、importance=400，描述为子进程CPU过高，检查区间约300秒；不能再把所有窗口消失归因于Surface隐藏。共享runtime-supervisor已增加specialUse前台服务候选，在真实PRoot启动前申请，仅在确认进程不存在/退出后释放，FAILED或未知退出保留；启动被拒绝时明确失败，不吞错误或修改系统CPU策略。依据Android [服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types#special-use)和[启动规则](https://developer.android.com/develop/background-work/services/fgs/launch)，Debug编译通过，runtime-supervisor的76项单元测试无失败；同签名安装保留数据，真机服务记录isForeground=true、specialUse类型及TOP状态启动许可。跨检查区间负载存活与停止恢复仍待验证；当前用户窗口存在，未为恢复诊断连接而停止会话。诊断配置DevTools连接失效，后续本地复测尚未产生有效新样本。PICO官方索引全球英文入口可读，语料声明OS6.1；具体生命周期页面联网失败，本次不新增PICO API或推断其Android进程优先级。

### Chromium 公共图形适配只读复核

2026-10-12按用户要求暂停新增浏览器优化代码，通过Debug1.0.20正常应用中心入口实际启动。受管chromium-flags.conf为Wayland、ANGLE/GLES和禁用Vulkan，未包含disable-gpu；本次启动日志出现多次eglInitialize OpenGLES failed / EGL_NOT_INITIALIZED，说明配置选择不等于GPU初始化成功。libgbm.so.1及其目标文件实际存在，stack trace的缺失路径提示不能直接作为库未安装根因。现有固定版本Ozone/GBM能力边界继续有效；GPU初始化失败的具体EGL调用与驱动分派还需独立定位，不新增Chromium渲染补丁。

本次启动窗口的72条Host frame_presented均为L0，Host呈现调用耗时P95 7.484 ms、最大57.874 ms；这是包含初始化的短片段，不是小红书动画区间，不能推导持续FPS或排除Host尾延迟。随后Chromium与VS Code的Wayland连接在同一毫秒附近关闭，Host记录Guest发起关闭，宿主仍存活；没有证据确认断开起因，不能当作后台CPU终止或用户主动关闭。窗口消失后的RUNNING状态和残留进程不能作为应用正常可用证据。本轮不清数据、不重启用户会话、不新增产品代码，下一步先获得有效窗口并核对EGL初始化、共享连接与帧回执，再进行本地动画时序对照；Release不在范围。

本轮继续只读复核：新正常入口进程的实际argv为Wayland、ANGLE/GLES、禁用Vulkan；实际environ含受管EGL vendor JSON、Zink override与Turnip ICD，无LIBGL_ALWAYS_SOFTWARE或LD_LIBRARY_PATH。独立无窗口Python ctypes探针在同一Guest启动环境使用系统libEGL.so.1：默认display与显式EGL_PLATFORM_SURFACELESS_MESA均eglInitialize成功（EGL1.5，EGL_SUCCESS），选择GLES2配置、创建上下文并surfaceless make-current均成功，glGetString实际renderer为zink Vulkan1.4 Adreno840 MESA_TURNIP。因此不能把ANGLE失败概括为Mesa/设备GPU不可用；尚未执行draw/readback或Chromium窗口GPU呈现，不能据此通过GPU Gate。探针脚本和设备临时上传均已精确清理，不新增产品补丁。

固定153源码读取进一步定位ANGLE错误在FunctionsEGL::initialize获取底层display及初始化/设备回退全部失败后返回；DisplayEGL使用libEGL.so.1和native-platform属性，而Chromium GetPlatformANGLEDisplay保留传递EGL平台的TODO。该差异是下一步对照对象，尚未取得浏览器真实native-platform值或GPU进程动态库映射，不能宣布唯一根因。尝试直接加载安装目录libEGL.so的诊断因其不导出所需EGL函数停止，没有对其库文件做替换或将诊断失败当作产品损坏。

系统ApplicationExitInfo补充：旧宿主pid13763后来退出为USER REQUESTED / STOP APP（importance125），当前宿主pid31757。该记录与更早连接断开的时间不同，不证明Wayland断开起因；也不能将此退出误归为CPU限制。新的正常Chromium窗口Surface有效但采样时visibility0，未将其计入动画性能成绩。

独立本地信息流诊断窗口的CDP SystemInfo确认glImplementationParts=(gl=disabled,angle=none)、gpu_compositing/rasterization=disabled_software；这是窗口图形能力状态，不代替Host Codec后端的视频解码证据。临时LD_AUDIT仅捕获动态库和符号绑定，确认初始化进程实际加载受管libEGL_mesa.so、libgallium-26.2.2.so、libvulkan_freedreno.so，未捕获真实EGL调用参数；不能据此认定平台参数错传。去掉审计后仅在独立诊断profile设置EGL_PLATFORM=surfaceless，仍重复Failed to get system egl display / EGL_NOT_INITIALIZED并回退软件合成，因此这一环境变量不是有效修复。用户随后接受当前动画体验并停止该专项，不再继续ANGLE探针或新增浏览器优化；上述初始化差异保留为未定位边界。诊断窗口已关闭，独立profile、设备审计库和本次ADB forward均清理；原用户窗口仍存在、Surface有效且Visible，登录资料未清理。无产品代码或默认配置修改，未宣称卡顿解决；Release不在范围。

### Chromium 最小硬解修订

用户接受当前网页动画体验并要求停止继续优化，保留最小视频硬解支持。新配方153.0.8010.36-5只应用0001 Host VideoDecoder及0002日志头文件编译修复；移除软件纹理重采样、绘制trace及绘制快照门控补丁，保持消费者优化GN参数与同一用户profile。服务器对已知媒体、软件Renderer、Skia blur及Blink诊断改动涉及文件先备份，再从固定官方源码归档恢复，仅重新应用两项补丁；不以混杂的诊断输出打包。共享全屏、分数缩放和runtime生命周期正确性不属于浏览器附加优化，保持当前有效实现。

主机9项实际Unix传输/帧池检查通过，配方输入及Python语法检查通过；服务器源码恢复、固定摘要检查及88项增量编译完成，编译516秒，导出r13。候选真机使用独立profile和相同4K60固定素材，Surface1141×1273、真实前台visibility2，无trace或固定可见性；21秒小窗/全屏硬解帧回调55.96/54.77次每秒、非丢弃统计58.50/57.17次每秒，丢31/59帧，媒体时间正常推进。软件FFmpeg对照小窗48.66次回调/秒、非丢弃53.97次/秒、丢120帧；单样本不证明稳定60fps、头显光学帧率或相对r12严格性能回归。Media域确认硬解MediaCodecVideoDecoder/platform=true、软件FFmpegVideoDecoder/platform=false；Host真实c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、v2/cpu_yuv_copy，关闭时累计3715帧。实际窗口像素内容/比例正常，seek100秒、暂停/恢复和全屏进入/退出通过；诊断窗口、profile和forward已清理，原用户窗口保留。签名标准包153.0.8010.36-5已生成，商城最终入口安装复验和清理结果见下文；首次启动异常仍保留回退来源，不清账号资料或其他应用工作区。Release不在本轮范围。

Debug1.0.21已同签覆盖安装，数据/rootfs/home未清理；客户端与签名testing来源匹配，商城更新事务Completed，正常入口chrome ELF摘要匹配r13。实际argv保持Wayland/ANGLE及既有chromium-host-codec-r2用户profile，未开启remote-debugging或重采样。正常窗口1971×1378的首次自动播放连接在1243帧后transport_error，原因未确定；重新播放后真实QTI连接累计8925帧，期间实际内容和全屏进入/退出正常，暂停后连接仍续期，关闭自有标签页时peer_closed释放。连接存活时长包括暂停/隐藏，不换算持续FPS；未连续前台的样本不作为性能成绩。窗口回执已关闭不等于会话完整落盘，重开仍出现恢复提示；原标签页随后可见，取消的两个自有测试标签页已精确关闭，未清账号profile或关闭用户网页。

源码当前只保留0001、0002，旧绘制补丁/生成器、旧源码配方、动画素材与诊断采样器已删除；本机清理约25.19GB重复产物，设备自有r13测试执行树/页面已删除，服务器旧诊断补丁和导出副本已清理。已签旧发布路由保持，另留一份r12 Debug APK/标准包作为首次启动异常的回退来源，不把其余旧代码重新纳入默认。当前最小源码和构建方法完整，真实出帧与功能复验范围明确；首次启动异常、完整应用审核/长稳及头显最终体验未闭合，Release不在本轮范围。

管理员随后确认当前r13浏览器基本体验可接受，接受相对Swan系统浏览器的响应损耗，明确不继续投入响应优化；独立Chromium清单标记verified，联合客户端验证记录保持同一支持范围。首次自动播放异常作为已知待定位记录保留，不因管理员体验确认改写为已定位；完整能力、长稳、头显最终合成及Android Release仍按独立Gate维护。

---

[前篇：Chromium 放大、帧率与交付](frames.md)
