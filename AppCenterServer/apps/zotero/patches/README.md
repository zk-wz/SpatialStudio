# Gecko辅助窗口集成

当前供给为Zotero10.0.7-3，使用固定官方ARM64归档和Gecko140.17.0（SourceStamp bd396a1cf6b78bbba84520688be5dc9118e6bf4f）。旧10.0.7-1仅修改设置入口，不能覆盖工具→插件；当前已撤除该入口补丁，utilities_internal.js、zotero.js及其余应用界面脚本与官方归档一致，旧版本锁和旧制品保留不可变。

窗口归属由[共享Gecko模块](../../tools/gecko/SpatialWindowContext.sys.mjs)处理，厂商与源码构建共用[集成器](../../tools/gecko_window_context.py)。模块通过公开nsIWindowWatcher.setWindowCreator挂接统一创建器，只有同时声明CHROME_OPENAS_CHROME和CHROME_OPENAS_DIALOG的辅助窗口才补依附声明。已有父对象直接保留；没有父对象时，仅从正在分派的可信chrome界面事件取得真实所属窗口，再沿docShell.treeOwner的nsIInterfaceRequestor取得nsIWebBrowserChrome。dialog=no及未声明dialog的普通window.open主窗flags与创建行为保持；没有有效来源时不猜测，不按应用、菜单、URI、标题、PID、焦点或时间窗口绑定。

原生创建器的返回、异常和cancel原样转发，不在失败后无父重试。事件上下文使用有界弱引用，分派完成即不可使用，不读取输入、按键或文档正文。模态标志不改，网页内容不能借此取得chrome父对象。窗口监听由domwindowopened/domwindowclosed通知管理，不把初始about:blank文档unload当作窗口关闭。接口与语义依据固定版[nsIWindowCreator.idl](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/toolkit/components/windowcreator/nsIWindowCreator.idl)、[nsIWindowWatcher.idl](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/toolkit/components/windowwatcher/nsIWindowWatcher.idl)、[nsAppStartup.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/toolkit/components/startup/nsAppStartup.cpp)及[nsAppShellService.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/xpfe/appshell/nsAppShellService.cpp)。

包内omni.ja仅改变公共BrowserContentHandler启动入口并添加共享模块，检查唯一启动入口、模块结构和重复注入，不比较本地生成的归档或模块哈希；应用菜单、窗口URI及业务函数不改。0004-runtime-window-lifecycle.json及同名可审阅patch只把application.ini的App BuildID更新为实际适配构建20261030080328，令既有profile资源缓存自然失效；不每次启动清缓存，不改应用版本或平台BuildID。主ELF、Gecko共享对象和原始启动脚本保持。

程序更新继续使用包级DisableAppUpdate策略交给签名应用中心事务，防止内置更新覆盖受管运行时；同步、扩展及其它保护不改。策略路径为usr/lib/zotero/distribution/policies.json，符合固定Gecko的XREAppDist实现；[Mozilla策略说明](https://firefox-admin-docs.mozilla.org/reference/policies/disableappupdate/)定义该行为。

官方下载来源及摘要见[版本锁](../versions/10.0.7-3.json)；本地模块、策略及集成归档不设置固定哈希门禁。

该机制处理运行时明确声明为dialog的chrome窗口，不能把未声明类型、无父且无有效事件来源的任意窗口当作已确定归属。升级运行时需核对接口、标准创建器、启动入口及缓存身份，提升包版本并重新验证原入口和两个独立主窗的归属；构建检查与管理员审核分别维护。

独立阅读器通过标准window.open与chrome,resizable创建，普通主窗明确dialog=no；固定版[nsWindowWatcher.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/toolkit/components/windowwatcher/nsWindowWatcher.cpp)的CalculateChromeFlagsForSystemCaller区分window.open与对话框API的默认值。因此不能只因有chrome标志或创建者相同就合并窗口。
