# :package-manager 模块约定

## 责任
Android LocalSocket 客户端：连 guest PackageService（`package.sock`），
把 Search/List/Plan/Commit 暴露给 `:app`。不解析 pacman stdout。

## 不得承担
- 不实现目录模型（那是 `:app-catalog`）
- 不直接依赖 `:app`
- 不在日常开终端路径上刷新 sync db

## 依赖方向
`:runtime-supervisor-api`、`:diagnostics`

## 约定
错误码 7001–7007；generation + planHash 提交前必须再校验。
