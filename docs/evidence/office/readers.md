# Typora、PDF 与 Zotero 窗口（1）

[办公、文献与桌面工具](README.md)

## Typora ARM64安装与试用核验

2026-10-17，PICO Swan B3110、Android 16/API36、PICO OS6.2.0，使用Debug客户端1.0.43及typora-20261017-r1本地testing供给。用户明确接受试用后付费；官方来源、许可及完整合集见[供给核对](../../../AppCenterServer/docs/validation/typora-validation.md)，本轮不购买、激活或重置试用，不安排Android Release，G0～G6原状态保持。

### 来源、部署与主机检查

官方ARM64 Deb为typora1.14.9-1，包SHA-256与官方仓库索引一致；415个原厂普通文件及软链接在重封装后逐项保持。服务器运行169项检查，7项跳过，其余通过；app-catalog82项、app102项及模块边界通过。功能检查所用Debug APK SHA-256为ee9b8514a22b76dc794b81e945bd2b58b367b7c9b7cf894e56ed1ac687df06b2；补齐图标出处后同版Debug APK SHA-256为f7bc1cc885340f884fe01fefba2d258e7a571a6a20911d156ec278cd85ff5019。两次均同签名覆盖安装，未卸载或清数据，原rootfs/overlay保持READY；最终版Typora注册表与前次功能配置字节一致，实际商店刷新及512×512图标解码通过，未重复图形启动。

统一供给包含377个签名包、20个完整合集和22个下载入口；共享入口包为1.0.43-1。目录及独立HTTPS文件服务均就绪；文件进程启动时校验保留批次，等待结束后再安装，未跳过验签或完整性检查。应用中心实际下载、签名事务Completed、版本/来源/图标检查通过；已安装主ELF SHA-256为69bea39dea90541a262433311dc449b255303347f0f734dd77dc4bab4ae04fd8，与官方一致。

### 正常入口与功能范围

只启动一次Typora实例，正常应用中心入口的Command:TimedOut表示启动命令仍存活，初次快照早于内容就绪。同一进程随后出现1000×875编辑器，中文菜单、文本及底栏可见；未重复启动或修改程序。保存对话框和许可窗口按顺序操作，最多同时两个窗口。

在自有空白文档中输入受控ASCII文本，通过原生保存对话框保存到Guest临时目录；实际4字节文件与输入一致，SHA-256为9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08。编辑器像素SHA-256为28a5e8d4c9c68fb9f12b285e77e7ccf104933001fc516d4791d83f9d9e355e1f；保存对话框实际1539×1186，文件名修改及保存按钮有效。此范围不包含中文IME、复杂Markdown、导出、文件重开及长稳审核。

底栏实际显示“未激活”，点击后出现640×473官方许可窗口，明确显示“激活Typora”“购买”“以后再说”“输入序列号”；许可窗口像素SHA-256为06349ff805606a7a1d2a8f7f81aacdb75eb0a30ea162ed191e3f61ea78fefb42。未输入凭据或许可证，点击“以后再说”返回。该版本可在未激活状态编辑保存，但不满足完全不显示激活提示的要求，不能推导永久免费或无限试用。

### 图形限制与审核

本次保持原生Wayland及既有ANGLE参数，仅按用户既有授权关闭应用内部沙箱，未追加关闭GPU或强制软件渲染参数。实际ANGLE初始化报告无法取得系统EGL显示，GPU进程退出；本窗口frame_presented为L0软件呈现。图形加速原因仍待定位，不能把L0当成L1、GPU Gate或兼容修复通过；未修改公共GPU、PRoot或窗口路径。

应用已安装并加入本地测试商店，validation保持unverified；管理员对该版本及配置的可用性确认、GPU路径、头显最终合成与完整功能审核仍开放。测试编辑器、保存和许可窗口均正常关闭，最终快照无Linux Surface；自有临时文档、输入脚本及重复解包已精确清理，应用配置与试用状态保留。

```bash
python3 scripts/appcenter_device_gate.py --mode install --selection AppCenterServer/apps/client-versions/1.0.43.json --app typora
python3 scripts/appcenter_device_gate.py --mode open --selection AppCenterServer/apps/client-versions/1.0.43.json --app typora
```

## PDF阅读器与Zotero接入

2026-10-28，PICO Swan、PICO OS6.2.0、Android16/API36，Debug客户端清单1.0.51与本地HTTPS供给pdf-readers-20261028-r1。四款经应用中心真实下载、签名安装和精确版本/512×512图标审计；固定来源、许可、完整依赖与服务核验见[供给记录](../../../AppCenterServer/docs/validation/pdf-readers-validation.md)。审核均保持unverified，管理员尚未确认，不勾选逐款应用TODO。

