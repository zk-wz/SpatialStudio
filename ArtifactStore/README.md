# 开发者制品共享服务

本支线替代 Google Drive。构建者上传已编译候选包，协作者领取密钥后按 Git 中的小型介质
清单下载；应用中心离线发布工具再做包签名、依赖和应用审核。Android/guest 不接触开发者
密钥，也不直接把这里的候选文件当成正式应用。

[共享配置](config.json) 固定用户指定 endpoint `https://139.196.225.36:14211`。
[公钥证书](server-ca.pem) 通过 SSH 部署通道取得，客户端验证证书及 IP；证书私钥留在服务器。
这是私有信任 HTTPS，浏览器初次直接打开可能提示证书不受系统信任；正式脚本不跳过 TLS。
[TODO](docs/TODO.md) 是支线唯一任务清单；[验证](docs/validation.md) 区分主机、服务器内和公网。

## 开发者：配置一次密钥

管理员提供各自的 JSON 密钥文件，通过私密渠道领取，放到以下位置，不提交 Git：

```bash
mkdir -p tmp/artifact-service/private
chmod 700 tmp/artifact-service/private
# 将管理员提供的文件保存为 tmp/artifact-service/private/developer-key.json
chmod 600 tmp/artifact-service/private/developer-key.json
ArtifactStore/scripts/artifact-store.sh permissions
```

只需 Linux Python 3.11+ 与 Bash，不需要 Google 账号、SDK、pip 或开发者 SSH 权限。
读密钥可同步，写密钥可上传及同步；逐开发者创建便于撤销，不建议全员共用同一写密钥。
密钥是持有即授权，传递 JSON 时用私密渠道，不放聊天正文/URL/脚本参数。

## 编译者：上传并登记介质文档

```bash
ArtifactStore/scripts/artifact-store.sh upload \
  --file downloads/builds/example-1.0-aarch64.pkg.tar.zst \
  --artifact-id example-1.0-aarch64 --version 1.0 \
  --runtime-id arch-arm64-runtime-v1 \
  --source https://example.org/project --license GPL-3.0-or-later
```

示例路径/元数据须换成真实构建记录。包签名、仓库 DB/签名分别上传，使用
`--kind package-signature|repository|repository-signature`。上传前验证写权限，分块大小
8 MiB，断开后重跑同一命令续传；SHA 相同复用同一 blob，ID 已有不同内容则拒绝覆盖。
每个文件最多 20 GiB。最终 SHA 校验通过、源文件未变、清单未被并行编辑后，才更新
[media-manifest.json](media-manifest.json) 与派生 [MEDIA.md](MEDIA.md)。链接需要密钥才能下载。
清单记录 ID/版本/runtime/来源/许可/size/SHA/下载链接，统一为 candidate，不能手动改成
verified 代替应用审核。提交小型 JSON/Markdown，安装包与凭据始终不进 Git。

## 协作者：按清单同步

```bash
ArtifactStore/scripts/artifact-store.sh sync
# 应用中心初始化/更新前的候选缓存准备入口：
AppCenterServer/scripts/prepare-artifacts.sh
```

所有清单文件逐一获取至 `downloads/artifact-store/<sha256>/<filename>`，支持 Range 续传。
已有缓存仍校验 size/SHA。空清单、缺文件、坏 hash、权限错误或清单被并行修改均失败；
仅全部成功才生成 `downloads/artifact-store/ready-index.json`，绑定原清单 SHA。
失败时旧索引可能保留，但消费者必须比对 manifestSha256，不能误用作新版同步完成。
本入口目前只准备缓存；AppCenterServer 完整 init/update/发布工具尚未实现，其后续入口
必须先调用此同步再做 A1 准入，不能根据 ready index 直接安装或发布。

## 管理员：发密钥与撤销

管理员通过既有 SSH root 权限管理，主机 known_hosts 放在仓库忽略的 tmp；初次接入采用
SSH 首次信任，已有 fingerprint 变化会拒绝。开发者只需上面的 HTTPS 密钥。

