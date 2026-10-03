# 轻量服务器制品方案停用

> 日期：2026-10-04；由用户明确取消自存/密钥下载服务，改为签名外部直链。

## 已执行

移除本地 `tmp/artifact-service/`（包含developer-key.json、issued密钥副本、known_hosts、
client.lock与远端smoke结果）和旧 `tmp/drive-artifacts/`、旧artifact-store缓存；没有删除
当前Mousepad包。删除Git跟踪的旧远端config.json与server-ca.pem，禁用上传/同步、部署
和管理员入口。当前AppCenterServer不调用ArtifactStore，不向APK提供开发者密钥。

目录签名私钥与本地HTTPS开发证书是新方案必需的独立材料，仍只在忽略的tmp中；它们
不是旧服务器的开发者上传/下载凭据。所有包下载测试改为两个WSL本地进程/USB真机。
历史部署/协议通过记录保留，不把过去active/enabled写成现在已经停服。

## 未完成：远端停用

尝试用既有SSH通道停用三个已知项目专用unit，连续两次在SSH认证/命令前被服务器关闭：
`Connection closed ... port 22`。没有执行远端停服或密钥撤销命令，不能确认它已停、端口
已关或旧密钥已失效；没有运行公网上传/下载测试，也没有更改其它业务。

为防止别人仍凭旧密钥使用公网服务，请在**这台轻量服务器的控制台终端**执行：

```bash
sudo systemctl disable --now spatial-artifacts-logrotate.timer spatial-artifacts-nginx.service spatial-artifacts.service
sudo systemctl is-active spatial-artifacts.service spatial-artifacts-nginx.service
sudo ss -ltn '( sport = :14211 or sport = :14212 )'
```

两服务应inactive、两个端口不再监听。控制台root可再清空此项目的旧密钥摘要与签发副本：

```bash
printf '{"schemaVersion":1,"keys":[]}\n' > /etc/spatial-artifacts/keys.json
find /etc/spatial-artifacts/issued -maxdepth 1 -type f -name '*.json' -delete
```

只处理已知项目unit/目录，不卸载SSH、Nginx或其它业务服务。远端实际确认前，ART-S3-002
保持阻塞；本地直链方案的实施/验证不依赖此确认，不恢复已删除的开发者凭据。
