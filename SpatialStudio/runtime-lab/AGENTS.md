# 运行时实验

仅 Debug，独立包名和 UID。复用产品构建任务输出的 SRT，保留内核直调对照，复用 compositor-host 的 JNI 接口和 image-decoder 的隔离服务。固定测试数据和随包 Linux ELF 与项目构建的固定桌面测试资产，不连接用户会话、不加载外部程序。遵守根目录第 4 节。
