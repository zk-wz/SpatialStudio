# 共享文件管理组件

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

调用方持有选择状态、目录、固定`DpSize`及`PopupPositionProvider`，保持包装器在组合中并用`visible`切换，退出动画完成后自动移除原生浮窗，不创建另一Activity或PRoot会话。`FileManagerPopupPosition`接收父窗像素坐标中的实际按钮边界，明确向上弹出、水平偏移和向右展开，允许越过父窗；父窗resize只更新按钮坐标，不缩放弹窗或把它夹回父窗。MANAGE模式的`choose`只选中，`activate`处理双击或明确打开，`clearSelection`处理未被子控件消费的空白点击；`contextActions`只返回当前可用动作，`headerActions`承载调用方工具栏，`multiSelect`和`selectedPaths`控制圆形多选及行位移；`contextSelected`固定右键/长按目标。`choose`只返回定位信息，真正读取前仍须在IO线程按用途验证。`visibleEntries`用于当前列表观察，`writableChanged`驱动保存动作；SAVE模式的文件名和替换确认由调用方以footer提供，写入成功后才报告完成。截图PNG编码与原子发布继续由ScreenshotSaveModel负责，媒体仍由MediaSourceAccess及引擎验证后打开，不以目录列表作为长期授权。

## 文件范围与操作

Linux主目录映射为`/home/spatialdesktop`，共享存储来自Android已挂载卷及当前权限；支持`/mnt/shared`、`/sdcard`、`/storage/self/primary`与实际卷路径。`/`及祖先目录只列已授权来源，不授予整个Android私有目录或Guest系统树访问权。隐藏文件缺省关闭，`显示隐藏文件`与快捷访问由同一应用设置仓库持久保存，所有共用面板即时读取；目录始终可见，列表最多1000项并显示截断提示，右侧使用常驻且可拖动的SDK BasicScrollIndicator；路径支持绝对、相对和`~`。

目录读取拒绝符号链接和特殊文件；操作前重新检查路径、父目录及授权根。独立应用单击选中、双击激活，点击空白取消选择；长按/右键使用共用的浅色SDK SpatialPopup菜单列出打开、打开方式、复制/剪切、重命名和删除等当前可用操作，顶部直接提供多选、新建文件夹、新建文件、刷新；空白处长按或右键提供创建、刷新和可用时的粘贴。目录与文件菜单均以实际指针坐标作为弹窗左上角，不再固定在行左侧。列表尾部使用真实可命中的空白项，按实际行高补齐剩余空间，至少96dp；短列表已有足够空白时不额外增加滚动。“加入快捷访问”仅在未收藏文件夹的长按/右键菜单中出现，底部不保留操作按钮；顶部快捷访问复用相同空间菜单，只显示文件夹名称，条目右侧叉号只移除快捷记录。删除须明确确认，操作不覆盖同名目标，不允许修改挂载根或把目录复制进自身，递归操作先检查完整有界目录树。移动采用SecureDirectoryStream的目录句柄原子重命名，Android 16禁止普通应用使用getFileStore，不能先依赖此查询判定分区；依据[Android 16文件系统实现](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixFileSystemProvider.java)与[原子目录流移动](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixSecureDirectoryStream.java)。跨文件系统剪切当前明确失败，原文件保留；可复制后由用户确认删除，不把部分移动报成成功。

## 空间样式与入口

采用用户要求的中性灰文件表面、深色文字及截图工具栏同类圆角控件，菜单/对话框采用更亮的独立表面，保留原生SpatialUI控件及键盘协议，不覆盖PicoTheme调色板。选择面板缺省360×480dp，调用方可传入尺寸与定位，使用公开SDK SpatialPopup及默认空间层级，不再调用SpatialDialogAsPopup或手动指定Level3；关闭系统材质并保留用户指定灰阶表面，允许越过小父窗。独立窗口为600×560dp，由统一WindowContainerSpec传给DSL注册，实际1200×1120像素。标题和内容统一12dp内边距，移除独立应用内的关闭大按钮，关闭交给系统窗口栏；选择子窗只在标题角放关闭图标，上级使用透明图标，路径前往使用小箭头。主目录、共享存储、快捷访问和显示隐藏文件放在同一行。文件类型标识使用完整的大写常见后缀，覆盖581个后缀及TAR.GZ、D.TS等10个复合后缀，含文档、媒体、归档、代码、配置、字体、三维/CAD、数据和模型等类别；无后缀或未知后缀保持空白，不把文件名截成任意字母；路径非编辑状态使用前省略显示末尾，编辑时保留完整路径。输入框由完整圆角外框注册SDK Highlight，内部文本控件禁用重复悬停，左右内边距包含在同一高亮范围中。

