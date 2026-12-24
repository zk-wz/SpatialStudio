# 共享文件管理组件

[应用与系统工具](README.md)

系统截图保存、播放器选视频/字幕及独立文件管理器共用文件访问和浏览界面。组件随APK提供，不依赖Thunar或另一个Guest进程；以后开发的Host系统应用直接调用同一接口。

## 分层与接入

`:file-manager`的`FileRepository`负责授权根、虚拟路径、目录读取及文件操作，不依赖Android窗口、媒体或截图。`:spatial-window-host`的`FileManagerPanel`负责浏览界面，`FileBrowserRequest`选择OPEN、SAVE或MANAGE模式及文件扩展名筛选；`FileManagerSubwindow`通过公开的SpatialPopup在调用方现有空间容器中承载同一界面，关闭它不会关闭调用方。独立应用直接在`FileManagerActivity`的Planar WindowContainer内嵌同一Panel。`:app`只提供应用中心身份和标准默认打开路由。

```kotlin
val repository = remember(context) { androidFileRepository(context) }
FileManagerSubwindow(visible = choosing, onDismiss = { choosing = false }, size = DpSize(360.dp, 400.dp),
    position = FileManagerPopupPosition(buttonBoundsInParentWindow, rightOutsetPx = outsetPx, gapPx = gapPx)) {
    FileManagerPanel(repository, FileBrowserRequest("选择文件", extensions = setOf("png", "jpg")), directory,
        navigate = { directory = it }, choose = { entry -> onSelected(entry); choosing = false }, close = { choosing = false })
}
```

调用方持有选择状态、目录、固定`DpSize`及`PopupPositionProvider`，保持包装器在组合中并用`visible`切换，退出动画完成后自动移除原生浮窗，不创建另一个 Activity 或 SRT 会话。`FileManagerPopupPosition`接收父窗像素坐标中的实际按钮边界，明确向上弹出、水平偏移和向右展开，允许越过父窗；父窗resize只更新按钮坐标，不缩放弹窗或把它夹回父窗。MANAGE模式的`choose`只选中，`activate`处理双击或明确打开，`clearSelection`处理未被子控件消费的空白点击；`contextActions`返回固定动作集合及enabled条件，权限或条件不符的操作保留灰色禁用，`headerActions`承载调用方工具栏，`multiSelect`和`selectedPaths`控制圆形多选及行位移；`contextSelected`固定右键/长按目标。`choose`只返回定位信息，真正读取前仍须在IO线程按用途验证。`visibleEntries`用于当前列表观察，`writableChanged`驱动保存动作；SAVE模式的文件名和替换确认由调用方以footer提供，写入成功后才报告完成。截图PNG编码与原子发布继续由ScreenshotSaveModel负责，媒体仍由MediaSourceAccess及引擎验证后打开，不以目录列表作为长期授权。

## 文件范围与操作

Linux主目录映射为`/home/spatialdesktop`，共享存储来自Android已挂载卷及当前权限；支持`/mnt/shared`、`/sdcard`、`/storage/self/primary`与实际卷路径。`/`及祖先目录只列已授权来源，不授予整个Android私有目录或Guest系统树访问权。隐藏文件缺省关闭，`显示隐藏文件`与快捷访问由同一应用设置仓库持久保存，所有共用面板即时读取；目录始终可见，列表最多1000项并显示截断提示，右侧使用常驻且可拖动的SDK BasicScrollIndicator；路径支持绝对、相对和`~`。

