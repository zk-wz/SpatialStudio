# Shared 首页重做实施 Plan

[首页、导航与工具](README.md)

目标与用户操作依照[空间桌面 §2.0](../../design/desktop/experience/first-run.md#20-shared-space-入口与首页)。沿用现有 `launcher` Planar 主窗和 Full Stage 实现，不更改引导、窗口所有权或启动校验。

按[首页与应用中心入口](../../design/desktop/experience/first-run.md#20-shared-space-入口与首页)将原 AppImage 选择器迁到两种空间共用的列表顶栏，接入管理弹窗，在首页展示网址并提供复制图标。静态检查和 Debug 安装后，由用户分别检查两种空间的选择、取消及安装结果，核对刷新按钮与列表右边缘对齐、左侧圆圈加号打开「自行安装」、点击首页网址无动作、两个复制按钮各自复制完整网址。

按[首页布局](../../design/desktop/experience/first-run.md#20-shared-space-入口与首页)移除固定文件管理器按钮，按正文高度在可见分区间均分余量，仅复制图标可点击。以 880 × 600 dp 主窗核对正文高度，手动检查默认字号无需滚动、沉浸入口可点击、两条引导网址和复制按钮完整可见、底部与左右等距，鼠标移到网址及旁边空白均无大块高亮。

1. 同步两种语言下的应用显示名，覆盖启动器、通知、Full 引导、播放器、目录配方与 Guest 桌面入口；保留软件 ID、文件关联和路径。「接下来」与「探索新应用」继续按[有效设计](../../design/desktop/experience/first-run.md#20-shared-space-入口与首页)的历史分界切换，数据与业务动作不变。
2. 保留主卡原生薄玻璃，在插画区内布置单个 [Portal](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-portal-component/index.html)。以 Shared 平面窗口的二维原点转换到开口坐标空间，不用立体视图的前沿定位；开口后方布置三扇窗，保持相邻包络分离。内侧用中性浅灰布景，不启用实验背景模式。
3. 开口和透明命中面共用尺寸、上下居中；圆弧按实测宽高构建。默认摆位保留左后终端、右上文件窗和偏下编辑器。表面下沿常驻显示「点击进入沉浸空间」，复用左侧按钮字号，移除提示文字的悬停分组和浮入淡出动画，不增加胶囊或高亮框。鼠标与键盘继续驱动 Portal 内模型的独立位移，检查全程包络分离；Shared 纯注视不申请追踪权限。
   - 3D 所有权只属于可见 Shared 首页。切页、WindowContainer 停止或交接给系统打开 Full Stage 时卸载，禁用 Portal 并释放实体和资源。切换取消或失败后，只在可见首页保留或恢复。验证从同一首页切到其他标签、停留、返回，核对释放与重建。有安全测试条件时验证一次 Full 进出期间没有首页场景。
4. 复查 Shared 四标签及共用组件。系统根磨砂和 TabBar 继续使用原生实现；用 [ColorScheme 6.2.8](https://developer.picoxr.com/spatial-api/6.2.8/spatialui/design/com.pico.spatial.ui.design/-color-scheme/index.html) 的语义角色替代 Shared 次按钮、危险操作、文字、导航图标和目录卡的固定色，保留 Full 栅格呈现分支。SDK 的 [zOffset](https://developer.picoxr.com/spatial-api/6.2.8/spatialui/foundation/com.pico.spatial.ui.foundation.layout/z-offset.html) 可以按状态驱动真实深度，但 [6.2.8 原生悬停 DSL](https://developer.picoxr.com/spatial-api/6.2.8/spatialui/foundation/com.pico.spatial.ui.foundation.hover/-spatial-hover-effect-scope/index.html) 的位移仅有 X、Y，注视状态在系统进程，不将视觉放大冒充 Z 轴上浮。
5. 删除首页头部的旧切换按钮。使用同一工作区事务：直接入场只允许空窗口登记，有窗口或准备期间出现窗口时复用原关闭确认；保留切换中与包事务、启动占用禁用状态。Full 退出确认不变。
6. 验证默认主窗右侧的三层遮挡、下方填充、提示文字预留及左侧控制不受影响；佩戴时以主卡表面文字为参考，正视及轻微侧看确认最前的文件窗也在玻璃后方且仍清晰可见，再验证未聚焦、悬停及移开后提示始终可见，并检查命中区内外及沉浸入口原事务。单视野截图不能代替双眼深度验收。
7. 按[Shared 主窗与侧栏设计](../../design/desktop/experience/first-run.md#20-shared-space-入口与首页)把成品主窗大小固定在现有默认规格，保持原生容器；设置分区按侧栏顺序上下切换，两处侧栏共用原生条目和对称内边距。核对主窗默认和越界尺寸请求、设置上下两个方向及侧栏画面；首次引导、外部窗口与 Full 不参与该调整。

## Shared 与 Full 共用设置

按[设置交互设计](../../design/desktop/experience/spaces.md#22-full-space-入场与独立功能窗口)整理通用和输入页。只读参考 BS4 Pico 的原生分段控件及百分比行；这里沿已有原生滑块适配器交付同样的横向档位布局，保留拖动结束才写入设置、失败还原及重启提示。Wayland 目前只接受 100%、125%、150%，不为扩档改变倍率协议。验证中英文横排、三档保存、重复选择不新增重启提示、两空间键盘及输入法原有选项不变。

## 点击沉浸空间入口时展开三窗

按[Shared 首页设计](../../design/desktop/experience/first-run.md#20-shared-space-入口与首页)在原点击入口驱动已有三维展开，与 Full 入场准备并行。复用动画实际完成事件，已展开时直接交接。首页离开可见范围时结束等待并释放 Portal。保持准备完成后重新检查开放窗口，再沿既有 SDK Stage 导航及真实首帧交接。减弱动态时直接继续切换，确认取消或入场失败后恢复首页姿态。

静态核对普通点击、已有窗口、准备期间新窗口、页面离开和减弱动态路径，组装 Debug 并仅安装。佩戴后手测纯注视仅显示文字、眼手捏合后先看到三窗展开再入场，以及有窗口时取消确认后回到首页。

