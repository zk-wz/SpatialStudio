# 应用分发项目约定

## 责任

- 独立规划与实现预编译包发布、签名目录、固定仓库快照和下载服务。
- 本项目任务唯一入口为 `docs/TODO.md`，设计在 `docs/plan.md`；维护时使用
  `../.agents/skills/spatial-todo-maintenance/SKILL.md`。
- 可复用 Go 标准库服务或静态 HTTP 基础设施；技术选择服务于功能 Gate，尚未冻结实现。

## 边界与依赖

- 不依赖 Android/PICO 构建，不操作设备，不编译 guest 应用，不下发启动命令或脚本。
- `launchProfileId` 指向 APK 本地策略；包事务、完整升级和启动属于客户端。
- 审核声明不能替代目标设备证据，目录签名不能替代包 OpenPGP 签名。
- 数据、私钥、下载和临时文件不入 Git；开发时只生成到整个仓库内的 tmp/downloads/tools。
- 测试聚焦真实发布/HTTP/故障行为；testing 成功不等于应用审核或生产 Gate。

- 当前 testing 服务使用 Python 标准库；仓库构建在独立 Arch 构建域求解并保留上游 ARM 包签名。目录签名为 RSA-3072/SHA-256，私钥只在忽略目录。Debug USB reverse 不等于 LAN/生产 TLS 验收。
