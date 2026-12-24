# QQ、Discord、Postman 与共享字体（2）

[微信、通信与远程连接](README.md)

## 扩展初始中文与符号字体供给

2026-10-16用户要求初始环境提供更多字体，复用共享Emoji字体的APK离线供给路径，新增Noto Sans CJK SC 2.004与Noto Sans Symbols 2 2.008。前者锁定notofonts/noto-cjk commit`523d033d6cb47f4a80c58a35753646f5c3608a78`，后者锁定Google Fonts commit`7b6724ac7ececc713e9ba93af309f7520c9a80a3`；两者均为OFL-1.1，各自完整许可随字体进入APK和Guest，固定来源、大小及摘要分别见[scripts/fonts/noto-sans-cjk-sc.json](../../../scripts/fonts/noto-sans-cjk-sc.json)与[noto-sans-symbols2.json](../../../scripts/fonts/noto-sans-symbols2.json)。没有修改上游字体、做子集或复制宿主机器的字体。

Noto Sans CJK SC为16,437,364字节、SHA-256为`2c76254f6fc379fddfce0a7e84fb5385bb135d3e399294f6eeb6680d0365b74b`；Noto Sans Symbols 2为1,233,128字节、SHA-256为`7d5fb73b7ca67a6798101741f5d280a3d016a56a197afcd4199dbb57b4b82a21`。新增字体合计17,670,492字节，另加8,684字节许可，原Noto Color Emoji版本及摘要不变。中日韩字体含44,810个Unicode映射，符号字体含2,955个；这些是各字体映射数量，不能相加为新增独立字符数，也不代表覆盖全部Unicode。

候选字体静态核验发现Noto Sans CJK SC同时包含原昵称基础汉字、U+20DD及U+20DE，U+20DE有实际非空轮廓，填补此前同一字体联合覆盖为空的缺口；还包含部分CJK扩展字，例如U+20BB7。没有选用字形更粗糙的Unifont候选，也没有为微信指定字体或把Emoji全局置顶；保留标准Fontconfig规则、用户字体及包管理器字体。

构建准备脚本对三份固定字体清单先校验commit及字体/许可文件的名称、大小、摘要和来源，再生成六项资源的合并manifest；Gradle把三份清单纳入输入。SharedFontProvisioner继续按固定允许名称、大小和摘要离线写入原目录，新rootfs首次安装及已有环境每次会话启动都会执行，原Emoji文件匹配时不重写；缺少任一新增字体或许可、重复名称、重定向目录、错误摘要仍拒绝成功。

最终Debug的rootfs-manager单元检查50项通过，含7项共享字体供给检查；新增旧Emoji环境升级及不完整/重复清单拒绝，既有新rootfs在READY前供给、摘要错误保留旧文件、祖先/目标链接拒绝等边界保持。Debug构建与模块边界通过，APK SHA-256为`1d76f3b67537d5f88458617370efb3e536612e62514c853e828168b9723fdfb7`，六项字体/许可的APK内字节与锁定摘要全部匹配。

普通同签名覆盖安装成功、dataReset=false；仅通过应用中心正常入口打开微信，已有rootfs20260815启动后六项资源自动落盘，逐项hash与APK一致，没有手工推送字体、重装rootfs或执行fc-cache。普通UID1000复查显示Noto Sans Symbols 2及原Noto Color Emoji均已注册，原来联合覆盖为空的“汉字+U+20DE”现在由Noto Sans CJK SC覆盖，联合匹配也返回同一字体。新rootfs的首次安装路径由单元测试覆盖，本轮没有清数据重新安装新rootfs。证据摘要位于tmp/wechat-font/expanded/build-result.json、device-fonts.json及before/after-font-coverage.json。

同一APK内GPU资产仍为`ec20e954b95daa8b6011ec268e290216916f8abb589e92755accf7829aa7c80d`，设备Turnip仍为修订17、库hash为`6aaba86008015a0ff6727b548956e11c7219bfe1e5576460f8048e4265f67cbd`。本轮完整GPU矩阵0次、独立测试窗口0个，只打开一个微信登录窗；正常入口取得有效640×475实际Surface，点击登录后微信提示手机确认。原昵称视觉复验当前等待该认证，I04保持待验证，不以字形覆盖枚举替代实际微信显示；应用整体审核、全部Unicode与Android Release未授予通过。

## QQ截图快捷键与后端诊断