目录读取展示符号链接，文件名后用括号显示原始目标，并采用带快捷箭头的链接图标；文件链接和目录链接在明确打开时按目标处理，共用选择面板也返回解析后的授权目标。解析逐段检查授权范围，最多40次跳转，断链、循环与越界目标显示操作失败；目录导航及子项保留链接逻辑路径，返回上级沿逻辑父路径；IO访问解析授权内真实父目录，写入不覆盖末级链接。删除以NOFOLLOW_LINKS和目录句柄移除链接本身，递归删除将链接当叶子，不遍历目标；断链或越界链接也可只删除链接。复制移动仍不跟随末级链接，特殊文件不展示。操作前重新检查路径、父目录及授权根。独立应用单击选中、双击激活，点击空白取消选择；长按/右键使用共用的浅色SDK SpatialPopup菜单列出打开、打开方式、复制/剪切、重命名和删除等动作，条件不符时保留灰色禁用条目，文件与文件夹均可使用打开方式选择已安装应用，顶部直接提供多选、新建文件夹、新建文件、刷新；空白处长按或右键提供创建、刷新和粘贴，剪贴板为空或目录不可写时粘贴置灰。目录与文件菜单均以实际指针坐标作为弹窗左上角，不再固定在行左侧。列表尾部使用真实可命中的空白项，按实际行高补齐剩余空间，至少96dp；短列表已有足够空白时不额外增加滚动。“加入快捷访问”只出现在文件夹上下文菜单，已收藏时置灰，普通文件菜单不显示此项，底部不保留操作按钮；顶部快捷访问复用相同空间菜单，只显示文件夹名称，条目右侧叉号只移除快捷记录。删除须明确确认，复制粘贴遇到同名文件或目录时自动生成`原名 - Copy`，继续冲突时递增为`原名 - Copy (2)`等，文件扩展名保留在末尾；与创建副本共用独占命名和复制逻辑，不合并或覆盖已有目标。剪切移动仍明确拒绝同名目标，不允许修改挂载根或把目录复制进自身，递归操作先检查完整有界目录树。移动采用SecureDirectoryStream的目录句柄原子重命名，Android 16禁止普通应用使用getFileStore，不能先依赖此查询判定分区；依据[Android 16文件系统实现](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixFileSystemProvider.java)与[原子目录流移动](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixSecureDirectoryStream.java)。跨文件系统剪切当前明确失败，原文件保留；可复制后由用户确认删除，不把部分移动报成成功。

## 空间样式与入口

采用用户要求的中性灰文件表面、深色文字及截图工具栏同类圆角控件，菜单/对话框采用更亮的独立表面，保留原生SpatialUI控件及键盘协议，不覆盖PicoTheme调色板。选择面板缺省360×480dp，调用方可传入尺寸与定位，使用公开SDK SpatialPopup及默认空间层级，不再调用SpatialDialogAsPopup或手动指定Level3；关闭系统材质并保留用户指定灰阶表面，允许越过小父窗。独立窗口为600×560dp，由统一WindowContainerSpec传给DSL注册，实际1200×1120像素。标题和内容统一12dp内边距，移除独立应用内的关闭大按钮，关闭交给系统窗口栏；选择子窗只在标题角放关闭图标，上级使用透明图标，路径前往使用小箭头。主目录、共享存储、快捷访问和显示隐藏文件放在同一行。文件类型标识使用完整的大写常见后缀，覆盖581个后缀及TAR.GZ、D.TS等10个复合后缀，含文档、媒体、归档、代码、配置、字体、三维/CAD、数据和模型等类别；无后缀或未知后缀统一显示FILE，不把文件名截成任意字母；路径栏使用标准Foundation BasicTextField及完整TextFieldValue，在同一Compose组件内维护文本、光标和实时选区；不覆盖展示层、不在松手时补选区，也不在聚焦时强制跳尾。左文件夹图标与右前往按钮保持固定，目录变化时定位末尾；失焦保留草稿，Enter或前往导航。全功能键盘通过公开InterceptPlatformTextInput对原始InputConnection适配PC协议，原组件继续处理编辑与渲染。输入框由完整圆角外框注册SDK Highlight，内部文本控件禁用重复悬停，左右内边距包含在同一高亮范围中。

播放器视频与字幕选择固定360×400dp，以右下角选择文件按钮为锚点向左上弹出，与按钮保留12dp间隔，右沿超出父窗24dp；缩小播放器可使弹窗顶部越出父窗，尺寸和按钮偏移不变。截图保存固定360×480dp，以编辑工具栏中保存按钮的右上角为锚点向右上弹出，间隔8dp；工具栏自身处于SDK子窗，按钮局部坐标须加工具栏在父窗中的偏移，不能把工具栏局部坐标误当父窗坐标。

