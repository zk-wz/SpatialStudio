#!/usr/bin/env bash
set -euo pipefail
echo 'ArtifactStore 已停用；禁止沿旧入口重新部署。当前测试使用本地 HTTPS 文件服务。' >&2
exit 1
