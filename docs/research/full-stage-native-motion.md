# Full Stage 窗口交互的固件静态参考

> 更新：2026-11-03；输入为用户提供的20261001 OTA解包镜像。本记录只说明静态观察与实现参考，不代表设备运行、窗口手感或Gate通过。

## 问题与停止线

本轮只核对拖动目标与显示位姿是否分离、是否存在原生插值/追赶，以及选择期间如何沿原目标的延展平面计算坐标；不扩张到其它系统服务，不修改固件，不运行设备实验。找到可复用机制后停止；未恢复的配置值保持未知。

## 输入身份与工具范围

| 制品 | SHA-256 |
|---|---|
| `system_ext.img`内`/apex/com.pico.spatial.runtime_service.apex` | `aded7bbd2bf1d80bc64be2911b884dd5da9d0e0ef2e8e543490cf2e472a36a18` |
| APEX内`SpatialRuntimeService.apk` | `ceb6f12eb369e64778fadad6f53f408ca296995d98c8ac10f79dae77a279b9b9` |
| APK内`lib/arm64-v8a/libspatial-runtime.so` | `c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233` |

REA 6.8.0的只读doctor确认Codex注册一致，但该次调查无REA MCP；本机IDA batch因尚未接受许可证拒绝执行，未改配置或许可证。REA Ghidra首次导入在330秒启动预算内未完成，已结束并清理所属进程，不重复冷导入。本记录的函数观察来自原始ARM64指令、ELF重定位、字符串引用和Capstone反汇编；未把字符串存在、导出清单或超时当作运行证据。REA唯一成功的原生结果是`libspatial.eal.client.so`静态导出清单（SHA-256 `9028fa723235ac85513a2c15e7434e63f39cec88d67b1d1570cc12e1a0e99541`，Evidence `ev_8bb8ae2fd06b8bce27b6eb79edffb3b2af282af3b6a740fec84de7dae1552514`）；其21275条可见动态导出不覆盖隐藏/局部符号，也不能证明运行可达性，不能为下文局部反汇编结论背书。另以现有JADX 1.5.6查阅固件`pico-ext-framework.jar`和`pico-ext-services.jar`，反编译产物仅留项目临时目录，不入Git。

## 拖动：已确认的轨迹机制

原生类型字符串`spatial::interaction::internal::IncrementalTrajectoryCalculator`位于`libspatial-runtime.so`的`0x3c3f1e`；但0x9b0164起的Update经本轮RTTI/构造复核属于HandleRayPoseStabilizer，不能据邻近字符串归入窗口显示惯性。该输入稳定器包含`Update HELD -> DRAGGING`和`Update DRAGGING catchUp`日志引用。HELD阶段保持已保存的位姿，角度、角速度、位移或线速度超过对应配置阈值时进入DRAGGING。`0x9b04a0`起把配置追赶帧数N写入remaining；`0x9b0508`起在remaining大于0时计算`t = 1 - (remaining - 1) / max(N, 1)`，旋转使用四元数球面插值，位置使用线性插值，然后remaining逐帧减一。`0x9b0724`至`0x9b0750`可直接观察位置插值的减法、乘加和结果写回。

该输入稳定器的release分支清除阶段与remaining，日志为`Update released: prevPhase={} -> IDLE, dt={}`；本轮没有证据证明它提供松手后的惯性运动。N及四项阈值默认值现已恢复为3帧、0.6°、8°/s、5mm、0.12m/s，也未闭合原生窗口拖动如何选择该计算器及配置的完整调用链，因此不能把它称为已还原的系统窗口完整曲线。

`ApplySphericalDrag3D`所在函数从`0x9b2640`开始，更新保存的目标世界坐标；`0x9b2420`所在更新路径与其共用距离和手部运动计算。`0x9b2b08`起可观察设备帧时间转换、速度计算及增益应用。辅助函数`0xbf3050`按距离生成至少为1的增益，超过距离阈值时为`1 + slope * (distance - threshold)`；`0xbf308c`再按速度和帧时间计算另一增益。它们属于输入目标生成，本轮没有找到可直接移植为窗口显示层时间常数的55ms等固定值。

另一个确有位置lerp及旋转slerp的类型是`spatial::framework::follow_head::SmoothDelayDriver`：RTTI位于`0x10ddad8`，虚表指向`0x107b014`；`0x107b240`起按`max(位置差长度 * 0.5, 配置最小时间)`设置一次插值时长，`0x107b2e0`起按已过时间/时长插值。这属于头部跟随能力，不作为原生窗口拖动参数依据。

本项目可参考的结构是目标位姿与逐显示帧呈现分离，并对位置和旋转分别插值；本项目自选的响应时间和停止/释放阻尼收敛策略应明确作为拟真设计，不能宣称与原生窗口默认曲线相同。

## 选择期间：保存目标实体并求延展平面交点

