# Host-backed V4L2队列适配候选

该模块提供显式用户态V4L2多平面队列库、可选libc诊断入口和自行编译的Linux消费者。真实解码由codec-bridge v2执行，不修改Chromium、Arch应用或FFmpeg标准解码器。它仍不是内核V4L2驱动，未加入Guest默认启动环境或应用供给。

数据流为H.264包→OUTPUT/MMAP→Host MediaCodec→CPU I420→CPU复制NV12→真实system dma-heap CAPTURE→VIDIOC_EXPBUF→EGL_LINUX_DMA_BUF_EXT→external texture→GPU fence→Wayland。CPU复制保留，不能称为零拷贝；Guest EGL导入不替代Guest→Host L2/G4验收。

## 当前合同

支持已知尺寸8bit H.264 Annex-B、单内存平面NV12、OUTPUT最多16、CAPTURE最多8缓冲、独立INPUT/CAPTURE分配、MMAP、REQBUFS/QUERYBUF/QBUF/DQBUF、STREAMON/OFF、STOP/drain、最少捕获缓冲数QUERYCTRL/G_CTRL/G_EXT_CTRLS、零长度LAST、EOS事件、真实capture dma-buf导出。REQBUFS(count=0)释放对应队列，旧映射/导出FD保留原内核存储引用，新分配不复用其存储。负PTS使用有溢出检查的有符号时间转换，保留输入seek预滚，不丢包或归零。新增零尺寸OUTPUT初始化：仅解析单包内完整Annex-B SPS的8bit 4:2:0逐行尺寸，真实Host首帧到达并验证尺寸/色彩后才发布初始SOURCE_CHANGE；首帧独立持有直到CAPTURE配置完成，G_SELECTION报告Host已裁切后的整张可见图像。未支持的位深、隔行和运行时尺寸变化明确拒绝；当前固定BT709有限范围按素材验证，其它色彩/profile未验。

Host实际UID通过SO_PEERCRED核验，断连/超时显式失败；v2每五秒续期，不改变帧或队列。显式库由单线程拥有，诊断入口提供每open独立worker和短队列锁：只有worker执行媒体IPC，收发和转换期间允许QBUF/DQBUF；STREAMOFF、REQBUFS、S_FMT及decoder命令等待事务结束，保证存储及连接不会在使用时释放。控制等待、socket输入、协议状态和backpressure分别判断，不吞掉媒体错误。

`/dev/dma_heap/system`以O_RDONLY打开，DMA_HEAP_IOCTL_ALLOC请求实际可写缓冲，CPU写使用DMA_BUF_IOCTL_SYNC；失败保留真实errno，memfd仅供CPU诊断，不能经EXPBUF伪报dma-buf。导出dup保留原FD访问模式，O_RDONLY请求尚未生成独立只读文件描述，属于未补齐的V4L2访问合同。

## 可选libc诊断入口

`libspatial-v4l2-posix.so`必须同时显式设置SPATIAL_V4L2_DIAGNOSTIC=1及LD_PRELOAD，仅在本进程为`/dev/video-spatialstudio-decoder`提供用户态入口。没有在文件系统创建节点，也没有代理真实/dev/videoN、DRM、KGSL或其它宿主设备。opendir/readdir方式可发现该入口；当前UID不能列出宿主/dev时，诊断目录视图只提供自身虚拟入口，不能据此称为获得宿主目录访问权。

支持libc open/open64/openat、ioctl、mmap、poll/ppoll、close、dup/dup2/dup3及fcntl复制；已有POSIX调用直接进入公共队列，无需应用源码补丁。描述符内核载体是eventfd，内核本身不能执行V4L2；raw ioctl真实返回ENOTTY，不伪造字符设备stat。每进程最多四对象、128个别名和16个目录视图，实际codec连接仍受Host两连接预算约束。poll可同时处理媒体FD及其它普通FD，worker解除阻塞后才返回真实完成状态。

