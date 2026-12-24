# 运行反馈、呈现与观察位置

[Full Stage 复用固件系统环境](README.md)

## SpatialStudio产品接入

Full常驻恢复面板增加“沉浸场景”页，复用原面板、窗口身份及输入路径，不引入独立关闭/最小化入口。app层持有固定目录、成品校验、缓存、最新请求和成功选择持久化；spatial-window-host只消费稳定场景描述和已核验文件，通过公开AssetBundle.load(FROM_STORAGE)与Entity.loadSuspend加载原模型。核对实际模型/环境光组件数、移除环境碰撞后，完整候选替换旧根；取消、失败及迟到请求不提交选择或覆盖当前环境，Stage退出销毁环境根。

预载归档与场景实例的生命期不同：`Entity.loadSuspend` 成功交付实例后即按 [SDK 6.2.8 `AssetBundle.close`](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-asset-bundle/close.html) 释放归档；已使用的模型、材质和灯光继续随实例存活。不要为避免重复读取本地归档而让同一预载句柄跟随整个 Stage。艺术馆真机的映射、组件、FOV 和宿主 PSS 证据见[同机对照](../../../evidence/scene/cost.md#同固件-shared-与-full-三窗艺术馆常驻内存)。

场景与rootfs/补丁共用[可写共享缓存](../../delivery/writable-resource-cache.md)，Debug与Release代码路径均先查校验后的私有及统一共享材料，缺失时按固定HTTPS取得并尝试写回；设置复用本机文件访问权限，按开关自动迁移完整材料并清理空闲副本，当前场景保留。原无代码base及静态splits作为Debug可选只读来源保留，普通安装不再强制部署；当前客户端的写回、授权及释放仍待用户手动验收，Release未构建或运行。

当前SDK公开检查范围未发现读取Shared Space全局沉浸度的接口；StageImmersionManager只管理当前Stage，不能据此继承Shared状态。用户已接受常驻Progressive Stage、初始100及0～100范围，透视时原生调节也可用；真实背景由实验性Portal PASSTHROUGH提供，环境在其目标世界中独立渐隐/渐显，窗口与输入保持原Scene owner。选景/清除不再切Mixed或重建Stage，已有系统比例保持；0%仍影响所有Stage实体，不宣称选择性豁免。API、资源寿命及未验范围见[常驻Stage与渐变](../full-stage-environment-mode.md)，中文llms仍不可达，已用知识图谱匹配资料、在线同版API和锁定制品核对。

产品Debug及模块边界构建通过，新增面板样式0错误/0警告，八景原始文件与主APK无场景负载静态校验通过；资源包base+11归档split与主应用已保留数据仅安装，主APK设备摘要一致。未自动启动或测试，具体交付摘要见[真机分册](../../../evidence/environment/scenes-2.md#full-stage官方场景选择静态交付)。

产品版运行尚待用户手动确认：首次选择后的真实准备进度和自动切换、重复选择缓存复用、准备中改选/取消、加载失败保留旧场景、退出再进恢复、系统部分透视及与Linux/Host窗口共存。独立Demo用户确认、供给匿名校验和产品静态构建分别记录，不相互代替。


## REA证据索引

| Evidence ID | 结论范围 |
|---|---|
| ev_096bfad3d5cd3bd7eebe4562eab21271067287af43131c31cfe7169aa6438e65 | SpatialSystemEnv.apk静态ZIP图及完整成员范围 |
| ev_7e7368493a997d93ffe55b0314870a6b336a8ce637ffeb8494d278fd94f529c3 | 上述APK成员原始清单 |
| ev_49d3bb56c12db5a7b524d23a1d57c66f832fcede36e4b631e54f630a14616c20 | HeiduMountain.bundle静态ZIP图 |
| ev_95e430fd568a3ccc1aa5e8ad568383e62809f2f06ac0cae9d9636add8e8b3b6d | 黑独山Bundle成员清单 |
| ev_2b6d86af6462b78d87aa4a4aee632c2b19499cc144ebae105b7797b5eaf78a84 | WorldSpace原生导出，不能据此宣称普通UID可调用内部环境接口 |

场景名、组件数、依赖闭包和DEX调用链来自对对应已校验成员的普通格式解析及apkanalyzer，明确区别于REA的归档Evidence。所有静态结论均不替代运行、最终头显观感、内存/性能、原Shared/Full工作区共存和Android Release验收。

## 产品版全黑与面板缺失反馈

2026-11-04，用户报告“打开后场景是纯黑的，所有面板也都没有出现”，标P6-040-I01待验证；发生在首次进入、选择后还是重开时尚待澄清。现有选择记录文件不存在，既有结构化日志只看到上次Full切换完成，未见场景准备/挂载事件；当前进程已因安装更新退出，logcat及crash缓冲为空，不能据此判定无崩溃或已有场景正常加载。未启动应用、复现、截图或执行运行测试。

环境挂载只等待SpatialView接入及本次有效定位，不再等待首页真实GPU帧；有保存选择时资源预载与模型实例化提前到进入Full之前完成，具体按[加载与画面保留](../full-stage-environment-loading.md)。未选场景时黑背景和全部面板消失仍分别定位，不能直接归咎于固件模型。并行Host帧管线及缓存改动保持，修订与最终运行结果分别记录。

- 问题记录：

    | 编号 | 状态 | 更新 | 问题与处理 | 证据 |
    |---|---|---|---|---|
    | `P6-040-I01` | 待验证 | 2026-11-05 | 问题：Full未选场景全黑且面板不可见；处理：现统一Progressive及实验透视Portal，入口预检背景、首页ready不等环境，移除选景重建；验证：Debug静态交付仅安装，运行待用户确认 | [常驻Stage交付](../../../evidence/environment/immersion.md#full常驻stage透视与场景渐变静态交付) |
    | `P6-040-I03` | 已解决 | 2026-11-04 | 问题：阳朔环境覆盖全部窗口；处理：环境绘制组使用远处参考；验证：用户确认当前遮挡已解决，未扩展为全部场景或性能Gate | [排序参考与用户反馈](../full-stage-environment-layering.md) |
    | `P6-040-I04` | 待验证 | 2026-11-05 | 问题：进入Full后加载前黑屏数秒，旧预载版用户复验仍失败；处理：透视Portal预检后进入Full，保存环境在透视下异步加载并渐显，环境不等首页GPU帧；验证：当前Debug仅安装，透视覆盖和原黑屏待用户手测 | [加载与透视过渡](../full-stage-environment-loading.md) |
    | `P6-040-I05` | 待验证 | 2026-11-05 | 问题：首次选景后原生沉浸度仍禁用；处理：用户接受始终Progressive及透视时也可调，统一入口并移除样式重建；验证：Debug静态交付后待用户复验 | [常驻Stage与渐变](../full-stage-environment-mode.md) |
    | `P6-040-I06` | 待验证 | 2026-11-05 | 问题：透视/虚拟往返曾退出Full；处理：移除选景的Stage重建与管理Activity交接，改同一Stage内透视/模型过渡，原退出事务保持；验证：先前只读记录有recreated，本轮静态交付不替代往返验收 | [常驻Stage与渐变](../full-stage-environment-mode.md) |
    | `P6-040-I07` | 待验证 | 2026-11-05 | 问题：往返闪现夏塔古道且缺少渐变；处理：用户接受常驻Progressive与透视时调节可用，新增透视Portal及环境专属650ms渐变，完整加载后显示，改选/取消保留可恢复资源；验证：Debug构建与仅安装后待用户手测，闪景身份及Portal最终画面未由静态证明 | [平滑过渡](../full-stage-environment-mode.md#双向切换闪景与平滑过渡评估) |
    | `P6-040-I09` | 受限 | 2026-11-05 | 问题：虚拟切回透视时系统当前沉浸度应重置100%，不保留此前比例；处理：已停止锁定尝试，确认公开6.1.9没有当前比例写入口，声明default=100仅打开时生效，不恢复Stage重建；验证：官方接口及锁定制品静态确认，未改运行代码/构建安装，自动重置未实现 | [当前比例写入边界](../full-stage-environment-mode.md#切回透视恢复100的接口边界) |

静态定位到UI源首次录制依赖被禁用SDK代理的dispatchDraw，而独立纹理提交又以sourceNode已有绘制列表为前提；子层失效也只请求提交旧树，不能保证发生新的录制。这是可遗漏首帧/内容更新的路径，不是已证明本次黑屏的唯一根因。修订让独立纹理在源已挂载、具有效尺寸且首次/失效时主动调用同一recordContent；挂载、尺寸及恢复显示请求一次内容帧，纯效果帧复用源，不增加时钟、全窗轮询、CPU读回或新窗口。

新增workspace_presentation的attached、hmd_sample/home_placement/home_frame/home_texture/ready状态转换，以及各源首次source_recorded和gpu_committed事件；不记录姿态、输入或正文，不以日志替代真实画面；环境现已解除对首页真实GPU帧的加载依赖。公开[ViewGroup绘制与失效接口](https://developer.android.com/reference/android/view/ViewGroup#dispatchDraw(android.graphics.Canvas))与锁定SpatialUI1.2.5的AndroidComposeView字节码支持此线程/绘制调用路径；官方中文llms仍不可达，使用在线6.1.9 SpatialView API及本地制品核对，未改SDK或依赖。

本轮没有保存的场景选择且日志未见场景准备/挂载，按首次进入路径修订；首次未选择时应保持透视；前版空背景是无条件100%关闭透视的错误，不能当作正常默认行为。源固件资源和GitCode供给不因此改写为故障，产品黑屏是否消除、其它场景和性能仍待用户复验。交付及摘要见[面板首帧修订](../../../evidence/environment/scenes-2.md#full-stage全黑与面板首帧修订)。

## 未选择场景时默认透视

用户已确认未选择虚拟场景时应显示真实环境并保留模型窗口。此前将Progressive设成0不能满足此要求：官方合同下0%会隐藏整个Stage实体，相关失败及Mixed入口证据见[当时交付](../../../evidence/environment/scenes.md#full未选场景恢复mixed入口静态修订)，不能改写为通过。当前按用户新接受的取舍，统一Progressive100并以透视Portal显示真实环境，透视时系统调节仍可用；资源准备、渐变及当前运行待验范围见[加载与透视过渡](../full-stage-environment-loading.md)。

## 按场景选择状态修正Full入口

无选择、保存选择及显式/恢复两个入口现在都采用同一种Stage样式；场景状态只决定透视或准备/渐显哪个完整模型，不再触发Mixed/Progressive重建。目录仍在后台初始化，入口只预约透视背景，下载及完整加载放在Full透视下进行；用户窗口、控件和输入不进入场景过渡子树。原Back/Shared确认和销毁事务保持，本轮静态交付与实际视觉验收分别记录，见[常驻Stage交付](../../../evidence/environment/immersion.md#full常驻stage透视与场景渐变静态交付)。

## 系统沉浸度与模型窗口分离验证

2026-11-04，用户报告调节沉浸度后环境与全部应用窗口同时消失，要求先用最小Demo验证环境与应用分开承载。现有产品窗口为Stage内模型实体，公开6.1.9接口未找到实体级沉浸度豁免；不把ModelComponent.isVisible或UI排序当成此能力。用户确认初版分离容器Demo可行，但指出原生UI不能代表产品；新版在关闭背景/底板的透明Volumetric WindowContainer内，用自建Entity、Mesh及VideoComponent承载A/B正文、按钮与拖动柄，沿用产品SurfaceRenderTexture/VideoMaterial/GPU输出原语，Stage仍只加载官方环境。操作与判断标准见[专项记录](../../workspace/full-space-container-immersion-demo.md)。底层仍是WindowContainer，没有证明原Stage内实体豁免或完整ModelWindow/Guest等效，不迁移产品或改退出通路；新版0%模型显示、纹理更新及实体输入分别待用户手测，静态交付不证明成功。

## 全部环境观看位置偏高

2026-11-04，用户明确停止沉浸度豁免方向的进一步尝试，转而报告进入Full后人在环境很高处，并确认所有场景相同。静态发现官方资源的原点附近地面低于模型零点约一个观看高度，而产品直接挂到Stage脚下零点；已在环境专属外层节点按当前Stage首次有效定位冻结一次眼高补偿，保留原Bundle、内部变换、比例和窗口/退出通路。源包围盒、原生加载回调Evidence、推断边界及手测项目见[高度修订](../full-stage-environment-placement.md)，不能将静态修订写成实际观感已通过。P6-040-I02保持待验证，选择性沉浸度和Volume替代不继续尝试。

2026-11-04，用户确认仅改窗口深度/公共偏置的版本在阳朔完全无效，所有窗口仍被环境覆盖。静态进一步追到投影距离平方及独立环境绘制组，第二版撤掉跨观察点偏置，并给全部环境模型/粒子的绘制组设置不可见远处参考，保留原模型和组内相对顺序；依据与限制见[环境与窗口层序](../full-stage-environment-layering.md)。用户随后确认该背景排序版遮挡已解决，P6-040-I03按原范围记录已解决；这份确认不自动覆盖本轮新Portal世界的最终层序，仍须手测。

---

[上一节：固件来源、场景与接入](sources.md)
