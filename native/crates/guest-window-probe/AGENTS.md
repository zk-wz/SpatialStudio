# guest-window-probe crate 约定

## 责任
- Phase 5/6 窗口探针（静态 musl）：orient / geometry / multi / parent / popup /
  subsurface。`geometry` 只验证已映射 toplevel 自主改变可见 window geometry 后的
  guest→host resize 闭环，不依赖具体 GUI toolkit 或应用。
- 断言走 native/Kotlin JSONL；guest stdout 另有
  `files/linux/runtime/session-output/session-output.log`（`probe:<mode>:<fact>`）。

## 不得承担
- 不是产品组件；只经 `scripts/build-guest-rust.sh guest-clients` 进 guest-bin 资产。

## 约定（勿回退）
- popup：ack 与 paint 顺序不保证。`painted && acked` 齐了才 attach+commit；
  两个 configure handler 都要调 `popup_commit_after_ack`。只创建一次 popup
  （外点 dismiss 的 press 不得再 new_popup）。
- popup 必须先 ack 再带 buffer commit（smithay 常先发 xdg_popup.configure）。
- subsurface：sub2 用 set_desync；重叠区保持确定性颜色供 z-order 像素断言。
- 修改图案/尺寸必须同步 `scripts/smoke_device.py` 的 hash/pixel needle。