多选入口采用列表勾选线标，多选模式在每行文件前显示圆角方形复选标记，未选为空框、选中为实心框与镂空勾并使图标和文件名右移；顶部改为普通样式的“取消”和“全选”，“取消”退出多选并清空选择，Esc/返回先退出多选并清空选择，再次返回才导航父目录；选中后仅创建一个底部居中的SDK SpatialPopup前景子窗，其高度的60%叠入内容底边以内，默认SDK前景层级高于父窗，非模态且不抢焦点，提供创建副本、拷贝、剪切和红色删除图标，不能按每个项目创建窗口。只读目录保留灰色禁用的写入操作，零选择不显示操作子窗。批量删除冻结待删除路径并要求确认，部分失败如实显示完成/失败数量，失败项保留选择；剪切粘贴只从剪贴列表移除成功移动的项目。复制和剪切进入剪贴板后立即退出多选，批量副本/删除完全成功后退出多选，部分失败保留失败选择。文件列表焦点支持Ctrl+C、Ctrl+X、Ctrl+V及无修饰键的Delete；Delete按下只触发一次与删除按钮相同的确认流程，支持单项、多选及粘贴后的高亮集合，忙碌、已有对话框、只读或无选择时不删除；路径或文件名编辑器拥有焦点时保留文字删除及剪贴快捷键；剪切项目以45%不透明度显示并带无正文的可访问状态。粘贴成功后按操作实际返回的目的路径高亮全部新增条目，退出多选模式；列表完成刷新后，首个新增条目不在完整可见区域时平滑滚动到该条目，已可见则不滚动，高亮项继续支持Ctrl剪贴及菜单操作。复制、剪切及粘贴没有成功提示或剪贴板常驻提示，错误仍如实显示。副本保留扩展名和隐藏文件前缀，自动递增名称且不覆盖同名项目；新建文件只创建空文件。

打开方式、新建、重命名和删除确认共用居中持久对话框：点击其它窗口或外部区域不取消，只由明确取消、完成或返回退出。打开方式420×360dp，操作对话框宽360dp、高度随实际内容确定，统一16dp边距、12dp内容间距及右下角按钮。打开方式列表支持单击选择、右下“打开”和双击直接打开；左下“设置为默认打开应用”复选项仅在本次明确打开时执行GIO设置及读回，成功后再打开，失败保留对话框，不再有独立设置默认菜单。文件/目录路径和desktopId在操作前按授权及当前安装重新核对。图标继续复用应用中心的真实图标和96px有界解码，列表及位图在目录元数据未变化时复用。

所有文件菜单、管理对话框、选择/保存面板和多选操作条共用FileManagerPopup，使用160ms淡入/6dp上移及96%→100%轻弹缩放，退出120ms淡出/轻微缩退；动画只变换内容，不逐帧改变原生窗口尺寸或位置，退场立即停止焦点和输入，完成后销毁。新建文件与创建副本使用24×24同族矢量轮廓，图形居中、统一圆角描边。文件列表保留稳定path键及同一个LazyColumn，使用180ms插入/移除淡变与spring位置动画，使增删目标从排序位置出现/退场并连续挤动其它行；删除最后一项时仍保留列表至退场完成，再显示空状态。

文件管理器复用WindowScreenshot的快捷键、框选、编辑、保存和销毁流程；内容捕获只取自己的文件窗口，排除透明外缘。文件管理器及播放器共用Host滚动模式，右侧入口跟随相同功能提供/默认值/应用记忆设置；按下不移动仍为正常点击，超过阈值后消费拖动并滚动真实Compose列表，菜单和打开方式列表也复用，避免滚动时误打开文件。

