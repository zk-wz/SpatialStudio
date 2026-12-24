# Firefox 视频、共享内存与隔离边界（2）

[浏览器与网页视频](README.md)

## Firefox关闭内部沙箱配置与视频解码验证

2026-10-13用户明确要求关闭Firefox内部沙箱，并要求在完成后判断实际视频播放是硬解还是软解。适用Firefox157.0-2、firefox-wayland-unsandboxed-v3，仅限Firefox及其子进程。启动使用官方MOZ_DISABLE_CONTENT_SANDBOX、MOZ_DISABLE_RDD_SANDBOX、MOZ_DISABLE_UTILITY_SANDBOX、MOZ_DISABLE_SOCKET_PROCESS_SANDBOX及MOZ_DISABLE_GMP_SANDBOX；不关闭Android宿主隔离，不改变PRoot的通用信号语义，不设置MOZ_SHM_NO_SEALS，不注入允许Utility外音频解码的偏好。

最终Debug客户端1.0.22已同签覆盖安装，APK SHA256为b1904c2a2259e0fc5ad8b1f5198638214f40ff22874ac54447069b1d45dd03e6；rootfs、home、Firefox profile及登录数据未清除。设备实际clientVersion=1.0.22，主程序环境确认五个关闭变量均为1，无MOZ_SHM_NO_SEALS。Firefox二进制及157.0-2签名包保持原字节，本次只调整启动契约及共享入口版本1.0.22-1；新固定已签本地来源firefox-unsandboxed-20261013-r1包含368包和12个完整依赖合集，元数据摘要a097bd88852c75c7f13598eaa56d606fadc09feefbbc77010c98669be33efd03，目录与文件服务均就绪，旧固定路由保留。

从正常应用中心入口创建一个自有Firefox主窗口，实际Google网页加载、地址栏输入、标签切换及视频播放控件响应通过。此前崩溃留下的Restore Session页能显示，未重置profile或删除会话恢复资料。主程序31689、RDD31860及对应内容进程在采样期间未观察到调用99/SIGSYS退出。正常xdg关闭后Guest在348ms完成close_ticket_closed，主程序和RDD均退出，窗口快照为空，无强制终止。一次辅助命令行远程导航因未接入同一D-Bus会话产生独立profile锁定对话框，已正常关闭；此诊断命令不进入产品启动配置。

视频使用本地H.264/AAC、1920×1080、60fps、30秒样本，SHA256为badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6；Guest ffprobe核对格式。只在about:logging临时启用FFmpegVideo:4及MediaFormatReader:4，未注入解码偏好、独立浏览器profile或额外调试服务。实际Surface出现不同视频画面，第一次截图time=4.383312、frames=265、dropped=80、paused=false、error=null；后续样本循环后time=2.345895、累计frames=1941、dropped=303、error=null。时间回到开头是30秒视频loop，累计帧数继续增长。此为播放及像素证据，有丢帧，不是60fps流畅度或头显声音验收。

| 实际观测 | 结果 |
|---|---|
| FFmpegVideo初始化 | Using preferred software codec h264；Codec AV_CODEC_ID_H264 is not accelerated；IsHardwareAccelerated=false |
| MediaFormatReader视频 | codec=h264；description=ffmpeg video decoder (RDD remote)；process=rdd；hw=false；conversion=AVCC |
| 音频选择 | ffmpeg audio decoder (Utility Generic remote)，未改用Utility外解码偏好 |
| 解码判断 | 本次实际H.264播放为CPU软件解码，不是Android硬件解码；不外推未测的HEVC、VP9、AV1、DRM或具体网站 |

固定[FFmpegVideoDecoder源码](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/platforms/ffmpeg/FFmpegVideoDecoder.cpp)在Init记录实际IsHardwareAccelerated，Android MediaCodec分支受MOZ_WIDGET_ANDROID约束；当前包是Linux GTK/Wayland构建，现有宿主Codec服务没有Firefox接入。关闭内部沙箱解决当前过滤冲突，不会自动建立硬解通道。如需Firefox硬解，应另行评估Gecko Linux平台解码器与现有宿主媒体服务的接入、帧传输及生命周期合同；不能只设置启用加速偏好或把GPU合成算作硬解。本轮没有实现硬解，既有宿主权限限制保持。

主机启动/配方/入口/来源49项和app-catalog JVM81项检查通过，最终Debug构建及正常运行检查通过。应用审核保持unverified，管理员对新配置的完整工作流、网站HTML5提示、WebGL、声音及头显最终显示尚未确认；本地样本不自动关闭既有网站问题。该配置属于用户接受的内部隔离降级，不作为宿主能力修复、完整安全或GPU Gate通过，真实namespace限制仍受限；Release不在本轮范围。

本轮完整矩阵0次，正常主窗口开闭1轮，同窗网页与视频采样；辅助锁定对话框1个并已关闭，未关闭其他用户窗口。about:logging已停止，当前模块None；自有视频标签关闭，导航about:blank后正常关闭浏览器。设备上本轮9个精确命名日志、临时页面及视频已删除，未改持久媒体偏好；本地临时控制脚本和逐帧日志已清理，仅保留解码器摘要、关闭事件及Surface证据。忽略目录tmp/firefox-unsandboxed-check/decoder-result.log、window-events.json及tmp/spatial-device-debug/20261013-145343-304623-capture、20261013-145411-558598-capture、20261013-145521-547428-capture、20261013-145625-426596-windows保存本次证据。

---

[前篇：Firefox 视频、共享内存与隔离边界（1）](sandbox.md) · [后篇：Chromium 启动、沙箱与图形（1）](chromium.md)
