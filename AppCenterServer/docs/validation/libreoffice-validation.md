# LibreOffice 启动修复验证

[应用验证](README.md)

2026-10-14，LibreOffice 26.8.0-3沿用上游26.8.0.3主体，仅替换同源oosplash启动器。普通Android应用UID不能访问/proc/version元数据，但/proc的statfs仍返回真实procfs；旧启动器将单个节点的EACCES误报为未挂载。补丁改查文件系统类型，实际检查失败和非procfs仍退出，不伪造节点、权限或成功。

版本锁见[26.8.0-3](../../apps/libreoffice/versions/26.8.0-3.json)，实现与维护见[启动契约](../../apps/libreoffice/launch.md)及[补丁说明](../../apps/libreoffice/patches/README.md)。官方源码归档SHA-256为42116e256933aa575974e420ffa04f7cd7096f4b7ca5d0907ddeaf2a07f68f94；交叉编译器固定aarch64-linux-gnu-gcc16.1.0-1。保留上游Java初始化、单实例转发、信号转发、pagein和重启；没有切回直接执行soffice.bin的历史方案。

[检查函数测试](../../apps/libreoffice/test-startup-check.py)覆盖有效procfs、缺失、权限拒绝和错误类型四项。源码包解包保持Guest绝对软链接，构建时不跟随至宿主根目录；三个[边界测试](../../tests/test_source_package.py)通过。包与原26.8.0-2逐成员比较，11663个文件或链接不变，仅启动器、包元数据和构建记录改变。

生成包SHA-256为aa44902c4a9fac2456eb4a787e4f8986aa1f37cfbadb7e2d98db965db9361efa，安装后oosplash SHA-256为1fcef39d8fa13e2e15965515a4acb334a97cdda512d8a1f2677dad34e859cd9f。[客户端1.0.30](../../apps/client-versions/1.0.30.json)匹配libreoffice-startup-20261014-r1，含372包、16完整依赖合集和18下载入口；真实Debug应用中心标准签名升级Completed，reindexFailed=false，同签名部署未清数据。

合并微信供给的[客户端1.0.32](../../apps/client-versions/1.0.32.json)及wechat-center-20261014-r2继续采用同一启动器修订，安装摘要保持，三个入口正常启动及工具栏图标、模板缩略图通过。Writer中文样本显示与另存、合成文本编辑、ODT新进程重开及PDF导出通过；Calc公式19+23得到42，ODS同时保存公式和数值，重开实际画面仍显示42；Impress正常入口、ODP另存、新进程中文页面及F5播放的实际画面通过，Esc返回正常。本轮办公窗口、独立测试目录及临时诊断脚本已清理，保留应用配置和安装记录。三个入口仍为unverified，构建、供给及Debug验证不替代管理员对当前版本的确认；未安排Android Release。

