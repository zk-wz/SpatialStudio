# Full Stage默认生成位置与大小

2026-11-17产品规则修订：首页与控制面板初始放置现按[产品§2.1](../design/SPATIAL-DESKTOP.md#21-full-space首页与控制面板的初始位置)固定在场景正前方，使用原场景眼高，按用户随后复验调为深度2.25m、首页右移0.35m、控制窗左移1.2m；本篇下文的首页随头向生成仅为2026-11-04历史交付，不再作为当前首页合同。普通新应用的原生头向生成、像素米制/距离曲线依据仍有效，固件证据不改写。实施与未验项见[Plan§38](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#38-full-space首页与控制面板固定初始位置)。

> 更新：2026-11-04；P6-039；固件静态分析与Debug构建交付；已随后续鼠标及触控板版Debug保留数据仅安装，不构成头显或Release验收。

## 问题与范围

用户报告进入Full Stage后首页显得很远、大小与Shared Space不同，要求按Shared默认生成规则规定应用初始位置。已确认产品把新窗口统一设为1.2m宽、放在水平前方2.2m，首页另用1200×760dp，而Shared首页规格和Manifest为880×600dp。前者抹去不同窗口逻辑尺寸的物理差异，后者还改变布局宽高比；这些是静态差异，没有自行启动复现。

本轮只修首页和未保存位置的新应用的默认几何与位姿，不创建源PICO窗口，不增加PRoot/Smithay，不修改Guest buffer协议或系统设置；已摆放普通窗口继续按进程内Placement恢复，附属面板保留父窗定位，窗口列表仍有独立的固定物理宽度及侧方偏移。普通无caller/placement/special分类的系统默认链作为依据，未实现系统所有调用方相邻排布与避让策略。

## 系统生成位置

继续分析指定20261001 OTA的WorldSpace.apk（SHA-256 c722d1dd6b6443865a5ae28fa3efaf3f124ec8264536a8a1b69a59deb93dd8fa）及libworldspace.so（b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda）。REA 6.8.0使用IDA provider/Hex-Rays，并以原ARM64指令核对多浮点返回；不执行固件。补充基础库来自同一runtime APEX（SHA-256 aded7bbd2bf1d80bc64be2911b884dd5da9d0e0ef2e8e543490cf2e472a36a18）：其/lib64/libspatial.foundation.so为f02ae4ebc1100ab47623357843f895554b78d05573a612a478355f1d2b39c784；内部SpatialRuntimeService.apk为ceb6f12eb369e64778fadad6f53f408ca296995d98c8ac10f79dae77a279b9b9，APK内libspatial_client.so为3b9d0ef669ae91f46ff9af5f39155d11e3899eb272462e85d910faab26563448。APEX直接读取摘要已与提取件逐一比对；APK另有foundation a31ed09e…，不与APEX同名库混作同一制品。

onCreateSolveTransform 0x387948的普通fallback在0x388448调用solveDefaultCalledContainerTransform 0x390d7c。后者在0x390e28/0x390e3c读取头位置H和旋转Q，经getDefaultDistance 0x395120取得G_Container_Default_Distance（0x45c3f8静态值1.75m），0x390ed8–0x390ef4保存P=H+Q.rotate(0,0,-1)×d。不是固定Stage世界坐标，也不是仅取水平heading；俯仰由当前真实HMD位姿决定，没有另加固定高度偏移。特殊caller/placement/分类以及配置覆盖不据此泛化。

普通Planar的BaseContainer.getContainerWindowDragType 0x25e5f0返回1；getIsGravityDragType 0x385780仅type==0为true，所以默认旋转使用getContainerTargetRotation的非gravity分支。0x390ef8–0x390f68构造的pitch界限为30/15/-10/-30度，roll为50/30/-40/-70度，与既有ModelSpatialDrag.facing一致；0x3ac254只有gravity=true时才把两者权重清零。因此初始朝向复用原生角度权重，不能把普通Planar一律写成只转yaw。

## 初始尺寸与距离曲线

WindowContainer.create 0x30b9f8–0x30ba40与ContainerInfoComponent.getOriginalPhysicalSize 0x38526c读取实际像素尺寸，乘Utils.getDefaultFactor，并以0.5得到half extent；完整宽高不额外乘0.5。getDefaultFactor 0x42289c调用spatialpack::MeasureUtility.getPixel2MeterFactor(1.5,0)，当前基础实现忽略这两个float实参，不能仅凭传参1.5推导每像素米数。

SDK 6.1.9的SpatialViewContent公开convertPosition的View→空间路径使用SpaceView.pxToMeterWithScale(view,1)。固件SpaceViewImpl与基础库WindowHelper.GetPixelUnitDMMSizeInMeters使用同名persist.pixel.to.meter.ddm和persist.pixel.to.meter.density属性，比值的静态默认为.001/1.25=.0008m/px；这不是Android屏幕density，也不能把dp无条件当毫米。产品通过既有identity owner的公开位置转换，测量1024px跨度并除以1024获取当前基础比例，平移/中心偏移在差分中相消，不硬编码.0008或读隐藏系统属性；任意非identity owner的额外语义不在本轮核验范围。

WorldSpace根节点另使用S(d)=(.8×max(d,.5)+.1)/C，C的静态默认约.839；默认1.75m时S约1.78784。初始完整宽度W=Wpx×baseMetersPerPixel×S(1.75)，高度同理，后续[距离补偿](full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)继续使用S(d)/S(d0)，两者合成为Wpx×baseMetersPerPixel×S(d)，不重复施加倍率。C与默认距离的设备覆盖值未读取，不能宣称所有设备逐像素一致。

额外AndroidThirdPartyAppDefaultScale=.8不是普通SDK窗口的无条件倍率：SWIG字段getter/setter 0x3df5d4–0x3df618确认ContainerInfo的+0x40为mIsSpatialApp、+0x41为mIsSystem、+0x44为mAppOrientation；0x30bad4–0x30bb38只有!isSpatialApp且!isSystem且orientation==1才缩ContentRoot。Spatial SDK窗口跳过该分支，ContentRoot初值为(1,1,1)，产品没有再乘.8。

已核对[官方中文单位](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_单位.md)与[长度转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_长度单位转换.md)：Planar以dmm保持近似角尺寸，公开长度换算受worldScale影响。项目BOM6.1.9和知识线6.1相符；聚焦知识查询没有匹配节点，随后以官方页面、锁定公开API与用户固件交叉核实，不升级工具、不启动Editor/模拟器或运行实验。

## 产品规则与验证边界

ModelWindowPlacement统一默认1.75m及初始化尺寸倍率；ImmersiveScene从当前SpatialView公开差分取得基础换算；ModelWindow保留各自逻辑像素和宽高比，不再把每个应用强制成1.2m宽。ImmersiveWorkspace复用WindowContainerSpecs.LAUNCHER的880×600dp，上下界也由同一规格计算，不保留1200/760分母。

首页每次进入按当前有效追踪样本新建，不混用旧首页的像素密度/距离基准/scale；普通已保存位置和窗口列表继续恢复自身快照。未定位前root禁用，删除旧固定Stage行列坐标；就绪仍要求真实首页GPU首帧，未使用时间等待或默认原点冒充成功。放定后不持续跟随头部，拖动、缩放和输入都使用同一几何与root变换。

REA Evidence：默认距离ev_18acc0c21c710c156e19cd2998a0e4e5b8e97eb6132236c4b2e50b77f29f28d3；默认生成ev_02b1d8d338095b7f018f89c296d9d204dbeddf7691357f8beff949e40552bffc；基础因子入口ev_8629eb884577ada84b7708a6b870e47be47d78f07d7beaa0919516c0e2fb9320；原始half extent入口ev_d64f41d78634f457beb4ca5ae8de92ff9214f99c73b57cde2eab2bda84f9a8b8；距离倍率ev_fb42d93f8a2f8a645abca63ddc604a0a09292dc3e6e0643dc285485b7cc8579c。证据已导出，所属IDA会话已关闭；静态默认不等同当前设备配置或运行观察。

Debug构建、模块检查及规格源码编译通过，规格未执行；交付与摘要见[验证记录](device-validation-phase6.md#full-stage默认位置与尺寸静态修订)。待用户对照首页初始距离/宽高、不同尺寸应用的初始物理大小、抬头/低头进入时的落点，以及拖远/拉回后的尺寸连续性；调用方相邻布局、绝对物理标定、追踪恢复及性能仍未证明，P6-039保持开放。
