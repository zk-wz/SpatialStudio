# 基准测试文件系统契约

在新增、移动、部署 benchmark 文件或审查最终目录时读取本文件。

## 1. 仓库内源文件

portable guest suite 的唯一源目录是：

```text
benchmarks/assets/benchmark-kit/
├── VERSION
├── README.md
├── install.sh
├── run.sh
├── lib/
│   ├── common.sh
│   └── report.py
├── compute/<target>/run.sh
├── memory/<target>/run.sh
├── io/<target>/run.sh
├── graphics/<target>/run.sh
├── system/<target>/run.sh
└── vendor/sources/
```

每个分类必须有 `targets.txt` 和 `run-all.sh`。target ID 使用
`[a-z0-9][a-z0-9-]*`，目录名、注册名和指标中的 target 字段必须一致。不要用目录扫描代替显式注册。

文件权限：Shell/Python 可执行入口为 `0755`；README、VERSION、targets、固定源码和其他数据为 `0644`。不允许指向 kit 外部的符号链接。脚本通过自身位置发现根目录，不写死 WSL、开发者 HOME 或临时绝对路径。

## 2. Guest 部署目录

APK 将 kit 原样部署至：

```text
/home/spatialdesktop/spatial-benchmarks/
```

部署必须是幂等的，并在替换版本化源文件时保留：

```text
results/
work/
.cache/
```

这三个目录和新部署文件最终由 guest UID/GID 1000 使用。应用 UI 只部署并展示命令；包安装由用户显式执行 `su -c './install.sh'`。安装器不得 partial upgrade，不关闭签名校验，不把不可信字符串交给 `sh -c`。

## 3. 写入边界

- 一次运行只在 `results/<run-id>/` 写结果。
- 可删除或重建的 workload 文件只在 `work/`。
- 下载、编译和工具私有缓存只在 `.cache/`。
- I/O benchmark 必须把目标文件解析到 `work/` 内，拒绝空路径、`/`、HOME 根目录、glob 和未解析变量。
- benchmark 不读取或记录密码、token、键盘/IME/剪贴板正文、用户文件正文或不必要的私有路径。

## 4. 当前环境中的验证资产

所有验证环境也必须留在仓库内：

```text
tmp/benchmark-validation/<environment-id>/
├── vm/
├── rootfs/
├── state.json
├── logs/
└── results/

downloads/benchmark-validation/
tools/benchmark-validation/
```

full-system VM 的磁盘、快照、解包 rootfs、日志和运行结果都是本地临时资产；下载的内核、QEMU 包和镜像进入 `downloads/`，自管工具进入 `tools/`。脚本引用仓库相对路径或从脚本位置自探测仓库根，不向项目外生成文件。

## 5. 最终 Git 文件系统

允许提交：

- `.agents/skills/spatial-benchmark-builder/` 下的 skill 指令、参考和验证器；
- benchmark kit 源文件、固定的小型源码资产及其许可证；
- `scripts/` 下可复现的 host/VM 入口；
- `versions/manifest.json` 中的版本、URL、hash、许可证和构建身份；
- 本轮实际需要的 docs。

不得提交：

- `results/`、`work/`、`.cache/`；
- `tmp/` 中的 VM 磁盘、rootfs、快照、日志和结果；
- `downloads/`、`tools/` 的大文件和缓存；
- APK 解包副本、设备私有数据、keystore、token 或密码；
- skill 初始化占位文件、临时示例或重复 README。

提交前执行 `check-layout.py ... --git-tree`，再用 `git status --short` 确认只暂存本轮文件。工作树已有的其它改动属于用户，不得顺带修改或提交。
