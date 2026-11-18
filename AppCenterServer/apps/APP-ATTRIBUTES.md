# 应用中心上架属性

按 `app.json` 的每条 `display` 维护一个桌面入口。套件按 `desktopId` 逐项填写。每个适用的开关填写明确的布尔值。开启时填写该项参数。分类和启动方式按该入口的真实用途填写。

```json
{
  "desktopId": "example.desktop",
  "name": "示例应用",
  "iconResource": "store_example",
  "summary": "文本编辑器",
  "description": "查看和编辑文本文件。",
  "usageInstructions": "",
  "translations": {"en": {"name": "Example", "summary": "Text editor"}},
  "attributes": {
    "categories": ["Utility"],
    "launch": {"backend": "native-wayland", "execOverride": ["/usr/bin/example"]},
    "windowResize": {"enabled": false},
    "backBehavior": {"enabled": false},
    "launchNotice": {"enabled": false},
    "resourceIntensive": false,
    "openFromCenter": true,
    "communityClient": false,
    "installationRequirements": {"enabled": false},
    "defaultFileHandler": {"enabled": false}
  }
}
```

| 属性 | 填写内容和生效范围 |
|---|---|
| `name`、`summary`、`description`、`notice`、`usageInstructions` | 卡片与详情文案。使用说明只填写用户明确提供或要求的内容。窗口标题可按入口另设。 |
| `iconResource` | APK drawable 名称。按图标规范提交源图和许可。卡片、详情及打开方式共用该绑定。 |
| `translations` | 按语言填写该入口的展示文案。启动提示译文使用同一语言记录的 `launchNotice`。 |
| `categories` | 使用标准类别。套件各入口可以不同。 |
| `launch` | Linux 入口填写 `backend` 和结构化 `execOverride` 数组。已注册宿主入口填写对应宿主后端。按需填写 `windowName`、`windowComment` 和 `guestIcon`，窗口名缺省取 `name`。平台终端使用宿主注册的固定启动入口。 |
| `windowResize.enabled` | 开启后以正文实际尺寸为基准等比缩放，维持客体渲染像素。填写准确的 `waylandAppId`。关闭时由应用协商尺寸。 |
| `backBehavior.enabled` | 开启后填写精确 `waylandAppIds` 和 `mode`，可用 `history-alt-left` 或 `history-browser-back`。客体 desktop 和用户声明优先。未声明时由 PICO 处理。 |
| `launchNotice.enabled` | 开启后填写 `text`。SpatialStudio 请求启动此入口时显示等待文案。关闭时各语言均隐藏。 |
| `resourceIntensive` | 体量或进程开销经确认的应用使用。每次 SpatialStudio 运行期间首次启动此入口时，后台确认系统仍限制子进程才提示。读取失败或超过 250 毫秒时跳过。 |
| `openFromCenter` | 控制已安装应用的商店「打开」操作，普通应用填 `true`。文件关联按文件处理器配置执行。 |
| `communityClient` | 确认发行方后填写。开启时在详情展示社区客户端来源。 |
| `installationRequirements.enabled` | 声明应用要求的 `minimumSystemVersion` 或 `prerequisites` 中的 `capability` 与 `minVersion`。客户端按入口处理版本不足。 |
| `defaultFileHandler.enabled` | 填写 `mimePrefixes` 及 `priority`，仅采用真实 desktop 支持的 MIME 类型。同一类型采用优先级数值较大的入口。用户明确选择优先。 |

融合版的入口属性指定固定渲染分辨率、等待提示、高开销和最低 Wine 版本。Firefox、Chromium 与 Blender 的配方声明高开销。发布清单决定哪些入口进入商店。

## Guest 启动适配

应用级配置写入同一配方的 `guestSetup`。Chromium 配方的 `chromiumFlags` 为系统浏览器配置和 Chromium/Electron 直接启动提供共用参数，显式参数优先。GIMP 的 `gimp.initialWindowSize` 与 `gimp.dockWindowHint` 指定受管初始尺寸和对话框行为。终端使用 `footInitialWindowSize`，mpv 使用 `mpvOptions`。需要标准 Guest 包装命令的配方填写 `wrappers` 的 `name` 和 `program`，LibreOffice 套件入口同时填写 `officeModule`。平台负责应用受管默认值、识别真实可执行文件及保留用户设置。

## 发布与验收

默认选择由 `apps/defaults.json` 指定，APK 与命令行生成器共用。客户端版本清单选择收录、安装包版本、预装、推荐顺序及审核状态。包来源、依赖及构建材料由配方事务记录和版本锁指定。实际窗口尺寸、位置、焦点、布局和置顶状态由运行时及用户控制。

生成后按精确 desktopId 和包身份核对名称、图标、语言、参数、窗口和返回行为、关联优先级以及提示开关。只涉及客户端展示、启动反馈或宿主管理策略时构建 APK。实际包内容变化时按版本锁和完整合集流程发布。新增属性时同步本表、配方、生成器、客户端消费和验收说明。[应用配方协作约定](AGENTS.md) · [图标规范](../../SpatialStudio/app/src/main/assets/store-icons/AGENTS.md) · [配方说明](README.md)
