# 公共隔离解码后端

## 配套维护 gdk-pixbuf2

**维护范围是两个运行库包：`glycin` 和 `gdk-pixbuf2`。** 后者是 GTK 图片库，不是仅在 Firefox 配方里处理的依赖，也不是单独的商店入口。当前已确认能加载的组合为项目 `glycin 2.1.5-8` 与 Arch Linux ARM `gdk-pixbuf2 2.44.6-2`。换成 `2.44.8-1` 后，即使 `libglycin-2.so.0` 名称不变、包管理器仍认为依赖满足，GdkPixbuf 也会因缺少 `gly_pixel_density_new` 而无法加载。参见 [GNOME 对像素密度接口的说明](https://blogs.gnome.org/sophieh/2026/08/07/gnome-fellowship-july-2026)。

- 更新运行库、基础环境或应用依赖快照时，明确记录两个包的完整版本与来源。一起跟踪安全修复，不只更新 `runtimeRecipes` 里的 `glycin`。优先复用相容的 ARM64 仓库包；[GdkPixbuf 小图复用](../../gdk-pixbuf2/patches/README.md)是独立的本地候选，不是正式配套包。
- 核对动态链接的实际导入与导出，在目标环境启动 GTK 应用并显示 PNG、SVG，确认隔离解码及失败保护有效。保留项目代理和隔离服务，不能简单改用无适配的仓库 Glycin。分别验证首次安装和从旧环境升级；不能只凭包名、依赖求解、同名动态库或启动码确认。
- 项目 `glycin 2.1.5-6`、`2.1.5-8` 仍拥有隔离代理时，客户端抑制 `gdk-pixbuf2` 的单独自动升级。换修订前与客户端维护者一起确认配套升级路径；若仍需保护，应同步调整覆盖修订。确认新组合可独立滚动升级后再解除配套限制，复核 `pacman-conf IgnorePkg`、用户自定义规则、终端常规升级计划和应用中心安装计划。不得用自动降级处理已损坏环境。

## 隔离解码后端

宿主内核缺少user/PID namespace，路径映射不能提供真实隔离；直接运行原loader或将其标为NotSandboxed会授予解析器普通Guest文件权限。本补丁在公共Glycin库增加明确的AndroidIsolated机制，通过受控字节代理调用宿主isolatedProcess服务，应用名称不参与判断；未配置格式保留bubblewrap，内核拒绝时不自动降为无沙箱。

GNOME 2.1.5归档中的C库使用Rust glycin 3.1.0（Crates.io），两份来源分别校验；补丁应用于校验后的Rust源码。代理采用Tokio当前线程执行D-Bus与FD传输，避免在宿主禁止set_robust_list时创建glibc工作线程；Parent库与代理分别构建，避免Cargo feature合并改变Parent运行时。代理设置父进程死亡SIGKILL并持续轮询D-Bus直到断开，防止普通父进程退出后残留；这属于既有代理的所有权修复，不授予额外宿主能力。代理在接受图像字节前加载公共库导出的原始seccomp策略，新增getsockopt、setsockopt及socketpair仅用于身份核对、超时与传输；没有吞掉宿主陷阱或伪造namespace成功。PNG/SVG解析只在Android隔离UID/SELinux进程中发生，输入输出必须为有界且完整封印的memfd，服务缺失、崩溃、超时或输出校验失败直接报错。

FD协议v1支持静态8位PNG与不引用外部资源的SVG、RGBA8及有界缩放。宿主共享解析器支持UTF-8 base64 XML data URI的有界XInclude子集，保留命名空间、主题CSS和内层SVG视口；外部引用、DTD、XPointer、fallback及文本包含仍拒绝。累计输入和展开结果分别限制32MiB、节点100000、包含深度8及最终XML深度128；此兼容不改变代理协议、身份校验、封印或隔离配置。不能表示的ICC/HDR/方向元数据、动画、16位PNG、SVG字体和裁剪请求明确拒绝；这不是全部上游Glycin格式能力的完成证明。其它格式仍由原始loader保护，不能改为Guest直接解析。实际缺图先定位具体输入和返回码，再区分共享解析缺陷与能力边界；不把实现缺口笼统归为宿主能力不足，不自动扩大格式、字体或色彩范围。

Guest D-Bus对端的SO_PEERCRED UID可能是虚拟身份，因此代理使用该对端真实PID在已绑定的宿主procfs读取有效UID，并与自身实际UID一致性核对，再锚定Host socket的真实SO_PEERCRED；不使用虚拟root作为Android身份、不硬编码应用UID。Host输出完整封印的RGBA FD；Parent只读映射并校验封印、尺寸、步长和确切文件长度，再复制到应用私有缓冲，保留上游方向、色彩及格式处理。此处存在明确的CPU复制，不宣称零拷贝。

配置在原有对应格式声明中增加IsolationBackend=android-isolated-v1，保持其它格式配置与依赖。库ABI和原有枚举值不变，新机制只在Rust内部追加；服务不可用时不回退。采用支持真实namespace的宿主或上游提供等效Android隔离后端时，重新评估并撤回此补丁。

构建通过prepare-build.py校验归档、Rust crate、代理源码、脚本与补丁hash，为嵌套crate初始化独立Git根后执行git apply --check、应用及反向检查，防止上层工作区使补丁路径被静默跳过；Cargo沿用官方发布锁，只替换本地Glycin并加入代理。签名运行包通过runtimeRecipes加入统一冻结仓库，不建立库的应用中心卡片。