| 应用与包版本 | 本轮实际通过 | 剩余范围 |
|---|---|---|
| Evince 1:48.4-1 | 正常入口及文件选择、嵌入与无嵌入中文、搜索定位第二页、翻页、缩放、文本批注另存与正常关闭 | 双文档关闭旧窗后的输入现象待定位，管理员确认开放 |
| Okular 26.08.1-1 | 正常入口及Qt文件对话框、中英文三页PDF、搜索跳页、缩放、读取Evince保存的批注与正常关闭 | 自身新增批注保存及管理员确认未验 |
| Papers 50.3-1 | 正常入口出窗，标准文件参数入口显示中英文三页PDF、缩略图、文本搜索及缩放，阅读窗口正常关闭 | 文件选择器路径输入/关闭待定位，自身批注保存及管理员确认未验 |
| Zotero 10.0.6-1 | 正常入口资料库、实际文件对话框导入PDF、内置阅读器中英文、搜索跳页、翻页、缩放、创建批注及附件/批注数据库落盘 | 备注完整文字保存因换包中断；账号、同步、采集、引用及管理员确认未验 |

测试预算按应用串行，基本操作各一轮；Evince字体样本对照和Papers文件入口对照短时各有两个自有窗口，随后精确清理，没有完整GPU/窗口矩阵或压力循环。已有其它终端窗口未操作。操作使用正常应用中心打开、标准desktop文件参数入口，以及当前Debug已有的定向键鼠、PixelCopy、正常关闭/精确强退探针。不会把出窗、签名安装或渲染器名称推导成GPU、性能或头显体验通过，G0～G6状态不变，Android Release不在本轮范围。

Debug总构建、模块边界及21.0秒基础smoke通过，同签覆盖部署未卸载或清数据；本轮部署APK SHA-256为8aff55422c16d27ad7b071450c6398e4597ef1e65ecaa97a39fd97014f1e12df，设备摘要一致，home/rootfs目录身份及当时原始测试PDF摘要保持。Evince与Okular结果绑定该包。Papers测试期间宿主重建且设备APK变为107d3bbe6030c3f325531b24bd62acb681917e8c01cb0f70fcfb4ddb1879ac90，应用目录、供给配置和PRoot载荷与当前构建对应字节一致；其后Papers文件入口与Zotero阅读绑定该后续包。Zotero备注输入期间宿主再次重建，设备APK为c7348cb916440faa3f225f838ff03c33f4275ed0726afbb32a6ad2bdd604d9d5，未覆盖后续部署或把被中断步骤记为通过；最新包不自动继承前两包完整动态成绩。

阅读素材位于[test-cases/pdf](../../../test-cases/pdf/README.md)，包含嵌入Noto CJK子集的三页Cairo PDF及无嵌入STSong-Light/UniGB-UCS2-H样本，搜索标记为READER-AUDIT-1～3。初次手工样本的Type0 DescendantFonts和CID FontDescriptor误指向其它对象，独立渲染亦错误；修正为实际对象12和11后，原无嵌入样本在Evince正常显示中文，未修改产品字体、沙箱或渲染器。错误临时副本已删除，正确正式样本按测试集入口上传。

Evince单窗创建PDF-AUDIT文本批注，通过真实另存对话框保存，落盘3092字节、SHA-256为5ea03736649c85d998d62f8e00729f266d8c088bece80489345425880365c90c；Annots、Text类型与UTF-16标记均存在，Okular可读取该批注。双文档对照关闭旧窗后，剩余进程/Surface仍有效而画面未响应输入，同时出现GTK未realize事件警告；根因未定，后续新建单窗全部操作通过不覆盖该现象，保留P6.3-012-I02。

Papers文件选择器中定向路径输入只保留部分字符，取消及正常关闭未及时移除该对话窗口；在后续包上仍有此现象，不能单归因于第一次换包。标准`gio launch /usr/share/applications/org.gnome.Papers.desktop <PDF>`可实际阅读同一文档；对话窗口最终通过既有精确强退入口清理，阅读窗口正常关闭。日志有无会话D-Bus警告，但没有足够证据建立根因；没有新增关闭保护或替代渲染配置。一次临时可见性固定请求因宿主重建返回target_unavailable，已明确撤销，不作为因果结论，保留P6.3-040-I01。

Zotero保留官方ARM64程序和原始启动脚本，没有新增沙箱关闭选项；实际导入公开自建PDF并在第三页创建文本便笺。换包后通过同一Guest的只读SQLite查询确认精确测试附件1条、对应批注1条，完整PDF-AUDIT备注标记未保存，故只确认批注对象落盘。未复制资料库或记录文件正文，未登录账号及安装浏览器扩展；保留明确命名的自建PDF示例条目供后续体验，不清除整个profile。只读核验脚本/结果、设备端抓图及临时可见性配置均精确清理，脱敏结果与公开素材画面留在项目忽略目录。

