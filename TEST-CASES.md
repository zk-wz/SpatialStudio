# SpatialStudio 测试集

本指南说明测试素材的维护、生成和上传。所有命令从项目根目录的 WSL2/Linux Bash 执行；测试素材只需统一上传一次，各应用直接打开目标文件。

## 公共前提

- 设备上传：已安装 Debug APK 并完成 rootfs 安装，设备连接配置在 `spatialstudio.local.toml` 中。
- 本地上传：已执行 `local-emulator-linux.sh import-apk`，不需要 ADB。
- 两端的 Linux 目标路径都是 `/home/spatialdesktop/SpatialStudioTestCases/`。
- 仓库源文件、本地生成目录和两端目标是独立副本，不会自动同步。重新导入 APK 会清除模拟器 home，需要重新上传。

## 维护素材

`test-cases/` 由 Git 直接追踪，按子目录分类保存小文件。大文件的 HTTPS 直连放在对应目录的隐藏文件 `.remote-files` 中，每行四列，用 TAB 分隔：

```text
文件名<TAB>字节数<TAB>SHA-256<TAB>HTTPS 直连
```

新增或修改小文件直接提交；大文件只提交链接清单，并保留来源和许可证说明。文件名不含路径，下载到清单所在目录。

Agent 维护或准备测试集时使用 `$spatial-test-cases`，入口见 [项目 skill](.agents/skills/spatial-test-cases/SKILL.md)。

## 生成测试集

拉取项目后执行：

```bash
./scripts/init-test-cases.sh
```

脚本**删除旧的 `SpatialStudioTestCases/`**，复制 `test-cases/`，按清单逐条下载并核对大小及 SHA-256。生成目录不进入 Git；重建前，将需要保留的小文件放回 `test-cases/`。

下载失败返回非零，修复链接后重新运行。Big Buck Bunny 的可选分辨率片段按素材目录 README 生成。

## 上传测试集

先按需求选择方式。下面同时给出设备和本地模拟器命令，只执行需要的目标。

### 补充缺少的路径

**用途：** 默认方式，上传目标中没有的文件和目录。

**命令：**

```bash
./scripts/push-test-case-linux.sh device diff
./scripts/push-test-case-linux.sh local diff
```

**覆盖与删除范围：** 逐级比较相对路径名称，不比较内容、大小或时间。同名文件即使内容不同也保留，目标独有文件不会删除。

### 替换指定文件或目录

**用途：** 更新同名文件，或完整替换一个指定子目录。

**命令：** 以下分别演示设备文件替换和本地目录替换。

```bash
./scripts/push-test-case-linux.sh device text/utf8-sample.txt
./scripts/push-test-case-linux.sh local images
```

**覆盖与删除范围：** 替换指定文件；指定目录时删除该目录的旧内容，再复制本地子树。其它路径保留。路径相对于生成目录，也可带 `SpatialStudioTestCases/` 前缀，只接受普通文件和目录。

### 完整替换测试集

**用途：** 将目标测试集整体重建为本地生成目录的副本。

**命令：**

```bash
./scripts/push-test-case-linux.sh device all
./scripts/push-test-case-linux.sh local all
```

**覆盖与删除范围：** 删除选定目标的整个旧测试集目录，再完整复制本地生成目录。

## 预览与使用

`--dry-run` 显示计划。设备预览不连接 ADB、不读取目标，只显示本地候选数量，不能据此判断设备实际缺少哪些文件。

上传后按 [真机应用指南](DEVICE-APPS.md) 或 [本地模拟器指南](LOCAL-EMULATOR.md) 打开文件。模拟器中的编辑不会回写仓库生成目录；需要保留的编辑结果应另行放回 Git 源文件。
