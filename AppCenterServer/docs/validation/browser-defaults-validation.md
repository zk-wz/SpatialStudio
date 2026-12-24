# 浏览器安装后的默认关联

[应用验证](README.md)

2026-10-15，按用户要求，当前及未来WebBrowser配方的新包统一携带默认浏览器初始化规则；当前供给为Chromium153.0.8010.36-7、Firefox157.0.1-4及客户端1.0.35。浏览器主ELF与前修订一致，Chromium命令包装补齐真实CHROME_DESKTOP=chromium.desktop；不扩大既有图形或命令保护的接受范围。

浏览器包携带自身路径下的公共脚本及标准ALPM PostTransaction钩子，安装和升级均由固定签名事务自动执行；安装声明仍为结构化包事务，不在合集外或远端目录追加shell命令。source与binary构建按WebBrowser分类统一加入策略，版本锁browserDefaults固定脚本hash，实际封装时拒绝遗漏或漂移。仅安装策略变化可使用固定hash与签名的repackFrom输入重封装，源码、补丁与编译输入必须一致；新修订不覆盖历史制品。

安装钩子按明确spatialdesktop用户名查询passwd并核对UID1000与/home/spatialdesktop，再通过runuser以普通用户执行。不能按UID反查用户名：Arch原始alarm账户同为1000，修订Chromium6/Firefox3曾错误命中其HOME。该问题已定位，当前修订改为明确桌面身份；修复源码的真机root入口已返回preserved并保留Firefox选择，最终两款包真实签名升级及安装命令复验通过，当前默认与专用关联保留。公共环境正常准备的HOME配置目录由客户端身份供给创建。

初始化检查XDG各优先级mimeapps.list的明确默认项，区分隐式回退；仅补充HTTP、HTTPS及HTML中缺失的默认项。三项全缺失时调用xdg-settings，部分缺失时调用xdg-mime逐项补缺。已有有效关联保留，codex等专用协议不修改；浏览器自己的设置功能仍可改写同一用户的标准配置，不持续强制回写安装时的浏览器。

主机使用真实xdg-utils通过10项检查，覆盖缺省、已有选择、部分配置、失效入口、系统默认、手动改选后再次安装、GIO用户关联及包内钩子生成；配方、重封装输入、源码包及厂商包相关检查通过。实际设备隔离配置中的两款缺省初始化与交叉保留通过。Debug1.0.34中点击独立Firefox配置的Make default，HTTP/HTTPS/HTML实际变为firefox.desktop；随后Chromium自身make-default-browser入口返回0，三项恢复chromium.desktop，codex关联保持。Chromium按钮目视因窗口Surface暂不可用未完成，不把原生设置动作等同按钮验收。最终供给browser-defaults-20261015-r2与Debug1.0.35已部署，dataReset=false；实际版本7/4、root入口普通桌面身份、空配置及交叉保留复验通过。

官方依据：[默认应用规则](https://specifications.freedesktop.org/mime-apps/latest/default.html)、[安装后钩子](https://man.archlinux.org/man/alpm-hooks.5.en)、[Chromium原生设置入口](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/browser/chrome_browser_main.cc)、[Linux桌面身份](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/common/channel_info_posix.cc)。

最终发布包含375个固定包、20个下载入口和18个完整合集，公开合集的整体、成员、签名数据库和基线核验通过，总字节11533638387；目录与HTTPS文件服务均ready=true，保留历史路由。

