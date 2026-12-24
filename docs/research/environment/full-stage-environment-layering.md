# Full Stage环境与窗口层序

[环境、透视与资源](README.md)

更新：2026-11-04；归属P6-040-I03。首版在阳朔仍遮挡全部窗口，用户复验失败；排序参考第二版交付后，用户明确确认当前遮挡问题已解决。Agent没有自行动态复验，该确认不扩大为八套场景或性能Gate通过，Android Release不在范围。

## 已确认的失败与静态依据

上一版只让所有窗口材质关闭depthTest/depthWrite，再以最大窗口距离加1米作为公共SortAsUI偏置，并假设负的排序参考等于始终置顶。用户阳朔复验已否定该方案，不能继续把编译、安装或公开组件说明写成完整排序效果已成立。

项目仍为Spatial SDK BOM6.1.9。公开[SortAsUIElementComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)的偏置仅改变排序，不改变几何，并与同节点DrawOrderGroupComponent互斥。官方中文llms本轮未取得，精确6.1.9在线API及本地6.1渲染指南作为资料；项目未配置.pico-env.json，未把全局图谱当作项目查询结果，未升级SDK。

静态读取已提供20261001固件的libspatial-runtime.so（SHA-256 c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233）、libspatial.foundation.so（f02ae4ebc1100ab47623357843f895554b78d05573a612a478355f1d2b39c784）和libspatial.eal.fully.so（18da55817dbdc482b1adcc2d3165ced4eaf61c8491abafdd164fe08226d06173）。REA/Ghidra的反编译请求发生provider_timeout及错误响应预算溢出，没有得到可采用的伪代码；未重试冷分析或修改工具配置，转用已有静态反汇编及Capstone/ELF重定位交叉核对，没有执行目标程序或设备操作。

OverrideDistanceOrderSystem经runtime偏移0xfcd6dc～0xfcd704调用0xfd0cb8：用worldPosition加sortingForward乘bias，再调用CalculateOverrideDistanceBits。foundation公开导出对应0x104e33c～0x104e3d8，先将位置差沿sortingForward投影和量化，再以投影点相对观察点的距离平方编码排序；跨过观察点并不会生成无限靠前的负距离层。这直接否定上一版公共偏置的计算前提，不单独证明全部遮挡只来自这一处。

阳朔原包含50个ModelComponent、21个DrawOrderGroupComponent及1个绘制组容器，远山、云、竹子和植被使用独立绘制组。EAL偏移0x3dcc864起为成员写入GenericOrder及DepthPassGroup，0x3dcc508～0x3dcc5fc按组内最小order成员的Entity位置生成整组距离；因此不能只改Video叶的距离偏置就保证环境处于背景。两套排序都必须纳入处理；本文不依赖相互冲突的“order数值大/小谁在前”说明来猜全局层序。

## 当前实现

Linux/Host正文、附件及控件继续关闭场景depthTest/depthWrite，覆盖新目标、尺寸重建及失焦路径。撤掉上一版公共前景偏置，保留原family距离归一及子层偏置，避免跨过观察点。窗口之间的持久优先级、羽化、输入差集和GPU呈现链路保持。

EnvironmentDrawOrder在原模型/灯光数量核对后，覆盖全部环境ModelComponent和ParticleComponent：原同组成员仍同组、原order相对顺序保持；无组的实体各自成组，不随意合并其透明内容。每组增加一个不可见的排序参考Entity，使用已有共享透明网格/材质及OpacityControllerComponent(0)，无碰撞和交互。参考节点order为0，真正环境成员按原序从1编号，全部通过公开DrawOrderGroup及DrawOrderGroupComponent设置，不调用内部层序接口；不在可见模型上叠加与其互斥的SortAsUI组件。

参考节点与可见场景同属环境专用父根，但只改变参考节点的位置：初次取当前最大窗口根距离加20米，再加原组参考距离，使整组排序参考处于所有窗口之外。原有组以其最小order实体为参考；无组模型通过公开[getVisualBounds](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/get-visual-bounds.html)在环境父空间一次读取自身包围盒中心，空范围才使用实体原点。模型本身、材质深度、比例、贴图、灯光、动画和首次眼高补偿不改，也不复制、重制或重新下载Bundle。

既有显示循环只核对排序参考的安全距离。根据反三角不等式，当“上次最小参考距离减观察点移动距离”仍大于最大窗口根距离加5米时，沿用参考节点；只有失去该余量才重新建立20米余量，普通头部运动不逐模型写Transform或查询包围盒。观察点和距离只保留当前Stage瞬时内存，不写日志/偏好。取消、失败及退出释放注册和环境根，换景只在完整设置成功后替换旧景；Back/关闭/退出及沉浸度通路未改。

## 验证边界

静态资源清点、构建、仅安装和APK摘要见[第二版交付](../../evidence/environment/scenes.md#阳朔环境遮挡的排序参考静态修订)。用户已确认当前遮挡解决；其它场景的粒子/透明队列及整体环境观感、全部组的运行开销未测，不能写成全部场景或性能通过。头部大范围移动后的重排使用初次取得的资源参考，动态模型范围变化未作为已覆盖证据。

用户手动重开主应用并进入阳朔，检查主面板、Linux窗口、常驻面板、菜单及拖动/缩放控件，在失焦、重叠、缩放完成后是否都不被山体遮挡；同时观察云、植被和水面的原有遮挡是否正常，再换一套含粒子的场景。无需重下资源或清除数据。未安排Agent启动、开窗、截图、输入注入、运行日志或测试；系统渐进沉浸的实体豁免仍不在本轮范围。

