# 飞书桌面图标

[飞书 Linux ARM64 稳定版](https://www.feishu.cn/api/downloads) 的 Deb 通过 postinst 向图标主题注册 bytedance-feishu。应用中心不执行厂商维护脚本，因此只保留这个图标名时，桌面可能找不到图标。

[版本锁](../versions/8.4.23.json)通过[文本补丁](desktop-icon.json)将桌面文件中唯一的 Icon 行改为包内原厂 256×256 PNG 的绝对路径。保留原始 Exec、%U、邮件 MIME 类型和四个链接协议，不改主程序、动态库或用户主题。升级时核对原始桌面文件与图标位置。上游如果直接提供主题图标或可用的绝对路径，移除此补丁并更新锁。

## 启动时的 CPU 采样

头显拒绝读取 /proc/stat。飞书 8.4.23 的 libframe.so 在打开失败后仍将空指针传给 fscanf 和 fclose，导致 DetectThread 在首帧前崩溃。SRT 沿用宿主的访问权限，处理空指针属于飞书调用方的责任。[定位与复验记录](../../../docs/validation/feishu.md#启动时-cpu-采样崩溃)

[修订 2](../versions/8.4.23-2.json)的[采样适配](cpu-sample.c)保留 fopen64 的失败结果和错误码。仅当同一线程以 r 模式打开 /proc/stat 失败，随后以空流和原有的 `cpu %lu %lu %lu %lu` 格式读取时，读取及后续空流关闭返回 EOF。飞书沿用原有的采样失败分支。正常读写仍由系统库执行，不生成 CPU 数值。

主程序加载 libframe.so 时要求优先解析其自身依赖，修订 2 的处理未生效。[修订 3](../versions/8.4.23-3.json)的[加载适配](frame-compat.c)在飞书的启动环境内，仅对文件名为 libframe.so 的加载去掉 RTLD_DEEPBIND。保留其它标志和已有预加载项。这个变更会影响该库的符号解析顺序，升级时复查加载方式、采样调用和真机启动。如果上游已处理打开失败，应移除私有库及其构建输入并复验。

## 图片查看器

在头显的 Wayland 会话里，独立启动的媒体进程缺省连接 X11，连接失败后退出。[修订 4](../versions/8.4.23-4.json)沿用采样适配，在[包内库](media-wayland.c)的 execvp 调用中，仅为同时带有 `--type=mediacenter` 和 `--category=mediacenter` 的 feishu 子进程补充 `--ozone-platform=wayland`。在选项结束符之前已有显示后端时保留原值。保留原有参数、共享内存、通信通道及失败结果。厂商开始传递显示后端时移除这一层。升级时重新核对启动调用与双击预览的独立窗口。[真机对照](../../../docs/validation/feishu.md#图片预览进程)
