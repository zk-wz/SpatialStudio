# 共享图像解码复用

[运行环境、应用与交付](README.md)

## 操作与边界

用户在普通 Guest 应用中打开菜单、切换文本框或返回已访问页面时，相同图像应保持原尺寸、颜色与透明度。无需设置，不改变窗口、焦点、输入或存档。仅 Guest 图像桥复用当前解码器生命周期内的 PNG、SVG 成功结果，剪贴板不参与。首次请求仍走隔离解码。切换应用不写盘，关闭解码器释放全部持有的描述符。

## 资源与失败

现有输入封印、格式、尺寸及拒绝缓存优先。复用现有内容、格式及目标尺寸组合键，不再计算摘要。仅保存通过原输出检查的不可变像素，原图与缩放分开。每次调用者独立持有一个描述符，按最近访问顺序淘汰。代理按映射访问像素，不依赖 [Android dup](https://developer.android.com/reference/android/os/ParcelFileDescriptor#dup(java.io.FileDescriptor)) 共享的文件位置。缓存资源不足时仍可正常解码。隔离进程最多处理 128 次实际解码，累计 1 秒 CPU 或空闲超时即回收，缓存命中不续期。空闲窗口为 30 秒，不预热或常驻。错误和超时沿用原处理，不缓存失败像素。验收看真实窗口、相同操作的冷暖时延、命中与进程次数，区分应用内部工作与解码等待。

## Guest 进程内复用

同一 Guest 进程反复请求相同静态 PNG 或 SVG 时，GdkPixbuf 的 Glycin 加载器在通信前按原始字节及尺寸复用成功像素。仅持有小图，按最近访问淘汰，不跨进程和重启保留。调用方仍接收独立 Pixbuf、选项与原有尺寸及更新回调，写入不影响后续请求。原尺寸通过已解码首帧返回。尺寸变更仍按目标请求。非目标格式、动画、压缩 SVG 和大型输入沿用原路径。未命中仍由隔离进程解析，保持既有拒绝语义。依据 [GdkPixbuf 2.44.6](https://download.gnome.org/sources/gdk-pixbuf/2.44/gdk-pixbuf-2.44.6.tar.xz)、[只读像素](https://docs.gtk.org/gdk-pixbuf/ctor.Pixbuf.new_from_bytes.html)与[选项复制](https://docs.gtk.org/gdk-pixbuf/method.Pixbuf.copy_options.html)。验收以空白演示文稿首次进入及切换时的宿主请求增量、画面与延迟为准。