播放器视频与字幕选择固定360×400dp，以右下角选择文件按钮为锚点向左上弹出，与按钮保留12dp间隔，右沿超出父窗24dp；缩小播放器可使弹窗顶部越出父窗，尺寸和按钮偏移不变。截图保存固定360×480dp，以编辑工具栏中保存按钮的右上角为锚点向右上弹出，间隔8dp；工具栏自身处于SDK子窗，按钮局部坐标须加工具栏在父窗中的偏移，不能把工具栏局部坐标误当父窗坐标。

多选模式在每行文件前显示圆形选择标记并使图标和文件名右移；顶部改为普通样式的“完成”和“全选”，Esc/返回先退出多选并清空选择，再次返回才导航父目录；选中后仅创建一个底部居中的SDK SpatialPopup前景子窗，其高度的60%叠入内容底边以内，默认SDK前景层级高于父窗，非模态且不抢焦点，提供创建副本、拷贝、剪切和红色删除图标，不能按每个项目创建窗口。只读目录不显示不可执行的写入操作，零选择不显示操作子窗。批量删除冻结待删除路径并要求确认，部分失败如实显示完成/失败数量，失败项保留选择；剪切粘贴只从剪贴列表移除成功移动的项目。副本保留扩展名和隐藏文件前缀，自动递增名称且不覆盖同名项目；新建文件只创建空文件。

打开方式使用公开SDK SpatialPopup，以实际指针位置为左上角展示280×360dp紧凑菜单，使用独立亮色菜单表面和同类控件；应用列表来自CatalogStore对真实desktop文件、当前可见安装状态及TryExec的现有扫描，不使用商店可下载名单或调用方传来的命令。图标复用应用中心的实际图标解析和目标96px的有界解码，先读取desktop主题图标/AppStream资源，再按可信收录身份回退APK内置品牌图标；只有缺少可读取图标时使用通用应用图标，不制造名称字母图标。点击后重新核对精确desktopId，通过原公共launcher执行结构化`gio launch -- <desktop> <file>`，不会改写默认关联；文件在打开前按授权根再次验证。公开API依据固定BOM6.1.9的SpatialPopup与[BasicScrollIndicator](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-basic-scroll-indicator.html)，滚动状态工厂需要显式Compose ExperimentalComposeUiApi opt-in，未引入ExperimentalSpatialApi或升级SDK。细滚动区域显式设置2dp横向、4dp纵向内边距，避免SDK默认两侧6dp挤掉12dp区域。

所有文件菜单、管理对话框、选择/保存面板和多选操作条共用FileManagerPopup，使用160ms淡入/6dp上移及96%→100%轻弹缩放，退出120ms淡出/轻微缩退；动画只变换内容，不逐帧改变原生窗口尺寸或位置，退场立即停止焦点和输入，完成后销毁。新建文件与创建副本使用24×24同族矢量轮廓，图形居中、统一圆角描边。

文件管理器复用WindowScreenshot的快捷键、框选、编辑、保存和销毁流程；内容捕获只取自己的文件窗口，排除透明外缘。文件管理器及播放器共用Host滚动模式，右侧入口跟随相同功能提供/默认值/应用记忆设置；按下不移动仍为正常点击，超过阈值后消费拖动并滚动真实Compose列表，菜单和打开方式列表也复用，避免滚动时误打开文件。

独立应用稳定身份为`com.zkwz.spatialstudio.files`及`spatialstudio-files.desktop`，使用HOST_FILES后端，默认安装、归工具并在全部前部展示，不提供下载或卸载，应用中心隐藏卸载入口，操作层按BUILTIN来源及保留包身份共同拒绝卸载。Linux侧通过真实spatial-host-open桥接文件夹，系统托管的旧Thunar目录默认迁移到内置入口，用户明确关联保持优先。新默认离线软件只安装Firefox、imv和Mousepad；Thunar保留可选下载及既有安装，不清除用户软件或文件。

使用方式见[真机应用指南](../../DEVICE-APPS.md#内置文件管理器与文件选择)，验证状态见[真机分册](device-validation-phase6.md#文件管理图标与前景操作浮窗)。截图保存与播放器是组件调用方，其完整功能审核不是共用组件的前置任务。当前开发与Debug专项状态以验证记录为准，系统悬停及空间最终光学观感、管理员应用审核独立保持开放。
