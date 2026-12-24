# Termius Linux ARM64 供给核验

[应用与系统工具](README.md)

2026-10-22，当前公开下载中未找到可供 SpatialStudio 原生运行的 Termius Linux ARM64 包。官网 DEB 和官方 Snap 的当前版本均为10.2.1，架构均为amd64；安装与上架前提不满足，本轮未生成配方、修改应用中心、操作设备或构建APK。此结论只覆盖公开供给，不宣称厂商内部不存在ARM64构建。

## 来源与实际结果

| 来源 | 核验方法 | 结果 |
|---|---|---|
| [官方Linux下载页](https://termius.com/download/linux) | 读取实际下载链接 | 仅列DEB与Snap，无Linux ARM64选择 |
| [官网DEB入口](https://www.termius.com/download/linux/Termius.deb) | 跟随重定向，以HTTP Range读取包头并解开control归档 | Package为termius-app，Version为10.2.1，Architecture为amd64 |
| [官方Snap](https://snapcraft.io/termius-app) | 读取页面channelMap和[Snap信息接口](https://api.snapcraft.io/v2/snaps/info/termius-app) | 仅amd64的latest/stable，版本10.2.1，revision272 |
| [厂商Linux更新清单](https://autoupdate.termius.com/linux/latest-linux.yml) | 直接读取YAML | 仍指向10.1.3的amd64 DEB；不是当前官网版本 |

官网DEB入口最终指向`https://download.termius.com/linux/Termius.deb`。直接请求该地址曾返回403，通过官网入口并携带浏览器User-Agent取得206及前65536字节，包头足以解析控制字段；未下载完整包，因此未记录完整包hash、签名或许可授权结论。Snap接口请求分别携带amd64与arm64请求头时都返回amd64的channel-map，判定依据为响应内的真实架构字段及页面完整架构列表，不能把arm64请求成功当成存在该架构制品。

可复查Snap架构列表：

```bash
curl --fail --silent --show-error -H 'Snap-Device-Series: 16' https://api.snapcraft.io/v2/snaps/info/termius-app | python3 -c 'import json,sys; d=json.load(sys.stdin); print([(x["version"], x["channel"]["architecture"], x["channel"]["name"]) for x in d["channel-map"]])'
```

## 当前架构与停止线

SpatialStudio的Guest为AArch64；当前amd64桌面程序不能原生执行。PRoot不承担CPU指令翻译。达到来源核验停止线后结束安装尝试，不扩展为x86模拟、Android应用接入或替换厂商运行时。只有取得厂商可核验的Linux ARM64制品，才恢复许可、完整依赖、签名供给、Debug真机验证及应用中心接入。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持既有ARM64运行架构 | 当前供给只有amd64桌面程序 |
| PRoot | 不改：不增加CPU指令翻译 | PRoot不能把amd64程序转为AArch64 |
| Linux公共环境 | 不改：不安装架构不匹配的依赖 | 增加依赖不能改变主程序架构 |
| 共享平台 | 不改：不修改窗口与GPU路径 | 尚未进入应用启动与呈现阶段 |
| 应用自身 | 待查：取得官方Linux ARM64包后再接入 | 当前公开DEB与Snap均只有amd64 |

本轮为主机侧供给核验，未取得Termius真机运行、GPU、输入、SSH连接或头显体验证据；应用审核及G0～G6状态不变，Android Release不在本轮范围。

