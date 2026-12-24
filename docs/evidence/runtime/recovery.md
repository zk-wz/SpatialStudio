# 启动恢复、会话保留与虚拟化边界

[Linux 会话、账户与文件系统](README.md)

## 启动恢复误清理新建会话

2026-10-27，性能诊断后的环境准备出现PREPARE_FAILED，应用中心返回Rejected:SESSION。新增只读核对确认，连续多轮日志顺序为session_state starting→RUNNING→supervisor_recovery(prevState=RUNNING)，之后模型报告STOPPED而实际PRoot仍被当前进程持有。InitialApplications的清单与主机测试通过，平台完成标记尚未产生；没有删除标记或伪造准备成功，也未修改应用包。

根因在SpatialApplication新增自动准备与异步onAppStartRecovery并发：前者可以先启动Linux，后者重新读取已经被新会话覆盖的持久化状态，误当成旧进程遗留，执行onStopped及控制socket清理。接着startSession因已有进程而拒绝重建，会话模型、进程和socket不一致，阻塞环境准备和新应用启动。该竞态有真机顺序与代码共同证据，不能用它代替独立确认的19秒udev查询成本。

修复由RuntimeSupervisor及状态机承担：actor在首次prepareStartLocked前执行启动恢复；恢复在当前进程中仅处理一次，已拥有进程时不清理；异步迟到的启动回调不再重读新会话的状态文件。JVM覆盖三种旧活动状态、当前STARTING/RUNNING句柄、重复回调及STOPPED/FAILED启动；模块回归已通过。Debug增加shell受限session_recovery_probe用于最终实机验证重复回调不会改变状态、控制socket或PRoot，Release不含该入口。

最终正常Debug已同签保留数据安装，APK SHA-256为b5949afa53bdebf2ab5ff919e3e0f8f80aa2b8f7d17900f7c6cb7bf98fe77804，签署前后1155项非签名成员一致；环境准备SUCCEEDED、rootfs READY，应用中心正常打开官方Tabby，单个2085×1350窗口Focused、Surface有效且contentReady。两次迟到恢复均保持RUNNING，Guest数不变，同一PRoot PID和控制socket inode；rootfs/home目录inode及官方Tabby主程序、三份JS摘要均保持。90项runtime-supervisor JVM及最终普通Guest的50项ARM生命周期通过，P6-027完成。

最终PRoot源码与全部登记补丁1～11匹配，完整ELF SHA-256仍为358ed1b6640871b06e94acb7620bf1cbed2fbaa3f2d6a8c64c608b65862dad57，实际运行ELF与APK匹配；所有本轮信号、等待、性能提示、采样和固定地址gate已移除，未携带实验预加载库。无其它udevadm时，最终原命令仍19.938秒、退出1、相同343条错误，原卡顿P6-026/I05独立开放；不能用此启动修复或出窗宣称查询提速。设备专有探针与结果已精确清理，取证材料在忽略目录tmp/proot-sysfs-accelerator/final；Android Release不在本轮范围。

## AVF可行性结论

2026-10-12，PICO Swan、Android16/API36、PICO OS6.2.0，固件增量20260929123621。当前固件提供Gunyah且仅支持受保护VM；在保持现有固件、普通应用运行域和可信启动链的条件下，AVF暂不作为替代PRoot运行自定义Arch Linux的产品路线。重新评估须先取得固件认可的镜像签名或厂商提供的合法自定义客体启动支持。

### AVF受保护虚拟机最小演示

Debug真机已验证：独立应用通过开发管理权限导入受保护Microdroid，执行自行编译、由开发密钥签名的原生任务，完成vsock随机挑战响应并以退出码0结束，无需root或厂商为任务代码单独签名。这证明自有任务代码可在系统提供的客体中运行，不证明自定义内核、完整Linux、GPU或硬解可用。

### AVF运行Arch Linux ARM内核

官方linux-aarch64 7.2.9-1包的PGP签名及自有AVB封装本地核验通过，但真机pvmfw拒绝该AVB公钥，返回`Public key used to sign data rejected`并复位。阻断发生在Linux获得控制权之前，Arch内核本身的兼容性未验证；有效签名不等于启动固件信任该签名者。已达到当前范围的停止线，临时探针、镜像、密钥、APK及实例均已清理。

接口与引导合同依据：[Android16 AVF API](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/android16-release/libs/framework-virtualization/README.md)、[pVM镜像签名](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/android16-release/guest/pvmfw/README.md)。上述Debug证据不替代Android Release验收，也不证明AVF在其它固件或受支持签名条件下普遍不可行。

---

[前篇：用户身份与凭据密钥环](identity.md)
