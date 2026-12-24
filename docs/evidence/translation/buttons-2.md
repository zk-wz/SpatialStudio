# 翻译控件、工具与快捷键（2）

[窗口翻译与输入焦点](README.md)

## 内置翻译与可调整的右侧附属面板

2026-10-30，目标固件ro.build.display.id=6.2.0、Android16/API36、arm64，SDK BOM6.1.9、客户端1.0.56 Debug，本地testing供给不变。新增translation模块及源窗附属Augment，设计、服务来源、模型许可及边界见[内置翻译](../../research/apps/translation.md)。常规回归不附加开窗矩阵；先用一个自有内置文件窗口，修正首次高度计算后关闭并复建同一场景一次，再串行使用一个独立foot终端验证PRIMARY。只显式清理本轮自有窗口，安装保留rootfs、Linux home与设置；结束时Linux窗口计数0，测试夹具、临时图片及Android测试APK已清理。

构建通过完整scripts/build-linux.sh --skip-bootstrap、模块边界与38项JNI导出断言；最终相关JVM为app131、窗口161、translation5项全部通过，其中新增11项覆盖语言方向、分段响应、Bing会话解析、独立服务失败、旧响应隔离、关闭/禁用、快捷键往返/冲突及旧截图绑定优先。生产PRIMARY读取的3项真实管道测试覆盖分段UTF-8/EOF、非法编码/64KiB上限及1.5秒超时。样式检查0错误、3项collectAsState生命周期建议（含原共享文件面板），没有替换PicoTheme原生ColorScheme。

最终翻译窗口代码真机证据：通过正常应用中心打开内置文件管理器，Alt+2按键链显示独立SDK附属根；父根1200×1120像素，初始翻译根800×1120，首次高度包含父窗透明frame。真实右下角触摸拖拽使偏好452.343×587.343dp、实际附属根905×1175像素，父窗不变。初版按截图内容区计算得到1072像素，已修正并以1120像素复验，不沿用初版高度证据。像素画面已确认输入、自动检测↔自动检测、三服务顺序、复制入口和右下拖柄，头显右侧贴合与层距仍待目视。

固定中英测试文字经真实EditText及Ctrl+Enter提交，Bing英文→中文、中文→英文实际返回且像素可见；未配置DeepSeek显示KEY_REQUIRED。Google主机POST成功，但目标设备当前网络请求最终为NETWORK，独立显示连接失败且不影响Bing；每个请求总时限35秒，未改变设备网络或配置代理，不推断具体网络阻断原因。

Alt+3/Alt+4经生产WindowScreenshot的PixelCopy与拖拽选区处理，在同一源窗的临时中英文字夹具上分别完成识字、识字后翻译。两个入口均显示选区图片，实际识别出16个字符，包含预期中英文字；仅识字模式ocrOnly=true、服务结果集合为空；截图翻译模式ocrOnly=false并取得Bing结果，DeepSeek缺Key及Google网络错误独立保留。关闭面板后visible=false、image=null、结果清空，随后移除源窗夹具。

PRIMARY验证使用正常GuestAppLauncher.launchApp的结构化argv启动foot --hold和固定printf内容，不经shell或诊断GPU路径；真实Surface画面确认后，拖选11字符并经Alt+1读取到对应当前窗口选区，Bing返回成功。新增zwp_primary_selection_device_manager_v1只在用户显式调用时读取文本，不模拟复制键或写剪贴板。foot在随后点击空白处仍保留该PRIMARY声明，不能把点击空白当作选区已清除的证据；只承诺按应用实际声明的PRIMARY读取，不根据画面猜测。其它应用是否提供PRIMARY及密码字段保护的实际交互范围未覆盖。

DeepSeek凭据的Android专项以临时非真实Key验证AndroidKeyStore AES/GCM、磁盘文件不含明文、跨实例可读和精确删除，1项通过；已有Key会跳过并保留，测试不发送网络请求。另1项Android专项从正常启动的管理Activity真实Window.Callback派发Alt+2，确认附属编辑器实际出现、根高度与父窗一致，并以Esc精确移除；没有通过产品截图捕获管理页面。两个Android用例分别通过，临时测试APK随后卸载。设置页实图确认翻译位于截图下方及四项默认Alt绑定。未提供真实Key，不证明DeepSeek账户鉴权、余额或真实译文。设置迁移只在内存避让既有截图快捷键，加载不写盘；实体快捷键录入、实际Key录入、媒体/贴图窗口完整交互及头显验收仍开放。Android Release不在本轮范围。

---

[前篇：翻译控件、工具与快捷键（1）](buttons.md) · [后篇：翻译缩放与图片识别](zoom.md)
