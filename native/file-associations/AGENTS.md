# Guest 文件关联元数据

通过公开GIO/GAppInfo API在已有UID1000会话提供MIME、默认关联与已安装入口元数据，复用GAppInfoMonitor的进程缓存；不承担Host界面、应用启动适配或包事务，不创建窗口和新会话。

单一抽象Unix连接由Host创建，双方验证真实Android peer UID；协议有版本与长度上限，不发送文件正文或记录私有路径。断连即退出，默认设置必须用GIO写入并读回；不得伪造成功或在每次请求时启动shell命令。
