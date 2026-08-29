# 应用验证与最终审核矩阵

只有准备声明“已验证/精选/可发布”时使用本矩阵。按应用能力标注适用/不适用，不为凑清单
伪造功能；所有不适用项说明理由。

## 1. 分级通过条件

|等级|最低证据|允许的产品声明|
|---|---|---|
|候选/测试供给|来源、版本、许可证、可复现安装、真实二进制后置核验|仅供测试，不进入精选目录|
|未验证发现项|安全 desktop/argv 解析、backend 判定、失败可解释|已安装但未验证|
|已验证/精选|共同契约 + 下述功能矩阵的适用项 + Debug 真机证据|只声明已实际验证的版本与功能|
|Host 产品能力|全链消费者追踪、实际 Surface、重建/控制/资源释放、Debug 产品 Gate|随 APK 提供的明确能力|
|Release 候选|正式签名构建/静态边界、用户目视项与数据重置风险交接|仍不扩大未运行的应用/格式/长稳范围|

## 2. 安装与启动矩阵

- 固定包名、版本、架构、来源、依赖增量、下载/安装峰值、许可证和卸载影响；
- 完整签名 Syu/PackageService 事务可重试，失败进入可解释恢复，不产生 partial upgrade；
- 重复部署幂等，marker 必须后置核验真实包与可执行文件，不能只有 wrapper；
- `.desktop`/catalog argv 与 working directory 正确，无 `sh -c` 注入；实际 backend 与声明一致；
- 第一次和第二次启动分别产生正确 launch/window；单实例、多实例、后台策略符合元数据；
- 启动超时不会误杀仍在启动的重应用，明确首窗时间与有界停止线；
- 测试入口不自动打开资源库、发送延迟 manifest broadcast 或覆盖用户现场；若冷进程受 PICO
  生命周期限制，报告限制而不是循环抢前台。

## 3. 窗口呈现矩阵

至少选择一张带四角/边缘标记的确定性内容，并检查：

- 自然初始尺寸，不回退统一固定尺寸；四边无 CSD 黑圈、旧帧、裁边或方向错误；
- 透明 frame 存在且四边对称，内部内容四角使用中央小圆角；分别检查左上、右上、左下、
  右下，而不是只看标题栏；
- 横向、纵向和极端宽/高 resize。普通 UI 重排；图片/视频保持比例；没有把旧贴图拉伸；
- `min/max`、固定 `min=max`、小于 PICO floor 和接近 PICO maximum 的行为；固定小窗居中且
  resize 手势不改变内容；
- client 自主 geometry 变化只引发一次有效 Host resize，稳定观察期无反馈循环/抖动；
- popup 菜单位置、二级菜单命中、outside dismiss；明确 parent/modal child 的居中、拖动、
  父输入阻断与关闭恢复；未声明 parent 的另一个进程保持独立；
- Surface/Activity destroy-create、隐藏恢复、暂停恢复后 frame、圆角、比例、输入坐标仍一致。

Linux renderer readback、Android Surface PixelCopy 与头显目视是不同证据面。Host 独立
`SurfaceView` 必须抓取实际 decoder/content Surface；抓 decor/root View 不能替代。

## 4. 输入与功能矩阵

- 实体或等价目标注入验证普通点击、双击（适用时）、按住拖动和 release；窗口移动/resize
  控件与 client 内容输入不能串线；
- wheel 在可滚动内容产生可见状态变化；GTK 应用需证明独立 axis frame，Chromium 成功不能
  代替 GTK/GIMP/LibreOffice；触摸板滚动不得变成选区拖拽；
- 键盘文本、modifier 快捷键、失焦释放；支持 text-input 时验证中英文 IME、候选、退格；
- 剪贴板双向、菜单/popup、文件选择/保存、未保存确认等应用代表性工作流；
- 音频应用验证共享服务/Android audio focus、暂停恢复和退出释放；媒体验证 play/pause/
  seek/volume、动态帧、reference、decoder、丢帧和 Surface 重建。

功能测试必须观察应用内部状态或输出文件的受控变化；仅看 input log 或截图 hash 变化不能
证明点击了预期控件。测试文件位于项目 `test-cases/`/设备 app-private home，记录 hash 并
精确清理，不碰用户原文件。

## 5. 生命周期、稳定性与共存

- 关闭 root 窗口、关闭 child、guest 自行退出、PICO close、强制停止分别收敛；未保存 dialog
  可操作，不因关闭一个 sibling 杀死共享 client；
- 多实例与至少一个不同工具包应用共存，焦点、输入、音频和关闭不互相污染；
- 连续 resize/开闭循环达到本轮风险相称的次数，无 Surface generation 泄漏、CPU 忙循环、
  orphan process/container 或日志风暴；
- 遮挡/后台/睡眠恢复和其它 PICO 窗口共存；需要佩戴条件的长稳明确由用户完成，不能用
  无人佩戴自动休眠样本冒充；
- 记录 RSS、帧率/丢帧/underrun 等与该应用相关的指标，但候选应用不因缺少完整性能基准而
  阻塞初步探索；进入精选或 Host 产品能力时才执行相称的稳态 Gate。

## 6. 安全与发布审核

- 依赖/许可证/SBOM 影响可追溯；没有凭据、测试媒体、私有文档、Debug receiver/provider、
  临时 shim 或 app cache 混入 Release；
- 日志脱敏且有容量/速率限制，Release 不依赖 DEBUG 事件；
- 主机全量构建、模块单测和边界检查通过。窗口/compositor/GPU 改动运行 Debug `--full`；
  Host 媒体运行正式媒体 Gate；普通应用运行定向工作流并保留 JSONL/Surface 证据；
- Debug 同签名覆盖安装是否清数据、rootfs/overlay 是否 READY、测试软件/home 是否保留都
  明确记录。临时 probe、窗口、设备文件和 cache 已清理；
- Release 使用正式 keystore。debug↔release 换装的数据清除风险明确；Release smoke 只证明
  非 DEBUGGABLE/无 probe 等静态项，应用实际窗口与头显观感仍作为用户目视项列出。

## 7. 最终交叉审核

提交前由审核者从“消费者”反向检查一次，而不是沿实现者的调用顺序复述：

先运行 `python3 .agents/skills/spatial-app-deployment/scripts/check-window-contract.py`；静态
检查失败时不得进入已验证状态，通过后仍要继续完成以下实际 Surface 审核。

1. 枚举这个应用可能出现的每一种最终呈现层：Wayland root、popup/transient、Android
   content View、独立 SurfaceView/decoder Surface、重建后的 Surface。
2. 对每层确认共同字段已读取并应用：frame、圆角、尺寸、比例、输入 origin、resize、close。
3. 查找只记录/传递却从未消费的字段，以及只在首次创建应用、resize/recreate 后丢失的状态。
4. 用至少一个负向场景证明 Gate 能失败，例如临时禁用圆角消费者后四角 alpha 检查必须失败；
   不要求把该故障注入保留在产品源码。
5. 将结论限定到实际版本、backend、功能和证据面。任何未闭环消费者使状态降为“未验证”。

媒体播放器曾出现“Host 已把 `contentCornerRadiusPx` 放入 Bundle，但 Activity 只读取
`transparentEdgePx`”的缺口；本审核方法应在设备测试前就通过消费者反查发现，而不是把该
具体应用写成永久特判。
