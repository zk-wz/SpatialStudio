# PICO空间Linux办公终端调研报告

> 历史输入 / 早期 AI 生成材料。本文保留用于追溯最初设想，其中事实、版本、阶段和“已通过”表述可能不准确；当前决策以 `docs/research/technical-route-analysis.md`、`docs/research/device-validation.md` 和 `docs/progress/roadmap.md` 为准。

# PICO 空间 Linux 办公终端 —— 可行性调研报告

- 日期:2026-07-31(2026-08-01 更新:GPU 加速支线实测打通)
- 设备:PICO Swan 工程机(型号 B3110)
- 状态:调研 + 真机验证 + GPU 加速支线(Turnip/KGSL)实测打通,给出实现路径

---

## 1. 问题背景

PICO 作为 XR 设备,天然具备空间多窗口办公能力(Shared Space 下多应用并排),但纯安卓应用生态难以覆盖专业办公场景(IDE、桌面级编辑器、办公套件等)。目标是在 PICO 上运行 Linux 生态软件,并利用 PICO Spatial SDK 的多窗口能力实现"每个应用一个空间窗口"。

**现有方案及其瓶颈**(termux + tigervnc + novnc + PICO 浏览器):

```
Linux 应用绘制(CPU 软件渲染)
  → tigervnc 抓屏 + JPEG/Tight 编码(CPU)
  → TCP 传输
  → noVNC 包装为 WebSocket + JS 解码
  → 浏览器 canvas 绘制
  → 浏览器页面合成
  → PICO 系统合成 → 显示
```

每帧经过 5~6 次帧缓冲拷贝和一次 JPEG 编解码,全部占用 CPU,延迟 100\~300ms。**慢的根源在转发链,不在 Linux 本身。**

**目标方案**(本文论述的实现路径):

```
Linux 应用(proot 容器内)绘制
  → 共享内存帧缓冲
  → 宿主空间应用读取并上传 GPU 纹理
  → WindowContainer 显示
```

全程无编码、无网络、无浏览器,2 次拷贝以内,延迟目标 16~33ms。

---

## 2. 调研方法

1. **官方文档**:PICO 开发者文档站的 AI 优化版(llms.txt 索引,developer-cn.picoxr.com/llmstxt/document/spatial/zh/)通读了 Spatial SDK 全部核心章节(架构总览、快速开始、项目结构、空间容器、WindowContainer、生命周期、ECS、迁移指南、已知问题、Spatial Plugin/Emulator/Editor 工具链)。
2. **外部技术调研**:proot 原理与开销、Mesa Turnip/Zink 对 Adreno 的支持现状、KGSL/DRM 节点与 SELinux 的关系、Wayland 合成器在 Android 上的可行性、社区无 root GPU 加速方案(Winlator、Termux-Desktops 等)。
3. **真机验证**:在用户提供的 Swan 工程机上通过 adb 实测 GPU 节点访问与 ioctl 权限(详见第 4 节)。

---

## 3. 关键事实与结论(调研结果)

### 3.1 PICO Spatial SDK(官方文档结论)

- **平台定位**:PICO Spatial SDK 基于 Android 体系,面向 PICO OS 6 空间应用。当前版本 **0.13.3**(2026-06-05 发布),依赖 BOM `com.pico.spatial:bom`。
- **空间容器是基石**:应用的生命周期、内容呈现、交互全部围绕容器展开。两种容器:
  - **WindowContainer**(窗口容器):有明确边界,Planar(平面,2D 为主,默认 1280x720x640dp)/ Volumetric(立体,可放较大 3D)。默认出现在用户前方约 1.75 米。
  - **Stage**(舞台):无边界大场地,3D 沉浸,打开即独占空间。
