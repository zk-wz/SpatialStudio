# Typora 来源与供给核对

[应用验证](README.md)

2026-10-17核对官方Linux包索引，ARM64最新列出1.14.9-1；官网变更日志已出现1.14.10，但当前索引和明确版本ARM64下载入口仍为1.14.9。本次锁定1.14.9-1，不把变更日志版本当作已下载包身份。

## 官方授权与免费使用边界

[官方商店](https://store.typora.io/)提供15天试用，许可证为一次性购买，单用户最多同时激活三个环境。[购买FAQ](https://support.typora.io/purchase/#can-i-use-typora-for-free)另说明Linux或开发版持续更新可获得更长试用，但官方可缩短期限、限制功能或显示试用按钮；这不是永久免费且无激活提示的承诺。贡献者可向官方申请免费许可证或折扣，仍是授权，不是公开免激活版本。本次不购买、激活或重置试用。

[EULA](https://support.typora.io/License-Agreement/)第4.2.9项允许Linux重封装，但要求Typora全部程序、资源及脚本不被修改或删除；本配方无payload补丁，保留原始desktop和命令链接。第4.2.8项限制Beta/Trial评估期限，不能据旧beta曾免费推断现行长期使用许可。

## 锁定输入

| 项目 | 结果 |
|---|---|
| 官方索引 | https://downloads.typora.io/linux/Packages |
| 厂商包 | https://downloads.typora.io/linux/typora_1.14.9_arm64.deb |
| 身份 | typora 1.14.9-1，arm64 |
| 文件大小 | 95111692字节 |
| 包SHA-256 | 4574902b011f7d371680547f3f4e1427f7b8d66af6e9819c182d9bc8dc86002c，与官方索引一致 |
| 主程序 | usr/share/typora/Typora，AArch64 ELF |
| 主程序SHA-256 | 69bea39dea90541a262433311dc449b255303347f0f734dd77dc4bab4ae04fd8 |
| 入口 | typora.desktop，原始Exec为typora %U |
| 原生Wayland | [官方Linux指南](https://support.typora.io/Typora-on-Linux/#wayland)提供Ozone启动参数，当前设备运行待验证 |

标准签名包已生成，逐项核对415个厂商普通文件摘要及全部软链接，全部保持原样。服务器运行169项检查，7项跳过，其余通过；客户端目录82项、app 102项单测、22入口资源生成及模块边界通过。

## 本地签名发布

统一批次为typora-20261017-r1，匹配[客户端1.0.43](../../apps/client-versions/1.0.43.json)，包含377个包、20个完整合集和22个下载入口；合集构建逐项校验成员、签名数据库、SHA-256与gzip完整性。原应用包及签名字节保留，共享入口包提升为1.0.43-1。

Typora最终合集为typora-1.14.9-1-122cd61563c72ecb-aarch64.tar.gz，620537531字节，SHA-256为a3e3170aea4fec2c54006995542a045440e5d972d8e56a1838fee0f496514cdf；包含146个包及294个成员。目录与独立HTTPS文件服务使用本机配置，未上传远端存储。

用户已明确接受试用后付费；商店简介说明试用与激活要求，usageInstructions为空。Debug客户端已覆盖安装并保留原环境，目录返回clientVersion=1.0.43；Typora实际签名安装、版本、来源和图标检查通过，设备主ELF与官方摘要一致。基本编辑和保存通过，图形加速及管理员审核未完成，validation保持unverified。不提供清除或重置数据功能。

## 首次运行

Debug1.0.43正常应用中心入口返回Command:TimedOut，其含义为启动命令仍存活，初次快照早于Surface就绪。同一进程随后显示1000×875编辑器，标题、中文菜单及底栏正常，底栏明确显示“未激活”；输入后实际出现1539×1186保存对话框。全程只启动一次Typora实例，保存用例需要编辑器和对话框两个窗口；未修改程序或重复启动。

会话输出显示ANGLE无法取得系统EGL显示并退出GPU进程，实际frame_presented为L0；这只能证明软件呈现，不能标记GPU通过或兼容修复。未关闭图形加速或加入软件渲染参数，保留现有Wayland/ANGLE配置；图形初始化原因与产品可接受性仍开放，不以出窗完成审核。

未激活状态可编辑并保存受控文档，保存结果与输入一致。许可窗口实际显示“激活Typora”、购买、以后再说及输入序列号，不能满足完全无激活提示的要求；未输入许可证或凭据，未修改或重置试用。测试窗口与自有临时文档已清理，配置和试用状态保留。

