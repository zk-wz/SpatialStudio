# 应用与共享模块验证范围

## 使用范围与状态

按本轮实际改动选择下列适用项，开始前明确问题、成功证据和停止线。应用故障先按[故障处理流程](application-troubleshooting.md)确定真机支持范围与根因；证据明确的宿主能力限制是有效结论，不要求为得到通过结果继续改程序或开窗。范围内修复与已接受降级配置仍须完成对应动态验证。

安装或功能检查发现问题后，先按[故障处理流程](application-troubleshooting.md)汇总事实，更新对应应用的实时进展及问题记录，再决定修复或重试；复验通过后保留解决方式和证据，标“已解决”。记录格式及字数限制使用[唯一模板](../../../../docs/progress/todo-format.md#应用问题记录)，不把下列矩阵复制成应用进展。

|任务|检查范围|状态记录|
|---|---|---|
|新图形应用供给|来源/签名、结构化启动、实际安装与代表性内容|未确认为unverified，管理员确认且部署完成后为verified|
|官方与本地分类|精确入口及包身份、在线/离线分类、官方全部与其他应用互斥、内置终端入口|安装方式及审核状态不改变收录身份|
|应用状态/文案更新|清单生成、身份/版本匹配和相关主机检查|保留功能证据，不自动启动设备补测|
|应用启动适配变化|受影响的启动和代表性工作流、配置影响|重新确认相关应用范围|
|共享窗口/GPU/输入/生命周期变更|对应模块契约、实际消费者、重建与回归|所属平台任务及Gate独立维护|
|Host独立呈现路径|实际Surface、frame/圆角、比例、控制和资源释放|Host能力证据独立维护|
|Android Release发布|正式签名、静态边界及用户头显验收|按APK发布任务维护|

管理员确认是应用可用性的验收来源，不能写成未运行的自动矩阵或GPU/性能结果。
主要程序、启动适配或公共运行路径调整后，必须在最终Debug版本上实际验证受影响行为；图形应用至少经正常入口启动、检查实际画面，并完成原故障对应操作。仅安装、摘要、进程存在、headless或底层原语检查不能证明普通图形启动及应用功能通过。实际无法验证时注明失败或阻塞，不报告可用。
开窗节奏、减少次数与明确停止的区别统一见[验证预算](../../../../scripts/AGENTS.md#真机验证次数与窗口预算)；用户手动验收默认保留Agent必要Debug验证，明确停止的范围及未证明项单独记录。
复用既有窗口链的应用不逐款重跑共享模块的完整矩阵。已知限制及其接受范围注明具体配置。

## 2. 安装与启动矩阵

- 固定包名、版本、架构、来源、依赖增量、下载/安装峰值、许可证和卸载影响；
- 完整签名 Syu/PackageService 事务可重试，失败进入可解释恢复，不产生 partial upgrade；
- 重复部署幂等，marker 必须后置核验真实包与可执行文件，不能只有 wrapper；
- `.desktop`/catalog argv 与 working directory 正确，无 `sh -c` 注入；实际 backend 与声明一致；
- 普通启动默认验证一次正常产品入口、真实进程存活及实际窗口画面，并完成受影响的代表性操作；检查重复启动、单实例或幂等性时才安排额外启动，独立开窗用例逐项判断，不按两三秒间隔批量弹窗；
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
证明点击了预期控件。测试文件位于项目 `SpatialStudioTestCases/`/设备 app-private home，记录 hash 并
精确清理，不碰用户原文件。

## 5. 生命周期、稳定性与共存

- 关闭 root 窗口、关闭 child、guest 自行退出、PICO close、强制停止分别收敛；未保存 dialog
  可操作，不因关闭一个 sibling 杀死共享 client；
- 多实例与至少一个不同工具包应用共存，焦点、输入、音频和关闭不互相污染；
- 连续 resize/开闭循环按[窗口预算](../../../../scripts/AGENTS.md#真机验证次数与窗口预算)选择最小有效次数，无 Surface generation 泄漏、CPU 忙循环、
  orphan process/container 或日志风暴；
- 遮挡/后台/睡眠恢复和其它 PICO 窗口共存；需要佩戴条件的长稳明确由用户完成，不能用
  无人佩戴自动休眠样本冒充；
- 记录 RSS、帧率/丢帧/underrun 等与该应用相关的指标，但候选应用不因缺少完整性能基准而
  阻塞初步探索；性能验收或Host呈现变更时执行相称的稳态检查。

## 6. 安全与发布审核

当前设备实验统一在Debug上执行。以下Release特定项仅在用户当轮明确要求Android Release专项时适用；普通应用部署、兼容修复和Debug验证不触发Release构建、换装、smoke或命令交接。

- 依赖/许可证/SBOM 影响可追溯；没有凭据、测试媒体、私有文档、Debug receiver/provider、
  临时 shim 或 app cache 混入 Release；
- 日志脱敏且有容量/速率限制，Release 不依赖 DEBUG 事件；
- 产品代码按实际改动运行模块单测、构建和边界检查；窗口/compositor/GPU改动运行
  对应Debug矩阵，Host媒体改动运行媒体Gate；普通应用按明确测试范围保留证据；
- Debug 同签名覆盖安装是否清数据、rootfs/overlay 是否 READY、测试软件/home 是否保留都
  明确记录。临时 probe、窗口、设备文件和 cache 已清理；
- Release 使用正式 keystore。debug↔release 换装的数据清除风险明确；Release smoke 只证明
  非 DEBUGGABLE/无 probe 等静态项，应用实际窗口与头显观感仍作为用户目视项列出。

## 7. 共享消费者审核

新增或修改共享字段、Activity、容器或独立Surface时，按变化范围审核：

1. 枚举受影响的实际呈现层，包括Wayland root/popup/transient和Host内容Surface。
2. 追踪frame、圆角、尺寸/比例、输入origin及关闭行为的定义、传输、消费和恢复点。
3. 运行check-window-contract.py检查静态接线；按相关任务收集Surface和重建/resize证据。
4. 验证相关检查能识别缺失消费者或不正确像素，不向产品保留临时故障注入。
5. 将结果绑定版本、配置与证据面；共享模块未闭合项在该模块任务中记录。

普通应用收录只核对其采用的呈现链和适配影响。实际Surface像素与头显最终画面分别记证。
