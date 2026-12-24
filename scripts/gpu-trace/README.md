# Vulkan与KGSL实时诊断

此工具只用于Debug进程内故障定位。它在原有Guest与GPU路径中增加显式Vulkan层、同进程ioctl旁观记录及Blender视口CPU阶段标记；不更新应用包、Mesa制品、APK或系统设置。使用前按`scripts/AGENTS.md`确定开窗与故障预算，已用完的一次故障授权不自动扩大。

先准备 Docker 和项目锁定的 [ARM sysroot](../../docs/guides/PATCH-AND-APK-BUILD.md#arm-编译输入)。[构建脚本](build.sh)按 `upstream.mesa.version` 获取锁定的 Mesa 归档。从仓库根运行：

```bash
bash scripts/run-arch-linux.sh scripts/gpu-trace/build.sh
python3 scripts/gpu-trace/device.py stage
```

构建从SHA-256锁定的Mesa归档读取Vulkan与KGSL头文件，不修改Mesa源码或编译树；产物在`tmp/gpu-trace/`。主机检查覆盖参数及返回值透传、不可读参数、错误码保持、未支持入口返回NULL、命令关联、私有输出与三文件轮转。stage只上传到本次独立home缓存目录并执行无GPU调用的ARM自检，不打开图形窗口。打印的目录作为后续`--directory`参数。

在一个终端持续采集，再从另一个终端发出一次显式启动；下方路径中的14位时间戳替换成stage实际输出，不要照抄或复用旧轮次：

```bash
python3 scripts/gpu-trace/device.py monitor --directory tmp/spatial-device-debug/gpu-trace-YYYYMMDDhhmmss
python3 scripts/gpu-trace/device.py launch --directory tmp/spatial-device-debug/gpu-trace-YYYYMMDDhhmmss
python3 scripts/gpu-trace/device.py status --directory tmp/spatial-device-debug/gpu-trace-YYYYMMDDhhmmss
```

launch要求没有已有Linux窗口、采集进程仍存活及全部上传文件摘要匹配；启动意图只允许发出一次，失败不会自动重试。包装器把诊断库和显式层加入当前进程环境，保留已有LD_PRELOAD与层路径。该Debug诊断入口沿用同一SRT、Smithay及Guest用户身份，绕过普通应用音频启动约束，不是应用中心入口验收。

先用当前精确windowId恢复显示并检查真实Surface，同时确认同一Blender PID的vulkan_instance、vulkan_device、vulkan_submit和kgsl_submit事件存在，kgsl_submit的vkSubmit可关联到Vulkan编号，argReadable=1，视口心跳仍报告Adreno/Zink/Turnip。仅有环境变量或KGSL日志不代表Vulkan层已加载。采集库正在使用时禁止覆盖或截断对应.so文件；修订使用新的独立目录，按预算关闭唯一自有窗口后才重新启动。

每个gpu.jsonl及viewport.jsonl最多保留3个约4MiB的文件，日志只包含API元数据、生成编号、时钟、CPU视口阶段和硬件后端。命令缓冲区记录部分draw、dispatch、查询、屏障及图像读回操作的计数；记录二级命令关联、提交和等待耗时，KGSL记录上下文、提交序号、依赖及现有查询的完成进度。没有新增GPU查询、等待或指令，不采集着色器、纹理、顶点或用户文件正文。文件写入和CPU回调仍会扰动时序，未拦截的Vulkan入口不计入统计，提交返回成功也不等于GPU执行完成。

外部采集保留同一设备时钟、系统图形/退出事件、应用JSONL与资源快照，按设备inode及字节偏移拉取轮转文件，原始证据只在`tmp/spatial-device-debug/`。宿主退出后继续约75秒并取得DropBox和退出记录，最长1小时；Ctrl+C或对manifest中的monitorPid发SIGTERM可结束本轮外部采集，不结束Guest应用。不要在设备进程仍运行时删除诊断文件；结束后只清除manifest登记的独立缓存目录，不删除用户作品、首选项或共享配置。

加载契约依据[Khronos Loader接口](https://github.com/KhronosGroup/Vulkan-Loader/blob/main/docs/LoaderLayerInterface.md)，采用接口版本2并透传未知physical-device入口；参考[Mesa调试说明](https://docs.mesa3d.org/drivers/freedreno.html#gpu-hang-debugging)，不把MSM专用RD或当前KGSL不支持的preempt_optimize当作已可用能力。