同进程别名共享同一队列及close引用；fork子进程关闭继承的底层连接/存储FD，并对继承的逻辑FD返回EOPNOTSUPP，须重新打开，不能沿用消失的worker。dup2/dup3由内核执行原子FD替换，再在注册表锁下更新别名；支持媒体→媒体、媒体→普通及普通→媒体，覆盖对象在最后引用结束后释放，失败保持目标。dup2同FD不改变CLOEXEC，dup3同FD或非法flag返回EINVAL；别名满时拒绝新增，仍允许覆盖既有媒体别名。fork及别名变更统一串行；epoll及其它未支持fcntl返回明确错误；静态程序、直接系统调用、getdents、select、SCM_RIGHTS、exec继承、libc取消语义和跨进程所有权均不属于当前覆盖范围。目录虚拟视图、真实设备发现及这些缺口使本库不能作为全局兼容驱动默认启用。

每次关闭输出有界计时摘要，callerWaitMs为多个调用累计等待队列锁的时间，workerMs为媒体worker活动累计时间，不能将两者与总墙钟简单相加或直接当作GPU呈现耗时。解码器名称、调用类型和错误仅记录元数据，不记录码流或帧正文。

## 原版应用还需的适配

|层级|当前结果|剩余合同|
|---|---|---|
|普通libc消费者|自编译程序使用未改h264_v4l2m2m，以及设备内原有FFmpeg CLI均取得真实帧|仅诊断配置，不代表所有媒体软件都选择V4L2|
|标准设备接入|用户态FD与真实缓冲可消费|共享平台/PRoot的路径、getdents/stat、直接系统调用、FD传递和poll/epoll中介；保持宿主和客户端保护|
|stateful解码器|固定已知尺寸、背压、drain、独立释放与重分配通过部分检查|初始SPS→真实首帧→SOURCE_CHANGE及crop已真机通过；同FD两队列STREAMOFF/ON、保留映射并从另一关键帧恢复已真机通过；仍缺跨包SPS、完整重置/seek、运行时分辨率变化及B帧/异常矩阵|
|能力枚举|真实硬件名称及4K H.264已验|最少捕获缓冲数控制查询已支持；Host实际profile/level/尺寸能力查询、ENUM_FRAMESIZES及其它控制/格式；不把软件上限当硬件能力|
|Chromium原包|源码及包保持不变|数字/dev/videoN探测、真实后端选择及GL可呈现格式/SharedImage；Linux可直接呈现时允许解码器分配MMAP，并非必需浏览器分配帧池；当前NV12与浏览器GPU前置条件不匹配，未测试Chrome|
|其它媒体栈|FFmpeg标准后端证据已取得|GStreamer插件发现及独立消费，VA-API另有display和码流重建合同，不能自动等同V4L2|
|编码及其它格式|未实现|Host硬件编码会话、NV12输入、H.264/HEVC输出、码控/GOP/profile等独立合同与码流质量验证；未声明编码器可用|

## 构建与检查

路径均在仓库内，输出仅放tmp或tools。构建使用冻结Android NDK29 clang及项目Arch工具链；队列库只依赖libc/Linux UAPI，诊断入口增加pthread/dl。FFmpeg9.0.2前缀只用于自编译消费者及解复用，不要求修改其标准V4L2后端；可复用已有Moonlight工作区，但不能把私有decoder称为标准消费。

```bash
scripts/run-arch-linux.sh native/v4l2-codec/build-in-arch.sh AppCenterServer/apps/moonlight/workspace/6.1.0-9/sysroot AppCenterServer/apps/moonlight/workspace/6.1.0-9/install tmp/v4l2-posix
cc -O1 -UNDEBUG -Wall -Wextra -Werror native/v4l2-codec/codec_device.c native/v4l2-codec/h264_dimensions.c native/v4l2-codec/tests/contract_client.c -o tmp/v4l2-posix/contract-test
python3 native/v4l2-codec/tests/test_contract.py tmp/v4l2-posix/contract-test
cc -O1 -Wall -Wextra -Werror -fPIC -shared native/v4l2-codec/codec_device.c native/v4l2-codec/h264_dimensions.c native/v4l2-codec/posix_diagnostic.c -pthread -ldl -o tmp/v4l2-posix/posix-host.so
cc -O1 -UNDEBUG -Wall -Wextra -Werror native/v4l2-codec/tests/posix_contract_client.c -o tmp/v4l2-posix/posix-contract-test
python3 native/v4l2-codec/tests/test_contract.py tmp/v4l2-posix/posix-contract-test tmp/v4l2-posix/posix-host.so
python3 native/v4l2-codec/tests/test_h264_dimensions.py tmp/v4l2-posix/posix-host.so
```

