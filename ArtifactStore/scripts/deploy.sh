#!/usr/bin/env bash
set -euo pipefail
artifact_root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$artifact_root"
read -r artifact_host artifact_port < <(/usr/bin/python3 - <<'PY'
import ipaddress, json
from urllib.parse import urlsplit
url = urlsplit(json.load(open('ArtifactStore/config.json'))['endpoint'])
assert url.scheme == 'https'
ipaddress.IPv4Address(url.hostname)
assert 1024 <= url.port < 65535
print(url.hostname, url.port)
PY
)
mkdir -p tmp/artifact-service/private
chmod 700 tmp/artifact-service/private
artifact_ssh_options=(-o BatchMode=yes -o ConnectTimeout=12 -o StrictHostKeyChecking=accept-new -o UserKnownHostsFile=tmp/artifact-service/private/known_hosts)
ssh "${artifact_ssh_options[@]}" "root@${artifact_host}" 'mkdir -p /opt/spatial-artifacts'
tar -cf - ArtifactStore/scripts/common.py ArtifactStore/server/service.py ArtifactStore/server/manage_keys.py \
  | ssh "${artifact_ssh_options[@]}" "root@${artifact_host}" 'tar -xf - -C /opt/spatial-artifacts'
ssh "${artifact_ssh_options[@]}" "root@${artifact_host}" "bash -s -- ${artifact_host} ${artifact_port}" < ArtifactStore/server/deploy-server.sh
# 证书公钥只通过已验证的 SSH 通道带回；TLS 私钥留在服务器。
ssh "${artifact_ssh_options[@]}" "root@${artifact_host}" 'cat /etc/spatial-artifacts/tls/server.pem' > tmp/artifact-service/private/server-ca.pem
mv tmp/artifact-service/private/server-ca.pem ArtifactStore/server-ca.pem
