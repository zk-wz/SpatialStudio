---
name: spatialstudio-ota-publish
description: 生成、发布或核对 SpatialStudio 应用中心的远程 OTA 完整目录；处理应用列表及 GitCode 直链变更、catalogVersion 显示版本、密码头上传、分发摘要与条件请求验证。不是本地 USB 应用供给、应用包构建或 APK 发布流程。
---

# SpatialStudio 应用中心 OTA 目录发布

从仓库根目录操作。读取 [目录 OTA 服务指南](../../../AppCenterServer/docs/catalog-ota.md) 中的上传与分发接口、上传文件字段；需要确认应用元数据及安装供给边界时读取 [OTA 设计](../../../docs/design/platform/APP-CENTER-OTA.md)。

## 1. 准备完整目录

- 明确用户要发布的公开应用集合及显示版本 `catalogVersion`（调试版可带 `-debug`）。版本是发布者指定的字符串，不参与大小、顺序或准入比较。
- 如果从已发布 GitCode 清单生成，选择实际对应的 `AppCenterServer/bootstrap/` 清单，执行以下命令，将生成文件放在 Git 忽略的 `tmp/` 内；不要凭清单日期猜测目标，也不要无意丢掉用户已有的上架入口。

```bash
python3 AppCenterServer/ota/prepare_catalog.py <已发布清单.json> tmp/ota-catalog.json --catalog-version <显示版本>
```

- 如果用户已提供完整目录，直接使用；仅修改当前目录的少量字段时，从公开 HTTPS 分发接口取得当前完整目录，再按用户指定的范围修改。不要重制、重新上传应用包或改变未指定的应用属性。
- 目录必须包含全部目标入口和相应真实制品记录，沿用既有完整归档及分卷 SHA-256。发布前确认入口/合集数量和变动范围；不把尚未公开供给的制品当作已发布。每个工作台版本及默认目录各保存一份最新目录，上传只替换指定目标。
- 用户只要求准备、检查或说明时，在本地交付结果；只有明确要求上传/发布时才执行远程 PUT。缺少重要发布信息时先核实已有上下文，确实无法确定再询问，不擅自选择正式版本或发布调试数据。

## 2. 一次 HTTPS 上传

从 Git 忽略的 `.secrets/spatialstudio-ota/upload-password` 读取口令，目录权限 0700、文件 0600。不要读取到对话、打印口令、记录请求头、启用 shell 跟踪、使用 curl verbose，或将口令置于进程参数、APK、Git 及普通临时文件。服务器通过 systemd 凭据提供同一口令；缺失或错误返回 403，不擅自创建或轮换口令。

先明确目标为默认目录还是指定工作台 APK versionName，不能从 catalogVersion 推断。以下示例目标为工作台 1.0，发布默认目录时去掉整个查询串。按版本上传前用相同查询串匿名 GET 分发地址，确认已部署支持 X-OTA-Catalog-Target 的服务，旧服务忽略参数会误改默认目录。

以准备好的完整目录作为报文，无管理页面、不用 SSH 写入服务器目录。仅从权限受限文件构造 `X-OTA-Password` 请求头，使用 HTTPS 及系统证书验证：

```bash
{ printf 'X-OTA-Password: '; cat .secrets/spatialstudio-ota/upload-password; printf '\n'; } | curl --fail --header @- --request PUT --header 'Content-Type: application/json' --data-binary @tmp/ota-catalog.json --output tmp/ota-publish-result.json --write-out 'HTTP %{http_code}\n' 'https://upshop.v50to.cc/v1/store/upload?workbenchVersion=1.0'
```

实际文件路径按本轮候选替换。上传成功返回 200 及 `catalogRevision`；口令不通过、目录格式错误或网络失败时报告真实状态，不去除已有校验、不降级 HTTP、不无限重试。若请求结果不明确，先执行下一节公开读取，确认是否已生效，再决定是否需要在原授权范围内重试。

## 3. 核对发布结果

- 匿名 GET `https://shop.v50to.cc/v1/store/catalog.json`，沿用上传时的查询串，核对 X-OTA-Catalog-Target 与目标一致（1.0 对应 1，无参数对应 default），确认 HTTP 200、`catalogVersion`、入口/合集数量及实际内容与本轮候选相符。服务会规范化 JSON、补缺省 `schemaVersion` 并生成 `catalogRevision`，因此不直接比较原上传文件的字节哈希。
- 使用实际分发响应字节计算 SHA-256，与响应 `ETag`（十六进制）和 `Content-Digest`（base64）比较；再带该 ETag 发起 `If-None-Match` 条件 GET，应为 304。这是发布结果核对，不是新版本准入条件。
- 只报告版本、数量、哈希/修订值、状态及差异，不记录文件正文。按项目约定清理本轮临时响应文件。发布目录不等于 Android Release；未经本轮授权不自动启动或测试头显、不构建应用包、不改服务配置、不 Git push。
