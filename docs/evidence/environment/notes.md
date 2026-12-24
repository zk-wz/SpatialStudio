# 便签本、撕页与首次放置

[场景、透视与小组件](README.md)

## 便签玻璃通透、抓取朝向与自动翻盖

用户在头显看到透过盖板的背景和降分辨率的网格感，未看出明显折射；单手捏住移动时希望正面跟随用户，视线扫过则翻盖过于频繁。这确认到了本体和透光可见，不代表已测得滤波、折射或持续运行性能，也未确认出纸。[修订与一次头显复验](../../plans/environment/widgets/notes.md#盖板画质抓取朝向与视觉停留)

用户随后确认新版磨砂质感符合预期，但反馈模型内纸观感差、环境折射不易辨认，且自动翻盖偏快、角标常亮。此结果支持保留现有磨砂；不能由此证明一定是纸面拓扑导致，也不等于真实房间的像素被折射或已有性能测量。[修订与手测](../../plans/environment/widgets/notes.md#便签内页视线时序与初始摆位)

用户继续反馈头动时透过盖板的背景跟随不紧，填写窗底色看起来完全透明；希望捏住本体时收缩更明显，模型原生尺寸再小一些。旧实现对双眼背景的所有捕捉请求统一限为至少相隔 33.3 ms，这证实了应用有额外等待，不等于量得头显端到端延迟或已定位 SDK 开销。[修订及手测边界](../../plans/environment/widgets/panels.md#头动透光跟随填写窗与原生尺寸)

用户确认磨砂观感可以接受；从本体向上看已翻起的盖板时会意外合盖，填写窗出现但无法填写，四角和底栏比其他窗口大，未看到期望的本体与面板夹角。[边界和复验步骤](../../plans/environment/widgets/panels.md#盖板命中与随本填写面板)。这次反馈未确认端到端捕捉时延或撕页出纸。

用户复验确认新放置有转角，但拖动一次角度就消失；填写面板及看到的角标、底栏仍偏大。输入一度不可用，随后能输入；点确定后提示便签本未能显示，从应用中心仍能放出。头动透光滞后已不明显，但背景持续闪烁。本次只读 Debug 既有事件：2026-11-28 08:58:23 UTC 的 `model_placement` 为 `IllegalStateException`，源码位置 `WidgetDeskNoteRig.kt:86` 正是新播放器的 `controller.valid` 检查；没有启动应用重现。此证据定位到了播放失败，不足以证明 GPU 闪烁原因、键盘稳定性或帧耗。[处理和手测](../../plans/environment/widgets/panels.md#填写窗尺度拖动转角撕页与磨砂稳定性)

用户在头显反馈独立便签页偏小，正文贴着顶端蓝线，部分缩放下穿入蓝带；导航球局部泛光观感可接受，但缺少原有绕转，设置图标细碎。本次反馈未量化亮度，也不算修订版的排版、动效或输入验收。

用户在头显看到便签合盖静止时的磨砂观感可接受，但晃头时纸面在盖内上下左右滑动；日历在头显翻页有卡顿，而作者在 Blender 播放同一动作流畅。这是两项用户观察，不等于量出采集延迟或定位到骨骼性能。[本轮改动及验收边界](../../plans/environment/widgets/notes.md#交付与真机验收)。

本轮 Debug 保留数据安装，未启动 SpatialStudio 或打开测试窗口。Swan 上用独立 Android 进程执行三组构造的 ClipData 样本：普通命令与标点原样回显、标记敏感或仅含 URI/Intent 的内容不收录、富文本只保留与原文字对应的强调；均通过。测试没有读取或写入系统剪贴板。盖板头动、翻月帧时及新面板的头显观感未验证。

## 便签本显示后的场景捕捉回调闪退

2026-11-28 用户复验已看到便签本，数秒后应用退出。只读 `logcat -b crash -d`、故障进程现有 logcat 和 `dumpsys activity exit-info com.zkwz.spatialstudio`：11:56:52.989 和 11:56:53.014 先后创建两个 `SceneCaptureComponent`，11:56:53 主线程因 `JNI ERROR: jobject is an invalid global reference (deleted reference)` 收到 SIGABRT，退出原因为 `APP CRASH(NATIVE)`。调用栈经 `SceneCaptureSystemClient::OnUpdate → SceneCaptureUtils::invokeCaptureCallback → onFoundationJNICallback → CallVoidMethodV`。与上次放置阶段动作查找失败不同；栈未说明具体哪个任务首次释放了引用。

代码对左右眼的离屏纹理初始化与滤波使用了带 Java 完成回调的材质绘制。修订保留双眼真实场景、折射与滤波，将低通合入盖板材质，场景捕捉只调用不注册完成回调的 `captureSceneOnce()`。本次不重放崩溃。用户确认的是上一版能显示模型，未确认新路径的稳定性、滤波画质或撕页。[实施与手测](../../plans/environment/widgets/notes.md#便签本显示后闪退)

## 便签本放置时读错撕页动作来源

2026-11-28 用户在「小组件」放置便签本，未见模型，同时看到便签专属提示和通用模型提示。只读现有 Debug `files/logs/events-0.jsonl` 与进程 logcat：02:11:47、02:13:05（头显本地时间）各有一次 `model_placement / IllegalStateException`。第二次操作中，02:13:05.282 已解析 `/ActivePaper/Skeleton/TearOff`，.288 报告模型已载入，.289 在子实体创建 `AnimationResourceLibraryComponent`；此独立 USD 仅生成 Transform 和动画库，没有蒙皮播放目标。随即销毁该层级，.293 报业务失败。缺少可选 blend shape 权重的警告后导入已完成，不据此归因为资产损坏。

在 Spatial BOM 6.2.8 下，`findSkeletonRootEntity` 查的是能播放蒙皮的目标，不是能提供动作的资源库。修订分别从撕页源资产的库读取动作、从可见资产的骨架播放动作；错误提示只由操作所有者发送。用户随后确认便签本可见，但出现独立的渲染崩溃；未验证出纸。[便签实施 Plan](../../plans/environment/widgets/notes.md#便签本未能显示)

---

[前篇：物品恢复、桌面道具与声环](objects.md) · [后篇：沉浸入场、跟踪与切换失败](entry.md)
