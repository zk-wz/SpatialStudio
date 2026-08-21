# guest-shm-client 模块约定

## 责任
- Phase 3 设备验证客户端：静态 musl（cargo-zigbuild），仅依赖 wayland-client(dlopen) +
  wayland-protocols（宏内联生成绑定，无 build.rs）。
- 7 种模式：checker/solid/damage/anim/stride/multibuf/resize；确定性像素图案 +
  固定颜色（checker A/B、solid RGB），供宿主机 readback hash 预计算比对。

## 不得承担
- 不做桌面依赖（无 libwayland 动态链接、无 EGL/字体）。
- 不是产品组件：只经 `scripts/build-guest-rust.sh guest-clients` 构建进 guest-bin
  资产。

## 约定
- xdg Close → `running=false` → 干净退出（打印 `clean exit`，exit 0）；连接/协议错误 exit 1/2。
- 内存格式 little-endian ARGB8888（B,G,R,A 字节序）；池用 memfd_create + shm_open 兜底（PRoot-safe）。
- 修改模式图案必须同步更新 smoke 的 hash/探针断言与 bench 基线记录。
