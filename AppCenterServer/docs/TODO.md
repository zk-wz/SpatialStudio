# 应用中心服务器 TODO List

> 更新：2026-10-04；TODO 格式版本：1

[功能设计](plan.md)；[维护规范](../../docs/progress/todo-format.md)。服务器条目只在本文件定义。
目录服务只发签名元数据和HTTPS直链，本地安装包由独立文件服务提供。真机安装管理通过；GitCode实链、stable、完整应用及故障审核待完成。

## A0：协议、信任与真实依赖集合

> 阶段状态：进行中

- [ ] `SRV-A0-001` 冻结服务与客户端功能协议
  - 状态：进行中
  - 优先级：P0
  - 依赖：—
  - 验收：固定目录/schema、签准确字节、profile/runtime/版本、序列/过期、错误码及包路径；隔离 testing 候选与 stable 已审集合，无远端命令字段。
  - 进展：2026-10-04｜schema v2 签署 ZIP 的 URL/size/hash/format，Host 直连并有界展开；stable 与轮换协议待完成。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A0-002` 锁定实际 APK 安装基线与 runtime
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-001
  - 验收：提取本项目 APK base/overlay 受管包清单，核对 GPU/keyring/PRoot/libalpm 边界，定义唯一首版 runtime 与来源。
  - 进展：2026-10-04｜锁定当前APK base/overlay hash，提取实际包DB用于求解；终端保持APK离线自带，不进入安装目录；多升级起点仍需扩展。
  - 证据：[本地实施与验证范围](local-testing.md)

- [ ] `SRV-A0-003` 真实 libalpm 快照求解实验
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-002
  - 验收：固定 Mousepad 与完整已装基线/依赖/升级集合，签名不关闭；干净/已安装组合无外源能准备事务。
  - 进展：2026-10-04｜固定324包NOTE集合含签名共享入口包，原323包/签名不变；完整base/overlay/依赖30个desktopId审查，16项覆盖，真机22→11项实际图标及七包循环/离线用户图标发现通过；审核依赖P6.3-001～010，更多起点待验。
  - 证据：[本地实施](local-testing.md)；[真机联调](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A0-004` 选定最小实现与测试样本
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-003
  - 验收：依据 A0 实验冻结离线工具/HTTP 技术；采用无数据库/少依赖实现，定义真实包及恶意/中断夹具。
  - 进展：2026-10-04｜首轮选Python标准库只读服务、独立Arch构建域repo-add与OpenSSL签名；真实HTTP及客户端安全夹具已有测试。
  - 证据：[本地实施与验证范围](local-testing.md)

## A1：离线发布工具

> 阶段状态：进行中

- [ ] `SRV-A1-001` 输入导入与供应链校验
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A0-004
  - 验收：核验 aarch64/any 包元信息/签名/信任/许可证/hash，生成或比对仓库 DB/签名与目录一致。
  - 进展：2026-10-04｜逐个验证官方ARM包签名，核对PKGINFO及实际DB名称/版本/架构/文件名/SHA/嵌入签名；仅testing候选，不代表软件审核通过。
  - 证据：[本地实施与验证范围](local-testing.md)

