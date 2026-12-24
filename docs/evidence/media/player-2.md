# 内置播放器、选片与控件（2）

[播放器与视频硬解](README.md)

## 播放器固定深色浮窗与初始控制栏

2026-10-16按用户进一步要求，Debug客户端1.0.41将等高侧窗改为固定360×400dp浮窗，统一深色配色，并在未选片时常驻底栏。APK SHA-256为`8b87209fa6ae523242d674fc86d8c93aaca35dac4e21fcf0eec4037b5ba93c71`；同签名覆盖安装保留rootfs、Linux home和应用资料，client selection仅提高客户端版本，包版本、签名供给与应用审核不变。

当日重新读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[Subwindow](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_subwindow.md)、[SpatialPopup](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_spatialpopup.md)、[主题](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_主题.md)。语料仍声明OS6.1，项目BOM6.0.0、目标设备OS6.2.0；同版AAR确认Subwindow强制360dp宽且主窗等高，无法满足此次固定高度要求。改用官方SpatialPopup的自定义PopupPositionProvider及固定尺寸，PopupProperties禁止屏幕裁剪，允许部分覆盖主窗口并超出右边缘；未使用文档中较新而6.0.0签名不存在的disableMaterialBackground参数，也未复制SDK内部窗口实现。官方API只证明声明，下面的尺寸与布局值来自目标真机。

面板始终位于物理右侧：右边缘比主窗口右边缘外凸24dp，下沿距离实测底栏上沿12dp，宽高固定360×400dp；默认主窗下顶部留44dp。定位消费底栏实际高度，错误提示使底栏变高时同步避让。缩小主窗不会压缩面板，为保持底栏露出，固定面板可向主窗口上方延伸；这是固定高度与底栏可用同时满足时的布局选择，不将面板裁在缩小后的主窗内。文件与更多在打开期间共用一个浮窗，初始选片和播放使用同一定位器，不是两个位置不同的弹窗。

底栏只保留上方20dp圆角，下方为直角；此设置仅改变产品底栏，不改变PICO系统外框圆角。底栏沿用半透明深色，浮窗、列表按钮、分段控件与下拉使用同一深色色系和白色内容。I06来自Spatial UI的LocalContentColor仍继承黑色，而只改ColorScheme不足以覆盖Text默认色；现在显式提供白色LocalContentColor，最终截图确认标题、路径、标签及启用选项均可读，禁用选项保留弱化颜色。未选视频时也绘制完整底栏，播放/拖动禁用，点击画面或静置均不隐藏；打开浮窗时底栏保持显示。

主机检查为spatial-window-host69项、app102项，共171项，模块边界及Debug构建通过；新增几何检查覆盖尺寸变化后的固定外凸、底栏避让及物理右侧不随文字方向翻转。此前媒体协议和解码复验保持，本轮没有修改媒体引擎或重跑完整矩阵。

真机预算为一个自有播放器加其浮窗，完整媒体/性能矩阵0次；发现I06后仅针对最终版本复验主题、布局和正常播放。初始页面实际PixelCopy显示底栏，画面点击后静置5秒仍在；中心选择按钮打开720×800浮窗。默认主窗1968×1128时浮窗布局坐标为(1296,88)，右缘2016，相对主窗外凸48px；下沿888，底栏上沿912，相隔24px。文件切换更多后rootId不变，白字深色页面及下拉菜单均取得实际View树像素。

最终APK同窗正常入口选择1920×1080 H.264视频并暂停9秒，1.25倍切换生效；实际指标为MEDIACODEC、hwdec=mediacodec、currentVo=gpu、错误0。播放页面浮窗仍为720×800及(1296,88)，与初始选片一致。缩小为640×360内容、含frame688×408后，浮窗仍为720×800，位置变为(16,−632)，右缘736，仍外凸48px；面板下沿168，底栏上沿192，仍相隔24px。恢复1920×1080后回到默认位置。以上实测density为2，24dp对应48px；没有按窗口百分比缩放面板或间距。

尺寸、布局参数、Android像素和TextureView视频分别取证，不扩大为PICO最终光学合成。固定面板超出缩小主窗的部分虽有未裁剪布局及完整800px高View树截图，最终空间位置、近场/射线触达、世界空间整体缩放、悬停及光学观感仍待头显确认；此前完整媒体像素Gate未通过的边界不因本轮布局专项改变。Android Release不在本轮范围，P6-020与应用审核保持开放。

收尾已查看最终TextureView真实视频帧，内容正常；精确关闭自建播放器后root列表为空，设备自有样例目录及本轮抓图回执已删除，rootfs与用户媒体未清理。171项本轮单元检查、模块边界、TODO结构与差异空白检查通过；本轮保持未提交、不push。

