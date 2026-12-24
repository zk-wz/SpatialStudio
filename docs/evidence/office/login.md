# Zotero 登录与浏览器诊断

[办公、文献与桌面工具](README.md)

## Zotero网页登录的Cloudflare验证失败

2026-10-28，用户报告Zotero10.0.6-1登录调用Firefox后，zotero.org登录页的Cloudflare验证长时间等待并失败；只保留域名与路径，不保存用户提供的会话参数。该范围此前没有登录通过证据，资料库与PDF阅读成绩不代表账号可用。

当前Debug APK摘要为c7348cb916440faa3f225f838ff03c33f4275ed0726afbb32a6ad2bdd604d9d5，设备保留Zotero及文件管理器窗口，没有现存Firefox顶层窗口。先核对固定官方程序中的登录实现、Firefox配置及普通Guest网络；完整矩阵0次，必要时一次公开无会话登录页观察，最大一个自建浏览器窗口，不操作人机挑战、不提交账号。原因未定前不修改保护、用户代理、默认浏览器或用户profile。

固定10.0.6官方程序的preferences_account.js明确调用startLoginSession，使用系统默认浏览器打开服务器给出的loginURL，并通过订阅和轮询取得结果；轮询等待上限10分钟，旧会话不适合反复重用。[Zotero新版官方说明](https://www.zotero.org/blog/zotero-9/)亦说明改为浏览器登录。当前跳出Firefox本身符合上游流程，不作为启动错误。

用户补充关闭头显代理后Firefox仍认证失败；同一普通Guest只读检查中，www.zotero.org/login与challenges.cloudflare.com主域均成功解析、TLS验证并返回HTTP200，耗时约1.23和0.71秒。该检查没有执行挑战JavaScript，不能证明挑战子请求、浏览器指纹、服务端判定或最终登录通过。现存Firefox主进程及内容进程具备五项既定入口环境，近期有界日志计数没有发现沙箱失败、Firefox崩溃、DNS、连接重置或TLS错误，不能据此排除没有输出到该日志的浏览器网络异常。

只检查Firefox少量明确的隐私/网络配置项与扩展元数据，没有记录完整profile、浏览历史、Cookie、口令、账号或登录URL。发现五个内置扩展与一个New Tab扩展，没有确证拦截扩展为根因；没有清除用户数据、修改默认浏览器或增加保护关闭项。[Cloudflare官方排障](https://developers.cloudflare.com/cloudflare-challenges/troubleshooting/challenge-solve-issues/)将网络、配置、扩展与误判列为可能原因，不支持只凭PRoot或一次超时判因。

按单窗预算通过已有标准desktop入口打开Chromium的公开无会话登录页，留给用户手动对照人机验证，未自动操作挑战、提交账号或复用先前会话。Firefox与Zotero原窗口保留，诊断脚本和Guest结果已清理；错误码及另一浏览器对照结果待用户反馈，根因和修复状态保持待定位，PDF阅读成绩不覆盖网页登录范围。

### 认证现场采集与关闭后的运行中提示

2026-10-28用户要求在认证中记录日志，随后报告关闭Firefox、从Zotero再次发起时出现already running but is not responding。采集仅保留UTC、脱敏错误枚举、进程计数和窗口状态，不保存浏览器协议日志、Cookie、登录会话或页面正文。当前轮APK为a7691ee4abf6abc94c42a34c36b1ba77550a1806e10dade06100ce1d95e9525b，与上一轮不同，不能混用包版本动态成绩。

13:23:42 UTC首次采样见Firefox PID965、Zotero PID714，窗口可见且Surface有效；13:23:57 Firefox元数据尚存在但进程stat已不可读；13:24:11后相关窗口全部移除。随后同Guest未发现Firefox/Zotero进程，已有.parentlock通过真实fcntl(F_GETLK)检查为未占用，无锁属主PID。该文件存在本身不代表锁冲突，未删除锁、未强退未知进程或清除profile；既往输出中的通用NS_ERROR_FAILURE没有充分时序和调用栈，不能判为本次Cloudflare根因。准备一次正常入口启动复验，不操作人机挑战。

13:26:56 UTC，一次标准Firefox desktop入口打开无会话公开登录页，产生PID4950、94线程且可见/内容就绪的窗口；下一次采样窗口已移除，是否由用户手动关闭待确认，未标为崩溃或修复通过。旧窗结构化事件有正常container_close_request和container_closed，不能据此解释新窗口。后续采样时没有活跃浏览器窗口；持续记录设10分钟硬上限，不追加开窗或改动用户配置。尚未取得Cloudflare明确错误码或浏览器网络请求级证据，普通应用日志不能替代该层诊断。

### 精确报错对应的Turnstile错误族

2026-10-29，用户确认当前Zotero网页登录仍失败，完整提示为“Security check failed. Please try refreshing or using a different browser.”。上一轮有界采集已于2026-10-28 13:33:38 UTC完成600秒、40次状态采样，只取得一条通用NS_ERROR_FAILURE，没有Cloudflare数字错误码；采集结束不代表认证恢复。

直接核对当前公开登录页引用的[官方captcha回调脚本](https://www.zotero.org/static/js/captcha-callbacks.1777573333.js)，3831字节，SHA-256为4d952af95953240f4ee0ded528e1cb9c1418a685efa5aed41f5e7ebdd4a065f0。turnstileErrorMessage按Math.floor(Number(code)/1000)分类，该完整文案只对应300和600两族；验证脚本未加载、超时和浏览器不支持均使用其它提示。结合用户文案，可将当前现象缩小到Turnstile挑战执行/校验失败，仍不能从通用文案得出具体数字码、服务端判定原因或确认PRoot/Firefox为根因。

[Cloudflare错误码说明](https://developers.cloudflare.com/turnstile/troubleshooting/client-side-errors/error-codes/)与[错误回调](https://developers.cloudflare.com/turnstile/troubleshooting/client-side-errors/)支持该分类。当前Zotero错误回调没有消费返回真值，按官方契约浏览器控制台应进一步输出原始警告码；未取得同回合控制台数字码，不把普通logcat、基础HTTP200或脚本源码检查当作原故障通过。

当前ADB检查失败，无法继续读取头显上Firefox的控制台或执行新的动态对照。已询问同头显同网络下Chromium的实际结果：另一浏览器通过才继续收敛Firefox特有路径，两者均失败则继续核对共同网络/设备及站点判定；这些是待执行的诊断分支，尚未形成结果。保持用户profile、默认浏览器与既有保护配置，不采用伪装用户代理、屏蔽验证或伪造成功作为修复，应用审核及登录状态仍未通过。


### Cloudflare具体错误码与独立资料目录对照

2026-10-29继续分析认证，当前设备Debug APK SHA-256为`f251fcdd8b889344d13227badda60e38d470db5ed58e892dcc65b9cf119f224a`，实际PRoot剥离后摘要仍为`86fc5d1f2523657fde2316ffdd374c135badaec396871d9a2647a8ced0f2334b`，前述会话复用/真实netlink修复保持。用户原Firefox25182和Zotero24331窗口不关闭；新建自有诊断窗口串行，完整矩阵0次，不提交账户、不操作挑战、不修改默认浏览器或用户profile。

首轮独立Firefox资料目录只开启`devtools.console.stdout.content`，公开Zotero登录页观察90秒没有数字码，仅取得WebGL日志计数；正常关闭、退出0、临时目录清理通过。此日志入口只覆盖console API，不能据此宣布挑战成功或排除未打印的页面异常。随后查固定Firefox157.0.1源码，在独立诊断进程启用`MOZ_LOG=PageMessages:5`捕获nsConsoleService页面异常，stdout/stderr只经内存白名单过滤，未落原始日志、URL、Cookie、token、账户或输入正文，也未启用WebDriver/远程自动化。

Cloudflare官方[兼容性检查页](https://debug.challenges.cloudflare.com/)在同一设备与网络中约63.9秒回调错误`300010`，临时资料目录同样失败；实际页面显示Privacy Tool Interference Detected及Graphics Information Appears Fake。直接核对官方检查页的detectWebGLSpoofing源码，其可疑字符串列表包含Mesa，该函数片段SHA-256为`663d2803501d80adebd35a0b28c54a62d9d3e5ff775bed7be9688525cef3a70b`。这是检查页对图形字符串的启发式判断，不能单独证明本环境伪装了GPU，或认定该字符串就是生产挑战拒绝的完整原因；不修改身份、伪造GPU信息或屏蔽校验。

同一普通Firefox实例先读取本地公开能力探针，再通过原Firefox profile远程转交公开Zotero登录页：navigator.webdriver=false，安全上下文、Wasm验证/真实导出执行、SubtleCrypto摘要和重复Canvas读取均通过；WebGL1/2均能创建、getError=0。实际WebGL公开信息为vendor Mesa、renderer Adreno (TM) 650, or similar，不能把这个Gecko公开值当作物理GPU型号或据此改写既有A840证据。固定源码SanitizeRenderer.cpp会将600及以上Adreno归并为650，webgl.sanitize-unmasked-renderer默认true；这是Gecko原有信息归并，未在本轮关闭，也未以图形字符串替换作为认证修复。随后Zotero原站页面异常在约17.4秒明确报告`600010`，原网址转交返回0，正常关闭退出0，未触发强退或遗留自有子进程。基础浏览器能力存在，缺少JS/Wasm/WebGL或用户旧资料目录损坏均不能作为已证根因；同机Chromium153.0.8010.36-7以原包装器、独立XDG配置及仅输出日志的参数对照，未启用自动化或改变保护；本地能力页能执行，但WebGL1/2未建成。随后公开登录页长期处于加载，同时出现系统gcr-prompter密钥环窗口；已请求用户自行完成设置或解锁，不输入或记录密码、不改password-store、不把取消保护作为修复。该对照暂不能判断Cloudflare通过与否，已按预算正常关闭临时Chromium，退出0、无强退，临时profile与自有子进程清理通过；用户原Firefox/Zotero窗口保持。密钥环仍需用户在正常使用时完成，未把无回复当作同意或已完成。

Android当前默认网络精确解析为WIFI、未标VPN，非全量dumpsys中任意VPN字样推断；全局HTTP代理两项未配置，设备时钟相对开发机约快17.3秒（往返约0.29秒）；未修改网络或时间，尚不能由此排除独立VPN或站点出口策略。官方[错误码说明](https://developers.cloudflare.com/turnstile/troubleshooting/client-side-errors/error-codes/)将300/600列为通用挑战失败，不能从末尾数字自行推断封禁理由；官方[排障说明](https://developers.cloudflare.com/cloudflare-challenges/troubleshooting/challenge-solve-issues/)亦明确PAT401及特定测试子域DNS失败可能正常。本轮未将这些现象单独判为根因，验证码保护与原问题状态保持。

头显自带浏览器com.picoxr.browser在同一网络打开官方检查页，用户反馈检查通过；已有WebLayer调试接口的只读检查取得navigator.webdriver=false、Turnstile隐藏响应非空，但检查页仍有Turnstile Failed Despite Passing All Checks的失败卡片，不能据单项状态写成全部诊断成功。读取只返回布尔值及固定提示，不读取凭据内容、不启用自动化或修改页面；新建ADB forward在finally精确移除。Android VR页面未暴露uiautomator树，未抓取整个头显画面或其它应用内容。

随后在同一原生浏览器打开不带会话的Zotero公开登录页，只读DOM显示登录表单存在、Turnstile响应为空、按钮disabled=true、captcha-feedback为Security check failed对应文案；不读取表单值。原生浏览器亦未完成原站验证，因此此前仅据检查页把范围收窄到Linux浏览器的判断已修正；当前仍需区分共同网络/站点判定与两种浏览器环境的影响，不能宣布Firefox专有根因或提供已验证的原生浏览器登录替代方案。用户明确暂不处理密钥环，不继续该项配置。

原生浏览器先确认表单无输入后，采集一次父页刷新75.2秒：Zotero主文档和9项静态资源、Turnstile api.js及已覆盖挑战资源均返回200，原站仍有安全失败反馈、响应为空、按钮禁用。再补齐相关iframe的只读Network/Runtime观察85.5秒，取得原生浏览器的300010、3个子框架及25条脱敏事件；可见响应均200，5项ERR_ABORTED伴随挑战框架替换，未以此单独认定网络根因；没有获得完整worker内部验证流的覆盖，不能将部分200写成所有挑战网络正常。只记录来源类别、状态/错误枚举、缓存标志和Ray ID，不记录完整URL、请求/响应正文、headers、Cookie或凭据。所有ADB forward按本次端口精确清理；只读调试也可能影响挑战时序，因此后续网络对照要求在调试连接断开后由用户手动刷新，不把诊断配置的失败扩大为所有普通使用场景。

官方检查服务api/check本轮服务器时间相对开发机约快17.0秒，头显相对开发机约快17.3秒，二者基本对齐；没有修改时钟。CloudflareRayID已保存在忽略目录的脱敏结果中，可供用户后续向站点支持提供，但Agent未主动发送反馈或消息。用户按手机热点、VPN/代理保持关闭及自带浏览器手动刷新Zotero公开登录页完成对照，随后明确更正为热点下最终成功，只是页面加载和验证都等待很久；先前“热点下仍失败”不作为最终结果。该结果来自用户头显目视，未记录精确时长；说明当前环境能够完成挑战，网络出口或连接质量可能参与，但没有原网等长等待、切回复验及完整验证流证据，不能宣布原网络被封或所有延迟均由网络导致。已暂停进一步认证开窗，按用户随后报告优先检查Ctrl状态异常。

Zotero10.0.6-1固定程序preferences_account.js的客户端会话等待上限为10分钟，旧等待须先取消再发起新的登录会话；热点下浏览器验证通过不自动等于原Firefox入口、账号关联或同步已通过。浏览器与Zotero间通过服务端订阅/轮询完成关联，账号输入及最终确认仍由用户完成，不调整该上限或记录会话链接。本轮没有产品代码改动、换装APK、清用户资料或新增保护降级，Android Release不在范围。收尾最初两窗的稳定ID已不在，但同一Firefox/Zotero应用有新PID与窗口；Agent没有对用户两窗发出关闭或重启指令，变化原因未核对，不以此推断数据清理。

---

[前篇：Typora、PDF 与 Zotero 窗口（2）](readers-2.md) · [后篇：Zotero 总线、窗口与退出](browser.md)
