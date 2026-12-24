# 共享图像解码实施

[性能与资源](README.md)

1. 按[操作与边界](../../design/platform/IMAGE-DECODE-REUSE.md#操作与边界)对齐已有点击、进程和光标记录，区分进程初始化与实际解码。JNI 字体切片为空。暂不改 Guest 代理，缩放请求占比未知。
2. 按[资源与失败](../../design/platform/IMAGE-DECODE-REUSE.md#资源与失败)在宿主增加有界成功结果复用，沿用隔离预算，复用串行工作线程。Debug 仅观察汇总计数。按 Android API 36 [LruCache](https://developer.android.com/reference/android/util/LruCache) 管理容量及淘汰释放。
3. 检查模块、构建安装 Debug，在真机检查重复请求像素、目标尺寸、回收和 Impress 新建演示文稿文本切换，结果见[专项记录](../../evidence/office/libreoffice-2.md#impress-文本框与共享图像解码)。
4. 首版首次入框连续启动五个进程，暖切换每次命中 70 次仍需数百毫秒。按 API 36 [应用 Zygote](https://developer.android.com/reference/android/app/ZygotePreload) 评估共享类加载器，先核对进程时间、内存与隔离保护，启动无明显收益则撤回该配置。
本轮已实施宿主复用，应用 Zygote 因两项隔离检查失败撤回。首次与暖切换延迟仍开放。Guest 重复请求见下节。

## Guest 实施

按[进程内复用](../../design/platform/IMAGE-DECODE-REUSE.md#guest-进程内复用)，复用当前 Debug 空白演示文稿 266、70、70 次请求对照。对齐设备 GdkPixbuf 2.44.6-2 与 Glycin 2.1.5-8，构建 arm64 共享库，核对 ABI 和缩放、重复像素、写入隔离。使用正常 Impress 入口复验，保留原库，效果和供给状态单独记录。

[真机对照](../../evidence/office/libreoffice-2.md#guest-小图复用与-impress-对照)已完成。每次切换 70 次请求降至零，首次 266 降至 81。用户授权保留有效候选和原库备份，仅在当前设备生效，未发布。

## 隔离进程复用窗口

按[资源与失败](../../design/platform/IMAGE-DECODE-REUSE.md#资源与失败)先测 128 次、空闲 10 秒，再测 128 次、空闲 30 秒。对照 Guest 候选 32 次、空闲 10 秒的实测。保持 CPU、地址空间、隔离与失败回收，避免后台预加载。比较同一操作首次呈现、重复切换、实际回收原因及进程资源，保护检查失败则不采纳。

[真机回收对照](../../evidence/office/libreoffice-2.md#impress-隔离解码进程回收对照)已完成，采用 128 次和 30 秒。两组进程总数相同，30 秒允许继续使用剩余额度，但空闲驻留更久。保护检查 35 项通过。

