# 复用空间面板样式

## 选择组件

Full 中的管理主面板、设置窗、导航、侧栏、确认框、默认浮层、恢复面板和标题条共用窗口模块的 WorkspacePanelStyle 着色器。组件在 Shared 使用 SDK 原生窗口，在 Full 使用轻量磨砂背景。Full 控制面板、首页、设置正文及相关管理导航使用同一柔和灰色。设置分类悬浮在正文窗外左侧。

| 用途 | 调用入口 |
|---|---|
| 首页应用分类、设置分类 | ManagementNavigationAugment，经 WorkspaceAugment 按空间使用对应材质 |
| 通用附属面板 | WorkspaceAugment，保留enableMaterialBackground=true |
| 短确认对话框 | WorkspaceAlertDialog |
| 按锚点定位的弹层 | WorkspaceSpatialPopup，保留disableMaterialBackground=false |
| 顶部导航 | WorkspaceTabBar |
| 操作反馈 | WorkspaceSnackbarHost及其状态接口 |
| 自有正文底板 | Modifier.workspacePanelBackground(shape) |
| Canvas绘制的底板 | rememberWorkspacePanelBrush() |
| Full 导航半透明玻璃底板 | Modifier.workspaceClearGlassBackground(cornerRadius)，仅窗口模块内 |
| Full 全局系统提示胶囊 | Modifier.workspaceClearGlassBackground(cornerRadius, style = WorkspaceGlassStyle.NOTICE)，仅窗口模块内 |

调用方只负责内容、位置和形状，不复制颜色、透明度、颗粒代码或shader。明确关闭材质或具有独立业务底色的内容继续保留其原配置；文件管理器、翻译、播放器和Linux应用正文不是这套通用背景的替换范围。

## 给自有面板应用背景

```kotlin
import com.zkwz.spatialstudio.windowhost.workspacePanelBackground

Box(Modifier.workspacePanelBackground(RoundedCornerShape(20.dp))) {
    // 放置原有内容；文字和控件保持自己的前景及状态色。
}
```

省略shape时默认20dp圆角。此Modifier只绘制背景，不增加外层容器、裁剪、布局、命中或整体透明度。若内容需要裁剪，由组件按既有结构处理，背景与内容使用同一个形状。

在Shared的自定义窗口根使用时，先关闭该容器的系统玻璃：DefaultWindowContainer使用所属Activity的pico.spatial.windowcontainer.materialbackground=0，显式WindowContainer/Augment使用enableMaterialBackground=false。不能把此背景叠在系统玻璃上；已有WorkspaceAugment等适配器会自行选择模式，不需调用方关闭其材质选项。

## 在Canvas中复用

```kotlin
import com.zkwz.spatialstudio.windowhost.rememberWorkspacePanelBrush

val panelBrush = rememberWorkspacePanelBrush()
Canvas(modifier) {
    drawRoundRect(brush = panelBrush, cornerRadius = CornerRadius(radiusPx))
}
```

导航等自绘组件也必须调用该入口，不单独创建渐变或RuntimeShader。每个调用位置保留自己的程序和尺寸缓存，避免不同面板尺寸反复覆盖共享缓存。

## 调整统一外观

颜色与着色程序在 SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/WorkspacePanelStyle.kt 维护。通用冷灰色约 90.2% 不透明。Full 控制面板、首页、设置正文和相关管理导航约 88.6% 不透明，使用明度较低的灰色三段渐变。Full 导航工具栏、最小化牌扇及应用快捷区按明确视觉需求使用独立半透明玻璃配色，顶部/中部/底部基底不透明度约25.9%/18.8%/22.0%，叠加固定粗糙颗粒、柔和斜向高光及明暗圆角边沿；全局通知沿用同一玻璃着色器、颗粒、高光及边沿，改用烟灰蓝底色，顶部/中部/底部基底不透明度约66.7%/62.7%/64.7%，并用浅色文字与轻阴影增强可读性；其他面板继续使用原配色和颗粒强度。所有配色共用固定像素颗粒，文字与控件保持各自的透明度。

颗粒没有时间输入，不单独驱动刷新；没有场景采样、纹理输入、真实场景反射或背景模糊。它是用户接受的磨砂观感近似，不代表PICO系统玻璃或Vibrant等价实现。调整后对照主面板、侧栏/对话框、导航和标题条，重点检查色调一致、文字可读性、圆角及现有羽化；构建或安装不能代替实际观感确认。
