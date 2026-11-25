# 261125 首次用户初始化完整补丁

使用固定 20260815 rootfs，沿用 261105 完整环境负载并替换 Firefox 157.0.1-5 默认浏览器安装策略及 261115 最新 Mesa 负载。首次安装通过 APK 创建用户后执行本地初始应用事务；只支持固定基线，不迁移未发布的旧用户环境。

2026-11-26 已发布至 [GitCode patches-261125](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/patches-261125)，匿名完整下载 SHA-256 与本地成品一致。首次输入准备 `python3 environment-patches/261125/prepare-inputs.py`，再执行 `bash environment-patches/261125/build.sh`；输入位于 workspace/output/payload。artifact.json 保存已核对的固定公开直链、字节数和SHA-256。Debug 可继续使用本地资源缓存，客户端也可按固定直链下载。
