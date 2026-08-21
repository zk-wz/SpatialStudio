# :benchmark-kit 模块约定

## 责任

把 APK 内 `benchmark-kit/` 资产原子、幂等地部署到 guest home 的
`spatial-benchmarks/`，并返回可复制的 guest 安装命令。

## 不得承担

- 不执行 guest shell、pacman 或性能测试。
- 不覆盖用户的 `results/`、`work/`、`.cache/`。
- 不依赖 Android API；资产读取和 home 路径由 `:app` 注入。

## 测试

`:benchmark-kit:test` 覆盖递归部署、更新、可执行位和路径穿越拒绝。
