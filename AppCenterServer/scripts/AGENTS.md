# 分发服务工具入口

- prepare-artifacts.sh 仅同步开发者候选缓存，不创建发布、不绕过 A0/A1 验收。
- ArtifactStore 凭据属于离线开发者，不传递给服务进程、APK 或 guest。
- 后续 init/update 必须先调用同步入口，再由发布准入核验 hash、包签名和审核证据。