- **空间状态**:Shared Space(多应用共存,只支持 WindowContainer)与 Full Space(单应用独占,打开 Stage 触发)。**多窗口办公 = Shared Space,系统在此状态有专门的多任务渲染调度优化。**
- **窗口机制(本方案的核心 API)** :
  - 默认容器在 `mainApp` 中用 `DefaultWindowContainer { ... }` 声明,属性经 AndroidManifest 的 `<meta-data>` 配置(`pico.spatial.windowcontainer.id/style/defaultsize/...`)。
  - 非默认容器在 `SpatialAppScope` 中 `WindowContainer(id, form, defaultSize, ...) { content }` 声明。
  - 打开:`SpatialNavigator.openWindowContainer(id, tag, bundle)`。**​`tag != null`​**​ ** 为复用模式(同名窗口调回前台),正是"每应用一窗"所需的语义**;`tag == null` 为新建模式。
  - 关闭:`closeWindowContainer()` / `(id)` / `(id, tag)`。
  - 生命周期:容器独立于 Activity,`ON_CREATE → ON_START → ON_RESUME`(可见/交互),`ON_PAUSE → ON_STOP`(最小化/遮挡),`ON_DESTROY`(关闭)。窗口状态 `isFocused / isOnstage / isSighted` 可监听。
  - 打开位置可通过 `placement` 相对锚点窗口定位(上/下/左/右 + 偏移)。
- **开发栈**:Kotlin + Jetpack Compose(Spatial UI 组件库,PICO Design 风格)+ Gradle。要求 Android Studio 2025.1.x、SDK Platform 35、compileSdk/minSdk 35、Kotlin ≥ 2.0、AGP ≥ 8.8.0、NDK `abiFilters arm64-v8a`(Windows 必查)。
- **关键坑**(官方迁移指南 + 已知问题):SpatialUI 必须启用 Compose 编译器并 `exclude` 原生 androidx.compose 依赖;PICO OS 6 无 GMS;无物理返回键需 UI 显式回退;Shared Space 光照偏黄;多个 2.5D modifier 叠加可能异常。
- **工具链**:PICO Spatial Plugin(离线 zip 安装)、PICO Emulator(无真机时的开发/调试路径)、Spatial Editor(3D 场景编辑,生成 .bundle 资源)。
- **文档缺陷**:llms.txt 中"第一步:准备开发环境"页面 404,内容需由《安装 PICO Spatial Plugin》+《第二步:创建并运行 Spatial 项目》补齐。

### 3.2 真机硬件事实(实测)

|项目|实测值|
| --------| ------------------------------------------|
|设备|PICO Swan 工程机,product=swan,型号 B3110|
|系统|Android 16(SDK 36),user 构建(release-keys)|
|内核|6.12.58-android16-6(aarch64,4K 页)|
|SoC 平台|canoe(用户确认:8 Elite 5 系)|
|GPU|**Adreno 840v2**|
|root|不可用(`adbd cannot run as root in production builds`)|
|SELinux|Enforcing|
|图形栈|`vulkan.adreno.so` + `libgsl.so` + `libllvm-qcom.so` 存在(闭源驱动走 KGSL)|

### 3.3 GPU 访问权限(实测,关键结论)

|节点|权限|shell 域|App 域(runas)|
| ------------------------| ---------------------------| ----------------| ----------------|
|/dev/kgsl-3d0(KGSL)|0666,上下文 gpu_device|open ✅ ioctl ✅|open ✅ **ioctl ✅**|
|/dev/dri/renderD128(DRM)|0666,上下文 graphics_device|open ❌(SELinux)|open ❌(SELinux)|

- KGSL `KGSL_IOCTL_DEVICE_GETPROPERTY`(DEVICE_INFO 属性)从 App 域执行**返回 0**,GPU 信息可读;非法 ioctl 返回 ENOTTY(驱动可达,无 EACCES)→ **SELinux 未拦截 KGSL ioctl**。
- VERSION 属性返回 EINVAL(内核 6.12 的 KGSL UAPI 有调整),不影响设备信息查询。
- **结论:无 root 前提下,普通应用进程可以直接访问 Adreno 840 的 KGSL 硬件通道。开源 Turnip 驱动(KGSL 后端)在本机具备运行的内核前置条件。**

