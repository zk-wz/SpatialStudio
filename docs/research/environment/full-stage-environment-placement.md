# Full Stage官方环境的观察点高度

[环境、透视与资源](README.md)

更新：2026-11-04；归属P6-040。用户要求停止选择性沉浸度的进一步尝试，转而处理进入Full后“人处在场景很高的位置”，并明确所有场景都一样。记录为P6-040-I02，状态待验证；用户未给出具体坐姿/站姿及数值，不据此假定每套环境有相同地面高度。当前仅静态分析、代码修订、Debug构建和仅安装，禁止Agent动态测试，Android Release不在范围。

## 静态事实

产品原路径在ImmersiveEnvironment完整加载、核对数量及去除碰撞后，直接scene.owner.addChild(loaded)。ImmersiveScene.owner是默认Entity，挂到Stage的SpatialView后未平移、旋转或缩放；没有发现额外负向高度或重复平移。项目BOM为SpatialStudio/gradle/libs.versions.toml中的6.1.9，匹配6.1官方容器指南规定Stage以进入时用户脚下为原点；公开[TransformComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)的position是父坐标系中的米制位置。

以已发布原始Bundle内scene.data的完整父子Transform和ModelComponent.m_Mesh.bounds合成模型坐标包围盒，原点附近的代表性表面如下；这些是源模型范围，不是设备画面或真实脚底测量。所有模型根均为位置0、旋转单位值、比例1，不能只看根节点为零就推断地面在零。

| 场景 | 代表性源几何 | 模型空间Y范围（米） |
|---|---|---|
| 极简黑 | 水平b_jijian_wall_01 | -1.6000～-1.6000 |
| 黑独山 | 脚下g_heidushan_dimian_03 | -1.7910～-1.6386 |
| 湖边别墅 | 原点附近m_hbbs_ditan_01_m地毯 | -1.3382～-1.3359 |

多场景地面低于原点约一个观看高度，与眼平面为素材观察原点一致；用户全部场景同时偏高，也与把观察原点直接当Stage脚底原点一致。这是修订依据，尚未完成WorldSpace完整坐标链及目标机复验，不能写成已证明唯一根因。不能用整景最低点对齐地面：天空、远山、地下及水面都可使全场包围盒远低于落脚区域；也不能从这些不同地面数值硬编码一个通用1.6m。

## 固件代码证据与限制

来源为20261001固件的SpatialSystemEnv.apk，SHA-256为24ab81b7ea0affa7157f74cd19c5c38892d3febc47686eef7cbfb5634dcb11fd；提取lib/arm64-v8a/libloader.so的SHA-256为508bc2c2831994a99ddf30224c8057ebeef95b46e4db1371c49b0ead26305ebe。REA Android分析入口因缺少调用方JADX适配器不可用，未安装或改配置；Java路径使用已安装SDK apkanalyzer静态核对，native使用REA/Ghidra12.1.3及NDK llvm-objdump交叉检查，没有执行目标库或接触设备。

REA Evidence ev_382d0381e014ca42a86579970c34d0ebe4d87b1694d611af0fbcde6d8b5228b7对应加载完成回调，原文件偏移0x52520、Ghidra观察地址0x152520。正式资源分支保留加载模型，发现的固定(0,-1.5,0)平移仅在asset://scene/Test/test.bundle特判分支，不能外推到八套正式环境。该证据只覆盖加载回调，不证明WorldSpace最终父空间的变换；调用链与原始资源身份参见[系统环境研究](system-scenes/README.md)。临时源范围、反汇编和完整Evidence保留项目忽略的tmp/full-stage-environment/placement，REA会话已关闭。

项目未配置.pico-env.json，未以全局图谱作为项目查询结果；官方中文llms联网失败，沿用同版公开API及匹配6.1本地官方容器/坐标指南。Entity.convertPositionFrom(position,null)将容器坐标位置转到目标父Entity空间；本轮复用现有窗口摆放已使用的真实HMD placementPose和同一转换方法，不新增跟踪Provider、权限或内部系统接口。

## 修订

ImmersiveScene在SpatialView接入后取得本次有效真实HMD样本，转到scene.owner坐标并冻结一次眼高；该定位不再等待首页呈现，避免环境背景被首页纹理准备阻塞，详见[加载策略](full-stage-environment-loading.md)。ImmersiveEnvironment复用这一基准。只在环境模型外添加一个独立父Entity，将其Y设置为这一米制值，原Bundle实体作为子节点；保留X/Z、朝向、比例、几何、内部变换和环境光。把素材的观察原点提升到Stage进入时的实际观看高度，避免在原有脚下距离之外再叠加一层素材负高度。

眼高只属于当前Stage的瞬时状态，不记录、导出或写偏好；切换场景复用，取消/未选场景时可移除环境，但不会因后续抬头、蹲下、坐起或头部移动持续改变偏移。新Stage重新取得基准；真实定位未就绪时等待，不使用默认1.6m、计时器伪造样本或落回零偏移冒充对齐成功。原有完整加载、最新请求门控、失败保留旧场景、选择记忆、缓存和销毁语义保持。

日志只增加固定origin_alignment=stage-entry-eye-height，不输出实际位置或眼高。本轮不修改Scene.owner、应用窗口位置/尺寸、Back/关闭/退出、Stage样式、系统沉浸度或下载成品，不继续实体豁免和WindowContainer替代方案。

## 静态交付与用户检查

构建、安装、APK摘要和验证边界以[本轮交付记录](../../evidence/environment/scenes.md#full-stage环境观察点高度静态修订)为准。编译与安装不证明原偏高已解决，P6-040-I02保持待验证。

Debug构建及模块边界通过，相关样式0错误/1条既有生命周期建议；87684614字节快照、SHA-256为76efa0b4698aa1c71666c1d569151e2935e7b88dc3310f4a39d6272a01d6f435，已保留数据仅安装主应用且设备base.apk摘要一致。运行未验证，未启动或自动测试，素材和缓存不重制。

用户手动打开SpatialStudio并进入Full，先检查之前感觉偏高的场景，再切换另一套对比是否回到素材正常观看高度；低头、站起/坐下及小幅移动后环境应保持固定，不跟头上下漂移。退出Full重新进入时可以重新取得眼高基准，普通窗口位置和退出行为应保持；坐姿进入与站姿进入分别观察，不以二者真实地面或人物高度必然相同作为验收标准。无需重复下载八套资源，不安排Agent启动、日志采样、截图或动态验证。

