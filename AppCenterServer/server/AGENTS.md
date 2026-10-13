# 签名目录/直链服务

- 仅服务不可变catalog.json/catalog.sig、按appId+version索引的install.json/install.sig和health；不读取包目录、不提供安装包或下载代理。
- 启动验签和元数据边界核验；没有文件宿主配置也能独立部署。
- HTTP共用层支持限并发/时限/ETag/Range，但数据表只能包含公开元数据。
- 环境从validated本机TOML读取，不持TLS/发布私钥、开发者密钥或执行设备/包事务。

- 已签发布的/v1/releases/<releaseId>/固定路由并存，切换本机release_id只改变/v1/testing/别名，不移除仍保留发布的目录或安装接口。最多32个发布，启动逐份验签和核对边界；未知ID返回404，符号链接、坏签名及超限拒绝启动。客户端仍锁定自己的ID、签名和有效期，不跟随别名自动换源。
