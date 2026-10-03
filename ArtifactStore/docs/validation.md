# 制品共享验证记录

> 日期：2026-10-03；协议 v1；仅开发者候选制品，不包含 Android/PICO 设备验证。

## 问题、成功证据与停止线

用已有轻量服务器替代 Google OAuth，开发者持独立文件密钥即可上传/下载。成功证据分别为
主机权限/故障矩阵、用户服务器持续服务与真实 TLS 传输、当前开发机公网访问。仅用小型
协议夹具；不编译/审核应用，不扩展云账号 API，不操作设备或模拟器。

依据 [Python 3.12 TLS](https://docs.python.org/3.12/library/ssl.html)、
[Nginx TLS](https://nginx.org/en/docs/http/ngx_http_ssl_module.html)、
[代理流式配置](https://nginx.org/en/docs/http/ngx_http_proxy_module.html)。Python
[http.server](https://docs.python.org/3.12/library/http.server.html) 提醒不直接用于生产；采用
Nginx 公网 TLS + 有界 loopback 后端，作为当前测试协作服务。
服务部署环境为 Ubuntu24.04、Python3.12.3、Nginx1.24.0（Ubuntu包）；主机测试 Python3.11。

## 失败、排查与修复

- 初次公网客户端连接长时间等待：原连接时限随完整校验设为3600秒；改为建连12秒，
  连接后按流式读取/最终hash操作分别设时限，不因端口不可达挂一小时。
- 初次从开发机连接 TCP14211 多次超时；当时SSH仍可登录。服务器 `ss` 确认公网14211监听、
  后端仅loopback14212；两个systemd服务active；UFW未启用，INPUT策略ACCEPT。
  未更改既有Docker/其它业务规则。没有云账号配置/API凭据，不能确认云端入站规则；
  用户确认实例TCP入站14211放行后，同一开发机公网复测通过；
  初次阻断的确切网络/云规则原因未证明，不把复测成功写成已定位根因。
- 首次公网smoke在测试读密钥领取尚未结束时提前启动，报缺少文件，未发起任何上传；
  凭据准备完毕后在服务器内完成同一流程。
- 故障评审发现“最后一块已落盘但进程在原子切版前退出”会卡在满partial；增加完成状态
  查询时的锁内SHA校验与发布恢复，并增加真实HTTP恢复测试。坏hash仍拒绝，不以字节数
  相等宣称完成。该修复已部署，服务器内实际TLS恢复/下载验证通过，夹具已清理。

## 已验证：主机协议

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s ArtifactStore/tests -v
```

14项真实loopback HTTPS测试通过：密钥缺失/读写/撤销，跨块续传，未知上传响应重试同一SHA，
重复去重，partial不可读，最后一块崩溃恢复，hash/偏移/total拒绝，配额/空间/大小边界，
HEAD/Range/If-Range/ETag/416，TLS不受信与IP不匹配拒绝，凭据0600，恶意链接/路径/状态/
重复ID，坏缓存/坏远端hash，失败不换ready index，并行清单编辑拒绝，符号链接逃逸拒绝，
密钥管理无token列表。临时夹具/证书在仓库tmp，测试结束自行移除。

## 已验证：用户服务器内真实 TLS

通过SSH部署后，独立Nginx和非root后端均active/enabled；证书私钥仅留服务器，通过SSH
取得公钥并验证IP SAN。现有其它业务监听保留，Nginx新装的默认80服务已停止/禁用。

[显式smoke脚本](../tests/smoke_remote.py) 在服务器内执行 `--loopback`，将TCP连接指向
loopback但仍用配置公网IP作TLS证书名校验，无 insecure：

- 夹具9,437,199字节，SHA `e3ef6dcd9f498ba7e907aa3c3ec9f31e676d0c4ad26f54be0664ee2a58355ff5`。
- 跨8MiB分块上传、SHA完成才发布、读密钥下载size/hash、从12,345字节partial续传、HEAD和
  重复上传复用通过；匿名401、只读PUT403通过。
- 重启两项服务后owner密钥仍可查询/读原blob，大小不变；撤销测试只读密钥后新请求401。
- root-only交付文件保留owner密钥；本地owner密钥位于忽略的tmp，未输出到终端或Git。
  临时读密钥已撤销；服务器协议夹具及远端测试用凭据副本已清理；共享清单维持0项。

## 已验证：当前开发机公网

用户确认TCP入站放行后，生产CLI `permissions --write` 返回owner写权限。
同一smoke脚本未使用loopback参数，从当前WSL通过配置公网IP:14211完成9,437,199字节
跨分块上传、认证下载/size/SHA、Range续传、HEAD、去重、匿名401与读写403。
报告transport=public、result=PASS。随后撤销临时read密钥，公网新请求401；owner写密钥
仍可通过权限检查。通过SSH核对夹具size/SHA后删除专用blob，确认blobs/partial为空，
已删除远端临时密钥交付文件和本地临时读密钥，未删owner或其它业务数据。

## 后续公网复测与清理

云规则确认后先运行 `ArtifactStore/scripts/artifact-store.sh permissions --write`。
管理员创建新的临时read ID，通过 `admin_keys.py create` 放到ignored tmp后运行：

```bash
python3 -B ArtifactStore/tests/smoke_remote.py \
  --read-key tmp/artifact-service/private/validation-read.json
```

脚本生成独立临时清单与下载缓存，不修改共享media-manifest；打印报告只有SHA/size/
结果，无token。公网通过才关闭 ART-S0-004。smoke在服务端留上述专用夹具blob，管理员
确认仅用于本次实验后通过SSH删除该确切SHA，不泛化删除其它blob/partial；撤销临时read
ID，清理项目tmp内临时凭据。保留owner开发者密钥和服务运行数据。

## 未证明

实际不同开发者网络协作、数GiB实包与真实软件签名/依赖/头显审核、完整
AppCenterServer init/update/发布准入、大并发/长时传输、磁盘真实耗尽、整机重启、备份
恢复、GC与证书到期轮换均未证明。测试30GiB为配置上限，2GiB空间保留可能提前限制实际
容量；此部署不代表AppCenterServer的远端生产部署或任何应用审核完成。
