# 中文输入组件

此目录锁定并准备普通Guest UID的Fcitx拼音侧车。packages.json是URL、精确版本/hash、原始ALARM签名和许可的单一来源；prepare.py复用可信验签入口，只打包实际核心/插件/词库及私有Python绑定，不修改宿主或Guest包数据库。helper.py使用公开D-Bus输入上下文和ClientSideInputPanel协议，以同UID、64KiB帧、v1接口与Host通信；禁止打印按键、组合、候选、提交或周边文本。窗口与光标定位归spatial-window-host，PRoot/进程管理归runtime-supervisor，不在此启动第二个Linux会话或桌面。
