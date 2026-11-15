# 261105 完整环境与逐应用升级保护补丁

本补丁为当前APK选择链的首个完整环境包，目标版本261105，支持260815固定基础环境及已有261102-1、261103环境。固定rootfs保持20260815原始字节；APK只携带本包下载清单，不携带归档。旧版本作为兼容起点保留，不再要求下载旧补丁。

## 构成

成品包含patch.json、install-plan.json、progress.json、members.json及完整payload。payload包括guest-base覆盖层及其清单、共享字体、Mesa、XKB、中文输入法、凭据组件、Firefox/imv/Mousepad与共享入口的完整签名file仓库，以及managed-upgrades中的apply.sh、verify.sh、protect.py、保护名单和结构化调用契约。第三方组件和软件包沿用已有固定材料及许可证；本次修改安装编排及保护脚本，不滚动更换基础系统。

配方由scripts/new-environment-patch.py的offline-initialization模板生成，阶段声明由初始目标清单派生。build.sh调用统一build-combined.py装入公共保护实现并核对安装目标，最后由prepare.py校验、计算成员摘要、打包及计算空间预算。输入材料留在workspace/output/payload；它们由各组件既有制作入口准备，不要求其他开发者复建。APK构建只读取最终发布清单。

## 全新环境执行顺序

1. 下载并完整校验本包、安全解包、核对全部成员及APK元数据，取得版本和维护准入。
2. 在唯一版本事务内展开覆盖层，配置账户、字体及Host应用入口。
3. 准备或复用唯一Linux会话，检查应用目标，准备本地签名仓库与公钥。
4. 对覆盖层中实际已安装的foot/foot-terminfo、定制glycin及pacman先写入标准更新排除并读回验证。
5. 按firefox、imv、mousepad、spatialdesktop-app-entries顺序处理：仅安装缺少目标，检查实际版本及对应desktop，立即添加该目标的IgnorePkg，并分别由apply和verify检查两份pacman配置；本目标保护完成后才处理下一个目标。
6. 检查并安装缺少的GPU依赖，安装私有Mesa，准备公共启动配置与凭据服务。
7. 核对保护名单中所有实际已安装的受管应用与组件，补齐剩余规则并独立验证。
8. 全包检查完成后原子提交261105，再刷新目录、复核目标版本并完成初始化。

使用本地签名仓库，不刷新数据库、不执行系统升级或联网取钥。已有较新版本保留；已完成的初始应用选择保持用户后续卸载。安装成功但排除写入/检查失败时整包失败，保留已经安装的内容及诊断，不伪报成功、不回滚或自动续跑中断事务。

## 已有环境执行顺序

261102-1及261103仅执行保护名单的补齐和后置检查，然后提交261105及刷新目录。初始化覆盖层、预装应用、GPU和凭据准备阶段均明确跳过，不重装已有环境、不补装用户主动卸载的软件；版本文件异常或pending事务仍拒绝更新。现有Linux会话沿公共准入复用，保护脚本不创建第二个PRoot。

## 制作、发布与验证

```bash
bash environment-patches/261105/build.sh
python3 AppCenterServer/scripts/publish-artifact.py --file environment-patches/261105/workspace/final/environment-patch-261105.tar --tag patches-261105 --descriptor environment-patches/261105/artifact.json --patch-version 261105
```

新完整成品发布后核对匿名完整字节，大小与SHA-256以artifact.json为准。validation/coverage.json绑定成品摘要，当前为pending：仅构造与静态校验，不声称覆盖包真机等价已通过。当前用户明确要求单包Debug交付，未验覆盖不阻断Debug编译；正式Release消费仍要求全部起点覆盖实际通过。运行验证由用户手动执行；构建和发布不代表初始化验收通过。