2026-10-17，目标固件与前节相同，Debug1.0.43、QQ3.2.34-53644修订3、入口qq-wayland-unsandboxed-v4；沿用用户已接受的沙箱与图形参数，QQ原厂程序、启动配置与供给包保持；本轮Android共享截图实现见下节，不安排Android Release。用户修正观察：透明窗口可能是QQ退出后的残留，并未确认属于截图窗口。当前只能记录Ctrl+Alt+A未得到有效截图，以及曾见透明框；截图入口是否触发、QQ是否异常退出、透明框归属与退出因果关系均待确认。不能由透明框判定截图取像失败。

复用用户现有QQ窗口，直接PixelCopy已取得1200×800正常主面板；更多菜单没有截图入口，未打开聊天或发送内容。一次定向Wayland Ctrl+Alt+A投递未出现新Surface，这条路径绕过Android实体键盘处理，不能否定用户对实体快捷键的确认。早期对退役或未就绪Surface取得的全透明PNG不作为截图窗口空白证据；尚未取得透明框的对应Surface与像素，也未将其与截图入口关联。末次快照已无Linux窗口，未重新启动用户QQ，也未关闭或清理其窗口和资料。

本轮仅补查既有日志与当前窗口快照，没有新建窗口、重新启动QQ或投递输入。日志UTC07:06:54.497及07:07:07.152，两次normal_close_requested后，同一个QQ主窗口分别在约0.74秒内完成container_lost/recovered；恢复附近出现host-renderer的NoSurface错误。该错误指Android宿主输出Surface尚未挂接，不能解释成QQ截图后端返回了空图。UTC07:07:11.243记录force_process_signal TERM与强制关闭升级，约1.11秒后确认进程退出，07:07:12.584完成toplevel_closed，07:07:12.585宿主Activity销毁；当前Debug快照没有Linux窗口。关闭重建时间关系支持将透明框归属纳入排查，但未证明头显中见到的框对应哪一个窗口，也不能证明Ctrl+Alt+A造成退出。

另一QQ会话UTC07:01:46.480的guest_cmd_exit记录exitCode=0、signal为空，但treeExited=false，不能扩展为整个进程树正常退出，也不能仅因QQ窗口消失认定崩溃。上述两条退出路径均未关联到截图请求。下一轮应在QQ正常显示时仅执行一次实体Ctrl+Alt+A，保留窗口，比较输入前后进程、Wayland新建窗口及宿主重建记录；不能把定向Wayland注入代替实体快捷键链路验证。

官方包major.node的SHA-256为faaf321436fa0a33b11816d4282f7a8a82155e357888d7b4f3d052fb7eef6dbb，包含向org.gnome.Shell.Screenshot及org.kde.KWin发送桌面截图请求的命令。静态字符串只证明该版本包含这些后端，尚不能证明本次选择哪一分支。当前Wayland主线没有桌面截图portal、screencopy或image-copy-capture实现；存在公共取像能力缺口，但尚未取得本次QQ调用的服务名、错误返回及同一会话总线证据，问题保持待定位。

