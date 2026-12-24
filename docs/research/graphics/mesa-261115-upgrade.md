# 261115 驱动升级验证

[图形、羽化与性能](README.md)

本轮用户明确授权在当前已有环境中测试通用驱动升级，随后新增独立增量包、编入Debug APK并清空普通SpatialStudio应用数据交用户从头尝试；项目内备份和共享下载缓存保留。Wine不升级。设备B3110、Android16/API36、系统显示6.3.0、incremental20261113034845；设备序列号仅留本机配置，不进入本文。

## 起点与方法

实际读取的rootfs为20260815/READY，Guest与Host通用版本为261105，Wine为261112-3，GPU为26.2.2/rev18。这是历史补丁已完成后的现有环境，不是仅解包的基础镜像；整个升级操作不重放基础覆盖层或旧补丁。升级前未发现现存Linux窗口。

26.3.0官方归档见https://archive.mesa3d.org/；源码与七项保留补丁已在干净源码上重放及幂等检查，交叉编译和ELF/NEEDED/RUNPATH检查通过。上游已经按交换链图像保存呈现信号量并在重新取得图像后回收，替代旧0005；KGSL已有retired timestamp轮询、向上取整及绝对截止处理，0003只保留有限等待上限，23项实际生产等待函数边界通过。

设备第一条执行请求未运行升级脚本，应用后台/启动恢复后显式Service受到后台准入限制，GPU标记仍是26.2.2/rev18，没有写入新版本；经正常启动器进入前台后才能执行。PICO CLI自检记录0.6.1及配置插件0.6.1，报告PICO_HOME/SDK探测缺项；本轮未修复或声称工具环境健康，构建与设备操作使用仓库已配置的SDK及scripts/adb-linux.sh，未依赖Editor/Emulator/知识库。

## 当前环境的实际升级操作

现有261105/rev18环境直接执行与成品相同的apply/verify，两段exit0，耗时约0.533秒（含随后失败的诊断命令）；文件及动态链接检查成功，新供给标记为26.3.0/rev19，旧libgallium-26.2.2.so已移除。Guest环境版本文件的全部字节与操作前相同，Host仍为261105，wine仍为261112-3，证明操作体没有伪造通用提交或改变另一链。

vulkaninfo --summary启用了KGSL不支持的KHR_display，枚举返回ERROR_INITIALIZATION_FAILED；26.2.2与26.3.0源码都在tu_knl_kgsl_load显式拒绝该扩展，不据此判普通Wayland路径失败，也不修改错误返回。随后使用API1.1、无KHR_display的独立Vulkan实例，真实vkEnumeratePhysicalDevices/vkGetPhysicalDeviceProperties2返回唯一Adreno(TM)840、turnip Mesa driver、Mesa26.3.0。这是实际GPU身份查询，不是只读版本字符串或伪造物理设备。

成品261115已发布到GitCode，匿名完整下载核对成功；字节、摘要及直链以同目录artifact.json为准，旧261105没有重制或重传。选择链为260815→261105→261115，已有261105只需新包；最终Debug构建、模块边界、5项GPU归档/身份回归及rootfs-manager回归通过，APK已保留数据安装。APK真实流程停在UPDATE_CONFIRMATION显示261105→261115，以匹配request确认后下载/解包并执行本包，最终SUCCEEDED、READY、RUNNING；Guest和Host通用版本均为261115，wine=261112-3保持，Host无pending。没有重跑完整包初始化。Vulkan单窗口实际Turnip26.3.0出图，1920×1080中心RGBA(16,32,48,255)、透明角(0,0,0,0)，已正常关闭；Zink/OpenGL窗口同样确认Zink→Turnip26.3.0与正确1920×1080中心像素，在同窗一次缩放至1600×900后再次取得相同中心RGBA及透明角，随后正常关闭。两窗口串行执行，没有批量矩阵或开闭循环；实测只覆盖本次基本WSI、呈现及缩放，不提升完整GPU/应用/性能Gate。固定261105覆盖层包记录含glibc2.43，与本次目标ABI要求一致，不依赖可选应用额外升级。

首次初始化的完整体验由用户在最后清空应用数据后执行；不把增量升级通过写成全新安装通过，不继承旧版GPU Gate、原应用问题或Android Release验收。

## 静态检查与交付边界

本轮5项Mesa归档/身份Kotlin回归、98项rootfs-manager回归、23项实际KGSL等待函数边界、3项版本/补丁锁定检查及4项增量准入/路径/非摘要门槛检查通过；Debug assemble、模块边界、43项JNI和244项TODO检查通过。APK94310556字节，下载清单只含261105和261115，不含gpu-mesa.tar.zst运行负载；发布包8878080字节，实际公开地址及摘要以artifact.json为准。固定来源及权限/大小/依赖检查保持，不增加成员或已安装文件哈希门槛。

## 清空后交用户完整初始化

按用户本轮明确选择，完成上述增量和图形验证后，对普通包com.zkwz.spatialstudio执行pm clear，返回Success。只读核对rootfs状态、通用/Wine Host账本及Linux HOME均不存在，APK仍已安装、应用进程未运行；既有共享资源缓存文件全部保留（含8878080字节261115成品），项目内两份融合版持久备份目录仍在。清空后没有启动应用、Guest或自动初始化；欢迎页开始的完整20260815→261105→261115流程留给用户手动尝试，授权页面按系统实际状态显示。

## 用户重新初始化后的驱动复验

2026-11-15，用户已手动完成新rootfs安装并明确要求Agent测试驱动。未重新构建或安装APK，未运行更新/包事务、重置数据或安装Wine。B3110/Android16/API36，incremental仍为20261113034845；只读状态为rootfs20260815/READY、初始化SUCCEEDED、Guest与Host通用261115一致、无pending，激活负载按序包含261105和261115，GPU供给标记26.3.0/rev19。新的版本文件没有wine行，本轮没有追加。

首次诊断发起时CompositorHost.start仍在异步建立Wayland socket，探针先以wl_display_connect failed退出，未进入GPU；native日志确认socket稍后才bound。确认socket就绪后只补一次启动。当前为沉浸模式，旧list-windows仅枚举平面SurfaceView，因而没有列出已映射和呈现的Full窗口；改读model_workspace_state中的Linux内容、Surface及实例就绪状态，复用原Vulkan窗口完成验证，没有再开一个替代窗口或改变空间模式。

Vulkan真实查询为Adreno(TM)840、turnip Mesa driver、Mesa26.3.0、Vulkan1.4.363，设备/Wayland Surface/交换链成功。1920×1080的实际合成帧中心RGBA(16,32,48,255)、透明角(0,0,0,0)，宿主内容Surface及实例帧就绪，实际L1路径呈现。随后串行单独启动Zink探针，返回Mesa EGL1.5、OpenGL ES3.2 Mesa26.3.0及zink Vulkan1.4(Adreno840 MESA_TURNIP)，同样实际像素正确；在同一窗口将实际内容尺寸缩至1600×900，再次读回中心及透明角正确。

两个测试窗口均通过正常窗口关闭入口清理；只读核对各自已确认PID均不再存在，最后无Linux窗口，环境仍SUCCEEDED/READY/RUNNING、Host版本261115且无pending。临时探针及脚本已从设备清理，未停止用户运行环境、改动已安装驱动或清空数据。本轮确认新装环境中的基本Vulkan、Zink及一次缩放可用；原应用场景、长稳、性能及Android Release未覆盖。