### 3.4 开源 GPU 驱动现状(外部调研)

- **Turnip**:Mesa 内置的 Adreno 开源 Vulkan 驱动,同时支持 KGSL 与 DRM/MSM 内核后端(MR !21394 多 KMD 支持;MR !29627 支持仅 KGSL 构建;commit e807584 添加 KGSL 后端)。
- **Adreno 8xx 支持**:A8xx(830/840)支持于 2026 年初进入 Mesa 26.0.0-rc1,**目前为早期/实验状态**(部分构建仅 sysmem、社区 CI 构建标注不稳定)。驱动成熟度落后新芯片 6~12 个月。
- **分发现状(实测 2026-08-01)** :Arch ARM 官方 mesa 26.1.6 的 turnip 仅编 DRM 后端(msm/virtio),**无 KGSL 后端**;Termux 的 `mesa-vulkan-icd-freedreno`​(26.0.6)含 KGSL 后端,本机枚举 Adreno 840 成功。glibc 环境需以 `-Dfreedreno-kmds=kgsl` 自建(已验证,见 5.3)。
- **社区对照**:Winlator 已在 PICO 4 Ultra(Adreno 740)上无 root 运行《孤岛危机》,证明 PICO 生态中应用侧 Vulkan 通道可用;旗舰 SoC 上 rootless Turnip 已被 Winlator 等广泛使用。
- **proot**:基于 ptrace 的系统调用翻译,同架构(aarch64)下计算类负载开销较小,fork/exec 类(浏览器/Electron 启动)开销明显;不改变进程 SELinux 域,不提供权限绕过。
- **降级路径 VirGL**:guest 侧软件渲染 + virgl 协议 + 宿主侧闭源 GLES 渲染,社区已验证的无 root 硬件加速兜底方案(仅 OpenGL)。

---

## 4. 验证流程(可复现)

> 本次真机验证中,GPU 节点检查与 ioctl 探针均在设备上实测完成;探针为无 libc 的裸系统调用静态 ELF,通过 clang 交叉编译(aarch64-linux-gnu + lld),以 `run-as` 注入应用域执行,测毕清理。

### 4.1 环境与身份检查

```bash
adb devices -l                                   # 确认设备(swan / B3110)
adb shell getprop ro.board.platform              # canoe
adb shell "cat /sys/class/kgsl/kgsl-3d0/gpu_model"  # Adreno840v2
adb shell getenforce                             # Enforcing
adb root                                         # 期望失败(user 构建)
```

### 4.2 GPU 节点访问检查

```bash
adb shell ls -lZ /dev/kgsl-3d0 /dev/dri/        # 节点权限 + SELinux 上下文
adb shell "run-as <可调试应用包名> sh -c 'exec 3< /dev/kgsl-3d0 && echo OK'"
```

本机结果:KGSL 0666 且 App 域可打开;DRM renderD128 被 SELinux 拒绝。

### 4.3 ioctl 级探针(决定性实验)

编写极简 freestanding C 程序(无 libc,仅 openat/ioctl/write/exit 四个系统调用),静态交叉编译后注入应用私有目录执行:

```c
/* 关键: aarch64 系统调用号必须置于 x8 寄存器,参数在 x0-x5 */
static long sc(long n, long a, long b, long c, long d) {
    register long x8 __asm__("x8") = n;
    register long x0 __asm__("x0") = a;
    register long x1 __asm__("x1") = b;
    register long x2 __asm__("x2") = c;
    register long x3 __asm__("x3") = d;
    __asm__ volatile("svc #0" : "+r"(x0)
                     : "r"(x8), "r"(x1), "r"(x2), "r"(x3) : "memory");
    return x0;
}
```

测试序列与结果(应用域):