- [ ] `SRV-A1-003` 离线签名与原子切版
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A1-005
  - 验收：只签署不可变元数据和直链，私钥不部署目录服务；stable须已审，原子切版/独占写入/失败不破坏旧目录。
  - 进展：2026-10-04｜首轮v2新目录签署成功，服务目录仅catalog/signature；stable切版/发布独占与完整恢复仍开放。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A1-004` 发布 verify 与完整性报告
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A1-003
  - 验收：开发/审核机核对完整ZIP及成员、包/DB签名/清单，目录服务部署不依赖包文件；报告artifact size/hash/链接与审核记录。
  - 进展：2026-10-04｜324包集合复核后封装成915458574字节ZIP，签名元数据177964字节；完整审核/verify CLI仍待补齐。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [x] `SRV-A1-005` 已签快照封装与直链目录的本地切片
  - 状态：已完成
  - 优先级：P0
  - 依赖：—
  - 验收：从已有验签快照生成完整ZIP；目录只含HTTPS直链/size/hash及成员表，准确字节签名，新release不覆盖；改包/危险文件/不安全链接拒绝。
  - 进展：2026-10-04｜完成：新目录/ZIP生成并实际客户端下载验证通过；通用新包准入和正式发布继续由A1原任务验收。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

## A2：只读目录与独立本地 HTTPS 文件服务

> 阶段状态：进行中

- [ ] `SRV-A2-003` 资源边界与失败矩阵
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A2-006
  - 验收：有界签名元数据/URL/路径/非法请求、8并发/时限/限日志；坏发布与原子切版/恢复测试通过，不含包目录磁盘满。
  - 进展：2026-10-04｜只发目录且包/ZIP/代理路径404、HTTP/HTTPS/发布16项主机测试通过；stable切版/长稳仍开放。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A2-004` 当前仓库内构建与持续部署服务
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A2-006、SRV-A2-007
  - 验收：validated配置分别管理catalog/files进程和数据目录，支持start/stop/status/restart；当前WSL持续运行，目录数据不含包，文件服务HTTPS。
  - 进展：2026-10-04｜双进程/双端口持续运行及restart/stop/start、角色health通过；通用部署/长稳验收尚未闭合。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A2-005` 真机访问本地服务与下载验证
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A2-004
  - 验收：真机通过两个配置端口请求签名目录与独立HTTPS链接，校验artifact/member hash及断线重试，不以localhost或模拟器替代。
  - 进展：2026-10-04｜NOTE新v2真机直链取得873MiB完整ZIP并验证/安装/缓存复用，Host开发CA仅Debug回环域；真实断线故障及LAN仍未证明。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [x] `SRV-A2-006` 只发元数据的testing目录服务
  - 状态：已完成
  - 优先级：P0
  - 依赖：SRV-A1-005
  - 验收：服务无需包文件夹即可验签/加载/持续提供catalog和sig/health；不提供包/ZIP/代理，坏签名/路径/URL拒绝，有界HTTP测试通过。
  - 进展：2026-10-04｜完成：当前WSL独立catalog进程运行；主机测试与真机请求通过，不含stable/生产部署。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [x] `SRV-A2-007` 独立Python HTTPS本地包文件夹
  - 状态：已完成
  - 优先级：P0
  - 依赖：—
  - 验收：只读专用ZIP目录、独立进程/端口/TLS，GET/HEAD/Range/ETag与错CA/越界/符号链接拒绝；不部署轻量服务器。
  - 进展：2026-10-04｜完成：HTTPS本地宿主持续运行，真实TLS/续传/路径测试和真机下载通过。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [x] `SRV-A2-008` 真机分离包流量与目录流量
  - 状态：已完成
  - 优先级：P0
  - 依赖：SRV-A2-006、SRV-A2-007、P6.1-014
  - 验收：实际客户端直接HTTPS下载完整ZIP并校验/安装，目录进程仅小元数据流量；缓存重装/离线卸载，终端仍内置。
  - 进展：2026-10-04｜完成：Chromium首次下载观测catalog 253287字节、files 636371384字节，真机完整循环通过；GitCode实链与应用审核不在本切片内。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

## A3：本地一款应用联调

> 阶段状态：进行中

- [ ] `SRV-A3-001` Mousepad 固定来源全旅程
  - 状态：进行中
  - 优先级：P0
  - 依赖：P6.1-009、SRV-A2-005
  - 验收：与P6.1/P6.3-002共同证明签名直链→直接下载→安装→编辑保存→正常关闭→卸载；目录服务器不传包。
  - 进展：2026-10-04｜新release chromium-mousepad-links-20261004两轮真机安装/离线卸载/缓存重装通过，基础网页有实像素；L0/GPU失败与完整审核仍开放（P6.3-010/002）。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A3-002` 版本切换与兼容拒绝
  - 状态：进行中
  - 优先级：P0
  - 依赖：SRV-A3-001
  - 验收：真机固定 release 不漂移，错误 runtime/未知 profile/旧 APK/缺包拒绝；源不可用不外部回退。
  - 进展：2026-10-04｜包服务运行时换源被拒绝；重启会话后固定源安装通过。运行中切版及缺包矩阵待验。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A3-003` 用户真实GitCode直链验收
  - 状态：待办
  - 优先级：P1
  - 依赖：SRV-A2-008
  - 验收：实际公开附件URL匿名/TLS/CDN重定向、size/hash/Range/失效链接和完整安装验证；不携带账户token或经过目录代理。
  - 进展：2026-10-04｜用户尚未提供真实GitCodeURL，当前本地直链通过不继承给公网。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

## A4：元数据保留、恢复与后续目录部署

> 阶段状态：未开始

- [ ] `SRV-A4-003` 签名轮换、撤回与备份恢复
  - 状态：待办
  - 优先级：P1
  - 依赖：SRV-A4-005
  - 验收：只备份签名元数据/公开信任及外部来源记录；既有信任授权密钥轮换、撤回和恢复，不承诺文件宿主永存/设备回滚。
  - 进展：2026-10-04｜目录信任轮换、撤回和备份恢复待实现。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A4-004` 本地闭环后的远端 HTTPS 部署与验收
  - 状态：延期
  - 优先级：P1
  - 依赖：SRV-A3-003、SRV-A4-003
  - 验收：用户另行安排后仅远端部署目录元数据HTTPS服务；不上传包、文件宿主或开发密钥，核验小量元数据流量/重启/限日志。
  - 进展：2026-10-04｜当前部署本地目录和独立文件服务；生产元数据 HTTPS 部署在用户安排后执行。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

- [ ] `SRV-A4-005` 元数据保留与直链失效恢复
  - 状态：待办
  - 优先级：P1
  - 依赖：SRV-A3-002
  - 验收：保留旧签名目录，失效URL/撤回可解释；新链接重新签署新release，不代理包；元数据日志/存储/流量有界。
  - 进展：2026-10-04｜元数据保留及失效链接恢复待实现。
  - 证据：[直链设计](plan.md)；[真机验证](../../docs/research/appcenter-direct-links-validation-20261004.md)

## A5：持续审核应用供给

> 阶段状态：未开始

- [ ] `SRV-A5-001` 逐款审核记录和发布准入
  - 状态：待办
  - 优先级：P1
  - 依赖：SRV-A3-001
  - 验收：只导入 Phase 6.3 对应具体版本的完成证据或显式测试候选；生产/测试集合隔离，缺审核不生产发布。
  - 进展：2026-10-03｜新规划条目，尚未实施。
  - 证据：—

- [ ] `SRV-A5-002` 共享依赖变更与应用回归
  - 状态：待办
  - 优先级：P1
  - 依赖：SRV-A5-001、SRV-A4-005
  - 验收：记录反向依赖影响，每次 runtime/共享库更新复测受影响已审应用；撤回/修复与本地缓存/下载峰值附原应用条目（不要求远端自存包）。
  - 进展：2026-10-03｜新规划条目，尚未实施。
  - 证据：—

## 阶段完成规则

A0～A5 分别满足 plan.md 的退出条件再标完成；失败/未证明内容写原条目。首个联调 MVP 不等于已部署生产，也不等于所有应用审核完成。
