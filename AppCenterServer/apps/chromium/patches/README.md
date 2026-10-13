# Chromium特供版最小视频硬解构建

当前配方为153.0.8010.36-5（r13），源码固定Chromium153.0.8010.36。可独立核验的单应用清单为client-versions/chromium-codec-minimal.json；Debug1.0.21联合客户端是本机验收批次，其中其他应用配方按各自工作维护。保留官方Arch Linux ARM包作为包装基包，当前应用入口只提供Chromium特供版。

## 保留的修改

| 输入 | 用途 |
|---|---|
| 0001-host-backed-cpu-video-decoder.patch | 注册Host VideoDecoder，消费真实Android MediaCodec输出的普通内存I420帧 |
| 0002-linux-decoder-sandbox-logging-include.patch | 为使用LOG(ERROR)的Linux解码沙箱文件补充base/logging.h；不改变沙箱策略 |
| args-r12.gn | 正常优化的ARM64/Wayland消费者构建；保留运行时CHECK和编译器加固 |
| chromium-launcher-minimal | 统一商城启动参数及既有用户profile，不开启额外绘制优化 |

已撤除软件Viz纹理重采样、额外绘制/媒体trace补丁、Blink绘制快照门控及Skia blur/Blink layerize实验，相关旧配方和脚本已退出当前源码树；已签发布文件保持原字节。标准VideoDecoder内的基本诊断点默认不开启详细统计，不以其名称或日志代替硬解出帧证据。

## 消费合同与支持边界

浏览器解复用并转换Annex-B，经同UID校验的有界v2 Unix协议请求Host硬件MediaCodec，接收紧密I420并交给现有VideoFrame/软件合成。保留输入背压、8槽帧所有权、EOS排空、seek/generation取消、5秒续期、超时和真实失败回退；不能删成忽略错误或覆盖在用帧的简化实现。

支持H.264 Baseline/Main/High和受固定解复用构建约束的HEVC Main，8bit SDR；加密/HDR/Main10/AV1、低延迟WebCodecs/WebRTC和硬编码不在本修订范围。原生Wayland/ANGLE与已接受的内部沙箱关闭边界保持；此消费者不新增通用VA-API/V4L2设备，不伪造DRM/GBM或GPU能力，CPU帧复制及软件窗口合成仍存在。

## 可复现构建与导入

版本锁153.0.8010.36-5.json固定官方源码、两项补丁、构建脚本、GN参数、depot_tools及已编译r13导出摘要。下载、完整源码、工具及产物进入workspace；compile-minimal.sh/compile-minimal.py构建完整ARM64资源树，import-runtime-minimal.py包装标准Arch包并签名。成功编译、验签或固定导入摘要均不替代Debug实际播放验证。

```bash
AppCenterServer/apps/chromium/build.sh 153.0.8010.36-5
```

已锁定导出可按以下入口导入，归档与chrome ELF摘要必须同时匹配；不覆盖已经生成的同版本标准包。

```bash
AppCenterServer/apps/chromium/build.sh 153.0.8010.36-5 --import-runtime "$R13_ARCHIVE"
```

源码适用检查与补丁生成分别由check-source.py、patches/check-source.py、check-sandbox-fix.py及generate-patch.py负责，固定原始输入和输出见source-lock.json及sandbox-build-fix-lock.json。只按版本锁顺序应用0001、0002；修改payload后重新生成补丁和摘要，提升包修订，不静默修改已发布输入。

```bash
python3 AppCenterServer/apps/chromium/patches/check-source.py --source "$SOURCE_DIR" --applied
python3 AppCenterServer/apps/chromium/patches/check-sandbox-fix.py --source "$SOURCE_DIR" --applied
python3 AppCenterServer/apps/chromium/patches/tests/test_transport.py
```

9项传输/内存池检查使用实际POSIX客户端及Unix socket，覆盖分片、输入忙、4K帧、8槽上限、flush/EOS、同UID拒绝、跨线程归还和异常长度；它不代替浏览器媒体层与Android硬解验证。

## 当前运行验证

r13已完成编译、签名供给及Debug1.0.21商城安装/正常入口复验，真实QTI硬解出帧、独立4K60软件对照、seek/暂停和全屏已取证。独立1141×1273样本硬解小窗/全屏回调55.96/54.77次每秒，软件小窗48.66次每秒；不是持续60fps或头显光学帧率。正常用户窗口1971×1378后续硬解连接累计8925帧并正常释放。首次自动播放初始化曾出现transport_error，重新播放后恢复，原因未确定；保留一份r12回退制品，不以随后成功抹掉异常。管理员已确认r13当前基本体验可接受，接受相对系统浏览器的响应损耗，停止继续优化；长期稳定性、完整能力与Android Release验收独立维护。

官方消费接口依据：[解码器工厂](https://github.com/chromium/chromium/blob/153.0.8010.36/media/renderers/default_decoder_factory.cc)、[VideoDecoder合同](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/video_decoder.h)、[VideoFrame所有权](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/video_frame.h)。
