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
- 所有模式在get_toplevel之前绑定wl_output并报告`probe:output:initial_scale`；可用`PROBE_EXPECT_OUTPUT_SCALE`断言首批输出密度。surface的enter/leave按WIndex报告，用于独立核对主窗、popup与subsurface输出归属；不改变现有图案或像素断言。

- metadata 模式在首次 configure/paint 后设置新的 app_id 并连续更新三个标题；窗口命名 Gate 必须观察最终标题，不能以首次 upcall 算通过。它只验证显示元数据，不能提升应用兼容等级。

- fullscreen 模式每次左键切换全屏，重复发送两次相同请求；只有实际接收Wayland状态并ack后才输出`probe:fullscreen:acked:true/false`。共享smoke运行两轮进入/退出及像素检查，不能用服务端已发送configure日志代替客户端协议回执。

- parent-late 用同一轮三个窗口（两个根与一个青色子窗口）在客户端已映射后由点击依次发送设父、换父、解除父关系、再次设父及销毁子窗口；每步重复相同 set_parent 检查幂等。配合实际 Surface 像素、拓扑与 Activity recreate 证明显示迁移，不能只看客户端已发送请求。
- commit-burst在就绪后单击发送1201次合法提交与帧回调，末次提交使用独立缓冲区的青色标记；须验证连接保留、1201个回调全部返回、末帧实际像素及稍后再次点击的恢复回调，不能只验证限流日志或进程存在。

- multi模式报告每个toplevel实际收到的Activated configure，用于核对双窗焦点互换；不能以宿主已发送状态日志代替客户端协议回执。