[GNOME官方接口](https://github.com/GNOME/gnome-shell/blob/main/data/dbus-interfaces/org.gnome.Shell.Screenshot.xml)将Screenshot定义为整屏PNG捕获；[XDG Screenshot官方接口](https://flatpak.github.io/xdg-desktop-portal/docs/doc-org.freedesktop.portal.Screenshot.html)定义交互请求及结果URI。不能把当前一个应用窗口冒充完整桌面，也不能仅按QQ窗口标题猜测父关系并嵌入截图浮窗。此轮未改PICO窗口策略，PICO中文在线资料访问失败，不由此新增空间叠加能力结论。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 待查：区分应用像素与整个空间取像范围 | 正常QQ的Surface可读取；整空间捕获未证明 |
| PRoot | 不改：暂不修改系统调用或权限反馈 | 尚无本次截图操作失败的调用证据 |
| Linux公共环境 | 待查：确认同一会话实际截图服务与错误 | QQ包内含GNOME及KDE截图请求 |
| 共享平台 | 待查：确定取像协议及窗口覆盖合同 | 退出残留及截图接口需要分别核对 |
| 应用自身 | 不改：不按标题归并窗口或补偿背景 | 未证明问题属于QQ自身实现 |

现有退出与窗口关闭证据已取得；截图触发若经下一次定时操作证实，再检查实际截图请求与失败返回，不重复完整功能矩阵。若证实目标协议在当前架构缺失，记录具体限制并停止原样重试，按共享截图能力范围安排实现。共享宿主截图已进入实现与复验，见下节；QQ原生截图的触发与兼容仍未确认，两者分别维护。QQ审核保持unverified，G0～G6状态不变，临时QQ像素副本已清理。

## QQ关闭后的透明窗口诊断

2026-10-17，Debug1.0.44及QQ3.2.34-53644修订3，沿用现有入口与图形配置。用户明确报告关闭QQ后出现透明框；本轮仅复用现场只读取证，没有重启、再关闭QQ或安装APK，没有触碰另一会话的Blender安装恢复及包管理锁。

当前快照确认透明框属于本轮已有QQ主窗口：稳定WindowId与Wayland peer进程均未改变，进程comm仍为qq；宿主记录OPEN、Surface有效且contentReady=true，appId从QQ变为空。PixelCopy实际1200×800、PNG SHA-256为57f3cec2cbfd64a86ebecfbee5dbd85870cb5ef5baedf02927edd4c5f2c6472c，全部960000像素alpha为0。因此不是QQ进程已退出后遗留一张旧画面，也没有证据把它归为截图窗口。

UTC08:39:49.769/49.851有原窗口鼠标按钮事件，49.876元数据appId变空并完成最后一次呈现，之后仍保留同一窗口；此处无toplevel_closed、client_disconnected、normal_close_requested、container_lost或container_recovered事件。此前多次Surface销毁/再创建都保持同一generation=0，属于不同时间的宿主Surface可用性变化。本次不能归因为700ms容器恢复自动重开；直接可见故障是应用内容已不可见，空间窗口未撤下。

代码检查确认共享处理缺口：handlers.rs在Smithay更新实际buffer状态后，仅当has_buffer=true调用on_buffer_committed；false分支没有解除映射事件。已呈现且隐藏时还会在更新该事实前提前返回。ToplevelModel没有buffer移除入口，has_buffer只会置true；因此应用撤下内容后，模型和Host仍可能保持已映射、内容就绪及OPEN。renderer对空内容树清为透明，与现场像素一致。该缺口不依赖QQ名称、截图快捷键、GPU参数或PRoot权限。

项目固定[Smithay0.7.0官方源码](https://raw.githubusercontent.com/Smithay/smithay/v0.7.0/src/wayland/shell/xdg/mod.rs)明确：顶层附加NULL buffer是解除映射，解除映射后不应显示，重新映射需要初始configure流程。本次尚未记录QQ实际NULL attach/commit或当前renderer buffer快照，故“关闭到后台后解除映射”是与直接证据和缺口一致的主要机制判断，不能把用户是否设置关闭到托盘、NULL提交细节或QQ异常退出写成已证明事实。

PICO中国大陆中文及全球中文、中国大陆英文索引访问失败，全球英文索引成功，语料声明PICO OS6.1；目标设备仍为OS6.2.0、工程BOM6.0.0。英文窗口生命周期及开闭页面未取得可读正文，本轮只复用固定本地实现与真机事件，不新增PICO接口或权限能力结论。索引为https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：无须增加权限或终止QQ进程 | 当前普通UID已能读取全透明Surface |
| PRoot | 不改：保留现有进程与会话 | QQ进程存活，无退出或系统调用失败证据 |
| Linux公共环境 | 待查：仅核对应用实际隐藏提交 | 托盘配置与NULL提交尚未直接取证 |
| 共享平台 | 修复：补齐解除映射与空间呈现撤下 | 模型只记录buffer存在，不处理移除 |
| 应用自身 | 不改：不按QQ名称强退或特判隐藏 | 解除映射属于公共窗口协议语义 |

修复范围应为公共map/unmap状态与宿主呈现生命周期：协议确认解除映射时撤下空间呈现，保留仍存活的Guest角色和进程；再次映射正常重建呈现，旧回调不得触发错误恢复；保留真正取消关闭、未保存对话框及父子窗口行为。不能以透明像素、标题或等待时间猜测应用选择，也不能把所有关闭一律强退。P6-003因新增未覆盖场景重新开放，既有保存与取消验证保持；本轮按用户要求只分析，未修改产品运行代码、未构建或安装，问题未标已解决，QQ审核及G0～G6保持。原始PNG已在分析后精确删除，仅保留元信息与结论。

---

[前篇：QQ、Discord、Postman 与共享字体（1）](clients.md) · [后篇：Moonlight 闪屏与解码能力](moonlight.md)