|步骤|调用|结果|含义|
| -----| ------------------------------------------| -------| ---------------------------|
|open|openat("/dev/kgsl-3d0", O_RDONLY)|fd=3|节点可打开|
|ioctl|KGSL_IOCTL_DEVICE_GETPROPERTY, DEVICE_INFO|0|**ioctl 被放行,GPU 信息可读**|
|ioctl|KGSL_IOCTL_DEVICE_GETPROPERTY, VERSION|-EINVAL|新内核 UAPI 差异,不影响结论|
|ioctl|非法命令号 0xDEADBEEF|-ENOTTY|驱动可达,非 SELinux 拦截|
|open|openat(..., O_RDWR)|fd=3|读写模式可用|

> 踩坑记录:初版探针将系统调用号误置于 x0,导致进程在设备上"卡死"且无输出(内核以 x8 垃圾值派发系统调用)。修正为 x8 后全部毫秒级通过。**该现象曾一度误判为设备限制,实为工具链错误。**

### 4.4 验证结论

- 无 root、SELinux Enforcing 下,普通应用进程对 KGSL 的 open 与 ioctl 均无拦截。
- Turnip(KGSL 后端)在本机具备内核前置条件。
- 用户态驱动实测(2026-08-01):Termux 版 turnip 26.0.6(KGSL)枚举 Adreno 840 成功(Vulkan 1.4.335);客机自建 glibc turnip 26.1.6(`-Dfreedreno-kmds=kgsl`​)枚举与设备创建成功(Vulkan 1.4.354),ICD 自然发现、无需环境变量。**用户态驱动在本机可用,无需 VirGL 兜底**;渲染负载稳定性待 P1 用真实应用验证(见 5.3)。

---

## 5. 实现路径

### 5.1 总体架构:宿主空间应用即显示服务器

核心设计:**不在 Linux 客机内运行合成器,由宿主空间应用充当显示合成器**。这是与"在 Termux 里跑合成器"不可行论调的根本区别——宿主应用本身拥有合法显示面(Spatial 容器)。

```
┌────────────────────────── PICO Spatial App(宿主,本方案开发目标) ──────────────────────────┐
│  mainApp(SpatialAppScope)                                                                   │
│  ├─ WindowContainer "term"     ← 渲染 wl_surface A(终端)                                    │
│  ├─ WindowContainer "editor"   ← 渲染 wl_surface B(编辑器)                                  │
│  └─ WindowContainer "files"    ← 渲染 wl_surface C(文件管理)                                │
│                                                                                             │
│  合成器内核(Smithay/wlroots 编译为 .so,经 JNI 桥接)                                          │
│    每 surface 的共享内存缓冲 → 纹理上传 → Compose 绘制                                       │
│    输入:Spatial 指针事件 → wl_pointer → 对应 surface                                        │
└───────────────▲──────────────────────────────────┬─────────────────────────────────────────┘
                │ unix socket(XDG_RUNTIME_DIR)     │
┌───────────────┴──────────────────────────────────▼─────────────────────────────────────────┐
│  proot 客机(Arch Linux aarch64 rootfs,App 私有目录)                                          │
│  Wayland 客户端应用:终端 / 编辑器 / 文件管理器等                                             │
│  渲染:Turnip(KGSL)硬件加速;未通时降级软件渲染或 VirGL                                        │
└──────────────────────────────────────────────────────────────────────────────────────────────┘
```

数据流:客机应用绘制(优先 GPU)→ wl_shm 共享内存 → 宿主读缓冲上传纹理 → 容器显示;输入反向经合成器回灌。**无编码、无网络、无浏览器。**

### 5.2 分阶段路线图