## 播放器底栏继承主窗口小圆角裁切

2026-10-16用户指出1.0.41底栏取消自身下方圆角后，直角仍覆盖了主窗口的小圆角透明区。旧版实际PixelCopy在左下(24,1103)及右下(1943,1103)均为alpha128，证实不是仅有措辞差异。问题属于Host控件绘制边界，未发现媒体解码、PRoot或Guest合成器修改依据。

Debug1.0.42将底栏放入按共同edgePx/cornerPx构建的内容viewport，先保留透明frame，再以主窗口的小圆角裁切整个底栏。底栏自身仍只定义上方20dp圆角，下方轮廓由共同内容8dp圆角裁切得到，不额外设计一组底栏下角，也不以直角填满透明frame。浮窗仍在独立SpatialPopup，不受底栏viewport裁切。内边距按内容边界与底栏间距共同计算，避免非默认frame宽度时底栏越界；浮窗避让消费相同实际底部距离。复用当日[官方主题文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_主题.md)的clip组合方式，SDK仍为BOM6.0.0、设备OS6.2.0；没有新增窗口协议或改变视频GPU路径。

APK SHA-256为`1a1818d4c4f888dd39724a0d9e156932f63f9edc3eabd749d67dc7e583710993`，客户端选择1.0.42仅调整版本，Linux包与签名供给保持。spatial-window-host69项单元检查、模块边界及Debug构建通过；同签名覆盖安装保留rootfs、Linux home和用户资料。

真机原故障复验：初始页1968×1128的上述左右两点及相邻原溢出点全部恢复alpha0，弧线内底栏保留正常颜色；初始页背景与控件完整。正常入口选取本轮自有H.264文件，实际1920×1080、MEDIACODEC及gpu输出、错误0；9秒暂停态主窗1968×1128及缩小后688×408（内容640×360）左右下角安全区采样均透明，底栏内部仍可见，三枚图标及进度条完整。恢复默认尺寸后取得TextureView真实视频帧，没有以空白帧代替出图证据；未改原生视频裁切或重跑完整媒体矩阵。

本轮最大一个自有播放器及其选片浮窗。首个初始页取证窗口随后已退役，精确root查询为空，未向其他窗口投递输入；无新崩溃记录，仅另开一次窗口完成播放与缩小范围。此像素修复证明Android控件不再填充内容圆角外区域，不能扩大为头显最终光学验收；此前浮窗空间触达、悬停与完整媒体像素Gate的未证明项保持，Android Release不在本轮范围。

收尾：初始、播放默认尺寸和缩小状态各检查84个下角弧线外安全采样点，最大alpha均为0；弧线内底栏保留，未通过整体隐藏控件消除越界。自建窗口已关闭，设备自有测试视频及调试图像回执已清理，用户资料保留；TODO与差异检查通过，本轮未提交或push。

## 内置播放器的Linux文件关联

2026-10-27用户报告Thunar“打开方式”无法发现内置播放器，并要求覆盖Linux home及头显共享存储。根因是播放器仅注册在APK应用中心，Guest既无标准desktop/MIME入口，也无真实Host启动桥；原播放器的Activity、浏览器和引擎还只接受Linux home。现已补齐通用XDG注册及独立Guest→Host文件启动协议，`P6.3-028-I08`标已解决；应用整体审核、其它媒体格式/控制、头显体验与Release范围保持开放。

客户端rootfs-manager在安装READY前及已有会话启动前，由HostApplications供给`/usr/local/share/spatialstudio/host-apps/applications/spatialstudio-player.desktop`及同源mimeinfo.cache。该独立XDG数据目录加入统一Guest的XDG_DATA_DIRS，保留系统目录和标准用户覆盖；不写mimeapps.list、不覆盖pacman应用缓存，不修改Thunar。声明MP4/M4V/MKV/WebM/MOV五类MIME，Exec使用真实`spatial-host-open com.zkwz.spatialstudio.player %f`；helper是guest-init静态ELF的独立argv[0]模式，普通UID1000运行，不依赖额外解释器或伪造Linux安装包。正常desktop-file-utils重建本目录缓存后即使没有托管注释，后续会话仍可按声明重新生成；缓存属于可重建产物，desktop和启动器仍拒绝链接重定向或未知同名文件。