`BeginDragSetting`函数`0x9b1a2c`在`0x9b1ad8`至`0x9b1aec`把按下时的目标SceneEntity保存到对象偏移`+0x1b8/+0x1c0`，并保存目标世界坐标。目标位置getter `0x9b32d8`读取`isSelect3D`标记`+0x1ad`：3D选择直接返回目标坐标；平面选择把保存的SceneEntity交给`0x9e50a0`。选择期更新调用点`0xbfc590`复用这个getter，未改用新的hover命中实体。

`0x9e50a0`从射线姿态建立方向，`0x9e5174`读取保存实体当前的世界位置和旋转，再由`0x9e5334`计算射线与该实体平面的交点。`0x9e5438`计算参数t，拒绝负t后在`0x9e544c`至`0x9e5460`写回`origin + t * direction`；观察范围没有窗口矩形边界裁剪。这支持原目标的无限延展平面投影，无需增大碰撞体。

保存的是目标实体身份，求交时读取实体当前变换；这不等于把世界平面永远冻结在按下位置。对缩放手势固定按下平面可作为本项目实现选择；对拖动则需明确输入求交平面与实际显示位姿的关系。普通Compose手势是否已让系统可见鼠标采用同一投影、SDK是否公开平面owner入口，本轮没有证明。

固件`android.view.SpaceView/SpaceViewImpl`、`SpaceInputManagerImpl`及`SpaceViewRootImplImpl`的有界检查未找到可供当前应用直接采用的鼠标平面锁定API；后者确实按`SpacePointerInfo.viewZRenderNodeId`定位真实AndroidComposeView及Attachment内容。此负面结果只覆盖已读包装层，不代表系统不存在其它内部接口。

## Host原生面板静态补充

SDK6.1.9 core classes.jar SHA-256为`2263b8e81ee15c4ca5387e5a8dd621ada5eeb4e9eaff6988c23d72a8097e997e`；所选固件`system.img`内`/system/framework/pico-ext-framework.jar` SHA-256为`b7337aa8926a0d232814c77ab570ba908e644ea4a3a47cf0f962b114a5c77deb`。普通javap/JADX静态观察确认：V2 attachment delegate仅传代理Entity位姿给ViewLink，不转发OpacityControllerComponent；实际ViewLink把内容加入Activity，与Stage共用ViewRoot，没有独立面板GPU提交API。legacy ViewAttachment有独立窗口，当前目标设备日志实际出现此路径，不能将V2说明覆盖所有后端。

Host在实际Compose绘制层记录并回放透明度；在已记录目标尺寸正文的draw中登记所在ViewRoot的硬件帧回调，主动使非零根区域失效，不再依赖零尺寸sentinel。SDK按key缓存构造size，当前仍用稳定key、自适应面板与正文声明尺寸，并按实际Stage像素预算统一正文/附属密度，保留独立的精确物理尺寸。更换key后的movableContent在本设备观察到正文重建，未采用该路径；业务状态不依赖跨SDK子Composition迁移。静态分析不替代最终像素、点击或播放器状态验证。

## 后续验收

本轮产品修改仍须由用户手测确认快速与慢速拖动、停止越过与收敛的手感、缩放半透明预览及恢复、跨越其它窗口时的鼠标平面与输入所有权。静态参考不证明系统最终光学合成，也不改变现有Release验收状态。

## 距离尺寸与鼠标球面修订

2026-11-03的追加静态调查已确认scaleType默认AUTOMATIC及DYNAMIC/FIXED枚举、DMM单位换算和部分worldScale读取；最终距离→物理尺寸函数仍未恢复。输入增益、双手缩放、hover的DistanceScale及调试网格均已区分，不能据其数值声称原生尺寸函数。制品身份、函数地址、工具边界及当前平方根近似见[距离补偿调查](full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)。

当前鼠标位置拖动改为绝对射线驱动、固定半径的球面旋转，显示惯性投回同一球面；缩放继续使用延展平面，手势3D路径保留。上述是针对用户反馈的项目修订，未把球面/平方根参数称为完整原生还原；Debug构建安装不代表动态体验通过。

## 手势径向默认增益

本轮进一步恢复ApplySphericalDrag3D的手部半径差、距离增益与速度增益，以及0x9ed528构造中的径向默认(a=0,w=1.7,M=2,b=1,k=2,threshold=0,slope=4)。产品ModelHandOrbit据此使用r += Δh × (1+4r) × [1+1/(1+exp(-2×exp(2v/1.7)))]，并维持8m上限与独立鼠标路径。输入设备位姿和dragAmount分开消费，实际坐标、运行配置及手感待用户确认；公式地址、构造链、输入转换和部署证据见[手势径向映射](full-stage-family-priority.md#手势径向映射)。该增益不是距离尺寸补偿函数，后者仍为项目平方根近似。

## 急停单向续滑与输入稳定器复核

当前已删除项目欠阻尼弹簧，保留55ms移动响应并在停止后单调追完显示误差，没有越过目标后的恢复力。55ms不是固件急停常数；原生窗口显示层停止参数仍未知。0x9b0164输入稳定器的三帧启动追赶与左右手构造参数、Host内部旗标适配及交付边界以[本轮静态记录](full-stage-contour-feather.md)为准。
