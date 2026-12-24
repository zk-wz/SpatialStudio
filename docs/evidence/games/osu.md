# osu! 安装、帧率与实际输出

[游戏、帧率与 Wine](README.md)

## osu! Linux ARM64首次安装与启动尝试

2026-11-11，PICO Swan固件20261022073002、Android16/PICO OS6.2.0，复用现有Debug APK、targetSdk36、客户端1.0.56及固定rootfs20260815。用户选择ARM64原生源码路线并授权运行尝试；未换装APK、未清数据或升级系统包，Android Release不在本轮范围。固定官方2026.1005.0-lazer的.NET10自包含构建、27个AArch64 ELF及九项动态依赖检查通过，独立home目录部署并经标准desktop/StoreController.OPEN启动。Wayland、Zink→Turnip/OpenGL4.6、BASS及Realm初始化成功，但BASS为No sound；一个原生toplevel和已接受的PICO容器请求不等于实际显示，宿主Surface尚未出现。设备前台为串流，SpatialStudio主Activity不可见，等待用户确认前台及佩戴状态；未取得游戏画面，不标可用或Gate通过。来源、命令、问题边界与清理范围见[详细记录](../../research/apps/osu-linux-arm64.md)。

## osu! 游戏分类图标与前台实际画面复验

2026-11-12，已保留数据安装本轮Debug APK（SHA-256 63bf61714fea05fa3d9509bdab1c850c19d63c8b0a0aa6a7f1cdecae6c16c507），未换装Android Release。osu-arm64-trial.desktop经localLaunchers显式Game注册，设备实际确认GAMES/全部、无其他应用条目，官方1024×1024原图通过APK图标渲染审计。恢复SpatialStudio前台并从应用中心标准入口启动一次，实际Surface1706×960、OPEN、contentReady=true；PixelCopy直接显示中文首次启动设置，游戏日志进入MainMenu。此前无Surface旧会话的唯一根因、后台恢复、音频No sound及完整游玩仍未证明，不把本次出窗写成完整可用或阶段Gate通过。现有窗口交用户继续，无额外开窗；详细版本、图像摘要、方法与限制见[复验记录](../../research/apps/osu-linux-arm64.md#游戏分类官方图标与正常出窗复验)。

## osu! 低帧率测量与L1延期候选

2026-11-12，用户报告严重卡顿。复用Debug教程窗口测得29.995秒内新内容约14.50fps、窗口提交29.80fps及459次fence超时，明确区分新图与重复旧图。修正公共L1超时旧纹理误按成功收敛的路径，改为FBO清空前延期并在pending时保留同root回调背压；同步校验、5ms等待及GPU主路径保持。定向rustfmt、Debug构建和模块边界通过，冻结候选b65e7306a0fb9e1eab5c86790b6ffb6cc0151f172ed1022a80ce33d30cc37839已保留数据安装；正常入口只开一个osu!窗，初始有真实Surface，但后续Surface消失，后测尚未完成。未把候选修改或窗口初始可用写成FPS改善，等待用户保持显示后复验；音频和Android Release不在本项通过范围。有效trace约24.319秒、自动Spatial表缺失及CPU/PRoot候选等限制见[详细证据](../../research/apps/osu-linux-arm64.md#低帧率测量与共享同步延期候选)。

## osu! 窗口模式失焦、帧率及坐标对照

2026-11-12，同一Debug候选及同一osu!实例；用户澄清是失焦自动最小化，Host仍存活，日志确认Guest最小化请求。通过标准Alt+Enter切到Windowed后，切到既有管理页仍保持游戏Surface有效，恢复仍为同window/peer/generation/tag；单次失焦最小化问题在窗口模式下通过。菜单最后29.996秒新内容92.71fps、提交105.88fps，游戏绘制计数截图116～121fps；此前14.5fps来自教程且为Fullscreen，不能单独归因于同步修订或外推完整游玩/头显光学刷新。物理点(427,240)光标位置及中心(854,480)菜单点击实际响应通过，实体鼠标前段及游玩输入待用户确认；不改Sensitivity、相对输入、GPU同步保护或权限。详细样本边界及来源见[对照记录](../../research/apps/osu-linux-arm64.md#失焦自动最小化窗口模式与输入对照)。

用户随后明确确认当前流畅程度已验证，当前配置的卡顿问题按用户实测验收关闭，代码单独收益的归因限制仍保持，本轮不追加帧率测试。

## osu! ALSA到PulseAudio音频恢复

2026-11-12，PICO OS 6.2.0、Android 16/API 36、Debug宿主。无窗口诊断确认共享Pulse正常而BASS默认设备初始化失败、错误3；独立ALSA Pulse插件及配置对照使初始化成功。一次离线事务仅新增alsa-plugins和pulseaudio-alsa 1:1.2.12-6/aarch64，78/4个文件后置检查0缺失；不更新其它包、固定rootfs或环境版本，不改用户配置。清除独立诊断覆盖后正常环境初始化仍成功，再经正常入口只打开一个osu!窗口，runtime确认Device=Default。单个游戏播放流未静音、未暂停，5.028秒monitor聚合480000样本中475496非零，峰值9028、RMS1771.24；不保存PCM正文。Android宿主AudioTrack为started、48000Hz双声道、mutedState=none，输出设备2。临时诊断及安装材料精确清理，用户随后确认头显声音有效，音频问题关闭；专项断续或节奏延迟未测，Android Release不在范围。音频修复本身没有Android代码修改或APK换装；详情及固定输入见[音频复验](../../research/apps/osu-linux-arm64.md#alsa接入共享pulseaudio与游戏音频复验)。

## osu! 正式供给与Debug仅安装

2026-11-12，用户确认当前流畅且有声并授权正式打包发布。新增2026.1005-2 ARM64原生完整合集，展示版本2026.1005，GitCode已发布，应用中心提供正常Game下载条目。89个包的依赖求解、安全归档结构及固定来源通过；当前testing目录实际HTTP/HTTPS健康、osu安装元数据及新合集1字节Range/总长度通过，未下载完整包到头显或执行Guest安装。Debug构建、模块边界和APK内包版本/分类/短版本映射检查通过，已保留数据--no-launch安装；仅将内容精确匹配的受管试用快捷方式移到备份目录，旧程序和游戏数据保留。正式安装入口仍待用户手动验收，Release不在本轮范围。配方、成品及边界见[正式供给记录](../../research/apps/osu-linux-arm64.md#20261005正式安装包与应用中心供给)。

---

[后篇：Wine 会话、Z 盘与融合版](wine.md)
