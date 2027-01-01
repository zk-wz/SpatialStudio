# 通用桌面字体与符号增量 270101

[字体设计](../../docs/design/platform/GUEST-FONTS.md) · [实施计划](../../docs/plans/distribution/GUEST-FONTS.md) · [制作与发布](../../docs/guides/PATCH-AND-APK-BUILD.md)

从通用版本 261230 更新。基础文件系统、应用、用户目录及可选的 Wine 能力均保留。无需安装 Wine 或访问其私有目录。通用版本号与 [Wine 270101](../wine-270101/README.md) 分属两条更新路径。

## 资源与许可

[字体制作脚本](fonts.py)列出每个固定下载地址、包版本和筛选范围。只解出字库与版权文件，不运行上游安装脚本。完整来源表随字库安装到 `licenses/sources.txt`，同目录保存各包版权文件、上游许可及声明。

- [Debian 字体包](https://deb.debian.org/debian/pool/main/f/)提供 Noto Sans、Serif、Symbols、西文办公字体、Inter、JetBrains Mono、Cascadia Mono、Fira Code、霞鹜文楷和 STIX Two Text/Math。Noto Core 选取阿拉伯语、希伯来语、泰语、天城文、孟加拉文、缅甸文、高棉文、藏文和蒙古文字体。另从 [Latin Modern](https://deb.debian.org/debian/pool/main/l/lmodern/) 选取数学字体。随包保留各自的 OFL、Apache 2.0、GUST 等许可与版权声明。
- [Noto CJK 集合](https://deb.debian.org/debian/pool/main/f/fonts-noto-cjk/)以四个 TTC 提供简中、繁中、香港、日语及韩语的黑体、等宽黑体和宋体，覆盖常规和粗体。集合内包含简中常规字形，保留 APK 原有常规体。[Noto CJK](https://github.com/notofonts/noto-cjk/tree/f8d157532fbfaeda587e826d4cd5b21a49186f7c/Sans)另补简中 Light、Medium、Black。
- [Google Fonts](https://github.com/google/fonts/tree/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl)提供 Roboto、Source Code Pro、Noto Emoji 和 Noto Sans Math，保留每个目录的 OFL 文件。[Nerd Fonts v3.4.0](https://github.com/ryanoasis/nerd-fonts/tree/v3.4.0/patched-fonts/NerdFontsSymbolsOnly)提供 Symbols Nerd Font Mono，附上项目与字体目录许可及说明。
- 复用 APK 的 Noto Color Emoji、Noto Sans Symbols 2 和原有通用环境的 DejaVu 系列、文泉驿微米黑。不分发商业字体。

## 匹配策略

[配置生成脚本](fontconfig.py)依据 [Fontconfig 配置语义](https://fontconfig.pages.freedesktop.org/fontconfig/fontconfig-user.html)生成具体字体名的 accept 列表和通用族的 prefer 列表。请求某个真实字体时优先保留原名。简中环境的 sans-serif 和 serif 分别从 Inter、Liberation Serif 起始。繁体中文、日文和韩文优先匹配对应的区域字体。monospace 首选对应区域的 Noto Sans Mono CJK，统一半角与全角字符宽度比例。保留 JetBrains Mono 等编程字体，终端图标加入等宽候选，未强制开启代码连字。

Arial、Times New Roman、Courier New 分别回退到 Liberation 系列，Calibri 和 Cambria 分别回退到 Carlito 和 Caladea。微软雅黑、宋体、楷体等使用相应开源替代。字形与字宽可能有差异，应用嵌入字体、自有排版及用户规则仍会影响最终渲染。没有应用名特例，不修改空格字符、字距或 Emoji 序列。

## 构建与安装

Linux 主机构建需要 Bash、Python 3.9 以上、curl、bsdtar、GNU tar 和 zstd。仓库根目录执行以下命令。

```bash
environment-patches/270101/build.sh
```

初次下载写入配方的 `workspace/downloads/`。统一制作工具在 `workspace/final/` 生成 `environment-patch-270101.tar` 和 `artifact-local.json`。[正式成品](artifact.json)已在 GitCode 登记，普通 APK 构建不访问制作工作区。

[离线步骤](steps.py)依赖现有环境的 Bash、Python、GNU tar、zstd、fc-cache 和 fc-list。解包到同文件系统的隐藏暂存目录，完整解包后才改名为 `/usr/local/share/fonts/spatialstudio-common/270101`。仅注册 `/etc/fonts/conf.d/52-spatialstudio-common.conf`，保留原有默认规则、个人设置及其它字体。已完成的目录在重入时复用。刷新系统字体缓存后，独立读取配置链接和字体索引。公共执行器处理维护准入、进度、目录刷新与版本提交。

本次成品包含 117 个字库文件，字体目录约 218 MiB。安装额外空间预算为 384 MiB，覆盖字体目录、压缩负载暂存与缓存开销。下载归档和外层解包空间按现有补丁执行器规则计算。

## 效果验收

2027-01-02，修订版已在自用版完成 261230 到 270101 的实际升级。用户确认飞书字体显示正确。两种测试程序、前后对照及浏览器私用区图标的适用范围见[真机记录](../../docs/plans/distribution/GUEST-FONTS.md)。

在相同语言、字号和缩放下对照中英混排、数字与半角空格、全角空格和窄空格、粗细字重、繁简日韩地区字形、等宽行列、终端图标、Emoji 和数学公式。已有环境需确认用户配置及 Wine 前缀保留。实际聊天应用和浏览器的运行结果独立记录。

2027-01-01，主机隔离对照使用成品中的安装脚本、字体和配置，重定向到临时目录，合并现有 Guest 默认 Fontconfig 规则、基础字库和 APK 共享字体。主机 Fontconfig 2.18.4 下首次执行和重复执行均可读取全部 117 个字体文件。中文环境的 sans-serif 匹配 U+0020 和 U+0031 时选择 Inter，U+3000 选择 Noto Sans CJK SC。U+9AA8 在繁体台湾、香港、日本和韩语环境分别采用 TC、HK、JP 和 KR。U+1F60A、等宽 U+F120 和 math 分别匹配 Noto Color Emoji、Symbols Nerd Font Mono 和 STIX Two Math。该对照覆盖系统字体候选。头显安装、应用渲染和已登录的飞书会话分别验收。
