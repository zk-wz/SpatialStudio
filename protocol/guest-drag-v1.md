# Linux 空间窗口拖放契约 v1

本接口在 `spatial-window-host`、`compositor-host`、`native-bridge` 与 `wayland-core`
之间路由单 Wayland seat 的客户端拖放，独立于 guest supervisor 的 IpcVersion。
所有 Linux Activity 共用同一实现，不按 app_id、应用名或 toolkit 分支。

## 会话与数据

Smithay 验证 `wl_data_device.start_drag` 的隐式 grab/serial 后，native 产生随机 UUID
token，并回传源 WindowId 与 evdev 按钮。Host 在接收 upcall 时取得源按钮租约，再在主线程
在 Shared 调用源 Activity 的 `startDragAndDrop(DRAG_FLAG_GLOBAL)`。

Full 的 Linux 正文在同一 Stage 内，接管当前源窗口和按钮匹配的捕获，不发起 Android 全局拖放。同窗拖动使用当前射线与可见正文确定目标，移出时发送空目标，回到正文恢复；松手发送最后位置的 DROP，取消捕获发送 CANCEL，仍使用原令牌和 Smithay 协商。系统拖影与下述 Android ClipData 仅用于 Shared。

Android ClipData 的 MIME 固定为 `application/x-spatialstudio-wayland-dnd`，label 和唯一
文本 item 都是 token。每个目标必须同时验证 MIME、当前 token 和 DROP item。
Android 不携带 guest 路径、URI、文件正文、FD 或剪贴板内容，不触发系统媒体文件处理器。
MIME offer、COPY/MOVE/ASK 协商、FD 传输、data_offer.finish 保留 Smithay 标准协议。
没有 data_source 的拖放仍受 Wayland 同 client 限制。

## Host → native

`nativeDragEvent(version, dragId, targetWindowId?, action, x, y, timeMs)`：版本为 1，
token 为 36 字符 UUID，目标为稳定 WindowId；x/y 必须有限，时间为 Android uptime
低 32 位，与 pointer 输入一致。坐标是目标 Linux Surface 的 buffer 坐标，不含透明 frame；
native 再复用与渲染一致的 geometry/content-origin 逆变换和 surface-tree hit-test。

| action | 值 | 行为 |
| --- | --- | --- |
| MOTION | 0 | 移动到目标；target=null 表示离开所有 Linux 内容区域 |
| DROP | 1 | 在当前目标释放 seat 按钮，交由 Smithay 判断 offer 是否已接受 |
| CANCEL | 2 | 先清除目标再释放按钮，不向原 press owner 重定向 |
| STARTED | 3 | Android 接管已成功；未在两秒内确认则 native 取消 |

DROP/CANCEL 每个 token 最多转发一次；迟到、重复或旧 token 回调均忽略。
Android ACTION_CANCEL 和空间失焦会在系统接管后发生，不能提前释放源按钮。
ACTION_DRAG_ENDED 只在尚未转发 DROP 时取消；它的 result 不能证明 Wayland 接收成功。
源/当前目标关闭、Surface 销毁、会话停止或 native 故障均终止有效会话；无关窗口关闭不终止。

## native → Host

| upcall | 字段 | 含义 |
| --- | --- | --- |
| onDragStarted | token/sourceWindowId/button | 已验证的客户端拖放请求 |
| onDragEnded | token/accepted | Smithay 的 MIME/action drop validation；不承诺文件已解码或保存 |
| onDragIcon | token/width/height/rgba | 最多 512×512、预乘 alpha RGBA 快照 |

图标支持 Normal transform 的 wl_shm ARGB8888/XRGB8888，有界检查 pool/offset/stride，
更新最多 10Hz；不支持的可选图标使用清晰的通用文件图形，协议不受影响。
Host 保持比例且限制 shadow 尺寸，native 继续提供 icon frame callback。
JNI upcall 使用局部 frame，像素只在内存中传递，不写 JSONL 或缓存。

日志仅包含版本、token、WindowId、动作和布尔结果；应用消费、像素/空间反馈及输入恢复
由 Debug 真机和头显测试分别证明。Release 不暴露调试控制入口。
