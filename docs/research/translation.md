# 内置翻译的实现与验证边界

## 功能与设计依据

翻译是APK内置能力，不安装Pot桌面程序、不创建Linux会话。用户给出的页面和状态规格为设计依据：右侧贴边附属面板，首次与源窗等高，垂直中心与源窗对齐，右下角拖柄独立调整宽高；上方输入文字/框选图片，中间默认“自动检测↔自动检测”，中文译英文、英文译中文；下方按DeepSeek、Bing、Google显示带品牌图标的独立圆角卡片，可折叠为单行；输入和结果左下角提供朗读、复制图标。按用户提供的Pot参考图使用白色背景、浅灰卡片与深一档灰色标题栏，复用文件/截图的原生控件，PicoTheme原生颜色角色不变。面板没有键盘入口或翻译按钮，输入框Enter提交，Ctrl+Enter在当前选区换行；软键盘发送动作也提交。

默认Alt+1划词翻译、Alt+2空白输入翻译、Alt+3框选后仅识字、Alt+4框选后识字并翻译。呼出范围为SpatialStudio持有的内容窗口，不拦截其它Android应用或整个PICO系统；首页及全部管理页不挂载翻译面板、不处理翻译快捷键；设置只负责配置。保持管理页截图排除规则。设置→功能的截图下方保存总开关、四项快捷键、三个服务开关及DeepSeek Key；快捷键支持录入、移除、恢复默认，并与截图双向拒绝冲突。三个服务默认全开；识字模式初始全部收起，不请求翻译，展开一家才请求该服务，已完成结果收起再展开不重复请求。DeepSeek Key使用普通文本标签、标准TextField和校验按钮，不显示空配置文案、长说明或删除按钮；校验成功后回填首四位、八个星号和末四位，重新进入也保留该预览。

2026-10-30读取[官方中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，语料声明OS6.1，项目BOM6.1.9、目标固件OS6.2.0。项目未发现.pico-env.json，不使用全局知识图谱代替项目版本证据。[Subwindow 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-subwindow.html)规定高度始终随父窗；因此使用现有侧边控制栏采用的公开Augment与WindowSizeBehaviors.Adaptive，锚点(1,0.5,0)、CenterLeft保持垂直居中，由requiredSize更新尺寸，不宣称全局置顶能力。默认400dp宽；拖柄宽300～900dp、高240～1200dp，拖拽后不再自动随父窗高度。拖柄使用公开DialogWindowProvider取得所属SDK对话窗，以精确Window.Callback接收角落触摸，避免Compose重排中断手势；只拦截拖柄开始的手势，退役或根脱离时精确恢复仍属于自己的委托，不向DecorView添加子View；坐标转换为距父窗中心的稳定坐标，垂直位移按两倍增减高度；使用合并通道保留最新目标，等待实际目标尺寸的硬件frame-commit后消费下一目标，避免局部坐标反馈和积压窗口更新。

## 输入、识字与服务边界

划词使用[Wayland PRIMARY上游协议](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/unstable/primary-selection/primary-selection-unstable-v1.xml)与锁定Smithay的PrimarySelectionState，只保存来源及稳定WindowId，显式触发才读取；校验当前焦点和选区所属窗口，不模拟Ctrl+C、不读取旧剪贴板、不按应用名分支。FD读取离开合成器线程，最多64KiB/1.5秒，同时一个；不支持协议或没有有效选区时明确提示，Host原生编辑框读取实际选区。

OCR按[ML Kit Android官方文档](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)使用text-recognition-chinese:16.0.1打包模型，支持中文与拉丁文字，不依赖GMS动态下载。版本、AAR摘要和ML Kit Terms of Service记入versions/manifest.json；非开源模型依赖提供离线识字，每次显式框选才创建识别器，完成关闭，不上传图片。最终APK内按mlkit/ocr/tflite名称匹配的28个原生库与模型资产合计13,555,104字节、ZIP内6,644,717字节，不含DEX开销；没有持续识字循环，网络服务最多三个工作线程。图像只在面板内存持有，关闭及替换清理；识字失败时可改用文字输入，不把失败冒充空白成功。

DeepSeek依据[当前模型说明](https://api-docs.deepseek.com/quick_start/pricing/)和[Chat Completions](https://api-docs.deepseek.com/api/create-chat-completion/)调用deepseek-flash，关闭thinking、只返回译文。Key由AndroidKeyStore AES/GCM加密，以AtomicFile写入noBackupFilesDir，不进入普通偏好、备份、SavedState或日志，不回填明文。校验使用固定/models鉴权请求，成功后才覆盖已存Key，失败保留原密文；UI状态只保留脱敏预览，临时草稿不进SavedState。仅显式翻译或展开识字结果的某个服务时向所选服务发送文字；编辑、关闭及新请求取消旧任务并隔离迟到结果，各服务独立报告错误。

Bing、Google使用网页服务，不保证官方付费API的稳定性。参考[Pot服务目录](https://github.com/pot-app/pot-desktop/tree/master/src/services/translate)核对端点，未引入其源文件或代码依赖；主机请求确认Google的translate_a/single接受POST，Pot旧Edge授权端点返回404；Bing改从cn.bing.com/translator取得当次会话参数，再POST同源ttranslatev3。两个当前路径主机请求均成功，不据此认定真机网络可达。请求有超时、1MiB响应上限、三线程与有界队列；禁止自动跳转泄露鉴权，日志不含正文、图像、凭据或带文字的URL。

朗读仅由小喇叭按钮显式发起，使用Bing网页tfettts与当前会话参数，中文XiaoxiaoNeural、英文AriaNeural；设备没有Android TTS服务，不能仅提供无效系统TTS入口。按不超过800字符且不切断代理对的片段顺序朗读，MP3响应上限2MiB，在MediaDataSource内存中交给MediaPlayer，无临时音频文件。再次点击同一按钮停止，换文本、后台或关闭面板取消并释放播放器与瞬时音频焦点；失败短提示，不自动改用其它服务。

品牌图标来源为MIT许可的[lobehub/lobe-icons固定提交](https://github.com/lobehub/lobe-icons/tree/8b7bbc433d38437fa2b0cca58ae896917162b812)，保留许可证与来源/摘要，SVG转Android VectorDrawable；Bing采用单色标识，Google与DeepSeek保留品牌色。朗读、复制、折叠与交换语言为原生向量图标。

## 验证要求

必需验证为最终Debug面板、输入与中英方向、两个框选入口、仅识字不请求翻译、选区归属、拖柄、设置提交/冲突/失败及取消隔离。先复用一个自有窗口；PRIMARY若需Linux源窗，串行切换并记录预算。主机编译与端点请求不替代目标设备证据。头显层距、实体键盘及Android Release未证明；设备结果统一写入Phase 6真机分册。
