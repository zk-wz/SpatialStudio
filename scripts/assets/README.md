# 测试用例初始化资产

`test-cases.tar.gz` 保存随 Git 分发的测试集源。运行
`scripts/init-test-cases.sh` 后会生成 `test-cases-source/` 和 `test-cases/`。

需要联网下载的大文件由对应目录下的 `.remote-files` 记录文件名、大小、SHA-256
和固定 URL。大文件本体不进入压缩包。

修改 `test-cases-source/` 后运行 `scripts/pack-test-cases.sh`。压缩包超过
50 MiB 时脚本拒绝替换现有资产。

Big Buck Bunny © 2008 Blender Foundation，按
[CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) 发布。
