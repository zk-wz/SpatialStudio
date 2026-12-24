# Full Stage遮挡与羽化的固件静态依据

[图形、羽化与性能](README.md)

> 更新：2026-11-03；关联P6-039。用户已明确允许依据已知机制尽可能接近原生并直接实施；禁止动态测试。已完成自有低频遮挡实现，静态编译范围见下文，光学效果与性能仍待用户确认。

## 目标与当前故障

用户报告：窗口相互遮挡后，移动产生遮挡的窗口严重卡顿；当前窄边缘羽化与系统观感不符。目标分为面积阈值触发的整组半透明，以及低优先级对象挡在高优先级对象前方时的宽局部羽化；普通窗口、Augment和其它附属组件应复用同一关系注册能力，父子同组不互相遮挡。上述两类是用户描述的产品目标，不能直接当作已经恢复的系统分支条件。

替换前实现的静态问题已定位：ImmersiveScene.invalidateMasks每次清零lastMaskTime，拖动的逐帧ModelWindow.tick反复调用，绕过原100ms门控；ModelHitMask在遮罩变化时同步创建MeshResource和凸碰撞形状、替换组件并关闭旧资源；Native每条OcclusionMask消息直接render_current，重新走内容树导入、FBO合成、最终blit与Surface提交。已删除的实现中，“最多约10Hz”不符合实际调用链。多边形顶点的少量算术不是这里唯一或已量化的瓶颈，碰撞资源创建、重复内容合成、上传与同步都必须从热路径排除；本轮没有性能采样，不给出毫秒占比或已修复结论。

## 输入身份与方法

