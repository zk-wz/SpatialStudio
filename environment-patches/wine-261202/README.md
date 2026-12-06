# Wine 261202 能力补丁（本地候选）

修复QEMU10.0.13用户态x86同步异常信号帧的trap编号交付；CPU执行器返回真实trap后清空exception_index，旧signal frame再次读取该字段取得-1。0010将实际同步异常编号随待交付信号保留，建立对应帧后即释放；普通异步信号、没有CPU异常来源的信号、原错误码/实际故障地址以及原有保护保持，不使用Wine或游戏名称特判。之前0001 GPU及0009 INT80 TLS/LDT补丁继续保留；不修改Wine11.21、DXVK3.1.1、Mesa26.2.2和音频负载。

完整运行时安装到/opt/spatial-wine/versions/261202，支持261112-3及此前已声明起点。沿用原位受管安装、已有Prefix、保存用户数据和公共启动器的初始化失败确认流程；不自动清空或重建Prefix。以当前APK中的受管启动器作为配方载荷，两份源码一致；仅在用户实际确认能力安装后由公共事务切换版本。

## 本地制作

本配方workspace/build-inputs复用旧配方的固定QEMU源归档和ARM64交叉sysroot，workspace/runtime从261112-3的已准备完整运行时复制，workspace/input-receipt.json从该版本制作回执复制并在新构建中更新。新QEMU使用原-O2、无LTO、保留断言、静态PIE配置。构建工具仅操作本配方workspace，不执行目标程序或连接设备。

```bash
python3 environment-patches/wine-261202/build-qemu.py --jobs 12
bash environment-patches/wine-261202/build.sh
```

build.py复制本轮QEMU，调整同一GPU ICD的版本目录，打包全部已准备运行时、入口、来源与补丁；最终成品与本地回执位于workspace/final。旧版本成品不重制、不覆盖。本轮只制作本地候选，不上传、不选择新正式下载版本，实际设备异常处理、32位应用首窗和64位融合版回归待明确授权后的验收。发布或切换客户端前按[实施Plan](../../docs/progress/WINE-X86-SIGNAL-PLAN.md)与[补丁指南](../../docs/guides/PATCH-AND-APK-BUILD.md)执行。