独立[Host启动协议v1](../../../protocol/host-open/v1.md)使用私有0600 Unix socket，Host校验实际Android peer UID、8KiB帧、UTF-8、版本和读取总预算，拒绝意外FD；只激活APK注册的播放器，不接受任意命令或Intent。CLI通过独立argv及本地file URI接收文件，真实canonicalize后发请求；Host只翻译已知home/Android/共享存储绑定，再经MediaSourceAccess验证根、格式与实际可读权限。Activity、两种引擎、选片/字幕浏览与恢复共用同一来源策略，扩展为Linux home及Android系统已挂载共享存储；不复制视频、不提升权限或静默换引擎。accepted只表示窗口请求被接收，实际播放另取证。依据为[Desktop Entry的Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)、[MIME关联规范](https://specifications.freedesktop.org/mime-apps/latest/associations.html)、[StorageVolume目录API](https://developer.android.com/reference/android/os/storage/StorageVolume#getDirectory())及[Android所有文件访问边界](https://developer.android.com/training/data-storage/manage-all-files)。

主机350项JVM（rootfs62、runtime87、media16、window-host79、app106）、19项Rust、18项guest-init真实进程生命周期测试，模块边界及Debug构建通过。覆盖注册/缓存一致性、正常缓存重建、用户默认文件保留、目录重定向和未知启动器拒绝、home/共享路径与字幕浏览、越界/重定向home拒绝、帧长度/UTF-8/版本及包含中文、空格和shell特殊字符的路径。新rootfs由实际安装状态机假提取器覆盖，本轮未清数据重装真机rootfs。

目标PICO OS6.2.0、Android16/API36、rootfs20260815；客户端清单1.0.46，最终Debug APK SHA-256为`d55bb588b7c8e5a3e5aa7c8d4dfc3e30d60dc67740f76682a0e92f2c20bc9146`。本轮冻结独立APK并匹配设备原Debug签名后同签覆盖安装，未卸载、dataReset=false；rootfs状态（含安装时间）、home/rootfs目录inode及原用户mimeapps.list摘要保持。最终文件为忽略目录`tmp/host-player-association/final-debug.apk`，不依赖共享构建输出路径后续变化。

普通Guest UID1000的GIO查询确认五类MIME均列出播放器；Thunar实际右键菜单显示“用SpatialStudio播放器打开”。测试使用独立XDG配置/数据/缓存目录，不改变用户默认打开方式。已准备的30秒1920×1080 H.264测试片SHA-256为badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6，按既有测试集入口补充上传，在home及共享Movies下各建一份自有夹具，文件名含中文、空格、`$`、`;`及字面`%f`。首版home及最终版共享存储均由Thunar菜单实际启动原Host播放器，进入PLAYING、LIBMPV_ANDROID且无初始化回退；独立mediaId证明共享来源未误开home副本。实际TextureView帧与同时间参考帧比对均通过，home相关系数0.999885，共享0.999899，不把窗口存在或IPC回执当作播放通过。媒体来源逻辑在缓存兼容修订中未改变；其它容器/codec的实际播放及最终头显光学合成未在本轮扩张验证。

最终Debug另在UID1000执行五项无窗口IPC反例：未知版本、未知应用、授权根外文件、超长帧和意外FD均被拒绝。正常MIME缓存再生成兼容由单测覆盖；本轮没有为此再重复开视频窗口。完整媒体/性能矩阵0次，初版与最终版各一个Thunar测试窗口，home与共享各一个实际播放窗口，最大同时两个自有窗口；共享首次输入前Surface不可用且随后ADB通道中断，该次未激活播放器，不记为产品文件打开失败。Windows ADB服务请求一度超时，入口补有界恢复且使用配置端口；恢复后设备列表曾为空，经用户重新建立USB连接/授权后继续，不把该过程归为播放器崩溃。

收尾精确关闭自有播放器和Thunar，清除自有home/共享Movies夹具、Thunar测试配置、设备探针及PNG；run-as域删除共享目录被拒绝，改由普通Guest的实际应用运行路径完成清理，没有更改权限。原用户视频、Linux home、rootfs、默认关联及标准测试集源保留。脱敏证据位于`tmp/host-player-association/`的prepare-result、home/shared-playback、negative-result、cleanup-result和菜单/真实帧图片；过期APK副本与临时脚本清理，最终APK独立保留。本轮没有Android Release构建或运行，不提交、不push。

## 播放器文件选择器的路径栏与根目录导航

2026-10-28，用户要求文件选择路径可编辑、长路径前省略、右侧主目录按钮，并允许从主目录向上直到根目录。原MediaBrowser把单个来源的授权根同时用作导航根，UI据此禁用上级按钮；初始无源窗口因此困在Linux home。现新增MediaFileBrowser分离导航命名空间与实际来源授权，`/`列出home、mnt、sdcard和storage等来源入口及祖先，主目录为`/home/spatialdesktop`；兼容`~`、相对路径、`/mnt/shared`、`/sdcard`、`/storage/self/primary`和Android已挂载共享存储路径。目录读取仍逐层有界、拒绝符号链接，未开放rootfs系统树或其它Host私有目录。

路径栏使用标准BasicTextField，单行、关闭自动纠正，点击可编辑完整值，回车或字段右侧前往箭头提交；非编辑态使用StartEllipsis，保留末尾，文本宽度受权重约束，不挤走最右侧主目录图标按钮。主目录按钮清除未提交草稿并返回home，上级按钮仅在`/`禁用；不存在或不属于可用来源的路径显示无法打开此文件夹，旧列表及选择回调清空，可直接返回主目录。选片弹层允许焦点供标准输入连接使用；目录名及输入正文不进入日志。文件和字幕选择最终统一走MediaSourceAccess.resolve，不再被上一次来源的browser锁住，解码器和来源权限策略保持。

资料核对使用[Android Compose输入文档](https://developer.android.com/develop/ui/compose/text/user-input)及[InputConnection接口](https://developer.android.com/reference/android/view/inputmethod/InputConnection)，当前Compose1.10.4、PICO SDK6.1.9。宿主未提供PICO专项skill，官方中文llms索引及TextField页本次访问失败；复用已验证SpatialPopup/按钮和标准Compose输入，不据文档推导PICO系统软键盘或头显最终合成通过。Debug补充media_ui_path_input，只允许ADB shell对精确播放器WindowId/rootId中已聚焦、IME_ACTION_GO的真实编辑器执行有界InputConnection替换，可调用实际编辑动作或留给可见前往按钮；不直接修改产品目录状态、跳过来源校验或输出输入正文。最初全局键盘注入受到其它当前编辑目标干扰，不能算作路径输入通过；最终以窗口绑定的真实连接和实际按钮共同取证。

主机19项media-bridge、87项window-host单测、app单测、模块边界及Debug构建通过；新增3项导航回归覆盖home到根、共享存储别名与跨来源选择、相对路径、无效位置、隐藏项、字幕及符号链接拒绝。使用同签Debug覆盖部署，不卸载或清数据。完整检查包SHA-256为`67c3b0bee1151dbb3c0b320728975bf11a597f48c9771946abe14f67f12c5d95`；设备随后被更新为`e238b6fc8986b6e4845b2b469bc9f6702b2a9a0d6a38a2b7820a040dc095cd35`，APKAnalyzer核对导航、来源校验、播放器内容、控件及Activity五类反编译代码逐字节相同，并在该实际安装包补做路径输入、根目录和主目录界面检查。两个包及脱敏对照留在忽略目录tmp/player-file-picker，不把共享构建输出后来变化作为已测包。收尾时另一部署再次换包为`9d4ecdbe1e336c6c2324ede0ad541bc9692f220fc86a27c2470bee3f801a82d7`，本轮没有反复覆盖该包或重复验收；以上设备成绩严格绑定已列明版本，最新并行部署包不自动继承。

最终同一播放器内确认：home的上级按钮可进入`/home`，再进入`/`后禁用；主目录按钮从根和错误路径返回home；输入`/mnt/shared`实际列出共享目录，输入`/sdcard/Movies/<自有夹具>`后，既有可见前往按钮和编辑动作均可跳转；长路径截图显示前省略且完整保留末尾path-tail-visible-20261028。错误路径只显示无法打开此文件夹，不复用旧文件列表。720×800选片浮窗与1968×1128主窗使用既有同一定位器，未新增内容窗口或Surface路径。

跨来源选片从初始home窗口出发，在共享目录列表实际点击sample.mp4，进入LIBMPV_ANDROID的PLAYING并显示1920×1080元数据。样片复用既有测试集的30秒Big Buck Bunny，SHA-256为`badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`；暂停后TextureView实际帧为正确片头，参考相关系数0.999976、RGB MAE0.881，referencePass=true。帧探针整体结果仍为error：整窗内部采样alpha为0，contentInteriorOpaque/contentPass=false；独立主窗PixelCopy未含视频区域内容，具体采样/合成原因未定位，新增I10独立保留，不把解码帧匹配或选片成功扩张为完整媒体、窗口透明度或头显Gate通过。

开发修订及设备后续更新共使用四个串行自有播放器窗口，最大同时一个，最终完整检查在单窗内完成，未运行完整矩阵或追加开闭压力循环。公开样片与字幕仅复制到本轮唯一home/共享Movies夹具，结束后由同一普通Guest路径精确删除，两处清理均确认成功；原测试集、个人媒体、默认关联、rootfs/home和输入偏好保留。自有播放器关闭，设备端请求JSON、PNG、诊断脚本及夹具已清理；原始设备序列号、私有路径和输入正文未进入永久记录。P6.3-028-I09标已解决，应用审核、完整媒体与头显体验保持开放，Android Release不在本轮范围，G0～G6状态不变。

---

[前篇：内置播放器、选片与控件（1）](player.md) · [后篇：标准硬解、队列与缓冲传输（1）](video.md)
