# 新宿决战前端资源可获取性分析

[环境、透视与资源](README.md)

2026-11-09的历史静态调研；2026-11-15相关实验模块及原生移植任务已按用户要求取消，本报告仅保留公开资源来源与独立分析。用户确认上一轮 Full 模型应用修订效果，要求分析原网页中的人物、街景和游戏逻辑能否取得，以便后续制作原生沙盘复刻。本轮仅下载公开页面实际引用的资源并做静态结构分析，没有启动浏览器游戏、操作头显、改动应用代码或构建安装；不声明动画播放、原生导入、性能或完整复刻通过。

## 结论与统计口径

可以取得足以支持复刻调研的主要输入：3 个人物 GLB、合计 46 段骨骼动画、街景生成逻辑、战斗/AI/技能参数和特效代码、2 段领域视频、1 份背景音乐。已完整下载 11 个核心文件，共 12423343 字节（12.42 MB），包括上述资源、3 份渲染/游戏脚本、1 份 CSS 及 1 份平台 SDK；模型共 8896856 字节，媒体共 2653680 字节。11 个文件是当前入口和核心代码显式引用链的已核验集合，不是全站目录总数，也不证明所有潜在隐藏入口已经穷尽。

实际下载位于项目忽略目录 downloads/shinjuku-audit/20261109/，manifest.json 保存原始 URL、字节数及完整 SHA-256；不提交第三方脚本、模型、媒体或分析器大体积输出。本报告仅保存公开链接与独立结论。

## 页面与代码边界

