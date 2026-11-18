# 应用中心内置图标

只维护 APK 静态图标、原矢量和来源许可；不承担应用供给、精选审核或网络下载。
上游输入须有固定版本 URL/包 SHA、成员路径和源 SHA；原SVG及相应许可随APK分发；厂商PNG保留原始字节并记录来源许可。
PNG 从原 SVG 以 rsvg-convert -w 512 -h 512 生成，放 res/drawable-nodpi，保持透明/比例；
厂商已提供至少512×512 PNG时原样保留，不要求转换为SVG；同步sources.json的源与输出SHA。应用配方的 `display[].iconResource` 绑定图标，构建生成 desktopId 到 drawable 的映射。
