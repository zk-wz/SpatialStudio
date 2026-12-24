# 当前Debug供给的GitCode发布核对

[制品与发布核对](README.md)

2026-11-01，当前默认客户端1.0.56及本地已签发布gecko-window-context-20261030-r2的24个合集全部上传；另将Typora1.14.9-1按历史已签快照单独发布。Blender排除。应用审核状态不因上传改变，Android Release不在本轮范围。

| 批次 | 客户端选择 | 应用合集数 | 总字节数 | 恢复清单 |
|---|---|---:|---:|---|
| [apps-2026-11-01](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-11-01) | 1.0.56 | 24 | 15754311270 | [当前完整清单](../../bootstrap/gitcode-apps-2026-11-01.json) |
| [apps-2026-11-01-typora](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/apps-2026-11-01-typora) | 1.0.43的Typora子集 | 1 | 620537531 | [Typora独立清单](../../bootstrap/gitcode-apps-2026-11-01-typora.json) |

## 字节与设备版本

当前24个合集与签名目录的文件名、大小、SHA-256及全部内部成员/gzip CRC上传前逐项核对，PUT后再次核对本机字节未变化。25个新附件均由GitCode实际Release查询确认存在，并逐条匿名Range读取返回206及匹配总大小；没有把单字节Range描述为所有远端完整文件摘要复验。

设备实际包数据库为Tabby1.0.238-5，主ELF摘要1632f6728c74ab8cf81eadee8965e0c1fb806eda7d42ed10bbf1eec2adc08eef与本机已签包一致；上传的是该版本的已签完整合集，不是未发布的1.0.238-6。程序和原签名保持，没有打包用户配置或凭据。

Typora历史完整tar.gz曾不在文件目录，但原标准包、签名和冻结快照仍在。使用原快照和原数据库重新求解/封装，最终文件名、620537531字节及SHA-256=a3e3170aea4fec2c54006995542a045440e5d972d8e56a1838fee0f496514cdf与原已签发布完全一致；没有重签、换私钥或混入当前统一数据库。独立清单只包含Typora，不冒充1.0.56全量供给，也不自动改变APK应用列表。

## 当前默认与规则

默认bootstrap/gitcode-app.json更新到24合集的1.0.56清单，旧1.0.42和更早批次继续保留。当前已有19款的主程序及原签名与上次公开批次保持，变化在共享入口、数据库和依赖等合集内容；新增Tabby、Evince、Okular、Papers与Zotero。取消客户端数据清理后，各应用buildInputsSha256均未改变，不为移除按钮重签全部Linux主包。

合集内容及公共平台拆分方向见[合集契约](../bundle-contract.md)。当前运行仍为v4完整合集，公共平台/应用独立包只是已固定的后续方向，尚未实施，不能承诺当前数据库变化不再联动。

PAT已改为.secrets/gitcode/token，以隐藏输入和0600原子保存，.secrets目录0700并被Git忽略；目录私钥、OpenPGP密钥环和开发TLS同样使用持久位置，配置schema拒绝放入tmp。原签名私钥没有恢复或替换；本次沿用原签名即可上传。

## 验证

213项供给/服务测试中206通过、7项因宿主缺少xdg-utils跳过，23项配置检查通过。85项目录、78项包管理、128项app及82项rootfs共373项JVM测试、Debug构建和模块边界通过；样式检查0错误、3条既有collectAsState生命周期提示，局部patch没有设计JSON，未声明全量设计保真。

为排除并行任务的工作区改动，另从Git暂存区建立独立快照复查：211项供给/服务测试中203通过、8项因快照缺少可选宿主条件跳过，23项配置检查通过，TODO校验通过；未把其它任务的构建锁定调整纳入本次提交。

最终Debug保留数据安装且APK摘要与本机构建一致；实际imv详情页只显示一个卸载按钮，清理/重置入口消失，后台清理实现及Debug数据操作入口同步删除，没有执行用户应用卸载或新增Linux窗口，近期崩溃缓冲未见本应用新崩溃。此证据不等于全应用重新审核或完整卸载故障矩阵。

