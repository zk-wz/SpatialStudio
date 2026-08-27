# 测试用例初始化资产

`test-cases-small.tar.gz` 保存适合随 Git 分发的小文件样本；
`test-cases-video.tsv` 保存必须联网下载的大文件清单、固定大小和 SHA-256。
运行 `scripts/init-test-cases.sh` 后，两者会合并到仓库根目录下不受 Git 追踪的
`test-cases/`。

小文件的可编辑源位于不受 Git 追踪的 `test-cases-source/`。修改后运行
`scripts/pack-test-cases.sh`，以确定性顺序和时间戳重新生成压缩包及校验文件。

## 视频来源与许可

初始视频是 Big Buck Bunny 的 1080p60、30 秒 H.264 片段。下载 URL 固定到
`chthomos/video-media-samples` 的 Git commit
`997cb58f16bc3433652506910734be75bc64d768`，初始化脚本同时校验字节数和 SHA-256。

Big Buck Bunny 内容版权为 © 2008 Blender Foundation / www.bigbuckbunny.org，
按 [Creative Commons Attribution 3.0](https://creativecommons.org/licenses/by/3.0/)
许可发布；许可与署名说明见
[Blender Foundation 官方页面](https://peach.blender.org/about/)。本仓库不提交视频文件本体。
