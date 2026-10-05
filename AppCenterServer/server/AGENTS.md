# 签名目录/直链服务

- 仅服务不可变catalog.json/catalog.sig、按appId+version索引的install.json/install.sig和health；不读取包目录、不提供安装包或下载代理。
- 启动验签和元数据边界核验；没有文件宿主配置也能独立部署。
- HTTP共用层支持限并发/时限/ETag/Range，但数据表只能包含公开元数据。
- 环境从validated本机TOML读取，不持TLS/发布私钥、开发者密钥或执行设备/包事务。
