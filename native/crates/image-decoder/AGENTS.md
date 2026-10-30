# 共享图像解析

本crate只在Android真实isolatedProcess中解析PNG/SVG，接收有界编码字节与明确授予的字体字节，返回有界RGBA；不打开路径、不联网、不依赖Guest文件系统或PRoot虚拟身份。Host负责FD封印、协议、独立进程生命周期及超时，Guest代理只传字节与检查结果，不解析图像。缺格式、外部资源、预算或隔离条件时明确失败，不能静默遗漏内容或回退到主进程解析。

依赖固定于Cargo.toml/Cargo.lock；usvg来源和通用CSS优先级补丁固定于manifest，由准备脚本生成，不修改注册表缓存。单元测试证明实际像素及恶意输入拒绝，不能代替目标设备隔离、封印及GIMP启动。PNG/SVG支持不代表全部Glycin格式或编辑工作流通过。

独立PNG支持有界eXIf/TIFF元数据：校验大小端、偏移、目录环及预算，主图Orientation的八种方向先变换RGBA再缩放，缺省为1，不使用缩略图方向改变主图；Exif颜色声明仅接受sRGB，未知颜色转换、ICC/cICP、16位及动画仍明确拒绝。必须读取IDAT后的元数据并校验附属块CRC，不能静默丢弃损坏方向。SVG内嵌PNG暂保持拒绝Exif，避免下游忽略方向；不按资源摘要、名称或应用特判。

XInclude仅支持UTF-8的base64 XML data URI、parse=xml与整份根元素插入，保留命名空间、CSS及嵌套SVG；不执行文件/网络访问，不支持XPointer、fallback或文本包含，抑制xml:base/lang修正。原输入与解码包含的累计字节至多32MiB、累计节点100000、包含深度8、最终XML深度128，展开输出至多32MiB；未知操作及超预算明确失败，不忽略内容假成功或按应用特判。
