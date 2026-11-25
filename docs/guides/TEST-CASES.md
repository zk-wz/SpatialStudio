# SpatialStudio 测试集

本指南说明测试素材的维护、生成和上传。所有命令从项目根目录的 WSL2/Linux Bash 执行；素材统一上传后，各应用直接打开目标文件。

## 维护素材

`test-cases/` 由 Git 跟踪，按目录分类保存小文件。大文件在对应目录的 `.remote-files` 中登记，每行四列，用 TAB 分隔：

```text
文件名<TAB>字节数<TAB>SHA-256<TAB>HTTPS 直链
```

小文件纳入 Git；大文件只保存链接清单、来源和许可证说明。文件名不含路径，大文件下载到清单所在目录。

## 生成测试集

```bash
./scripts/init-test-cases.sh
```

脚本根据 `test-cases/` 生成 `SpatialStudioTestCases/`，复制小文件，并下载、校验清单中的大文件。**重新生成会删除旧的 `SpatialStudioTestCases/`**，临时添加或修改的文件需先保存。

## 上传测试集

真机先完成 Debug APK 与 rootfs 安装，本地模拟器先完成 APK 导入。真机上传目标为当前 UID 1000 账户的 `$HOME/SpatialStudioTestCases/`；独立本地模拟器仍按其测试夹具路径供给。

```text
用法：./scripts/push-test-case-linux.sh {device|local} {all|diff|<file_path>}

目标：
    device       真机
    local        本地模拟器

方式：
    all          删除目标旧测试集，再上传全部内容
    diff         只补充缺失路径，不更新同名文件、不删除目标独有文件
    <file_path>  替换指定文件或目录（目录会先清空），路径相对于 SpatialStudioTestCases/
```

例如，将完整测试集上传到真机：

```bash
./scripts/push-test-case-linux.sh device all
```

## 更新测试集

临时添加文件时，放入 `SpatialStudioTestCases/` 后补充上传；更新同名文件时，指定其相对路径。下面两种命令按需选择，模拟器将 `device` 改为 `local`：

```bash
./scripts/push-test-case-linux.sh device diff
./scripts/push-test-case-linux.sh device text/utf8-sample.txt
```

需要长期保留的素材按上方维护规则加入 `test-cases/`，再生成并上传。设备或模拟器中的编辑不会回写本地目录，需要保留时先取回文件。

上传后按[真机应用指南](DEVICE-APPS.md)或[本地模拟器指南](LOCAL-EMULATOR.md)打开文件。

独立首次初始化验证使用相同上传入口，明确指定该Debug安装标识；默认仍为正常应用，其他package会被拒绝：

```bash
./scripts/push-test-case-linux.sh device images/checker-gradient.png --package com.zkwz.spatialstudio.initialization
```
