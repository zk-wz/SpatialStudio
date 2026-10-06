# SpatialStudio 测试集

Agent 维护或准备测试集时使用 `$spatial-test-cases`；入口为
[项目 skill](.agents/skills/spatial-test-cases/SKILL.md)，支持显式调用或按任务描述匹配。

`test-cases/` 由 Git 直接追踪：按子目录分类保存小文件，大文件的直连放在对应目录的隐藏文件 `.remote-files` 中。每行用 TAB 分隔：

```text
文件名<TAB>字节数<TAB>SHA-256<TAB>HTTPS 直连
```

新增或修改小文件直接提交；大文件只提交链接清单。文件名不含路径，下载到清单所在目录；保留素材来源及许可证说明。

拉取项目后，在仓库根目录运行：

```bash
./scripts/init-test-cases.sh
```

脚本**删除旧的 `SpatialStudioTestCases/`**，复制 `test-cases/`，按清单逐条下载并校验大文件。这个生成目录不进入 Git；需要保留的小文件先放回 `test-cases/`。下载失败返回非零，修复链接后重新运行。BBB 可选分辨率片段按其目录 README 生成。

上传前，设备需已安装 Debug APK 并完成 rootfs 安装；本地模拟器需已执行 `local-emulator-linux.sh import-apk`。设备连接读取 `spatialstudio.local.toml`，本地上传不需要 ADB。
两端目标统一为 `/home/spatialdesktop/SpatialStudioTestCases/`：

```bash
# 删除目标的旧测试集目录，完整复制
./scripts/push-test-case-linux.sh device all
./scripts/push-test-case-linux.sh local all

# 只补充目标缺少的相对路径名称（默认方式）
./scripts/push-test-case-linux.sh device diff
./scripts/push-test-case-linux.sh local diff

# 只替换指定文件或目录，目录内旧内容会删除，其它目录保留
./scripts/push-test-case-linux.sh device text/utf8-sample.txt
./scripts/push-test-case-linux.sh local images
```

`diff` 逐级比较路径名称，不比较内容、大小或时间；同名文件即使内容不同也保留，目标独有文件不会删除。要更新同名文件，用指定路径替换。路径可写成 `SpatialStudioTestCases/images`，只接受生成目录中的普通文件和目录。`--dry-run` 显示计划；设备预览不连接 ADB、不读取目标，只显示本地候选数量。

本地模拟器保存独立副本，客体修改不会改动仓库中的生成目录。重新导入 APK 会清除模拟器 home，需要再上传。
统一上传后，按 [NOTE.md](NOTE.md) 或 [LOCAL-EMULATOR-NOTE.md](LOCAL-EMULATOR-NOTE.md) 直接启动应用，不用每款应用重复上传。

## VS Code 与 C 编译测试

`development/c-hello/` 为自建的双源码 C11 项目，含 `src/`、`include/`、`Makefile` 和中文说明。
在 VS Code 通过“文件 → 打开文件夹”打开
`/home/spatialdesktop/SpatialStudioTestCases/development/c-hello`，再在集成终端执行：

```bash
make
./build/hello
make clean
```

预期输出为 `Hello, SpatialStudio!` 和 `19 + 23 = 42`。可修改 `src/hello.c` 中的问候语，
保存后用 `make run` 检查重编译结果。完整 GCC 命令见项目 [README](test-cases/development/c-hello/README.md)。
新增素材同步到生成目录后使用 `device diff` 补缺；更新同名源码按指定路径上传，保留其它测试素材。
