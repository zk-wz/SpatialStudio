# 设置持久化

- shell.desktop.canopyVerticalBendDegrees独立保存自由穹幕整片竖向总弯折角，缺省100°，Debug菜单1°～200°、按10°调节并保留1°端点，读取时仅把该字段的旧超范围值归到新范围。旧canopyVerticalCurvature倍率不再消费，按未知字段规则保留历史键；原桌面单飞/Mutex/AtomicFile、读取不写盘、未知字段和既有校验保持，不改无限多轨verticalBendDegrees。滑动只预览，松手保存；窗口真实宽高及参考尺度保持。

- translation.enabled默认true，translation.providers默认DeepSeek/Bing/Google全开，selection/input/ocr/screenshot缺省Alt+1/2/3/4；显式null移除绑定，保存与截图快捷键双向拒绝冲突，服务空集合有效。偏好沿既有单飞/Mutex/AtomicFile提交，Key仅由translation模块写入noBackupFilesDir加密文件，不写普通偏好或SavedState。Key位于DeepSeek开关下，仅开启时显示标准TextField；只限制最大512字符，输入即异步加密保存，切换不丢值，不做预鉴权或提供校验按钮，首尾四位加星号展示；真实翻译才检查格式/鉴权。

- Application级SettingsRepository通过AppGraph注入；IO读写，Mutex串行，AtomicFile提交后核对。
- 产品偏好包含app.language（缺省跟随系统，zh/en显式覆盖）和linux.fontSize，三档小100%/中125%/大150%，未设置默认为中。
  linux.uiScaleRevision=2；旧值兼容读取，加载不改写，未知schema只读，未知字段保留。
- 管理页使用独立Compose资源Context即时切换语言，不修改Android系统或Guest语言；app.language与字号均串行持久化，未知字段保留。
- 保存失败不发布新值，不触碰rootfs/home；运行中应用保留启动快照，新应用由公共launcher消费。
  设置不改变文档格式、系统输入法或PICO外框。
- saveLinuxFontSize同步单飞，awaitFontSave等待提交完成并拒绝失败后的重启。
- 管理页导航、应用搜索和分类只由SavedState保存，不作为持久设置。
- 日志只写固定错误类别，不含文件正文或路径；主机覆盖持久化、并发和失败边界，真机及头显分别验收。

- linux.keyboardMode为hidden/standard/full，缺省或非法值隐藏；旧linux.softKeyboardOnClick布尔值迁移为隐藏/普通显示并继续兼容写入。键盘保存同步单飞、IO串行，full在持久化前只静默检查当前选中且启用的IME可供请求输入，失败只置专用弹窗状态并保持原偏好与文件；成功写入才发布，现有窗口即时消费，不要求重启。不得按包名、版本、APK大小/摘要或精确API版本限制功能，不缓存版本白名单；前提通过只代表允许尝试，真实功能以当前输入连接、IME实际展开、严格私有回调和成功投递的按下释放配对核验，未输入保持未验证。检查不展示键盘、不改系统IME，不伪造能力查询或按键回调。

- linux.touchpadScrollPercent为10～200且步长10的整数，缺省/非法值按100读取；保存单飞并与其它偏好串行，提交成功才发布。运行中Linux窗口通过Provider流即时消费，仅缩放finger连续滚动的双轴距离，不改变wheel格数、点击或拖动，不记录输入样本。

- linux.inputMethod为system/builtin/english，默认system；standard仅允许system，切入standard在同一事务强制system，旧standard配置也归一化为system；full与system互斥，成功切入full时原system在同一事务转builtin，输入前提检查失败不改任一偏好；hidden允许三种输入法。界面禁用、保存拒绝和读取归一化共用InputMethodSettings策略，不能仅在UI限制。linux.builtinInputMethod保存fcitx5:<engine>稳定标识，默认fcitx5:pinyin，UI展示实际引擎名并动态发现已安装Fcitx引擎。linux.inputMethodScalePercent默认100，范围50～200、步长10，只缩放内置候选文字/面板；保存失败不发布，未知字段保留，不修改PICO系统输入法。

- 成功提交只发布偏好并清除旧错误，不保存“已保存”成功文案；实际linux.fontSize变更成功后通过无重放fontSizeChanges通知主窗口一次，重复值、失败和加载不发通知。消息仅用于失败/读取问题，重启提示由UI短暂展示，不进入偏好文件。

- window.handProtection默认false，在输入页以“防误触模式”独立开关保存；同一串行AtomicFile事务提交成功才发布给全部窗口，保存失败保持原值和文件，不改变键盘/输入法选择。总开关只管理入口与功能，各窗实际锁定由window-host维护；关闭须解除既有锁定，不能留下无解锁入口的窗口。

- window.handProtectionDefaultLocked默认false，与防误触共享保存单飞及串行AtomicFile；输入页仅在防误触开启时显示“默认上锁”选择按钮，关闭总开关保留默认偏好但解除各窗锁定。该偏好仅影响新建应用，窗口状态恢复与既有窗锁定由window-host负责，不改变管理面板交互。

- screenshot.enabled默认true；screenshot.capture/pin/closeAll缺省为F1/F3/Shift+F3，显式null表示删除，不能回退隐藏默认绑定。快捷键和开关沿同一单飞/Mutex/AtomicFile事务提交，保存成功后即时发布，冲突拒绝且保留旧值；恢复默认一次恢复三项绑定并保留总开关。功能页使用统一Management控件，快捷键录入不记录输入，未知字段与schema保护不变。

- window.dragScroll控制功能提供，缺省true；window.dragScroll.defaultEnabled与window.dragScroll.rememberApplications缺省false，分别控制新应用默认模式和应用记忆，既有显式选择保留。window.dragScroll.applicationModes按真实稳定appId保存布尔值，至多128项，不接收路径/标题；记忆优先于默认值。三项设置沿单飞/Mutex/AtomicFile成功提交才发布，记录写入按版本拒绝迟到旧选择，失败保留旧值，未知字段保留；关闭功能不覆盖应用记忆。

- files.showHidden默认false，files.quickAccess为至多64个规范绝对目录路径；三种文件面板共用，快捷访问按稳定路径去重并保持添加顺序。加入前由组合根验证实际授权目录并规范化别名，移除不要求目录仍存在；沿既有Mutex/AtomicFile事务成功提交才发布，不写路径或内容日志，不影响其它偏好。

- translation.defaultSource/defaultTarget以稳定语言code保存，缺省均auto（中英互译）；未知值回到auto且读取不写入。来源/目标锚定下拉选择通过同一原子保存路径，不显示默认语言方向标题或中英互译预设，失败保留旧值；仅新开翻译采用默认值，已有会话保留当前语言和尺寸。

- cache.sharedEnabled默认true，控制授权后的自动资源迁移、写回及安全删除本地副本；独立单飞并沿既有Mutex/AtomicFile保存，失败不发布新值，未知字段保留。开关不代表系统文件权限，不清理已有共享材料；未知schema或设置不可写时不自动迁移。

- Full自有键盘入口单独保存shell.keyboardEntryVisible，旧偏好缺少该字段时继承原linux.keyboardMode的showsShortcut；保存沿原键盘单飞与串行持久化，不修改Shared键盘/输入法，不请求PICO输入能力。Provider在usesImmersiveInput时按该字段派生STANDARD/HIDDEN，仅表示入口显隐，不决定普通/PC布局；Full设置只显示入口开关及内置/英文输入法，布局由键盘内部持久开关负责。
