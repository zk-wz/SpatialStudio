# PICO 豆包悬浮球制品分析

[空间布局与窗口](README.md)

固件分析目录的应用清单指向 `com.pico.assistant`。从头显只读取得系统 APK，Android 构建工具解析的中文标签为「豆包」，版本 0.8.511，版本码 8511。APK SHA-256 为 `4f3b55bb1dcaff94de46ffed3c41f212e6cee1aa143d1cc9a23553337b65097a`。REA 归档条目证据 `ev_cfb488a98d1f3cbcfa46739d38339efcca83d23b27c20b1af9b8223d155f7032` 确认 `assets/DouBaoProject.bundle` 为 5,135,026 字节的 ZIP。包 SHA-256 为 `48aa16d8ea2874c7a649560b7944dba4d469838e4a8303fbdf39a1a216279d00`。固件清单中的 0.8.509 是较早版本。

REA 的 Android 反编译供应器缺少兼容的 JADX MCP JAR。使用已有的独立 JADX 1.5.6 定向读取同一 APK 的 DEX，确认加载器用 `AssetBundle.load` 打开该资源，再用 `Entity.load` 加载 `doubao_V006`。绑定代码查找 `Ball_v002_skin` 并读取其动画库。使用 ZIP 目录及 Zstandard 解码核对包内布局。包声明导出版本 6.2.0、最低兼容 6.1.0。

`109.scene.data` 将球节点 `Ball_v002_skin/Sphere_Grp/SphereA_Geo` 绑到 `108.mesh.data` 和骨骼资源，节点材质引用 `sg_circle_line`。场景含 `Ball_think`、`Ball_talk` 和 `Ball_listen` 等动画。材质实例 `50.materialinstance.data` 对应 MaterialX `49.shader_origin_mtlx.data`。图声明无光照表面，由 UV 纵轴出发计算光带宽度、中心强度、边缘渐隐和亮度上限，可通过进度改变。该图描述材质输出，制品静态证据不能确认每种球状态的最终头显画面或光学观感。

SpatialStudio 独立实现网格、透明球壳、前后两条 UV 光弧和收展动效。原应用模型、材质图、贴图与动画仅用于本地分析。公开 API 与锁定 SDK 6.1.9 的现有项目调用交叉核对。[PICO 模型](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_模型.md) · [PICO 材质](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_资源管理_材质.md)

