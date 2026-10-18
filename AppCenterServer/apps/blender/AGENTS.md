# Blender ARM64 构建

使用固定官方源码和ARM64预编译依赖构建原生Wayland应用；依赖库尚非上游正式支持平台，不据此宣称运行兼容。交叉编译补丁只选择宿主协议生成器，并让目标代码生成器经过固定QEMU运行，见[补丁](patches/README.md)。

开发机使用原生Arch构建入口，在临时用户与挂载命名空间中保持真实UID和固定/work路径，清除能力后执行同一工具链；不支持该入口的宿主须明确报错。目标设备继续使用原有单PRoot会话。

独立便携目录保留Blender自带Python、第三方库和相对运行库路径，不覆盖公共Python或图形库。当前候选使用OpenGL视口和CPU Cycles，不提供CUDA、OptiX、HIP、oneAPI、OSL和OIDN；正常入口和包内desktop均选择同一图形后端，见[配方](app.json)。
