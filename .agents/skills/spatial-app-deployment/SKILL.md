---
name: spatial-app-deployment
description: 为 SpatialStudio 接入图形应用或终端工具、修改启动适配、审核收录或修改共享部署契约，确定供给边界与验证范围。普通安装、启动、排查已接入应用及运行既有测试使用对应操作流程。
---

# SpatialStudio 应用接入与收录

## 适用任务与资源

新增应用配方或目录、改变wrapper/启动环境、审核应用收录，以及修改共享窗口或Host呈现路径时使用。
先读[应用共同契约](references/application-contract.md)；需要安排功能测试、共享模块回归或
APK Release验收时，再按[验证范围](references/validation-matrix.md)选择适用项。
应用包生成使用 `$spatial-app-builder`，每应用或套件只发布一个完整依赖tar.gz，客户端一次制品下载后安全解包安装；状态更新使用 `$spatial-todo-maintenance`。
涉及新的PICO接口或行为时使用 `$pico-spatial-sdk`；采集Debug窗口/像素时使用 `$spatial-device-debug`。

## 状态与部署目标

分别记录以下信息：

- 应用审核：`unverified`表示待管理员确认，`verified`表示管理员已确认指定版本及有效配置可用。
- 实现类型：Guest Linux应用复用Wayland链；Host能力随APK提供并承担其呈现/输入/生命周期契约。
- 分发配置：当前为本地目录服务与独立HTTPS文件服务，协议channel为`testing`。
- APK类型：Debug用于agent设备检查；Android Release签名、安装和验收按根AGENTS的独立流程。

“正式收录/部署应用”表示把管理员确认的应用加入当前应用中心服务器和客户端清单。
远端文件存储、服务通道切换和Android Release发布以用户明确指定的操作为准。
一个接入任务可以连续完成供给、用户验收和收录。

## 终端工具的管理类型

Vim、GCC、SSH、Make等shell工具以仅包管理条目加入应用中心开发栏目，支持安装和卸载，
显示禁用的“打开”按钮，不从卡片启动命令或终端。Vim即使有Terminal=true desktop也使用该类型。
已安装状态、版本与卸载目标来自实际pacman包；来自rootfs/overlay不等于APK内置不可卸载。
不伪造desktop、Exec或launch profile来绕过客户端限制。接入前确认配方和客户端能明确表达
仅包管理能力；缺少能力时单独记录实现任务，不把文档规则写成已经部署。
此类应用核对包事务、已装/未装/离线展示和禁用“打开”按钮，在终端验证代表性命令；
不要求产生GUI窗口，不启动SSH等服务端。依赖保护与卸载影响沿用共同事务契约。

imv等需要文件参数的图形应用也显示禁用的“打开”按钮，保留文件管理器关联启动与窗口身份。
由客户端版本清单的storeOpenPolicies按desktopId及包身份控制应用中心动作，不按名称特判。
已装时显示禁用的“打开”；未装时同时保留禁用的“打开”和可用的安装操作，离线不授予启动。
全部列表通过recommendationOrder维护：文件管理器和主浏览器优先，常用内容应用居中，
低频社交与Moonlight/VNC等进阶工具靠后。文件选择对话框属于应用/工具包能力，不另建独立应用卡片。

## 接入与确认

1. 在Phase 6.3新增或复用该应用的稳定TODO ID，初始未勾选，清单validation为unverified。
2. 锁定软件来源、包版本/签名/hash/许可、runtime及适用的启动profile；声明代表性用途和停止线。
   应用包由统一PackageService执行完整签名事务；可启动项采用APK固定的结构化argv，
   仅包管理项不声明启动命令。
3. 普通Guest应用核对实际安装、应用中心入口和代表性内容，保留相关版本与证据范围。
   修改共享协议、窗口、GPU或Host路径时，执行对应模块的针对性回归。
4. 管理员确认当前版本可用后，完成当前服务供给及客户端更新，标记verified并完成应用TODO。
   记录确认日期、适用版本/配置和已知限制。自动矩阵、GPU、性能、头显及APK Release各自注明结果。

管理员要求停止测试时，停止应用实验和设备补测，继续完成已授权的打包、部署、状态更新和提交。
主机打包/结构校验与应用功能测试分别说明；用户明确停止的检查不得以其它名称继续执行。
已确认的应用保持其完成状态；报告的新故障或有效配置的实质变化需重新评估对应范围。

## 适配与模块责任

- 软件安装事务归PackageService；本地身份和启动策略归app-catalog/runtime-supervisor；
  空间容器归spatial-window-host；Wayland/GPU协议归对应native模块。
- 应用适配按程序和结构化argv限定作用域，声明用途、影响和维护条件；不得扩散到全局环境。
  需要降低沙箱或其它保护时记录实际影响，由管理员确认该配置下的应用可用性。
  可用性确认不授予GPU或安全Gate通过结论。
- 必要的产品wrapper、环境配置和共享shim保留并维护；临时profile、探针及测试文件按实际归属清理。
  应用收录不把下载包自动加入基础rootfs，默认离线资产由专门任务维护。
- 签名、结构化启动、统一窗口呈现与用户数据保护遵守共同契约。不可满足的供给边界须明确报告。

## 共享呈现变更

新增共享字段、容器或独立Surface时追踪：定义者→传输→实际消费者→resize/recreate恢复→证据。
覆盖透明frame、内容圆角、自然尺寸/约束、输入坐标、父子/popup及关闭；媒体保持比例。
运行 `python3 .agents/skills/spatial-app-deployment/scripts/check-window-contract.py` 检查静态消费，
并按改动收集实际Surface证据；头显光学表现由用户目视确认。复用既有链的应用只核对适用契约
和已知限制，共享模块完整矩阵在所属任务维护。

## 交付与文档

报告当前版本、收录状态、部署位置、实际验证范围、已知限制、清理结果和提交。
正文直接保存当前配置、有效事实和必要复现命令，版本追溯使用Git。
