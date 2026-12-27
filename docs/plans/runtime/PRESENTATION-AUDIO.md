# 沉浸首帧与音频协议

[运行时计划](README.md)

按[沉浸窗口首帧交接](../../design/desktop/experience/continuity.md#沉浸窗口首帧交接)统一首次上屏和换面的正文发布，保留 Surface 身份、呈现版本、范围检查和原资源退役时序。用微信登录小窗的连续尺寸变化核对换面后的首次提交，观察不点击时灰色占位是否退出。

按[应用麦克风](../../design/desktop/experience/continuity.md#linux-应用麦克风)将 libpulse 已使用的本地地址接入现有 PipeWire。核对 ARM64 模块依赖、会话清理、输入源枚举和按需采集，分开记录协议连通和微信实测。

12 月 25 日旧版现场显示登录窗快速换面后有 EGL 提交，缺少宿主显示证据。前台录音权限已授权，桥接连接成功，未见开始录音，微信已加载 libpulse，运行目录无 Pulse 端点。首次修订后，固定窗 280×380 已提交，宿主换面时再次配置相同尺寸，约 29 秒后焦点变化才收到宿主交接。按上述设计区分固定内容和宿主留白，复测换面首帧。

[真机结果](../../evidence/communication/wechat.md#沉浸登录窗灰屏与麦克风枚举)记录换面后的正文提交、可交互状态与 Pulse 录音结果。微信内语音待手测。

按[麦克风传输设计](../../design/desktop/experience/continuity.md#linux-应用麦克风)处理机器人音和低音量。用合成采样复现小发送缓冲区的周期性丢块，按头显 20 毫秒交付节奏调整发送并为接收端留出起始余量。保持原采集模式与增益，真机只统计补零比例，不留存录音。

用户确认断续问题已解决。按[麦克风设置](../../design/desktop/experience/continuity.md#linux-应用麦克风)在现有设置事务中保存 input.microphoneVolumePercent，复用共享和沉浸空间的滑条。Android 发送前对当前有效采样应用增益，只向界面发布峰值，录音停止或会话断开后清空。保持已验证的传输节奏和默认音质。

按[精简权限与试音设计](../../design/desktop/experience/continuity.md#linux-应用麦克风)移除权限状态说明、刷新按钮和常驻电平条，保留文件位置说明。音量按十个百分点吸附。试音在设置页内复用采集源和音量，录制最多五秒后回放，支持提前停止和离页取消。检查中英文资源、编译和模块边界，安装后由用户试音。

按[音量滑条设计](../../design/desktop/experience/continuity.md#linux-应用麦克风)修复用户反馈的只能点击问题。用同一轨道坐标处理按下、拖动和释放，取消时还原。绘制 21 档刻度和五个百分比标注，保留松手保存和重置。共享和沉浸空间的拖动手感待真机确认。

按[权限与音量布局](../../design/desktop/experience/continuity.md#linux-应用麦克风)恢复授权状态。权限管理、音量、麦克风测试和文件位置分块排布，移除音量重置。保留常见文件夹说明、滑条吸附和试音逻辑。

按[设置排版](../../design/desktop/experience/continuity.md#linux-应用麦克风)撤掉额外卡片和右对齐布局，沿用相邻设置项的标题、正文与左对齐按钮。试音进度跟在按钮之后。

按[权限按钮与滑条布局](../../design/desktop/experience/continuity.md#linux-应用麦克风)将已授权按钮改为「调整权限」，将音量滑条和刻度行从 420 dp 调至 600 dp，保持系统权限入口和拖动逻辑。

按[共享与沉浸设置](../../design/desktop/experience/spaces.md)复用音量滑条，替换滚动速度、候选大小的增减按钮及应用界面大小的三档按钮。按各自范围定位刻度和标注，保持原保存入口与重启提示。

## 实时通话双向音频

按[Linux 应用麦克风](../../design/desktop/experience/continuity.md#linux-应用麦克风)，保留单一音频图、现有授权与试音互斥。采集改为独立线程，缩短读取批次，调整 Pulse 最小请求和图周期。启动和断流时重新积累余量，限制积压，区分采集丢帧、补静音和 Android 播放欠载。用自用版复核实际优先级，结合用户实时通话核对缓冲趋势和停止释放。暂不引入重采样。

### 通话静音期间恢复播放余量

按[双向音频设计](../../design/desktop/experience/continuity.md#linux-应用麦克风)，从现有采集所有者传递录音状态，按图周期读取混音。参考 [AudioTrack](https://developer.android.com/reference/android/media/AudioTrack) 的已提交帧与播放头差值，限定静音补入量，统计实际补入帧。检查固定容量、非阻塞写入、半帧保留、重建与采集结束。后续验收区分本地欠载和 [WebRTC 接收补音](../../evidence/development/chatgpt.md#实际通话的接收统计)，不得用前者改善代替实际听感。
