# native/gpu-probes/ 模块约定

## 责任
- 两个Gate诊断C客户端，另有下述Debug渲染对照：`guest-vk-probe`（Vulkan WSI，G3-A Gate；4.2 轮新增
  close 矩阵模式）、`guest-egl-probe`（EGL/GLES，G3-B Gate =
  fd-less Zink Kopper 已通过，launcher env `MESA_LOADER_DRIVER_OVERRIDE=zink`）。
- 确定性证据面：纯色帧 + 帧号/均值 stdout 行，供 smoke readback hash 断言。


## 不得承担
- 不是产品渲染代码；只用最朴素正确写法，失败必须指向 GPU/WSI 栈而非探针技巧。
- 不依赖 Termux/Android 二进制；动态链接 glibc（NEEDED/架构门由 Linux 构建脚本执行）。

## 依赖方向
- 仅 wayland-client + xdg-shell 协议头 + Vulkan loader / glvnd EGL（guest 运行时提供）。
- 构建：`scripts/build-gpuclients-linux.sh` 调用项目内 Arch 构建域与
  `scripts/mesa/build-gpuclients-in-wsl.sh`，随后执行 ELF 门。
- 产物：`tools/gpu-probes/`（gitignored）、`app/build/nativeBinaries/arm64-v8a/`、
  `app/guest-bin-asset/guest-bin/`。

## 约定（真机教训，勿回退）
- vkCreateDevice 必须开 `VK_KHR_swapchain` + 可用时开 external_memory_fd /
  image_drm_format_modifier 扩展（缺则 NULL dispatch → SIGBUS）。
- **关闭收敛 = 循环内零无限等待**：Mesa FIFO present 对 dmabuf release fence
  做 UINT64_MAX 节流等待，release 事件只在 Mesa 自身 dispatch 时送达 →
  关窗后任何 fence 等待（futex_wait）永久挂死（孤儿探针实测）。因此：
  - acquire 必须带 500ms 有界超时（VK_TIMEOUT → dispatch → 查 close）；
  - frame callback 必须在 present 的 commit **之前** arm，present 后用
    `probe_wait_frame`（带 dispatch）等待——dispatch 同时消化 close 事件与
    Mesa 的 release 事件，节流永不死锁；
  - 退出路径只 `vkDestroySwapchainKHR` 后 return：deviceWaitIdle / device
    destroy 会等卡死的 present（实测孤儿进程 futex_wait）。
- egl 探针：callback 在 `eglSwapBuffers` 之前 arm（同因）；native window 必须
  是 `wl_egl_window_create` 的产物（裸 wl_surface 会让
  `dri2_wl_create_window_surface` 读错 layout）。
- **close 矩阵模式（vk 探针 argv[1]，综合 full smoke 使用）**：`stubborn`
  （忽略 xdg close 继续 commit 到 TERM/KILL）、`dual`、`"dual stubborn"`
  （同连接双 toplevel；整 client 故障域——升级断连会同时带走两个窗口）。
  close 后（连接被杀）继续渲染属预期：升级阶梯负责杀进程，探针不需要
  连接死亡自检。
- 修改 stdout 行格式必须同步 `scripts/smoke_device.py` 的断言 needle。
- xdg-shell 协议代码由 wayland-scanner 构建时生成，不提交。

- guest-render-demo是Debug渲染对照应用，使用同一glibc/Wayland EGL/GLES及Zink→Turnip主路径，软件renderer明确失败；与Host固定场景共用880×600逻辑尺寸、四列48卡片、分类/滚动及动画周期；初始1760×1200与首页同级，卡片和文字只绘可见行、每批提交几何，不逐像素遍历全部卡片或上传状态图，但不作为等负载定量benchmark。由标准APK编译任务生成并只打入Debug assets，用户进入Full或点控制面板的Linux对照按钮才启动，不注册应用中心条目；暂停静止时等待事件，输入/关闭/release在200ms有界poll内派发，不打印输入正文或自行运行测试。原两个probe及既有断言不改变。

- GPU fixture的隔离构建依赖仅在编译器、扫描器或协议文件缺失时准备；已齐备时复用工具，不因普通源码重编强制同步远程宿主数据库。产物仍逐次核对AArch64和动态依赖，不能据此跳过正式来源或签名校验。