输入为用户指定20261001 OTA解包制品内的SpatialRuntime APEX；无需启动固件或连接设备。工具采用普通ELF解析、Capstone ARM64反汇编、公开声明javap及嵌入材质的SMOL-V静态解码和SPIR-V反汇编。SMOL-V解码只处理指令数据，没有执行目标shader。临时解码器来自SMOL-V上游输入，原始反编译与shader只留项目临时目录，不复制入Git。 解码输入为[SMOL-V上游](https://github.com/aras-p/smol-v)的source/smolv.cpp与smolv.h，本次实际SHA-256分别为9943033373b9d0f8d411477010f874c1f39efc73067aa2beacc78ed186e017e2与a4ef18392b5fed85844dec70c8fffe23b69ade92c8bea13e2986c97ad8872ca1；仅作为临时静态解码工具，不引入产品依赖。

| 制品 | SHA-256 |
|---|---|
| APEX中的libspatial-runtime.so | c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233 |
| APEX中的libspatial.engine.so | 88727ce2028ff5df9ec892bc3a90c8ddc18b41445cc6cfd1bfed7615a0fe881f |

应用了reverse-engineer-anything工作流并分开调查整窗透明与局部羽化。当前会话无REA MCP工具；既有注册/引擎限制见[前轮工具边界](../input/full-stage-native-motion.md#问题输入与工具)，未重复Ghidra冷导入、修改IDA许可证或安装引擎。以下为普通静态工具观察，不冒充REA Evidence或设备证据。

## 整窗遮挡透明

| 项目 | 此制品已确认的默认机制 | 边界 |
|---|---|---|
| 进入透明 | 遮挡统计比率达到0.35 | 还有DepthOccludedEnabled/DepthOcclusionType分支，不能把35%说成任意窗口的唯一条件 |
| 恢复 | 比率降到0.30，存在滞回 | 遮挡来源处于拖动时会把退出阈值改成进入阈值0.35 |
| 目标opacity | 透明状态0.5，恢复1.0 | 按渲染组整体应用，最终与另一透明来源取最小值 |
| 动画 | duration默认0.72；时间按秒解释时为720ms；Bezier控制点(0.3,0.2,0,1) | 更新按当前值向目标插值，中途反向不跳到端点；并未证明所有配置都不可覆盖 |
| 面积统计 | DepthHierarchy GPU深度统计，构造参数含64×32，异步回读计数并合并多来源遮挡 | 参数200用于像素计数门槛，不能解释为200ms；当前不是CPU逐帧裁边 |
| 时序 | runtime状态同步存在100000时钟单位门控，Android libc++微秒解释约为100ms | 不能把状态同步门控当成engine统计、动画和GPU羽化均固定10Hz |

可复核的地址包括：DepthHierarchyRenderer触发分支0x2fd48e4，阈值判断0x2fd4c24～0x2fd4c70，默认常量构造0x2fd4ab4；状态变更/动画起点0x2fe096c，构造0x2fdf944，Bezier更新0x2fd5000；DepthHierarchy构造0x2fe3094，异步结果0x2fe3588；getGroupRenderOpacity为0x2fcce58，prepare末尾0x2d7bdc0合并透明来源。runtime的DepthConflictResolveSystem起点0xfafcfc。地址仅对应上表明确摘要的制品，不能套到其它版本。

因此，“接近一半时整窗变半透明”的观察有系统机制依据；代码默认的进入面积阈值是35%，0.5是目标透明度，二者必须区分。整窗动画与面积统计分离，动画逐帧只更新opacity，不需要逐帧重建窗口或碰撞体。

## 局部羽化的实际渲染链

该制品的局部羽化链为渲染组深度关系→低分辨率caster轮廓扩边→可分离模糊→receiver按屏幕投影采样。圆弧观感来自近似圆形扩边与模糊；当前证据不支持用交集重心上的单个圆替代。普通模式与small变体并存，当前设备最终默认选择尚未证明。

| 阶段 | 静态恢复内容 |
|---|---|
| 深度关系 | DepthCheckCompute对显式pair读取同屏幕像素深度a、b，条件为b>0且a/b超过阈值；有既有结果时0.97，否则0.98；最多16纹理、128pair |
| 轮廓扩边 | DepthExpandEdgeCompute读取caster层，有效深度阈值1e-4；12个等角方向，按4、8、12、16、20、24、28像素搜索有效占据点；42/56像素额外搜索只填深度G，不置占据R |
| 普通遮罩 | 对应shader边界为256×224、RG16F；R存占据，G存深度 |
| 模糊顺序 | framegraph函数0x2fe2b08明确建图：Small PreExpand→Expand Edge→Blur V→Blur H；preexpand是否dispatch依模式分支，不能凭pass存在断言一定执行 |
| 模糊参数 | 普通H/V各43tap、半径21；V先H后，H最后对R作pow(R,2.5)；small H/V另有25tap/半径12及pow(R,1.5) |
| 最终合成 | 世界片段经centerClipFromWorldMatrix投影并翻转Y后采样caster羽化层R；每个caster贡献1-R×alphaByte/255，多caster贡献相乘；1/2caster有独立展开优化 |
| 资源复用 | 每个caster生成纹理数组层，多个receiver共享，不为每个被遮窗口重复生成同一个caster的模糊图 |

普通43tap的对称权重按偏移绝对值0～21依次为0.027369、0.027338、0.027245、0.027091、0.026877、0.026604、0.026274、0.025890、0.025453、0.024967、0.024435、0.023860、0.023246、0.022596、0.021915、0.021206、0.020474、0.019722、0.018955、0.018176、0.017390、0.016600。深度G的有效样本归一方式与占据R不同，若移植必须分别处理，不能只抄一个blur半径。

嵌入材质地址为DepthCheckCompute 0x412b38、DepthExpandEdgeCompute 0x429c55、DepthBlurHCompute 0x407cff、DepthBlurVCompute 0x40d43e。最终合成的明文shader在引擎VA0x22a707f附近。上述深度比率的producer单位/倒数约定尚未闭合，不能把2%直接写成世界空间2cm或固定碰撞厚度。

## 开销约束与移植停止线

按普通模式，一张256×224遮罩的两次43tap模糊约需4,931,584次纹理采样；这只是静态操作数，不是耗时或帧率证据。若项目选择10Hz生成，模糊部分约49,315,840次采样/秒/caster，扩边、深度统计、合成另计。多个receiver共享caster贴图时不重复这份生成成本；按receiver重复生成会随被遮窗口数量放大成本。native真实局部生成频率仍未知，不能把以上10Hz预算称为系统默认值。

整窗透明只消费低频统计和轻量opacity动画，不进入局部blur生成链。窗口主体、GPU内容目标、碰撞形状和业务组合应保持稳定；遮挡改变不能触发内容重新导入或合成，也不能重建凸体。静止内容需要更新效果时，使用已完成且尺寸/版本匹配的内容缓存作最终GPU呈现，不以遮罩提交伪造新Guest内容帧。

engine还存在按receiver优先级限制局部羽化的预算分支：calculateLowPriorityRenderGroups 0x2fd3754对启用深度羽化、非systemUI的receiver排序，超过5个的低优先对象会被标记并排除局部羽化，转入统一opacity路径。完整type/priority及豁免调用链尚未闭合；不能直接把“最多5个”写成所有对象无条件的硬限额。

## 组件关系注册契约

以下契约已由ModelOcclusionRegistry、ModelWindow及ModelPanelEntry实现，不宣称已从系统完整恢复父子策略。每个窗口或附属组件提供稳定participantId、稳定familyId、parentId、当前几何版本、可见状态，以及caster/receiver能力；familyId由真正的归属根继承，不能用临时PICO container ID或位置相近推断。Augment、Toolbar、Subwindow及嵌套Popup继承父family，组内不生成遮挡或局部羽化pair，避免子组件反过来淡化父窗。

注册返回有所有权的句柄，update/retire只接受当前generation；关闭、最小化、组件退出和重挂载精确清理。关系记录保存caster/receiver的稳定身份、类型、采样版本和当前状态；共享场景服务统一产生关系，窗口及组件通过同一接口消费，不各自创建遮挡ticker、碰撞或渲染资源。

关系评估与视觉动画分开调度；dirty只标记待评估，不能清零上次更新时间或绕过预算。面积透明、局部羽化分别拥有状态；焦点切换、实际相交、前后遮挡和多来源去重须按完整规则选择pair。组件family、渲染排序组、系统WindowGroup和engine RenderGroup不可以同名互换，当前证据没有证明它们完全一致。

## 当前SDK与1:1缺口

项目BOM为6.1.9。对本版本core、foundation、tracking、UI platform及UI foundation公开声明的有界查询，没有找到开启原生RenderGroup羽化、注册caster/receiver、读取系统深度/羽化纹理的受支持接口。VideoMaterial公开depthTest/depthWrite及ShaderGraphMaterial绑定，不等于拥有这些内部输入；DrawOrderGroup只负责排序。

公开HMDPose/EyePose只给位置与旋转，当前未找到FOV或centerClipFromWorldMatrix入口；SpatialView/Entity坐标转换不能当作透视矩阵。固件内部C++导出存在不代表普通应用可安全直调。官方[透明度说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_渲染_透明度.md)确认父子Entity透明度相乘，但不能证明原生Attachment会按同样方式消费代理Entity opacity，Host路径仍须尊重[已知显示层边界](../input/full-stage-native-motion.md#产品实施及证据边界)。

用户现已允许尽可能接近系统的应用实现，因此上述缺口不再阻塞实施。当前没有私自调用固件ABI或假定已恢复系统投影；整窗参数按已恢复默认值，局部采用下述明确的几何近似，不标为1:1。用户禁止动态测试的边界不变。

## 当前产品实现

单圆近似已移除，当前使用[GPU整组轮廓扩边与模糊](full-stage-contour-feather.md)。每个caster共享256×224贴图，采用普通固件的十二方向4～28纹素扩边、42/56仅补深度、纵横43tap/半径21及横向pow(R,2.5)。使用明确GPU pass和三张scratch，Host与Linux按透视矩阵消费同一caster轮廓，不按接收方重复模糊，无CPU像素回读或上传。

family是持久排序单位，创建和明确激活提升，悬停/移出不改变排序；低优先级前方对象遮住高优先级主体时整组羽化，另一方向按35%/30%、0.5与720ms整组渐隐。几何/成员/priority或观察点变化后随显示帧合并，保留30帧更新窗口，空闲复用，组内排除及注册实例所有权保持。最高主体立即清除旧遮罩。

Linux接口为v3 nativeFeatherMask，只传不可变GPU HardwareBuffer引用、SurfaceHandle及目标尺寸，检查FP16/256×224，现有EGL上下文导入后最终blit消费，不重合成Guest内容或伪造新帧。Host实际离屏层消费投影shader后，由独立Stage VideoMaterial呈现、按最高主体控制depthTest，SDK附件保留输入；控件视觉用64×64 GPU Surface，命中owner不变。完整资源所有权、预算、投影/FOV及alpha轮廓限制见[当前记录](full-stage-eight-frame-host.md)。

## 静态交付范围

当前交付、构建安装结果和用户手动确认范围见[本轮记录](full-stage-contour-feather.md#静态交付与手动确认)。本轮没有启动应用、执行主机/设备测试或性能采样，不继承旧单圆版本的任何运行绿标，实际图像、输入与帧率保持待验证。

