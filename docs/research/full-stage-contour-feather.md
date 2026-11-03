# Full Stage轮廓扩边模糊、急停与Host羽化适配

> 更新：2026-11-03；P6-039；Spatial SDK BOM6.1.9。用户要求弃用单圆，使用整组轮廓固定扩边再模糊；继续禁止Agent动态测试。默认静态修改、Debug构建和保留数据安装后交用户手动启动和测试，Android Release不在范围。

## 本轮问题和结论

用户确认单圆不再采用，要求原生同类轮廓方案；报告快速拖动急停后明显回弹，以及首页、文件管理、播放器和翻译等Host画面聚焦后仍被其它窗口截断透明，而Linux应用通常正常。这些是用户事实，Agent未重新运行复现。

单圆圆心/半径、径向渐变、四圆合并及对应JNI参数已从产品路径移除。当前采用每个caster主体共享的256×224 GPU轮廓贴图、固定十二方向扩边、纵向及横向模糊，接收主体各成员以完整透视变换采样。主体持久优先级、组内排除与按事件失效保留；当前更新调度和Host出口以[8米、随帧及统一材质](full-stage-eight-frame-host.md)为准。运动删除欠阻尼弹簧，停止后沿既有响应继续收敛，不再跨过目标后回拉。Host屏蔽额外系统羽化的设置集中在SDK6.1.9适配器中，同时作用于真实离屏图层。

## 固件与官方依据

沿用OTA内libspatial.engine.so，SHA-256为88727ce2028ff5df9ec892bc3a90c8ddc18b41445cc6cfd1bfed7615a0fe881f；libspatial-runtime.so为c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233。读取既有ELF、Capstone反汇编和SPIR-V文本，没有执行固件或shader。REA/IDA既有服务、导入和许可证阻塞没有通过改配置或重复冷导入绕过。