```bash
python3 -B ArtifactStore/scripts/admin_keys.py create \
  --id alice-20261003 --mode read \
  --output tmp/artifact-service/private/issued/alice.json
python3 -B ArtifactStore/scripts/admin_keys.py create \
  --id bob-20261003 --mode write \
  --output tmp/artifact-service/private/issued/bob.json
python3 -B ArtifactStore/scripts/admin_keys.py list
python3 -B ArtifactStore/scripts/admin_keys.py revoke --id bob-20261003
```

create 只输出 ID/结果，不输出 token。服务器管理目录 root-only 保留已签发 JSON 供交付/
取回；运行服务只读 token SHA 摘要数据库。若 create 已成功但传输中断，用 `fetch --id ...
--output tmp/...` 取回同一密钥，不新建重复 ID。撤销立即作用于后续请求；已经开始的下载
不会被中途打断。密钥轮换用新 ID，分发后撤销旧 ID。原 root-only JSON 可在交付确认后由
管理员移除，不能因此删除摘要数据库里的状态。

## 部署与运维

```bash
ArtifactStore/scripts/deploy.sh
```

脚本从共享配置读 IP/port，通过已授权 SSH 安装 Ubuntu Nginx，部署独立 systemd 服务。
后端只监听 loopback（公网端口+1），公网仅 14211 TLS。首次生成两年有效的带 IP SAN
自签证书，后续部署复用证书/密钥/数据，不重新发开发者密钥。证书到期前需 SSH 管理员
续签并分发更新后的公钥；暂未自动续签。SSH 认证失败时不改用密码文件。

服务器目录：代码 `/opt/spatial-artifacts`，配置/密钥 `/etc/spatial-artifacts`，候选数据
`/var/lib/spatial-artifacts`，状态日志 `/var/log/spatial-artifacts`。后台为非 root 用户，写入
串行、并发连接有界，数据（含 partial）配额 30 GiB，并保留至少 2 GiB 当前可用磁盘空间。
Nginx 不缓存整包，单请求最多 8 MiB，日志只记状态/耗时/字节，按小时触发轮转。

服务名为 `spatial-artifacts.service`、`spatial-artifacts-nginx.service`；可通过 SSH 运行
`systemctl status/restart/stop`，两个服务均开机自启。重启保留 partial 与已完成 blob。
未开放目录列表、匿名下载、删除、shell 或审核接口。放弃的 partial 会占配额，尚无自动
清理/GC；管理员须依据共享清单和使用者确认再清理，不按年龄自动删除已用制品。
备份需要包含 blob、摘要权限库及 TLS 信任资料，备份恢复尚未实测。

## 协议与验证

- `GET /v1/permissions`：Bearer 密钥权限（读/写）；缺密钥/失效 401。
- `GET /v1/uploads/<sha>`：写权限查询 size/offset/complete。
- `PUT /v1/uploads/<sha>`：写权限、Content-Range 与确定 Content-Length；202 partial，200 完成。
- `GET/HEAD /v1/blobs/<sha>`：读权限，完整或单段 Range，ETag=SHA；partial 不可下载。
- 403 无写权限；409 偏移/大小/并发冲突；416 非法范围；422 hash 错误；507 超限；503 存储不可用。

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s ArtifactStore/tests -v
# 公网实验（会上传临时夹具；清理方法见验证文档）：
python3 -B ArtifactStore/tests/smoke_remote.py --read-key tmp/artifact-service/private/validation-read.json
```

技术依据：[Python TLS](https://docs.python.org/3.12/library/ssl.html)、
[Nginx TLS](https://nginx.org/en/docs/http/ngx_http_ssl_module.html)、
[流式代理](https://nginx.org/en/docs/http/ngx_http_proxy_module.html)。Python http.server 官方
提示不宜直接用于生产，所以这里只作为有界 loopback 后端，由 Nginx 处理公网 TLS 和
请求限制；这仍是测试协作服务，尚无长时公网/大并发/完整灾备验收。