收尾在后续安装包重新读取四款实际pacman版本，并从产品目录审计结果确认全部为OFFICE/DOWNLOAD、installed=true、OPEN，四份APK图标均为512×512且非占位。完整audit命令的全供给已安装断言未过，原因是设备没有安装所有既有应用，不作为本轮四款失败；四款定向断言单独通过。当前只剩其它工作创建的终端窗口，自有阅读器窗口均已结束；本地目录和文件服务ready。

## Zotero PDF滚动性能诊断

2026-10-30，用户报告Zotero内置PDF阅读器经手柄或侧边拖动滚动明显卡顿；当时包数据库记录10.0.6-1，但没有同步核对运行资源，后续发现内置更新可令程序版本与包记录分离，因此该性能采样不绑定为官方10.0.6的版本结论。本轮为PICO Swan、PICO OS6.2.0、Android16/API36、工程BOM6.1.9及6.1语料线；两轮有效采样的Debug APK SHA-256均为c286d20a4763b932fa9be58976ad3bde323abccb3ac35114f64900cb31b15248。复用同一进程、同一PDF和单PRoot/Smithay，不重启应用、不换装APK、不清数据、不改profile、保护配置或默认渲染器，Android Release不在范围。

问题与停止线：区分应用产帧CPU、PRoot停点、宿主处理及PICO合成等待；完整矩阵0次、自建应用窗口0个。第一次采样没有恢复目标前台，虽接收输入但没有实际PDF出帧，只作为无效复现记录，不用于卡顿归因。通过现有正常restore入口恢复同一窗口后，手柄等价拖动已实际产生持续新帧，随后只做原尺寸与缩小尺寸各一次30秒对照；首轮工具配置缺少write_into_file时尚未发送手势，补齐后执行，没有将工具失败当作应用故障。两个有效用例各10段固定拖动，经既有Debug drag_scroll_gesture从Activity输入路径发送，每段8步、间隔60ms；面积对照的位移随窗口尺寸调整，不改产品输入倍率。

| 同轨迹统计 | 原窗口2059×1350 | 实际缩小1159×730 |
|---|---:|---:|
| 轨迹时长 | 29.977秒 | 29.977秒 |
| 轨迹内frame_presented数 | 333 | 876 |
| 连续相邻帧区间样本数 | 330 | 873 |
| 出帧间隔中位/P95 | 80/87ms | 25/37ms |
| 区间内Renderer CPU运行中位/P95 | 76.286/80.895ms | 22.521/27.805ms |
| 区间内SwComposite CPU运行中位 | 10.930ms | 2.723ms |
| 区间内Renderer等待CPU中位/P95 | 3.138/5.655ms | 0.979/2.247ms |
| 区间内Renderer ptrace停止中位/P95 | 0.052/0.165ms | 0.091/0.719ms |
| 宿主收到帧后的处理中位/P95 | 6.857/10.109ms | 2.883/3.876ms |
| 实际Buffer路径 | 全部L0 | 全部L0 |

相邻帧区间按实际frame_presented的毫秒墙钟，经同轨迹REALTIME/BOOTTIME快照映射至纳秒时轴，与thread_state取交集；只统计0～200ms的连续区间，排除两个手势间的静止长间隔，不把整个30秒帧数直接换算为连续滚动帧率。线程及阶段可流水并行，上表各项不能相加为一帧总延迟。原尺寸内容更新的典型间隔约等于12.5次/秒，缩小后约40次/秒；这不是头显显示刷新率或到光子的延迟。像素量降至30.44%，Renderer实际CPU运行降至29.52%，出帧间隔降至31.25%；软件合成与宿主成本同时下降。请求1029×675时客户端约束实际落在1159×730，按真实尺寸比较，结束已核实恢复2059×1350。

原尺寸轨迹中，Zotero Renderer线程2380/utid893实际运行21.1045秒、Runnable合计1.0293秒、ptrace停止25.08ms；PRoot主线程运行1.1406秒，Zotero主线程实际运行2.7213秒，Android主线程仅57.12ms。Renderer单次Runnable最大1.910ms，区间耗时主要是实际运行，未见长时间等CPU或ptrace停止主导；这不等于无PRoot净成本为零。缩小后PRoot CPU总量升至1.5202秒而内容间隔显著下降，也不支持把原问题主要归于停点数量。Host、PRoot和Guest当时均在top-app、允许CPU0～5；未改变亲和性或调度组，CPU0～5缺少有效频率轨迹，不作温度/降频排除。

