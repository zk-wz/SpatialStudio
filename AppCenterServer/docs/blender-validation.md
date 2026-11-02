# Blender ARM64 供给核验

2026-10-18，候选版本为Blender5.2.2-1，来自固定[官方源码](https://github.com/blender/blender/tree/v5.2.2)，归GPL-3.0-or-later。源码归档SHA-256为`3358b9e1600785b93e0ff0daac750a712a5cc7c49d15b8ffc30c51a80fdcf1f8`，主机编译、签名打包及目标安装已完成；实际硬件渲染可建立，但牛油果交互会触发平台级GPU恢复，审核停止并等待厂商修复。

Arch Linux ARM当前extra仓库无Blender包；Blender5.2官方Linux下载列表仅提供x64，不能作为AArch64安装输入。候选使用官方ARM64依赖仓库`c1f0435fde33f7dc921584018a39b11eef78d98a`，该仓库明确声明非正式支持平台且不保证及时更新。来源与逐文件摘要见[构建锁](../apps/blender/locks/build-inputs.json)、[依赖锁](../apps/blender/locks/libraries-lfs.json)和[源码资源锁](../apps/blender/locks/source-lfs.json)。

构建使用现有签名输入的固定ARM64 sysroot，不升级公共Python或系统图形库。Blender自带Python3.13及第三方库保留在独立便携目录，视口使用OpenGL，原生Wayland出窗，Cycles选择CPU；CUDA、OptiX、HIP、oneAPI、OSL和OIDN不在该构建范围。交叉编译补丁仅处理构建工具执行域，见[补丁说明](../apps/blender/patches/README.md)。

2026-10-18目标诊断直接报告OPENGL后端、OpenGL4.6/Mesa26.2.2及Zink Vulkan1.4、Adreno840/MESA_TURNIP，牛油果场景为BLENDER_EEVEE，不能以CPU Cycles构建范围推断整个程序软件渲染。静置加载175秒的采样仍存活，Blender常驻内存峰值约618MiB；用户报告点击后多应用退出，系统历史DropBox两次明确记录Blender及PICO空间/OpenXR运行时GPU_NO_RETIRE。硬件路径可建立与具体负载兼容是不同结论，具体GPU提交、着色器或同步缺陷尚未定位，未据此修改构建或绕过保护，审核保持unverified。

随后用户授权并触发一次三维视图点击，持续采集记录KGSL提交连续10秒未完成及同时发生的GMU抢占故障，系统恢复服务向Blender和空间运行时发送SIGKILL。该轮Blender常驻内存峰值约658MiB，故障前仍有可用内存，不支持内存耗尽退出；具体GPU快照读取被权限拒绝，未定位到指令或着色器。

2026-10-18经用户新增一次手动触发授权，独立进程诊断层将全部1962次Vulkan提交与KGSL关联。最后提交29370映射到KGSL序号1962，接口返回成功，已有完成查询却停在1961约10秒，随后同样发生GPU恢复及系统进程退出。该批次无Vulkan等待信号量或KGSL同步依赖，记录1次绘制、3次计算与47次屏障；不排除内部屏障、着色器、命令或抢占故障，计数也不能证明负载轻。故障前最后资源采样仍有约2.69GiB可用内存，本轮没有独立常驻内存峰值测量。未改产品构建或GPU保护，未定位具体指令，故障未解决且审核保持unverified。

已核对496个依赖LFS对象和359个源码资源对象的固定大小与SHA-256，并核对依赖仓库没有其它工作区修改。主程序已完成交叉编译，最终安装树的240个ELF均为AArch64，未发现失效链接或缺少的动态库成员；签名标准包259,994,080字节，SHA-256为`ba3c76b8108ec35fe12887cfb6c902dc9ceb88eb1158f0bb3581d838d7ef83ee`。主机结果不代替目标设备图形、交互、保存或渲染验证。

历史本地testing批次`blender-20261017-r1`曾使用客户端1.0.44并作为不可变已签制品保留，但对应清单不进入正式提交。Blender完整合集为`blender-5.2.2-1-f0327927dbf9f742-aarch64.tar.gz`，包含89个包、734,332,954字节，SHA-256为`864c399b570ad9561ea71b8d6b8e21d4576115ee0dbb26d1fb16c47ec29fa41c`；它不再属于当前应用中心供给。[客户端清单1.0.45](../apps/client-versions/1.0.45.json)基于已提交的1.0.42正式基线，未收录Blender应用或推荐入口，并通过入口策略将`blender.desktop`显式隐藏，避免手动安装后出现在“其他应用”；配方、签名包和合集仅供用户明确执行命令时使用。

当前本地testing批次`no-blender-20261018-r1`已由1.0.45生成并统一核验通过：376个冻结包、19个合集、21个下载应用、总计12,323,325,725字节，目录SHA-256为`59400ecf6a0c6f5f94b25b7b62501b18666f509747a5a97e74f43a548914c672`，发布文件中没有Blender合集。匹配Debug APK SHA-256为`bc4d56fd065c84044c263b12f04fc98879b47a956bf66c8390b5cfc78b956e65`；覆盖安装后只读取应用中心状态，客户端版本为1.0.45，“全部”22项、“其他应用”4项、已安装6项，完整导出无`blender`，未启动任何Guest图形应用或GPU故障路径。

构建入口为`AppCenterServer/apps/blender/build.sh 5.2.2-1`，所有源码、下载、sysroot、编译与制品保存在该配方workspace。安装、卸载与启动命令见[真机应用指南](../../docs/guides/DEVICE-APPS.md#blender命令行候选)；启动可能再次触发全局GPU恢复，不属于产品验证或应用中心支持范围。应用说明保持空，数据清除能力未核实并保持不提供。

构建首次链接DNA代码生成器时，交叉链接器未找到OpenImageIO依赖的OpenEXR、Imath和OpenJPH；依赖文件均已核验存在。构建脚本已为所有已启用的便携依赖目录增加有界链接期搜索路径，并优先选择官方便携依赖配置，复编已通过DNA工具链接及ARM64代码生成，原错误消失。该失败发生在开发机链接阶段，不能推导目标设备缺少图形能力。

已启用组件的98个共享库均为AArch64 ELF，依据ELF依赖名核对便携目录与固定sysroot，未发现缺失成员；这只证明构建输入闭包，不代表设备动态装载或GPU运行通过。

自带Python含143个原生模块，其中oslquery依赖未启用的OSL组件。实际便携安装步骤仍复制了该模块，安装整理层按候选关闭OSL的配置移除该绑定，随后以最终安装树重新检查架构、链接与依赖闭包。

历史1.0.44候选曾生成23个下载入口；应用目录82项与包管理Debug74项主机单测、模块边界检查通过。包管理首次使用聚合test任务，额外执行了Release变体的主机单测；未构建或安装Android Release APK，后续Android模块检查明确选择Debug任务。该候选没有进入正式提交，当前1.0.45只生成21个下载入口。

开发机构建改用arch-native入口，保持同一Arch工具链、固定/work路径和真实UID；入口清除能力后执行构建，临时挂载退出回收。2项命名空间/退出集成检查、6项源码包检查及当前172项服务端检查通过（7项按环境跳过），依据为[util-linux手册](https://man7.org/linux/man-pages/man1/unshare.1.html)。这只说明开发机入口可用，目标应用仍使用原有PRoot运行链。编译并行度按可用CPU限制在12以内，重型编译最多3项，避免内存无界增长。

主程序完整编译并安装到暂存树后，打包器拒绝了Python启动链接：上游安装步骤引用开发机Python3，链接指向3.14，而应用携带的是目标Python3.13。安装整理层已改用锁定ARM64解释器并建立相对链接；标准包已声明JACK、PulseAudio、PipeWire与ALSA公共库，最终安装树及签名候选打包复验通过。

主程序和目标解释器的主机AArch64装载检查分别报告Blender5.2.2 LTS与Python3.13.13，Blender返回成功。QEMU下的USD缓存行警告保留，尚未证明目标设备存在相同现象；不以主机装载替代真机图形验证。
