# 分发服务工具入口

- prepare-artifacts.sh 仅同步开发者候选缓存，不创建发布、不绕过 A0/A1 验收。
- ArtifactStore 凭据属于离线开发者，不传递给服务进程、APK 或 guest。
- 后续 init/update 必须先调用同步入口，再由发布准入核验 hash、包签名和审核证据。

- build-mousepad.py 是构建机入口，读取真实基线 DB、求完整升级、验证官方包签名并原子生成 testing release；不操作设备。service.py 管理持续服务；device.py 仅通过统一 ADB 配置对真机建立 reverse。generate-debug-assets.py 只复制公开信任和配置到 Debug assets。
