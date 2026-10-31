# 离线凭据服务供给

固定官方Arch Linux ARM的gnome-keyring与GCR版本、URL、hash、原始签名和许可，只提取无界面的凭据守护程序及其私有依赖。生成物留在构建目录，不修改冻结底座、系统库或包数据库；Host密钥与Guest用户数据不得进入资产或日志。会话、密钥管理和初始化归runtime-supervisor。
