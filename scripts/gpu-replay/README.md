# GPU工作负载捕获与重放

用于已授权的Debug GPU超时诊断：保存Blender经Zink产生的Vulkan调用及必要资源，之后用独立进程在相同Guest/Turnip/KGSL环境重放，不再要求人工打开工程或点击。现有gpu-trace日志只有元数据，不能补生成旧故障的资源快照；需要捕获新的实际工作负载。Vulkan级重放重新生成底层硬件指令，不是把旧KGSL地址直接提交到新进程。

工具源码与依赖固定在[inputs.json](inputs.json)，仅使用项目内工具链；GFXReconstruct和依赖许可证随忽略的源码目录保存。构建为Linux glibc ARM64诊断工具，不构建或换装Android Release。

```bash
python3 scripts/gpu-replay/prepare.py
bash scripts/run-arch-native-linux.sh scripts/gpu-replay/build.sh 4
python3 scripts/gpu-replay/test_control.py
python3 scripts/gpu-replay/device.py stage --scenario reload
```

stage上传到独立私有Guest缓存目录，核对固定牛油果工程及工具hash，只执行无GPU工作的版本检查。`startup`场景启动时直接打开工程，`reload`场景先出默认场景，再在同一窗口打开工程并自动执行两次间隔选择；选择调用与鼠标选取共用Blender操作器，但不验证Host输入传递。控制文件均一次性消费，单轮180秒，每文件3GiB；不自动重试，不结束已有Blender或重放进程。

下面时间戳必须替换为stage实际输出。capture在启动前建立外部系统/GPU采集，确认自有窗口和真实Surface后自动加载与选择；info只做文件结构检查，成功后才允许replay。replay以offscreen交换链执行，无Blender及Linux窗口，不跳过fence查询或默认启用同步干预。每个目录的捕获、重放预算各1次，进程中断也不重置。

```bash
python3 scripts/gpu-replay/device.py capture --directory tmp/spatial-device-debug/gpu-replay-YYYYMMDDhhmmss
python3 scripts/gpu-replay/device.py info --directory tmp/spatial-device-debug/gpu-replay-YYYYMMDDhhmmss
python3 scripts/gpu-replay/device.py replay --directory tmp/spatial-device-debug/gpu-replay-YYYYMMDDhhmmss
```

`commands.gfxr`包含重放所需着色器、纹理和缓冲区，仅限用户明确授权的固定CC0工程；不采集其它应用、用户作品或环境变量正文。目录权限0700、制品0600，仅保存在Git忽略的tmp中，不提交或上传。使用page_guard而非userfaultfd；映射监视、文件写入和offscreen适配会改变时序，结构完整、正常样本重放或提交成功均不能证明旧超时已复现或修复。GPU超时仍可能触发系统恢复，按当轮故障预算执行，不建立无限循环。

控制器保存automation、实际Surface、capture/replay结果、传输hash及分开的系统采集目录。取得样本后保留其开发机副本及SHA-256，确认诊断进程不存在，再精确清除manifest登记的设备独立缓存；不要清用户作品、首选项或共享缓存。故障结论和实际版本见[真机证据](../../docs/research/device-validation-phase6.md#自动捕获与无窗口重放)。

依据固定上游的[构建说明](https://github.com/LunarG/gfxreconstruct/blob/vulkan-sdk-1.4.363.0/BUILD.md)及[Vulkan捕获与重放说明](https://github.com/LunarG/gfxreconstruct/blob/vulkan-sdk-1.4.363.0/USAGE_desktop_Vulkan.md)。Mesa的RD/replay目前依赖MSM集成，不把它当作已支持KGSL的捕获入口。