宿主Rust合成线程为2203/utid36，原尺寸eglSwapBuffers平均约0.12ms、最大5.21ms；关键线程仅4次零时长异步Binder记录，没有已观测的同步Binder阻塞。Runtime Eng-Render的markSubmitFrame有2157个间隔，平均13.889ms、最大19.485ms，不能解释Zotero内容80ms的典型间隔；没有把其它应用的SpatialFrameCallback当成Zotero帧。未观测到与该绘制链建立依赖的GC/STW/reclaim或音频异常，不从缺少未插桩Gecko数据推导这些机制在所有场景均不存在。

当前最强结论是应用侧CPU像素绘制吞吐主导卡顿，软件WebRender为最符合证据的具体路径。两侧均实际L0，Zotero存在SwComposite，主进程映射没有EGL、GL、Vulkan或Mesa驱动，唯一相关DSO为libxul；Socket子进程亦未加载图形驱动。进程正常继承MOZ_ENABLE_WAYLAND=1、GDK_BACKEND=wayland、MESA_LOADER_DRIVER_OVERRIDE=zink，没有LIBGL_ALWAYS_SOFTWARE等强制软件覆盖，用户图形偏好白名单亦未发现覆盖。不能仅凭Zink环境已设置就认为Zotero用了GPU，也不能据此认定Zotero在正常硬件加速Linux上天生同样慢；软件回退的具体触发条件、内部最热函数及现有权限下是否可恢复硬件后端仍未证明。

调研依据为当前官方ARM64包application.ini声明的Gecko140范围、[Gecko ESR140 RenderCompositor选择逻辑](https://raw.githubusercontent.com/mozilla/gecko-dev/esr140/gfx/webrender_bindings/RenderCompositor.cpp)、[SWGL实现](https://raw.githubusercontent.com/mozilla/gecko-dev/esr140/gfx/webrender_bindings/RenderCompositorSWGL.cpp)、[Perfetto调度取证](https://perfetto.dev/docs/data-sources/cpu-scheduling)及[官方PICO瓶颈排查](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_排查常见性能瓶颈与问题.md)。官方中文llms.txt及相关页已通过HTTPS核对，其“先确保窗口焦点、区分应用与空间引擎”的要求用于采样前提，不将官方一般机制冒充当前GPU故障证据。

工具与证据边界：PICO CLI0.6.1/Profiler0.2.1环境检查报告未配置PICO_HOME、未识别全局SDK、Plugin/Editor/Emulator未配置及Trace Processor缺失；项目ADB仍可用，未运行安装SDK或环境repair。仅在项目工具目录取得官方固定Perfetto v53.0二进制并校验SHA-256 ad41bda12a862bc6ad560d3bc99d9381c34a28bd5fec8e9a94f6fb1d1380ad60，所有设备命令经过scripts/adb-linux.sh。自动Spatial诊断缺少OpenXRClientSpatialDetailFrameTime表，因此正常SQL经pico-cli现有会话查询，并单独记录现场PID/TID与手工probe；CLI整数纳秒字段存在截断，已用SQL CAST为TEXT读取后校对边界，没有使用截断值。FrameTimeline有190条解析提示，相关指标未使用；未见ftrace overrun/lost，末尾未flush提示保留。raw_syscalls未出现在实际轨迹中，不编造调用编号分布；此前真机simpleperf受perf_harden限制的事实已复用，未更改系统保护。PerformanceKB未暴露，不宣称知识库交叉核验或完整Spatial/GPU结论。

两轮有效轨迹SHA-256、命令与脱敏计时、SQL结果、三主题分析、路由状态及HTML报告保留在项目忽略的诊断目录；原尺寸轨迹SHA-256为9f7635b146c5345e392972b7cf242b4ea21e70d5e059ac3c6111df7a497f313d，缩小轨迹为1653dcc20d5c21e7511078bf70c1f1b7768ea6e11f30b66f8e643cb15e737438。临时查看图及设备截图缓存已精确删除，未保留PDF正文、资料库、账户或输入正文；原用户窗口与数据保持。下一项有判别力的测量是通过Zotero公开开发工具只读取得GfxInfo的compositor/features/decisionLog，以区分默认软件策略、驱动识别或实际初始化失败，再决定由共享图形环境还是应用自身承担修复。本轮未实施产品性能修复，问题保持待定位，不改变G0～G6或应用审核状态。

---

[前篇：GIMP、PNG 与文件浏览（2）](images-2.md) · [后篇：Typora、PDF 与 Zotero 窗口（2）](readers-2.md)
