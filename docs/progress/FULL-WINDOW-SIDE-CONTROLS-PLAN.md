# Full Space 窗口右侧功能栏实施计划

依据[空间外壳设计](../design/SPATIAL-SHELL.md#full-space-窗口右侧功能栏)，同轮实现已有 Stage 窗口的右侧附件。不增加窗口容器、SDK 接口或输入权限。

1. 对照 Shared Space 的侧栏适用对象、收放状态、按钮语义和翻译贴边规则。Full Space 复用现有 Stage 面板、GPU 栅格和真实碰撞裁切，在折叠时只交付箭头命中范围。由同一真实鼠标命中或手眼注视命中驱动展开，保持原按钮点击路由。
2. 以源窗口为附件所有者。根据附属翻译当前实际面板变换定位右缘，缩放中撤掉功能栏交互，翻译退场后回到源窗。沿用 Shared Space 图标、颜色、间距和按钮顺序，接入 Full Space 的键盘、翻译、手势锁和拖拽滚动。
3. 进行差异、SpatialUI 样式、模块边界和 Debug 编译检查，保留数据仅安装。头显上由用户检查鼠标移入/移出、手眼免捏合展开与捏合执行，以及翻译显示、拖缩、分离、关闭后的贴边与回位。

## 2026-11-18 静态交付

工程沿用 Spatial BOM 6.1.9。官方中文索引当前标明 6.2，射线文档确认命中依赖真实碰撞体，空间悬停文档确认系统视觉悬停可在客户端进程之外完成。实现复用工程已有的 Stage 附件、碰撞及眼动路径。依据包括[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[射线命中](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)、[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)和[Shared 侧栏真机记录](../research/device-validation-phase6.md#侧栏单窗口基础重写)。

Full 使用一个稳定的面板栅格，关闭时把 Stage 碰撞裁为 24×40dp 箭头，展开到位后使用原工具组尺寸。按钮沿用 Shared 的透明底、白色常态、蓝色选中态和圆环。由现有面板 Surface 提供 PicoTheme 和非键盘焦点窗口属性。翻译面板换位时清除旧悬停和捕获。设置偏好、可见窗口和当前输入方式通过现有所有者接入。

Debug 组装、模块边界、差异及 TODO 静态检查通过，SpatialUI 规范检查 0 错误、0 警告。已保留数据，仅安装本地构建的 Debug 主 APK。头显未启动应用，鼠标、手眼、工具切换和翻译贴边待用户验证。

本地提交的源码快照及包含翻译拖缩实现的工作区均单独通过窗口模块 Debug 编译和边界检查。功能栏从附属面板的缩放状态恢复命中，拖缩实现随对应翻译改动维护。