|阶段|目标|关键工作|验收|
| ----| --------------| -------------------------------------------------------------------------------------------------------------------------------------------------------| --------------------|
|P0|跑通 SDK|Android Studio 2025.1.x + Spatial Plugin + SDK Platform 35;New Spatial Project(Planar 模板);模拟器/真机运行;检查 bom=0.13.3、ndk abiFilters|Hello World 空间窗口|
|P1|单窗口桥(X11)|打包 proot + Arch rootfs 进 APK;每个 Linux 应用一个 proot 实例 + Xvfb(-fbdir 共享内存帧缓冲);宿主读帧 → 纹理 → 1 个 WindowContainer;输入回灌(xdotool)|终端类应用 30fps|
|P2|多窗口|N 实例 ↔ N 容器;`SpatialNavigator.openWindowContainer(id, tag)` 复用模式;`placement` 布局;生命周期联动调度|每应用一窗,并排办公|
|P3|Wayland 合成器|Smithay/wlroots 嵌入宿主;wl_shm surface 直通容器;指针/键盘事件转发|延迟再降一档|
|P4|去 proot|glibc-prefix 直执(ld-linux 直接加载),去掉 ptrace 翻译|接近原生性能|

**P1 即为性能飞跃点**(砍掉 VNC 链),P3 为"Wayland 协议输出"的最终形态,P4 为可选优化。

### 5.3 GPU 加速支线(已验证打通)

1. 在 Termux 安装 `proot-distro`​,装 Arch;aarch64 客机装 `mesa`​(含 turnip)+ `vulkan-tools`。
2. 客机内 `vulkaninfo --summary`,若能枚举 Adreno 840 → Turnip(KGSL 后端)打通,客机浏览器/桌面可硬件加速。
3. 枚举失败 → VirGL 桥兜底(GL 类应用硬件加速,无 Vulkan);办公类应用 CPU 软件渲染亦可接受。
4. 若后续需要,可参考 Winlator/AdrenoTools 的 Turnip 打包构建渠道获取针对 A8xx 的更新构建。
5. **验证结果(2026-08-01 实测)** :Termux 侧 `mesa-vulkan-icd-freedreno`​ 26.0.6(KGSL 后端)与客机内自建 glibc turnip 26.1.6(`-Dfreedreno-kmds=kgsl`​)均枚举成功 —— Adreno (TM) 840,vendor 0x5143,Vulkan 1.4.335 / 1.4.354,设备创建通过,**无需 VirGL 兜底**。

**构建与验证要点**(客机 proot Arch 内):

- Arch ARM 官方 mesa 26.1.6 的 turnip **未编译 KGSL 后端**(仅 msm/virtio),而本机 `/dev/dri` 被 SELinux 拦截 → 官方包枚举报 "Failed to detect any valid GPUs"。这是分发差异,不是硬件问题。
- 自建步骤:mesa 26.1.6 源码自带 `msm_kgsl.h`​ 与 `ion/*.h`​(`src/freedreno/vulkan/`​ 下),`meson setup -Dvulkan-drivers=freedreno -Dgallium-drivers= -Dfreedreno-kmds=kgsl -Dplatforms= -Dllvm=disabled -Dglvnd=disabled -Dopengl=false -Degl=disabled -Dgbm=disabled -Dxmlconfig=disabled`​,gcc 16.1.1 编译 677 目标全过,安装至 `/usr/local`。
- ICD 以绝对路径 json(`/usr/local/share/vulkan/icd.d/kgsl_freedreno.json`​)指向 `/usr/local/lib/libvulkan_freedreno.so`,与 Arch 包的同名 json 共存,应用无需环境变量即可发现 GPU。
- 坑:客机 PATH 混入 Termux 的 clang(target `aarch64-unknown-linux-android24`​,预定义 `__ANDROID__`​)会导致 include `<cutils/trace.h>`​ 编译失败,须装 Arch 的 gcc/clang;`pkg-config`​ 需显式 `PKG_CONFIG_PATH=/usr/lib/pkgconfig:/usr/share/pkgconfig`​;构建依赖 `python-packaging pyyaml bison flex glslang`。
- 无 WSI/swapchain 属预期(按架构显示面由宿主合成器负责);渲染负载稳定性待 P1 用真实应用验证。

### 5.4 关键技术细节