原生普通模式扩边搜索半径依次4、8、12、16、20、24、28纹素，十二个方向；首次有效深度提供占据R及深度G，42和56纹素的额外搜索只补G，不置R。纵、横各43tap、半径21，横向最后对R执行pow(R,2.5)，G按有效样本数独立归一。具体权重和shader地址见[固件依据](full-stage-native-occlusion.md#局部羽化的实际渲染链)。本轮选用这套已经恢复的普通模式，不混入Small模式15/12参数；目标设备实际运行选择仍未证明。

平台实现采用Android公开[HardwareBufferRenderer](https://developer.android.com/reference/android/graphics/HardwareBufferRenderer)与[RenderRequest](https://developer.android.com/reference/android/graphics/HardwareBufferRenderer.RenderRequest)，完成回调后在工作线程等待SyncFence；输出包装为硬件Bitmap，数学遮罩采样使用[RuntimeShader.setInputBuffer](https://developer.android.com/reference/android/graphics/RuntimeShader#setInputBuffer(java.lang.String,android.graphics.BitmapShader))避免色彩空间变换。纹理只在GPU上生成和采样，不锁定、拷出或上传CPU像素，不涉及Guest内容读取。

## GPU实现及预算

ModelContourRenderer在单独的串行工作队列执行Android GPU绘制，PICO Entity仍只在主线程采集世界几何。源主体的正文、附件和控制部件轮廓共同光栅化；每个caster只生成一次供多个receiver共享，不按每个接收方重复模糊。源码中的圆形仅为蓝色球柄自身的可见外形，羽化没有单圆近似。

四次明确提交依次为源轮廓、固定扩边、Blur V、Blur H，每一步以GPU缓冲落地，不将三个多tap计算嵌套成逐片元递归采样，也不采用平台默认Gaussian半径冒充固件权重。三张内部scratch缓冲复用，最终caster缓冲不可变；scratch重写后重新包装Bitmap，使Skia获得新的图像身份，避免缓存旧图。程序、权重和扩边方向复用；源轮廓及深度不变时复用caster结果。相邻采样按纹素中心取最近值，最终接收使用线性过滤。

每张256×224 RGBA FP16缓冲为448KiB，三张scratch合计1.3125MiB；每个有效caster保留一张最终贴图，Linux接收正文另有一张组合遮罩。RGBA FP16是Android公开HardwareBuffer格式，未声称与固件RG16F物理布局相同。普通模式每次生成的最坏采样数上界约为57,344×(1+108+86)=11,182,080，实际存在首次命中后的分支跳过；当前随显示帧合并失效请求，复用未变占据轮廓/接收图，不能用此单次上界推断实际帧率。这是静态操作数，不是实测耗时，GPU帧率和热预算待用户确认。

一个接收成员的矩阵把本地UV经世界位置、共同观察点及caster视点平面投到同一遮罩UV；旋转附件不再拟合局部圆或椭圆。多个caster透明因子相乘。Host直接在实际离屏层用该投影shader作DstOut；Linux先在GPU生成对应正文的组合遮罩，再经v4 nativeFeatherMask传递新旧HardwareBuffer引用，进度由nativeFeatherBlend传递，由现有EGL上下文保持已验证pbuffer后导入并在最终blit采样，不重复Guest buffer导入、内容合成或伪造首帧确认。SurfaceHandle、目标尺寸、HB格式/尺寸和存活状态分别验证，空mask清除效果。

mask引入的AHardwareBuffer导入只负责宿主自身产生的遮罩，并不证明Guest dma-buf L2导入可用；原有G3/G4和L1呈现边界保持。JNI进入队列前取得原生引用，GPU生产fence已等待，已发布缓冲不重写；纹理引用、EGLImage及Java/原生HB分别释放。失败记录contour_mask或feather_mask_import，不回退单圆或CPU像素路径，等待新有效事件后限速重试。

拖动柄与角标的原碰撞owner、局部热区和hover变换保留；可见叶改为64×64 GPU Surface纹理，按同一份可见轮廓绘制原蓝色圆柄/灰色L线，并采样共享caster遮罩。这样控件不再只按中心采一个统一透明度。它们不是额外Android输入窗，也没有创建PICO源窗口；呈现只在遮罩或过渡进度改变时更新，GPU提交放在同一工作队列，不在输入主线程同步绘制。最终Surface缓冲数由系统决定，实际资源开销尚未测量。

局部羽化生成、消失及快速反向切换的现行时间轴、额外采样/内存预算与权限规则见[羽化过渡与角标显示](full-stage-feather-transitions.md)。

## 急停回弹与真实参数边界

原代码在最后输入25ms后切换频率20、阻尼比0.55的欠阻尼弹簧，误差越过零后仍被拉回target，静态上足以解释明显回弹；这些均为项目参数。现完全删除这条恢复力，移动和急停沿用已获用户认可的55ms指数响应，显示位置单调追完剩余目标差距，释放不新注入速度或改变目标，旋转也按原响应收敛；鼠标球面半径保持，当前最远上限为8m。55ms仍是项目既有参数，不称为本次恢复的原生停止惯性常数。

本轮纠正此前函数归属：0x9b0164的RTTI/日志属于HandleRayPoseStabilizer，不应继续称为已证明的IncrementalTrajectoryCalculator窗口显示惯性。左手构造0xb5e7bc在0xb5e88c附近读取0x363440，默认角度0.6°、角速度8°/s、位移5mm、线速度0.12m/s；从0x363968读取启动追赶N=3，右手0xb633ec使用同值。0x9b0508的权重1−(remaining−1)/max(N,1)依次1/3、2/3、1，无超调，释放直接透传输入，没有弹簧或速度衰减积分。

上述三帧是输入稳定器启动追赶，不能换算成窗口急停时间；窗口显示层真正的急停惯性常数与运行override仍未恢复。当前改动解决可确定的恢复力路径，最终短滑距离和Shared Space手感仍待用户确认。

## Host聚焦后的额外截断

Linux聚焦时修改VideoMaterial.depthTest，Host真实UI走ViewLink/legacy显示链，不消费这份材质设置。SDK6.1.9静态调用链为GraphicsLayerOwnerLayerExt→SpatialGraphicsLayer→RealSpatialGraphicsLayer→RenderNodeExtKt→SpaceRenderNode.setIgnoreFeathering。AttachmentPanel.setZIndex在V2为空，DrawOrderGroup也不能证明作用于Host真实UI；因此未用这些无效代理操作冒充修复。

当前ignoreFeathering内部适配器已移除：本轮进一步确认它只豁免depth-easing接收，并非深度覆盖开关。Host实际图层现通过独立Stage VideoMaterial显示，SDK附件保留布局/输入，最高family统一关闭材质depthTest；完整理由、源码路径和待手测项见[Host统一呈现](full-stage-eight-frame-host.md#host正文与附件的统一gpu显示)。

## 尚未证明的差异

系统完整centerClipFromWorldMatrix/FOV与实际普通/Small模式没有受支持的读取入口；当前使用同一观察点、以caster为中心的固定90°投影孔径及256×224宽高比，使全部接收成员几何一致，但不能声称等于设备原生投影。已恢复的扩边方向、距离、模糊权重、幂和分离处理采用普通固件分支。

源轮廓来自注册可见平面与控件轮廓，不读取业务/Guest画面像素；因此不承诺还原应用内容内部alpha孔洞。真实硬件Bitmap/AGSL执行、AHardwareBuffer导入与方向、Host系统旗标效果、屏幕遮罩宽度和GPU开销没有动态证据。构建成功不等于这些路径已验证，未以CPU效果或单圆回退掩盖未支持能力。

## 静态交付与手动确认

最终Debug已通过assembleDebug、checkModuleBoundaries、39项JNI导出及compileDebugUnitTestKotlin，Rust格式、SpatialUI样式0错误/0警告、TODO203项与diff静态检查通过。APK SHA-256为`0bd791569cc0f812a1885c9466f5a762b39b32c91f151334b5e320de6232ebd5`；`./scripts/install-linux.sh --configuration Debug --no-launch`确认保留数据安装成功，未启动应用。修改了急停不超调规格和跨平面投影规格，测试源码仅编译，不执行；检查Debug打包、模块边界、JNI导出、Rust格式及SpatialUI样式。没有启动应用、运行主机/设备测试、截图、探针或性能采样。

用户手动确认：重叠区应沿完整主体/附件轮廓宽软扩展，多个附件不出现独立小圆；正文与按钮、侧栏、角标的边界连续；快速横拖急停/释放只有单向短滑，不返回；聚焦首页、文件管理、播放器及翻译后，交叠区域保持完整；混合Linux与Host窗口下检查遮罩方向、缩放恢复和移动流畅度。失败时保留实际现象及contour_mask/feather_mask_import错误类别，不能以安装或出窗替代验收。
