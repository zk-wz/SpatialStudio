# 应用中心内置图标

只维护 APK 静态图标、原矢量和来源许可；不承担应用供给、精选审核或网络下载。
上游输入须有固定版本 URL/包 SHA、成员路径和源 SHA；原 SVG/许可随 APK 分发。
PNG 从原 SVG 以 rsvg-convert -w 512 -h 512 生成，放 res/drawable-nodpi，保持透明/比例；
同步 sources.json 的输出 SHA。应用匹配只使用 StoreUi 的固定 desktopId 映射。
