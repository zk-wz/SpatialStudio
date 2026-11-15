# 261115 Mesa 26.3.0 通用驱动增量补丁

本包仅在通用261105已完成后的叠加环境运行，支持起点严格为261105；不是干净rootfs初始化包，不重放历史覆盖层、不补装应用、不重置HOME、不修改Wine能力或其版本行。首次初始化必须先执行原261105，再执行本包；已有261105只执行本包。基础rootfs始终为原始20260815。

## 安装范围与顺序

1. APK公共执行器检查Guest和Host通用版本、pending及维护使用权，复用单PRoot会话，调用本包apply和verify；本包不启动/停止Linux、不修改环境版本文件或Host记录。
2. 在已安装的/opt/spatial-gpu及gpu-provision-v1上核对26.2.2/rev18来源，拒绝只有基础镜像或来源不符的环境。Wine已安装与否均保持。
3. 从本包本地gpu-mesa.tar.zst展开26.3.0到受管临时目录，检查成员路径、链接、尺寸、权限、ICD/EGL配置及实际动态链接依赖；不联网、不调用pacman、不比较解包文件摘要。
4. 逐个替换本包声明的受管驱动文件，仅删除旧libgallium-26.2.2.so，其它文件和用户配置保持。检查完成后原子写入gpu-rev-19-mesa-26.3.0-incremental供给标记；失败不记通用版本、不自动回滚或重试。
5. verify独立读回实际文件、动态依赖和供给标记；两段成功后由APK提交通用261115，保留wine行及其独立Host记录，并激活新负载供后续缺失组件准备使用。

旧261105成品不改写，仍携带26.2.2/rev18。APK按已激活负载选择相应GPU身份，不能在旧初始化阶段把旧驱动标为26.3.0，也不能在用户暂缓升级时提前覆盖当前环境。

## 制作与发布

Mesa固定来源为https://archive.mesa3d.org/mesa-26.3.0.tar.xz，MIT及组件许可证见成品sources。维护的补丁为0001/0002/0003/0004/0006/0007/0008；26.3.0已有按交换链图像回收呈现信号量及KGSL轮询/截止处理，移除旧0005，0003仅保留有限毫秒上限。A840清屏与A8xx存回修复继续保留，旧版运行证据不自动授予新版。

```bash
bash scripts/build-mesa-linux.sh
bash environment-patches/261115/build.sh
python3 AppCenterServer/scripts/publish-artifact.py --file environment-patches/261115/workspace/final/environment-patch-261115.tar --tag patches-261115 --descriptor environment-patches/261115/artifact.json --patch-version 261115
```

制作只复用项目固定ARM sysroot，不对Guest或目标依赖执行滚动升级。APK构建只编入已发布清单，不执行以上制作操作、不携带驱动归档；发布成品与下载摘要按[补丁指南](../../docs/guides/PATCH-AND-APK-BUILD.md)维护。本轮安装与运行范围见[验证记录](validation/upgrade.md)，不代表Android Release、完整应用矩阵或性能验收。
