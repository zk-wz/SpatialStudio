# Phase 6：运行时与桌面集成

## 离线基线

`scripts/fetch-guest-base-linux.sh` 制作 APK overlay，版本/hash 由 `versions/manifest.json`
固定；foot、terminfo、字体、基础工具离线可用。rootfs 解压及 overlay 完成后才发布 READY，
不能为打开终端在设备侧执行在线安装。yay 为高级工具，不参与正式应用目录。

RootfsManager 处理原子安装、基线文件和使用权；GuestProvisioner 处理受控资产 staging、
运行环境及签名来源；PackageService/libalpm 负责依赖事务。覆盖运行中 ELF 必须原子 rename，
只有完整供给成功才写 marker。

## 应用中心

`:app-catalog` 结构化解析 desktop 和已安装所有权，签名项目目录投影决定在线安装范围。
`:package-manager` 使用 [v5 协议](../../protocol/package-schema/v5.md)，会话控制为
[v7](../../protocol/control-schema/v1.md)。终端始终内置，Mousepad 为首个 testing 候选。
直链发布及本地服务布局见 [服务器设计](../../AppCenterServer/docs/plan.md)。

## 输入、剪贴板与音频

Android IME 经 Smithay text-input；中文组合/密码框完整真机矩阵待完成。
文本剪贴板双向，以 origin 防循环，无焦点不读宿主剪贴板，正文不入日志。
Pulse pipe-sink 输出 s16le/48kHz/stereo，经 FIFO 到 Android AudioTrack。
音频准备属于所有普通用户应用的统一 launcher，session PID/socket 按代清理。
Back 根据兼容能力声明和输入事务去重，不能以画面是否变化推断应用已处理。

设备范围和待验项见 [Phase 6 验证](device-validation-phase6.md)；不在本页另建任务清单。