独立应用稳定身份为`com.zkwz.spatialstudio.files`及`spatialstudio-files.desktop`，使用HOST_FILES后端，默认安装、归工具并在全部前部展示，不提供下载或卸载，应用中心隐藏卸载入口，操作层按BUILTIN来源及保留包身份共同拒绝卸载。Linux侧通过真实spatial-host-open桥接文件夹，系统托管的旧Thunar目录默认迁移到内置入口，用户明确关联保持优先。新默认离线软件只安装Firefox、imv和Mousepad；Thunar保留可选下载及既有安装，不清除用户软件或文件。

使用方式见[真机应用指南](../../guides/desktop/DEVICE-APPS.md#内置文件管理器与文件选择)，验证状态见[真机分册](../../evidence/tools/file-2.md#文件管理图标与前景操作浮窗)。截图保存与播放器是组件调用方，其完整功能审核不是共用组件的前置任务。当前开发与Debug专项状态以验证记录为准，系统悬停及空间最终光学观感、管理员应用审核独立保持开放。

目录切换保留上一份不可变列表与原视口，加载期间旧条目不可打开或执行上下文操作；正常读取完成时一次替换结果，持续超过两秒才显示“正在读取”，取消或新导航会同时退役旧结果及提示计时器。

打开方式与Thunar使用相同的公开GIO/GAppInfo数据机制：已有UID1000会话内的单一原生元数据进程查询standard::content-type、g_app_info_get_all和默认关联，并通过GAppInfoMonitor退役进程内入口缓存；每次打开菜单不再创建shell或多条gio子进程。Host通过真实UID互验、有界版本化Unix连接查询，不解析日志；目录元数据按文件名称/时间/长度及rootfs/locale身份缓存，图标按实际候选缓存，真正启动前强制重新检查。外部desktop安装、修改、卸载及默认应用修改仍由真实GIO/文件变化反映，不冻结用户关联。原生工具用项目ARM sysroot的公开GLib头文件和库构建，仅新增小型动态链接二进制，不打包第二份GLib、不另起 SRT 会话或 Smithay 合成器。

系统入口仅在原始Exec（含字段码）、实际argv/环境、工作目录、D-Bus/窗口身份及名称/图标都相同时合并；MIME格式声明不同可共享同一入口。相同标题本身不能触发合并，用户自建入口和依赖自身desktopId的参数保留；GIO默认对应的精确desktopId优先保留。NoDisplay只控制启动菜单，不排除声明MIME的有效处理器；Hidden、桌面环境及TryExec约束保持。已配置的启动覆盖由公共目录层同时供中心及文件/目录打开使用，本地desktop仍经GIO处理标准占位符。依据：[Thunar源码](https://github.com/xfce-mirror/thunar/blob/master/thunar/thunar-chooser-model.c)、[GAppInfo](https://docs.gtk.org/gio/type_func.AppInfo.get_all.html)、[变更监视](https://docs.gtk.org/gio/class.AppInfoMonitor.html)、[默认应用](https://specifications.freedesktop.org/mime-apps/latest/default.html)。

操作失败、偏好保存失败、无法打开目标和列表截断等反馈复用短暂SDK气泡，约1.8秒后自动消失，同窗新消息替换旧消息；提示不可触摸且不抢焦点，长文本有界换行，不再占用列表或对话框的常驻文字区域。目录读取中的加载状态和空列表内容仍按实际状态展示；复制成功不增加提示。

目录切换以已提交快照所属的listingPath作为整个列表组合与动画的身份；等待新目录读取时保留旧快照及其原身份，结果提交后整体退役旧目录条目及动画层，不能让不同目录的整批条目执行交叉增删动画。新建、粘贴、删除和排序在同一目录身份内保留原位动画，列表视口明确裁剪，动画不能越过列表覆盖工具栏。机制依据[Compose列表动画](https://developer.android.com/develop/ui/compose/lists#item-animations)；用户复报的头显叠影须由修订版手动确认，单帧PixelCopy正常不能标故障已解决。

多选入口及方形选择状态使用24×24原始SVG与同路径VectorDrawable，入口显示22dp、行标记20dp，2dp线宽与圆角方框统一；整行继续承担点击、hover与Checkbox语义，标记不增加独立命中或键盘焦点。SVG位于design-assets/icons，未引入图像依赖或修改选择流程。

