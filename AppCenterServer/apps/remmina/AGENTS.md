# Remmina 远程桌面客户端

- [配方](app.json)使用官方签名 Remmina 包；附加安装目标由所选版本锁固定。VNC批次包含libvncserver，RDP批次同时包含FreeRDP；不能以新版目标构建旧合集对应的客户端。
- 只提供远程桌面客户端；不启动 VNC/RDP 服务端，不默认安装其它可选协议插件，不读取或记录真实连接凭据。
