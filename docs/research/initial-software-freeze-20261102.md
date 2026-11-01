# 初始软件固定输入与 a1 构建验证

2026-11-02，普通APK构建改为从GitCode下载编译后预装软件材料，以初始a1配方统一构造并核对Git预期摘要。原始rootfs独立从官网获取并严格匹配原始SHA，不要求本机转码与原开发机字节相同。已有环境的版本文件、通用补丁执行器及覆盖历史版本验证尚未启用。

## 公开供给

| 归档 | 字节数 | SHA-256 |
|---|---:|---|
| [base](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/initial-software-a1/initial-software-a1-base-3ae32675fb7b96b2.tar.zst) | 688565297 | 888cc529b69980b5d549357c957829a8133a81486d7733b39e4c3ace94de0736 |
| [desktop](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/initial-software-a1/initial-software-a1-desktop-63ccf0600aa4c6b9.tar.zst) | 653654091 | 26616f5275be254524afcb29cd615a2d3b768b9e43a8d54282cdf40ccdeb3d37 |
| [components](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/initial-software-a1/initial-software-a1-components-fa13addaa0b977c7.tar.zst) | 72427332 | cb85b3c35c43fd34036ac3f0f34b150bc32d0ed31d074e3fe33fd88a8bf8369b |
| [original-packages](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/initial-software-a1/initial-software-a1-original-packages-a0905139f3944c17.tar.zst) | 602037030 | 7920044c7fde061dc1d24fcf75ea3bfab7ddf520eaaed05cb4ef20a267e81de9 |
| [build-sysroot](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/initial-software-a1/initial-software-a1-build-sysroot.tar.zst) | 263105687 | 3510a22f5aeaf0155c5e46df1af1bfa2c4df5cdc46c89595d8fd22fd89c80f99 |

软件运行输入共443个文件；基础包原始归档保留168个精确包及其签名，发布前全部通过Arch ARM公钥验证。运行输入、原始包归档及构建目标库均已从空缓存匿名完整下载并核对大小和SHA；不依赖令牌、本机服务或原开发机缓存。构建目标库和维护用原始包归档不进入APK。

## 空资源目录实验

两个独立输出目录分别从空缓存下载并组装、复用已验证公开原始输入再次组装，得到同一完整补丁SHA-256：dd1ca7d8b326807fd7beaed2391f683b37535b5a80a68e48e528c2c8de91bfe3。两次产物均为1422817280字节的确定性USTAR。该实验验证公开材料与补丁重建，不冒称本轮重新完成了整个空clone的全工具链构建或真机初始化。

```bash
python3 scripts/initial-software/prepare.py --build-only --cache tmp/initial-software-freeze/cold-downloads --output tmp/initial-software-freeze/cold-output
python3 scripts/initial-software/prepare.py --build-only --cache tmp/initial-software-freeze/cold-downloads --output tmp/initial-software-freeze/second-output
```

10项新输入/构造回归及8项既有初始化回归通过，覆盖固定来源拒绝latest/外站、损坏缓存/成员、路径穿越、缺成员、补丁摘要不符中断、独立输出重建、受管资产替换清理旧文件及本轮rootfs转码配对。Debug APK与rootfs-manager/runtime-supervisor模块测试通过，完整 `bash scripts/build-linux.sh --skip-bootstrap` 返回BUILD OK；Gradle部分482项任务通过，JNI/ABI/ELF/资产与实际libalpm主机回归通过。最终APK逐一核对442个固定载荷、4个精确组件目录，以及本轮rootfs配对和a1身份，均通过；guest-base-manifest作为第443个材料只按设计重新绑定本轮rootfs转码摘要。原空clone完整初始化的真机记录仍见[既有分册](device-validation-phase6.md#干净目录系统初始化与只读文件覆盖)，本轮不继承为新版本运行结论，也未构建或验证Android Release。

## 官方镜像来源限制

官方当前仍公开latest文件名，没有核实到官方日期历史归档。已从该官方URL匿名完整下载829367415字节，SHA-256为42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319，当前与配置一致。仅以固定SHA约束内容不能保证官网将来仍保留旧字节；没有把rootfs作为a1软件输入上传，也没有继续使用此前误上传的GitCode rootfs作为当前来源。此限制仍需官方稳定历史入口解决，不能承诺永远可从官网重建。
