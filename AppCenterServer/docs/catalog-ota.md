# 应用中心目录 OTA 服务

OTA 服务实现位于 [ota 目录](../ota/)。用户通过应用中心发出条件请求，目录变化时在同一响应取得完整目录，核对完整性并确认后应用。发布方通过一条带密码头的 HTTPS 请求上传完整 JSON，替换目标目录。每个工作台版本与独立默认目录各保存一份快照，GitCode 或其他独立 HTTPS 文件源传输安装归档。 [服务设计](plan.md#应用中心目录-ota)

## 端口与部署准备

公网使用 HTTPS 默认 TCP 443，分发和上传分别使用独立域名。现有媒体 TCP 入口通过 SNI 选择 OTA 对应的回环端口 18443 或 18444，其余连接继续交原媒体后端。保留既有 PROXY Protocol，两个 OTA HTTPS 回环监听消费该头。Gunicorn 通过同一 Unix socket 提供响应。证书可通过 TLS-ALPN-01 申请，专属域名的 `acme-tls/1` 转入回环 ACME 监听。 [Nginx SNI 模块](https://nginx.org/en/docs/stream/ngx_stream_ssl_preread_module.html) · [Let's Encrypt 验证方式](https://letsencrypt.org/docs/challenge-types/)

安装 Ubuntu 的 `gunicorn` 和证书申请工具 `acme.sh`，将 `server.py` 部署到 `/opt/spatialstudio-ota`。`spatialstudio-ota.service` 由 systemd 创建 socket 和状态目录。将 `nginx-stream.conf.example` 的域名替换后放入 stream 配置目录，使用 `attach_stream.py` 仅接入现有 443 转发。通过 ACME 的独立配置目录申请双域名证书并安装到私密 `tls` 目录。将 `nginx.conf.example` 填入实际域名，在 HTTP 配置区段启用。每次先通过 `nginx -t` 再重载。 [Gunicorn 部署文档](https://docs.gunicorn.org/en/stable/deploy.html)

通过 `acme.sh --install-cert` 安装完整证书链和私钥，配置成功续期时执行 `/usr/sbin/nginx -t && /usr/bin/systemctl reload nginx`。`spatialstudio-ota-renew.timer` 每天使用 OTA 独立 ACME 账户及回环挑战入口检查续期。 [acme.sh 证书安装](https://github.com/acmesh-official/acme.sh)

上传密码保存在本机 Git 忽略的 `.secrets/spatialstudio-ota/upload-password`，服务器对应文件在 `/opt/spatialstudio-ota/.secrets/upload-password`。目录权限为 `0700`、密码文件为 `0600`。systemd 通过 `LoadCredential` 将密码提供给 OTA 进程。更新密码文件后重启该 OTA 服务生效。上传请求的 `X-OTA-Password` 必须匹配，公开读取可匿名访问。 [systemd 凭据](https://www.freedesktop.org/software/systemd/man/latest/systemd.exec.html#LoadCredential=ID:PATH)

## 上传与分发接口

项目内 Agent 发布操作使用 [OTA 目录发布 skill](../../.agents/skills/spatialstudio-ota-publish/SKILL.md)，发布时分别指定工作台版本或默认目录、显示版本和完整目录。

| 公网入口 | 用途 | 方法和路径 | 响应 |
|---|---|---|---|
| 分发域名 | 检查及下载目录 | `GET /v1/store/catalog.json` | `If-None-Match` 匹配当前正文 SHA-256 时返回 `304`。否则返回 `200`、完整目录及 `Content-Digest`。 |
| 上传域名 | 上传目录 | `PUT /v1/store/upload` | 请求头携带 `X-OTA-Password`，请求体是完整目录 JSON。成功后返回已发布的 `catalogRevision`。 |

两个路径均可附加 `?workbenchVersion=1.0`，取工作台的 APK versionName。无查询串的 PUT 只更新默认目录，GET 只读默认目录。带参数的 PUT 始终只写该版本。GET 精确优先，纯数字点分版本按整数段向下取最近版本，前导零及冗余尾零段忽略。例如 1.9、1.10 同时存在时，1.9.1 取 1.9，1.11 取 1.10。带后缀版本如 1.0-environment-demo 只精确匹配。无匹配取默认目录，仍无目录返回 `404 catalog_unpublished`。成功响应及 304 的 `X-OTA-Catalog-Target` 为实际目标，数字使用规范形式（1.0.0 为 1），默认目录为 `default`。

查询串只接受一个 `workbenchVersion`，值为 1 至 64 个 ASCII 字符，数字段用点分隔，可用短横线追加由点或短横线分隔的非空字母数字段。空值、重复、其他字段或格式不符返回 400。上传先核对密码。服务使用原路径 `/var/lib/spatialstudio-ota/catalog.json` 保存默认目录，分版文件在相邻的 `versions/<规范版本>.json`，同目录原子替换，单 worker 重启加载全部目录。升级时保留状态目录和原查询串。先在分发域名的目录 location 中按 [Nginx 配置](../ota/nginx.conf.example) 设置 `proxy_set_header X-Real-IP $proxy_protocol_addr;`，覆盖外部同名头，经 `nginx -t` 通过并重载后，再替换 `server.py` 并重启 `spatialstudio-ota.service`。首次按版本上传前先确认公开 GET 已返回目标头，旧服务忽略查询串，会覆盖默认目录。

目录修订值按 JSON 内容生成，上传同样的内容复用同一修订值。客户端确认的是这次检查收到并核对过的目录，服务在随后发生替换时由下一次检查取回。发布方可自行保管旧目录副本，回退时重新上传。

用 curl 从权限受限的文件生成请求头，发送一次上传请求。目前正式分发域名为 `shop.v50to.cc`，上传域名为 `upshop.v50to.cc`。以下示例只更新工作台 1.0，更新默认目录时去掉整个查询串。

```bash
{ printf 'X-OTA-Password: '; cat .secrets/spatialstudio-ota/upload-password; } | curl --fail-with-body --header @- --request PUT --header 'Content-Type: application/json' --data-binary @catalog.json 'https://upshop.v50to.cc/v1/store/upload?workbenchVersion=1.0'
```

## 目录访问记录

单 worker 服务为公开目录路径的每次访问生成响应时，由后台线程串行追加到 `/var/lib/spatialstudio-ota/deliveries.csv`。文件包含请求方 IP，保留在权限为 `0700` 的状态目录内，不对外提供下载。首行是表头，按 UTF-8 CSV 读取。

| 列 | 含义 |
|---|---|
| `sentAtUtc` | 服务端响应时间，ISO 8601 UTC |
| `clientIp` | 分发入口从 PROXY 协议取得的请求方 IP |
| `workbenchVersion` | 原始请求版本，省略参数时为 `default`，向下匹配时仍保留请求值，非法参数留空 |
| `catalogVersion` | 所选快照的显示版本，无快照或旧目录未提供时留空 |
| `httpStatus` | HTTP 状态码，例如 200、304、400、404 |

按数据行统计访问次数，包括 304 和错误响应。仅统计 200 可得完整目录响应次数。上传接口不写表。记录不代表客户端已收到或应用目录。响应无需等待文件写入，写入失败会记入服务日志，写入失败或进程异常退出可能丢失记录。

## 1.3.0 完整目录

从原工作台版本已发布的完整目录或 GitCode 恢复清单生成目标目录。使用已有 Pillow 把 `icons/` 中的原图缩放至最大 128 像素，再将 PNG 以 Base64 写入每个入口的 `iconPngBase64`。同时生成 `launch.execOverride`、翻译、展示及安装资料。原始文件保留。目录沿用 1 MiB 限制。只把结果交付给对应工作台版本，旧版本和默认目录继续使用原供给。

```bash
python3 -B AppCenterServer/ota/prepare_catalog.py tmp/ota130/previous.json tmp/ota130/catalog.json --catalog-version 1.3.0
```

输入决定实际在架版本和归档。切换 WPS 修订 2 时使用新发布后包含正确下载地址的完整清单和 `--selection AppCenterServer/apps/client-versions/1.0.70.json`。目录生成不会上传或改写 GitCode 归档。

## 上传文件

提供 UTF-8 JSON 对象。目录用 `releaseId` 标识包仓发布。`apps` 是渠道内全部可下载入口，`files` 是关联安装归档。`catalogVersion` 由发布者指定（例如 `1.0.59-debug`），客户端确认应用后直接显示该值；不比较版本号。`catalogRevision` 由服务填写，`schemaVersion` 缺省使用 `1`。是否更新始终只看正文 SHA-256。

| 位置 | 字段 |
|---|---|
| `apps[]` | `appId`、`desktopId`、`packageName`、`version`，以及名称、简介、描述、分类、翻译等应用中心展示字段。 |
| `apps[].minimumWineVersion` | 依赖 Wine 的入口给出最低版本字符串，如 `270101`。与 `profile.prerequisites` 中的 Wine 项由同一条配方声明生成。其他入口省略此字段，查询参数仍只有 `workbenchVersion`。 |
| `files[]` | `packageName`、`version`、`filename`、`size`、`sha256`，以及单文件 `url` 或有序 `parts`。相同软件包的套件入口共用一条归档记录。 |
| `files[].parts[]` | `index`、`offset`、`fileName`、`size`、`sha256`、`urls`。 |

应用展示来自 `apps/<应用>/app.json`。使用 `ota/prepare_catalog.py <manifest> <output> --catalog-version 1.3.0` 生成指定显示版本的目录。归档记录可复用 `bootstrap/` 中 GitCode 恢复清单的 `bundles`，只加入已经公开供给的发布字节及其摘要。OTA 元数据发布与应用包构建、下载后校验、执行策略各自沿用现有流程。 [下载归档规则](../../docs/guides/GITCODE.md#分卷与下载清单)

## Wine 清单

按[独立更新设计](../../docs/design/platform/APP-CENTER-INSTALL-REQUIREMENTS.md#wine-独立更新)维护 Wine。使用 `python3 -B AppCenterServer/ota/prepare_wine.py tmp/wine-ota.json` 从当前 Wine 配方和已发布制品生成清单。该命令不下载、不制作补丁、不上传。清单包含 `selection.targetVersion` 和有序 `patches`，每个补丁含元数据、安装计划、进度、完整归档和各分卷的地址、长度及 SHA-256。发布前核对所选工作台的启动器、补丁执行器和支持的来源版本。

部署时同步更新服务和 [Nginx 路由](../ota/nginx.conf.example)。分发域名提供 `GET /v1/wine/manifest.json?workbenchVersion=2.0.0-debug`。上传域名提供 `PUT /v1/wine/upload?workbenchVersion=2.0.0-debug`，仅在取得发布授权后使用原有密码头和 HTTPS 上传完整 JSON。两者均须明确指定工作台 versionName。服务原子替换 `wine/<versionName>.json`，只读写精确版本。无清单时返回 404。成功上传返回目标 Wine 版本，分发与上传都以 `X-OTA-Wine-Target` 标明工作台版本。按相同查询串回读并核对目标和完整清单。两个接口均不改变应用中心目录和已发布旧客户端。