本机mock检查包顺序、NV12字节、负PTS、队列所有权、独立分配、混合poll、FD别名、续期、EOS/LAST、fork拒绝及重分配，不证明硬件。 consumer-preflight使用普通libc/UAPI核对固定Chromium153 stateful初始化合同；UNSUPPORTED是完成检查后的兼容性结果，不是程序失败或硬解通过，PARTIAL也不声明完整兼容。它不扫描真实video/DRM设备、不调用Host解码或创建窗口。Debug真机入口使用既有RuntimeProbeService和配置化Adb helper，不换装APK或改变应用默认环境；只提交测试源码，不提交本机制品或实际设备参数。

```bash
python3 native/v4l2-codec/tests/run_device.py --mode stateful --output tmp/v4l2-posix/device-stateful
python3 native/v4l2-codec/tests/run_device.py --mode stateful --restart --aliases --output tmp/v4l2-posix/device-restart
python3 native/v4l2-codec/tests/run_device.py --mode preflight --output tmp/v4l2-posix/device-preflight
python3 native/v4l2-codec/tests/run_device.py --mode standard --hold --output tmp/v4l2-posix/device-standard
python3 native/v4l2-codec/tests/run_device.py --mode stock --output tmp/v4l2-posix/device-stock
python3 native/v4l2-codec/tests/run_device.py --mode posix-gpu --seconds 20 --surface --output tmp/v4l2-posix/device-picture
python3 native/v4l2-codec/tests/run_device.py --mode posix-gpu --seconds 60 --no-capture --output tmp/v4l2-posix/device-steady
```

各命令是独立用例，按窗口预算串行使用，不把复制整组命令当作每轮必跑。stateful仅用FFmpeg解复用/Annex-B过滤，通过普通V4L2以零尺寸启动，订阅真实初始格式事件后配置CAPTURE，检查300帧及LAST；--restart在120帧时中断两条队列，保留同FD/映射跳转到另一关键帧，检查300帧、旧槽清空、旧内容拒绝和LAST。--aliases在真实首帧与CAPTURE配置完成后，以dup2覆盖普通FD、dup3覆盖另一媒体对象，再关闭原FD，后续全部通过别名消费。QUERYCTRL/G_EXT_CTRLS只报告适配器真实固定最少捕获缓冲数4，不作为Host profile/level能力；批量失败不部分写值，只读写入及媒体请求明确拒绝。standard使用标准libavcodec后端取得源30..35秒的300帧并drain，hold保持第一帧16秒检查连接及缓冲；stock仅exec设备原有/usr/bin/ffmpeg并检查300帧输出；posix-gpu通过普通FD API取得实际dma-buf并EGL导入，gpu保留原显式库回归模式。Surface抓帧用于实际画面检查，不能作为无扰动性能样本；新候选性能证据需另按三样本规范验收。

GPU计数在Wayland回调及GPU fence完成后增加，独立于PTS、码流包数和光学帧率。当前结果与未证明范围见[Phase6证据](../../docs/research/device-validation-phase6.md#普通libc调用与ffmpeg标准后端硬解)。诊断入口未上架或启用默认安装，已内置的SpatialStudio Host播放器不变，Android Release另行安排。

固定Chromium包的最小消费判断见[无root接入关口](../../docs/research/device-validation-phase6.md#无root条件下的chromium最小接入关口)。当前NV12候选不进入Chromium默认环境；公共初始stateful链路已补齐，保留已验证FFmpeg诊断合同；Ozone/SharedImage工厂注册仍依赖真实原生pixmap能力，单改RGB格式不能绕开，详见[初始stateful与SharedImage](../../docs/research/device-validation-phase6.md#初始stateful硬解与sharedimage边界)。

同FD恢复与扩展控制的范围、参考像素和真机证据见[恢复验证](../../docs/research/device-validation-phase6.md#同fd播放恢复与标准控制查询)。

同进程FD替换及实际硬解恢复见[FD别名验证](../../docs/research/device-validation-phase6.md#媒体fd替换与活动会话保留)。
