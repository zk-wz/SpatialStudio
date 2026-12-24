# 快捷方式、托盘与最小化（2）

[首页、窗口与系统协作](README.md)

## 首页最近文件的默认打开路径

2026-10-28，用户报告首页点击最近图片和视频均启动Firefox，且窗口为标签崩溃状态。目标为PICO Swan、Android16/API36、PICO OS6.2.0、默认客户端清单1.0.50，沿用单PRoot/Smithay。实际软件为glib2 2.88.3-1、xdg-utils1.2.1-2、file5.48-1，诊断及交付均使用Debug，没有Android Release。

真机按MIME查询的默认关联正确：JPEG/PNG→imv、MP4/WebM及Matroska别名→内置播放器、文本→Mousepad、目录→Thunar；GIO和xdg-mime一致。首页使用xdg-open，当前无完整桌面环境，进入generic分支；其xdg-mime文件类型查询调用file，后者对实际可读的近期JPEG/MKV输出非MIME的no read permission文字且退出0，因此无法选中默认desktop，随后按浏览器候选直接启动Firefox。当前Firefox主进程确实没有五项已声明MOZ_DISABLE_*环境；该路径绕开既有desktop覆盖，重新暴露已知运行域限制。本轮没有取得新minidump栈，不把所有Firefox崩溃归为同一原因。

权限最小对照没有读取或记录文件正文：Guest uid1000的实际open成功，os.access与GIO均确认可读，包含home内600权限及共享存储文件；不能将file输出当作真实UID缺少文件权限。file自身启用沙箱时失败，单次独立`file -S --brief --dereference --mime-type`对照返回image/jpeg。依据[file5.48源码](https://raw.githubusercontent.com/file/file/FILE5_48/src/file.c)，该选项影响其沙箱路径；本轮只定位到此组合，不声称已区分Landlock、seccomp和PRoot的具体调用边界，未修改file、PRoot、权限或产品保护。此对照仅诊断一次，达到因果阈值即停止，没有把-S写入产品默认值。

修复位于首页共享打开入口StoreController.openGuestPath，改用独立argv执行`/usr/bin/gio open -- <guestPath>`，沿用原有GUI准备、启动反馈与准入。GIO是已有glib依赖，使用标准MIME/desktop机制，未新增依赖、完整桌面或后台服务；它遵循用户默认选择和已有desktop环境，不按文件扩展名指定程序，也不以浏览器回退冒充成功。依据为[GIO默认应用API](https://docs.gtk.org/gio/type_func.AppInfo.launch_default_for_uri.html)、[GIO命令行实现](https://github.com/GNOME/glib/blob/main/gio/gio-tool-open.c)和[Desktop Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)。没有修改个人默认关联、Firefox profile或签名软件包；第三方自行调用原xdg-open的file沙箱限制仍未修复，不扩大为整个Linux环境的兼容通过。

`:app:assembleDebug :app:testDebugUnitTest checkModuleBoundaries`通过，使用`./scripts/install-linux.sh --configuration Debug`同签覆盖安装，未卸载或清数据。已验证设备包SHA-256为`53384ec9c0fd47a530f8dfaa3d5cffcb2389918ac37330da35468c208ad56af8`，设备实际DEX包含修复入口，DeepSeek圆角商店素材保持。共享构建输出随后发生变化，不作为本轮已验证制品；设备实际包另保留在忽略目录的verified-debug.apk。rootfs及Linux home目录inode保持，用户主MIME配置SHA-256仍为`7e8c8513728bde16a5f9bd0010844c55f6ec356cabf9c45454fe880e39e397c7`。

验证预算为图片和视频各一次首页实际点击，串行执行、同时最多一个测试内容窗口，完整矩阵0次。先对既有管理页PixelCopy确定坐标，点击最近文件中的公开雪山JPEG，实际创建imv窗口，1600×900 Surface截图显示完整图片，随后通过正常关闭入口结束；再点击首页原有共享存储MKV，实际进入内置播放器PLAYING，2560×1440 HEVC、LIBMPV_ANDROID/MEDIACODEC/ANDROID_OPENGL_SURFACE，播放40206ms、964次Surface更新、errors0、droppedFrames0。未创建Firefox窗口，实播结束后媒体根与Linux窗口均为空。

视频帧抓取第一次在播放中被既有入口以requires_paused_valid_surface拒绝；按要求暂停前窗口已结束，未重复打开视频，因此本轮不声称取得独立视频像素截图，也不推导完整媒体、性能或头显Gate通过。播放状态、持续Surface更新和原首页选择行为与图片实图分别记录。自有Guest诊断脚本、结果、设备端PixelCopy文件和包含用户文件名的首页临时截图均已精确清理，未写入最近文件、默认程序或用户视频；脱敏诊断及公开图片证据留在忽略目录tmp/recent-file-defaults。P6.1-027其余引导与头显范围、各应用审核及G0～G6状态保持。

---

[前篇：快捷方式、托盘与最小化（1）](activation.md) · [后篇：窗口身份、首帧与尺寸（1）](windows.md)
