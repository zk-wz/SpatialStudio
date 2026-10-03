# 本地只读发布服务

- 仅服务校验完成的不可变 release/catalog/repo 文件；无上传、shell、设备或包安装责任。
- 启动校验全部hash，拒绝越界/符号链接/未声明路径；loopback HTTP仅用于显式Debug ADB reverse。
- 固定端点/数据路径读取仓库local TOML；密钥不部署到服务；日志不记录用户内容。
