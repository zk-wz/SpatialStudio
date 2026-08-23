# Phase 3 真机验证记录（2026-08-15）

> 设备：PICO Swan / B3110。母文档索引见 `device-validation.md`。

## 14. Phase 3 真机事实（2026-08-15，debug/release 包）

应用：`com.zkwz.spatialstudio`（Phase 3：Smithay 0.7 合成器 + wl_shm + PICO Surface 出图）。
命令：`scripts/smoke-phase3.ps1`、`scripts/bench-phase3.ps1`、`tmp/loop100.sh`。

### 14.1 首帧链路（egl_init → socket → toplevel → 出图）

- `egl_init`：EGL 1.5，**Adreno (TM) 840**，Qualcomm，OpenGL ES 3.2 V@0855.0.6（07/20/26 驱动）。
- Wayland socket：`files/linux/runtime/wayland-0`（app 私有目录，PRoot `-b` 绑到 guest `/run/spatialdesktop`）。
- 打包的静态 musl `guest-shm-client`（无 NEEDED 依赖）经 `wl_shm` 连接 → `toplevel_created`
  → `toplevel_mapped` → `frame_presented`；宿主机侧 readback 探针逐像素验证。
- **固体色全帧 readback hash 与宿主机预计算值逐字节一致**（RGB 0x33,0x44,0x55 全帧，
  FNV-1a 64 = `17802141219270220581`）——颜色、字节序、stride、alpha 全部正确。
  棋盘格边界像素存在 1/255 线性采样混合（纹理过滤边界效应，非正确性缺陷）。

### 14.2 渲染管线三处关键修复（本阶段踩坑结论）

- **smithay 0.7 `render_texture_at` 的 `damage` 参数是“绘制区域列表”**：传空数组 = 一个
  四边形都不画（帧缓冲保持清除值 0,0,0,0）。必须全窗绘制（Android BufferQueue 不保证
  未损伤区域跨 buffer 保留），客户端 damage 只限制纹理上传。
- **shm 纹理在本机栈（Adreno + EGL window surface）上下翻转**：`src_transform` 需传
  `Transform::Flipped180` 才符合 Wayland 约定（buffer 行 0 = 顶部）。
- **服务端发起事件（xdg close/configure）不会自动 flush**：display event source 只用
  READ interest 时，无入站数据就永远不触发 flush。修复：pacing timer 每 16ms flush +
  send_close 后立即 flush（READ|WRITE 的 BOTH interest 在 epoll fd 上会忙循环，不可用）。

### 14.3 输入与关闭

- `adb shell input keyevent/tap` 可到达 LinuxContainerActivity（前置条件：该窗口是唯一
  打开窗口；多窗口 focus churn 时 adb 输入落点不稳定——smoke 因此把输入节放在首位）。
  事件按 windowId 路由进合成器（`input_event kind=key/pointer` 1Hz 聚合，不记键码）。
- 宿主关容器（PICO 按钮/close API）→ `toplevel_closed by=Host`；xdg close → 客户端
  正常退出（checker 打印 `clean exit`、`client_disconnected`）；无孤儿进程。
- **PICO 顺序事实**：Activity.onDestroy 中 `super.onDestroy()` 会先触发
  SurfaceView.surfaceDestroyed —— 容器关闭通知必须先于 super 调用发到合成器，
  否则 close 收敛顺序颠倒。

### 14.4 foot 终端

- foot 1.27.0-1（Arch Linux ARM extra）真实出图，稳定无闪烁；CSD 标题栏纯黑 +
  正文 #242424（foot 默认主题）。前置条件：`wl_data_device_manager` 全局（foot 启动
  硬性要求）、wl_seat 全局版本（`SeatState::new_wl_seat` 而非 `new_seat`）、
  guest `/dev/pts`+`/dev/ptmx` 绑定（PTY）。
- 键盘输入回显可用；输入延迟与多光标选中问题记录为待优化项（Phase 5 输入打磨）。

### 14.5 100x 开闭循环

- 100 轮 checker 打开/关闭全部收敛（每轮 toplevel_closed 确认）；每 10 轮采样
  `clients=0`、`proots=1`；app fd 计数在 196-224 区间波动无单调增长（终值 207 vs
  基线 196）。无孤儿 guest 进程、无 fd 泄漏。

### 14.6 大陆镜像与 pacman（§6.2 结论修正）

- 设备可达大陆镜像（实测 200）：`mirrors.nju.edu.cn/archlinuxarm`、
  `mirrors.bfsu.edu.cn/archlinuxarm`、`mirrors.hit.edu.cn/archlinuxarm`；
  清华/科大仍 403（§13.5 结论不变）。官方镜像仅欧/美/台 + GeoIP，无大陆官方镜像。
- **pacman mtime 陷阱**：本地 db 文件 mtime 取下载时间，若镜像滚动期间下载到旧 db，
  mtime 会新于镜像 Last-Modified → 条件下载永远跳过 → 永久陈旧。恢复：删除本地 db 重同步。
- 镜像滚动期间 500/404 高发：`-Syu` 需重试循环（3 次、30s 间隔）+ `--disable-download-timeout`
  （设备 WiFi + PRoot 约 10-20 KB/s，默认低速超时会掐断 10MB extra.db）。
- **pacman 需 `/etc/mtab` 静态文件**（Arch 镜像的 mtab symlink 在 PRoot 下悬空）与
  `pacman-key --init`+`--populate archlinuxarm`（镜像缺 gnupg 目录）。
- SigLevel 始终 `Required DatabaseOptional`（安全约定，不得降级为 Optional）。
- **release 设备修复链（最终配方）**：安装期镜像列表写内地源；provision 配方在
  同步前 (a) 重写镜像列表 (b) 删除本地 pacman db（mtime 陷阱）(c) 缺 gnupg 目录时
  `pacman-key --init` + `--populate archlinuxarm`（tarball 无钥匙圈 → 数据库签名
  校验失败，-Syu 约 70 秒退出）。三个修复缺一不可；失败事件携带 session 日志尾部
  1500 字便于诊断。
### 14.7 smoke 结果

- Debug `smoke-phase3.ps1`：**14/14 ALL PASS**（socket/egl_init/session/输入 receipt/
  checker 方向探针/关闭收敛/固体 hash/foot 进程）。
- Release `smoke-phase3.ps1`：静态项全过（无 RuntimeProbeReceiver、非 DEBUGGABLE）。
- 100x 循环独立脚本（`tmp/loop100.sh`，Linux Bash 运行）全绿；smoke 默认跳过循环
  （`-LoopCount N` 显式启用）。
