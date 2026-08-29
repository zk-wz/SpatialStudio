# SpatialStudio 测试集 Note

初始化测试集：

```bash
./scripts/init-test-cases.sh
```

- `test-cases/`：日常测试目录，可以加入临时文件。
- `test-cases-source/`：需要上传远程的测试集源。

持久化普通文件时，将文件复制到 `test-cases-source/` 的对应位置，然后重新打包：

```bash
./scripts/pack-test-cases.sh
```

大文件不放入压缩包。在对应目录创建 `.remote-files`，每行填写：

```text
文件名<TAB>字节数<TAB>SHA-256<TAB>固定 HTTPS 地址
```

打包成功后提交 `scripts/assets/test-cases.tar.gz` 和校验文件。压缩包超过 50 MiB 时不会替换旧文件。