用户提供的[哔哩哔哩入口](https://www.bilibili.com/toy/shinjuku/index.html)是外壳，iframe 加载[实际游戏页](https://www.bilibilitoy.com/toy/shinjuku/index.html)。外壳中的引擎探测同时含 Unity/Godot 等名字，不能据此识别实际引擎；真实游戏入口导入 Three.js、CharacterController 与游戏主脚本，主程序构造 WebGLRenderer，确认当前交付是 Three.js 网页实现。

[游戏主脚本](https://www.bilibilitoy.com/toy/shinjuku/assets/game-BLyEs_iz.js)为 98603 字节，[CharacterController 脚本](https://www.bilibilitoy.com/toy/shinjuku/assets/CharacterController-CTnGkj5B.js)为 55951 字节。两份均成功下载并作为惰性文本交由 REA 解析，语法无解析失败；压缩和变量改名存在，但没有因加密容器而阻止静态阅读。REA 父证据为 ev_37cf8733f6afa0edf6c58eb6f5a2f09b23a94a78b828c5ffdced772918fb6b47，选中源码均已解析，调用/对象流等语义仍为保守的部分覆盖，不能将未知数解释成执行故障。完整证据保存在 tmp/shinjuku-audit/rea-evidence.json，原始盘点和媒体结构结果位于同目录；网页内容没有执行。

## 人物、骨骼与动画

| 人物 | 文件 | 字节数 | 骨骼关节 | 动画段数 | 三角形索引计数 |
|---|---|---:|---:|---:|---:|
| 五条悟 | [gojo.glb](https://www.bilibilitoy.com/toy/shinjuku/models/gojo.glb?v=palms-v3) | 4309260 | 39 | 19 | 121100 |
| 宿傩 | [sukuna.glb](https://www.bilibilitoy.com/toy/shinjuku/models/sukuna.glb?v=palms-v3) | 3656652 | 39 | 19 | 96114 |
| 魔虚罗 | [mahoraga.glb](https://www.bilibilitoy.com/toy/shinjuku/models/mahoraga.glb?v=palms-v3) | 930944 | 20 | 8 | 27682 |

三个请求均返回 HTTP 200，文件头为 GLB 2，完整文件大小与头部声明总长相同。JSON 块均含 1 份 mesh 和 1 份 skin，动画与骨骼数据已经随文件交付；images 数量为 0，buffers/images 无外部 URI，不需要再找外链人物贴图。材质数分别为 17、12、6，均声明 KHR_materials_specular。三者都具有 VFX_Hand 和 VFX_Chest 挂点，可用于后续手部/胸口技能特效定位。面数是按 TRIANGLES primitive 的索引数除以 3 后累加，反映模型几何规模，不代表头显性能结果。

五条悟动作：Attack、Attack2、Attack3、Backpedal、Block、Blue、Cast、Charge、Defeat、Dodge、Domain、Hit、Idle、Purple、Red、Run、StrafeL、StrafeR、Walk。宿傩动作：Area、Attack、Attack2、Attack3、Backpedal、Block、Cast、Charge、Dash、Defeat、Dodge、Domain、Hit、Idle、Run、Slash、StrafeL、StrafeR、Walk。魔虚罗动作：Attack1、Attack2、Defeat、Hit、Idle、Run、Summon、Walk。

人物原网页在加载 GLB 后将材质转换为卡通材质，并为特定身体材料添加骨骼驱动描边；这些外观步骤位于 CharacterController 代码，而非完全烘焙在 GLB 内。因而“文件能取得”不等于“直接导入原生应用就能还原原网页外观”；还须核对当前渲染器的材质、骨骼动画和描边适配。

## 街景与技能特效

当前主脚本的 $t 场景构造器生成道路、路沿、标线、28 座外围建筑、窗户、路灯、180 份碎石实例、招牌及领域神龛。rand 使用固定 seed=52 的线性同余序列，box/batchBoxes 组织静态立方体与 InstancedMesh；sign 使用 Canvas 生成中文及英文招牌纹理。该已检查构造路径没有加载独立城市 GLB，不能把“未找到街景文件”误判为街景无法复刻。可以保留尺寸、位置、种子及生成规则，在原生 Entity 中重建，或后续另行生成静态街景资产；本轮没有执行生成或导出。

主脚本的 Gt 使用球体、圆环、长方体及粒子池生成能量球、斩击、碎片、尘埃与裂痕，ut/te 保存 GLSL 顶点及片段着色器，领域地板纹理同样由 Canvas 绘制。这些不是一组可直接下载的 FBX 特效文件，而是可分析并迁移的几何、参数和 Shader 逻辑。CharacterController 还包含人物卡通渐变纹理生成和描边 Shader 修订，后续原生复刻需分别适配。

## 游戏逻辑覆盖

| 已检查路径 | 静态可见内容 | 对复刻的用途 |
|---|---|---|
| CharacterController / hs | 位移、平滑朝向、动画状态机、骨骼挂点、受击闪光、倒地、场地半径限制 | 替换当前长方体与动画驱动参考 |
| Ut 战斗 | 三连击、闪避、格挡、判伤、击退、无敌/硬直、连击统计 | 原生战斗状态与伤害时序依据 |
| Kt AI | 两阶段 Boss、距离与状态决策、技能冷却、预警与领域行为 | AI 对手逻辑依据 |
| _t 技能 | 苍/赫/茈/领域及宿傩对应术式，消耗、冷却、方向、范围和命中集合 | 手柄技能接口与技能规则参考 |
| Rt / dt 召唤 | 魔虚罗召唤、巡游攻击、适应层数、抗性和冷却 | 后续召唤能力参考 |
| $t / Gt / ut / te | 程序化街景、粒子、Shader、地板和领域环境变化 | 原生模型场景与特效参考 |
| ie / Qt / Zt | 加载/标题/开场/战斗/暂停/演出/胜负状态，HTML HUD 和视频播放 | 只迁移规则与资源，空间 UI 继续采用模型平面 |

配置表可读到具体数值，例如五条悟的苍消耗 22、冷却 5 秒、伤害 65；赫为 30/8 秒/100，茈为 65/19 秒/290，无量空处为 90/34 秒/130；另有三档难度、动画接触时刻、连击参数和 AI 参数。上述是交付代码声明值，不代表本轮实际跑局测量。

两份核心脚本内已定位的战斗状态、AI 决策与判伤均在本地 JavaScript 更新；在该静态范围未发现远端战斗裁决接口，平台 SDK 导航与统计应与战斗逻辑区分。没有据此声称全站无后端、所有逻辑完全恢复或离线完整运行已验证。原始 TypeScript 工程结构、注释、Blender 工程和美术制作过程不能由压缩后的交付包直接还原；已检查脚本未声明 sourceMappingURL，本轮没有猜测扫描未引用的源文件地址。

## CG、音乐与音效

| 资源 | 已下载字节 | 容器静态结构 |
|---|---:|---|
| [五条悟领域 MP4](https://www.bilibilitoy.com/toy/shinjuku/media/gojo-domain.mp4?v=perf-v5) | 434936 | H.264 768×386，视频约 5.10 秒，含 AAC 音轨 |
| [宿傩领域 MP4](https://www.bilibilitoy.com/toy/shinjuku/media/sukuna-domain.mp4?v=perf-v5) | 645206 | H.264 768×386，视频约 9.13 秒，含 AAC 音轨 |
| [战斗音乐 M4A](https://www.bilibilitoy.com/toy/shinjuku/media/battle-theme.m4a) | 1573538 | AAC 音轨约 95.16 秒 |

媒体先以 Range 请求得到 HTTP 206 及总长，再以完整 GET 返回 HTTP 200 并下载，分别与总长吻合。分辨率、编码与时长来自 MP4 的 tkhd/mdhd/stsd 静态字段，没有播放或主观确认画面和声音内容。普通击打、技能与环境底音在 Vt 中通过 Web Audio 振荡器和噪声生成，可迁移参数，但没有对应一套已经下载的 WAV 文件。

领域 CG 是二维视频，不能从中提取出任意视角的完整三维演出。将其显示在沙盘地板可作为后续方案；照亮附近空间的效果仍需独立设计空间材质/光效，不会由下载视频自动获得。原网页同时提供了可独立分析的三维领域 Shader 与场景色彩变化代码。

## 后续制作判断

当前可优先使用人物 GLB 与动画替换沙盘长方体，再依据固定街景生成规则制作缩小场景；战斗状态和技能参数可按当前每实例独立输入/生命周期契约迁移，保留点击面板暂停及整模型拖动，不照搬网页键盘暂停绑定。粒子、卡通渲染、视频地板和环境亮光应作为分别验证的后续能力。原版人物面数并不低，不能仅因下载体积约几 MB 就认定头显多实例性能通过。

下载资源和读取前端代码不附带作者或相关 IP 的复用/再分发授权；本轮未将这些第三方资源打进 APK 或提交 Git。若继续制作对外分发版本，资源来源与授权须独立落实。以上是资源可取得性与适配工作量判断，用户本轮尚未要求开始完整游戏迁移。

## 核心文件身份

下表对应当前已完整取得的 11 个文件；URL 以 manifest.json 为准，版本查询参数与游戏代码保持一致。

| 相对路径 | 字节数 | SHA-256 |
|---|---:|---|
| assets/CharacterController-CTnGkj5B.js | 55951 | 2e0d33516fe78bdebad2c81ee11932c1498a6b51ad359bd488f39396be9b43de |
| assets/game-BLyEs_iz.js | 98603 | 265a122d2a7d899b47ca093cedc2eae00e17e451119cf7748d5bc9e75f698e36 |
| assets/game-CqohRcQQ.css | 34229 | b638a37a8029de9a3f6ac241ec919312b6c8f2ede63d3a0fe1a3891c39c9ce40 |
| assets/three-C0OkbvKF.js | 549955 | c8410e0c46878c550caa94d8ce922fbae442fbf484ad84bc79a24f9b8ea60288 |
| media/battle-theme.m4a | 1573538 | c87c5bfd620647f7afa9adc1a59abc138c1481b9ac28c31692c7886833e777da |
| media/gojo-domain.mp4 | 434936 | 239aa07bf0d77a95010264d254ecbab251e5bf9799fbe9ac12bdab0624115348 |
| media/sukuna-domain.mp4 | 645206 | 2a4265504b6bd4dda2a032651efaee1392cbc94d6910f422033bbeac6b9c0aec |
| models/gojo.glb | 4309260 | 1b0404f1be80e69370ee9b83db2d5124a7bfca682101ff6068576f44ae7d3690 |
| models/mahoraga.glb | 930944 | a50c783ad6d4b022bb889240d6254cb6787a0427b0ae18041a76632e2c7333be |
| models/sukuna.glb | 3656652 | 18ea91148c5668849d6843494733bd38a1ec61412477eca49889e1ab949ff4d0 |
| vendor/toy-sdk.b025be2dc7e5.js | 134069 | b025be2dc7e526aa074b329d65c122f2dfbdc851203195dc3e53800aaae32de4 |

