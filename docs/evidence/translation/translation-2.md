# 翻译面板与独立窗口（2）

[窗口翻译与输入焦点](README.md)

## 翻译右下缩放输入并入主体

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing不变。最终Debug APK SHA-256为a940208f202a6b1761808d4cec4daa45c20568a3631f6c23ff03ca68f90e0f8a，覆盖安装保留应用数据、rootfs和Linux home，专项前后设备base.apk摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户明确要求右下缩放不再属于另一个subwindow。本轮已删除TranslationResizeHandle及其独立Augment：缩放绘制、22.4dp命中节点、输入框和右上两键均属于唯一主翻译Augment。通过主SDK Window.Callback仅捕获从主体角落实际boundsInWindow开始的手势，不再创建透明输入窗；非角落手势仍交给原委托。与同版官方Augment的公开TopLeft/offset及Android MotionEvent.getX/Y视图局部坐标契约对照，首次DOWN将当前顶边锁存到会话topDp，后续固定主窗左上角，宽高按位移一比一改变，UP不再重新居中；尺寸变化不再改变接收事件的局部原点。原因及正式接口链接见[当前缩放分析](../../research/apps/translation.md#缩放抽搐的原因与修复)。

默认面板仍居中、向使用者折入20°；用户手动调整后保留固定顶边和宽高，替换内容/配置重建不复位，真正关闭才重置。侧栏X/Z继续按主体右缘外8dp定位，Y跟随手动调整后的主体中心。27dp透明扩展及顶边齐平的右上两键保持同窗，独立翻译窗仍由系统窗口控制缩放。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :translation:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`，translation11项、窗口173项、app132项，共315项JVM无失败/跳过。回归覆盖一比一缩放、固定输入原点、侧栏纵向中心和快捷键保留topDp、关闭清理topDp；TranslationPanel及WindowSideControls样式0错误/0警告。

真机只运行一次既有TranslationResizeDeviceTest目标方法，6.329秒、OK(1 test)，使用一个自有文件源窗及其分离翻译窗，未增加图形矩阵或开关循环。输入、关闭、分离和缩放标记得到同一个WindowInspector根，源Activity没有45×45px独立根；角落热区实际44.8×44.8px。初始外窗694×896px，主体640px、右侧透明扩展54px，实际侧栏初始offset=(616,0,224)px不变。

| 操作 | 主面板外窗实际px | 主窗offset与输入归属 |
|---|---|---|
| 微移dx=2、dy=2 | 696×898 | (0,−448,0)px，同一主窗口 |
| 同坐标停住三次 | 始终696×898 | 主窗offset不变 |
| 放大dx=80、dy=50 | 774×946 | 主窗offset不变 |
| 缩小dx=−10、dy=−8 | 684×888 | 主窗offset不变 |
| 松手 | 保持684×888 | 主窗offset仍不变，不重新居中 |

每项等待真实目标外窗尺寸及硬件frame-commit，编辑器持续显示且草稿不变，原父窗高度不变；最终实际View图已检查，缩放线标直接位于白色主体右下角。两键顶边连续、下方扩展透明、空选区静默、触摸分离、尺寸复用、附属优先及独立窗聚焦同一用例继续通过。结束仅关闭自有窗口、恢复临时语言默认值，清理测试APK、远端/本地图片与冻结安装副本，保留脱敏日志。证据证明主体内输入和固定原点，不扩大为全部头显实鼠/射线光学手感、网络服务或性能验收。

## 翻译右上凸出区域顶边齐平

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Debug APK SHA-256为1a8e983a22b4012ddcf57100764697601f1295685ea946527fd706ed3de7a605，覆盖安装保留应用数据、rootfs和Linux home，真机专项前后base.apk摘要一致。Android Release不在本轮范围，G0～G6及应用审核状态不变。

按用户明确要求删除两键区域的10dp顶部偏移，将凸出区域顶边与主面板顶边对齐；同时把附属主体相接处的右上角改为平直，避免原主体圆角在顶边连接处留下凹口。外侧圆角、独立窗口原圆角、27dp透明扩展和侧栏8dp位置不变。

`:app:assembleDebug :app:assembleDebugAndroidTest checkModuleBoundaries`通过，TranslationPanel样式0错误/0警告。仅运行一个既有Android目标方法，参数`-e translationChecks routing`跳过已通过的缩放注入；一个自有源窗及其分离窗，4.938秒、OK(1 test)。同一个SDK根的顶部y=0、主体/按钮连接两侧均为白色，右侧窄条从y=112px（56dp）起逐像素透明；实际694×896px View图确认凸出区域与主体齐平且没有凹口。按钮坐标触摸分离、实际箭头原offset、空选区静默及窗口复用/聚焦继续通过，不重跑服务网络或缩放矩阵。

结束关闭本轮自有窗口、恢复临时语言默认值、移除测试APK、远端/本地图片及冻结APK副本；用户数据保留。证据为产品实际View像素与系统位置，头显最终光学/射线范围沿既有未证明项，不将其扩大为全部体验验收。

---

[前篇：翻译面板与独立窗口（1）](translation.md) · [后篇：翻译控件、工具与快捷键（1）](buttons.md)