- **rootfs 位置**:`context.getExternalFilesDir(null)/rootfs`(App 私有外部目录,proot 子进程同 UID 可读写)。
- **共享内存**:`android.os.SharedMemory` 或私有目录 mmap 文件;帧格式 RGBA8888,尺寸 = 容器 dp 换算像素。
- **刷新策略**:dirty-rect 增量上传(办公场景大部分帧静止,此优化收益巨大)。
- **容器属性建议**:Planar、`defaultSize` 1280x720、`worldScale = Dynamic`(距离自适应)、`enableMaterialBackground = false`(毛玻璃合成是额外开销)。
- **生命周期联动**:容器 `ON_RESUME / ON_PAUSE` 控制对应客机进程调度;窗口关闭即回收实例。
- **已知应用坑**:Chromium/Electron 需 `--no-sandbox`;视频硬解(VA-API → MediaCodec)无免 root 方案,靠 CPU 软解。

---

## 6. 风险与不确定性

|风险|等级|说明与对策|
| ---------------------------------| -------| ------------------------------------------------------------------------------------------------------------------------------------------------------------------|
|Turnip 对 Adreno 840 支持不成熟|低-中|枚举与设备创建已实测通过(2026-08-01,Termux 26.0.6 与客机自建 26.1.6);剩余为渲染负载稳定性(A8xx 仍属早期支持);对策:早期 CPU 渲染保主线,P1 以真实应用验证 GPU 渲染|
|官方 mesa 包缺 KGSL 后端|低|Arch ARM 官方 turnip 未编 KGSL;已用自建构建(-Dfreedreno-kmds=kgsl,客机 /usr/local)解决,不依赖系统包版本|
|PICO OS 策略变化|低|KGSL 节点当前对 App 开放,但为工程机实测;量产固件若收紧策略,需回归第 4 节验证流程|
|proot 性能|低-中|同架构翻译开销可控;fork/exec 重的应用(浏览器)启动偏慢;P4 可去 proot|
|视频软解功耗|低|XR 级 CPU 软解 1080p 可用,耗电偏高,办公场景可接受|
|工程机与量产差异|低|建议量产固件上复跑验证流程|

---

## 7. 结论

1. **方向成立**:proot 容器 + 共享内存 + Spatial SDK 多窗口是实现"PICO 空间 Linux 办公终端"的正路,性能瓶颈(VNC 转发链)可被原生管线彻底消除。
2. **硬件与驱动条件已实测具备**:Swan 工程机(Adreno 840)无 root、SELinux Enforcing 下,普通应用进程可直接访问 KGSL;开源 Turnip(KGSL 后端)已在 Termux 与客机内枚举并创建设备成功(2026-08-01)。
3. **软件成熟度风险已收窄**:A8xx Turnip 的枚举/设备创建路径已验证,剩余为渲染负载稳定性,不阻塞整体架构;无需 VirGL 兜底,仍可 CPU 渲染先行。
4. **建议执行顺序**:P0(SDK Hello World,教学路径:概念 → 环境 → 模板 → 多窗口 API)→ P1(单窗口桥,先见性能收益)→ P2(多窗口办公形态)→ P3(Wayland 合成器)→ 按需 P4。

---

## 附录:官方资料索引

- 文档入口(AI 友好):`https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt`​(海外:`developer.picoxr.com`,另有 en 版本)
- API 参考:`https://developer-cn.picoxr.com/spatial-api/index.html`
- 教程《从模板开始搭建空间应用》:平面窗口 → 立体窗口 → 沉浸式
- 插件下载:`https://developer-cn.picoxr.com/resources/?platform=spatial`
- 社区/工单:`https://picodevsupport.freshdesk.com/support/home`
- archlinuxarm：[Menci/docker-archlinuxarm: Docker image for Arch Linux (multiarch ARM64 + AMD64, daily updated with GitHub Actions)](https://github.com/Menci/docker-archlinuxarm)

---

构建需求：

- 自己编译打包docker镜像，实现能直通gpu
- vibe coding直接到P3，P4待定
- wayland合成器基于 Smithay（rust） 或 wlroots（cpp） 实现

‍
