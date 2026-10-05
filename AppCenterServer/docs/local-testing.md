# 本地应用供给与直链部署

客户端与服务发布共同读取apps/client-versions/<客户端版本>.json，配方格式见
[应用供给](../apps/README.md)。本地收录由目录服务与独立HTTPS文件服务共同提供。

## 配置与版本

本机配置读取被Git忽略的spatialstudio.local.toml：

- `[appcenter]`：目录监听/设备URL、仅元数据data_dir、release与APK固定公开公钥。
- `[appcenter_files]`：独立文件监听/设备HTTPS URL、packages目录、本地TLS证书/私钥。
  两个数据目录必须分离、端口不同。本段只用于开发机，生产目录部署不需要它。

```bash
python3 AppCenterServer/scripts/init-local-files.py
```

5. 各款回执及标准包就绪后签署新目录，逐文件发布包、DB及其签名：

```bash
python3 AppCenterServer/scripts/build-release.py \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json
```

6. 本机配置绑定该release和文件目录，启动或重新加载两个进程：

```bash
python3 AppCenterServer/scripts/service.py restart
python3 AppCenterServer/scripts/service.py status
```

完整本地部署使用catalog/files两个进程。单独部署只读目录服务使用--role catalog，
它的data_dir不含包，不需要appcenter_files或TLS/发布私钥。

7. 从同一选择列表生成并构建客户端，部署到设备。独立生成资源命令：

```bash
python3 AppCenterServer/apps/tools/generate_client.py \
  --selection AppCenterServer/apps/client-versions/<客户端版本>.json \
  --output <项目内输出目录>
```

## 下载与安装

8. 设备回环元数据使用统一ADB reverse：

```bash
python3 AppCenterServer/scripts/device.py
```

安装包直接访问LAN HTTPS存储，不建立包下载reverse。WSL NAT转发和防火墙按配置限制来源。
开发CA仅在Debug的精确下载域受信，TLS链、SAN和主机名校验保持；Release使用自身信任配置。

## 测试

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
```

20项真实发布/完整入口审查/HTTP/HTTPS测试和11项配置校验通过；客户端测试覆盖跨进程直连、TLS拒绝、
续传/缓存修复、HTTPS重定向/降级拒绝、危险ZIP与签名/兼容/重放拒绝。真机完整安装管理
循环及基础smoke通过；流量观测证明目录未承载ZIP，不代表真实GitCode/CDN已验证。
