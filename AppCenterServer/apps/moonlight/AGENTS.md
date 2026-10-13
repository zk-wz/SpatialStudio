# Moonlight 运行依赖与硬解适配

- [配方](app.json)保留固定官方Moonlight程序与资源；qt6-wayland随主包安装，避免Qt回退X11。6.1.0-9附加固定FFmpeg9.0.2私有运行库，仅本包ELF通过RUNPATH使用，系统FFmpeg不变；补丁契约见[源码说明](patches/README.md)。
- 复用Guest Wayland、音频和GPU链；真实硬解由平台通用MediaCodec服务提供，先核对协议版本与实际硬件输出，不能移除自检或隐藏警告。CPU YUV复制明确标识，AV1、HDR及串流不得按枚举结果宣称完成。私有运行库ABI必须与固定官方程序和依赖一致，变更重新签名与审核。
