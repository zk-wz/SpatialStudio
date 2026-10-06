# GitCode制品恢复与本地服务验证

验证日期：2026-10-07。供给来源为CookedMelon/SpatialStudioApp的app Release，下载清单固定客户端1.0.5，12个合集共7083538182字节，覆盖14个应用入口。清单中的Remmina为VNC批次，不包含后续RDP配方新增的FreeRDP组件。

## 已验证范围

- 已读取实际Release附件元数据，12个附件文件名与固定制品清单完全一致；每个公开链接均无需token，通过HTTPS匿名Range请求返回206、正确总大小，前512字节与原始制品一致。
- imv-5.0.1-3合集实际从GitCode完整下载490729542字节，SHA-256为`85d4d252b5ee111679a3e4a1c1d816374f5661e4328cbd22e7b14a1831b2d177`；其余11个合集复用项目内完整制品，重新核对整体大小/hash、全部成员hash、gzip CRC、应用版本、统一数据库和共享入口版本。
- 使用隔离本机配置生成新的RSA-3072目录密钥、公开信任和开发TLS证书，未使用原开发者目录私钥。完整搭建输出12个公开合集、14项签名应用目录及逐应用安装响应；本地目录不含GitCode下载URL。
- 独立启动本地目录和HTTPS文件进程，实际取得签名目录和imv安装链接；使用指定开发CA验证TLS和主机名，从返回的本地链接取得1024字节Range内容并核对实际文件。测试进程正常停止，现有开发服务未切版。
- 离线重跑复用完整文件和现有签名目录，catalogCreated=false；不重新下载、不覆盖不可变发布。损坏缓存、错误hash/Range、忽略Range、截断响应、HTTP降级、符号链接、目录冲突和错误密钥均由主机检查覆盖。
- 服务/供给97项主机测试通过；Gradle配置及默认客户端生成通过，默认selection与下载清单一致；12份合集头部与该清单匹配，旧客户端明确拒绝新版入口规则的供给。旧客户端的Remmina安装目标固定为libvncserver，新RDP客户端固定为libvncserver和freerdp，生成与构建消费相同版本锁。

## 未证明范围

本轮没有重新下载安装另外11个GitCode完整文件，其完整网络hash由开发者搭建脚本逐项验证，不能把分段检查写成全部远端文件已完整下载。没有构建或安装APK，没有真机、头显或Release验收，也没有部署公网目录服务器。当前管理员审核与应用功能状态不因本地搭建检查改变。

## 复现

配置目录和文件origin、本机目录公钥/私钥及开发TLS路径，保持生成路径在项目忽略目录。新开发机不需要应用源码、原目录私钥或包签名私钥：

```bash
python3 AppCenterServer/scripts/bootstrap-local.py
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/verify-bundles.py
python3 -m unittest discover -s AppCenterServer/tests
```

清单、配置与具体操作见[本地操作](local-testing.md)和[下载清单](../bootstrap/gitcode-app.json)。运行中的服务更新须restart；签名目录、地址或制品发生变化时使用新的release_id，旧发布不可覆盖。
