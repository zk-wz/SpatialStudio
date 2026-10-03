#!/usr/bin/env bash
# 仅由 SSH 管理入口在用户授权的 Ubuntu 服务器执行。
set -euo pipefail
artifact_ip="$1"
artifact_port="$2"
artifact_backend=$((artifact_port + 1))
if [[ "$EUID" != 0 || ! "$artifact_ip" =~ ^[0-9.]+$ || ! "$artifact_port" =~ ^[0-9]+$ ]]; then
  exit 1
fi
if ! command -v nginx >/dev/null; then
  apt-get update -qq
  DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends nginx-core
  # 新装 Nginx 不留下非任务要求的默认 80 服务。
  systemctl disable --now nginx
fi
id spatial-artifacts >/dev/null 2>&1 || useradd --system --home-dir /var/lib/spatial-artifacts --shell /usr/sbin/nologin spatial-artifacts
install -d -m 750 -o root -g spatial-artifacts /etc/spatial-artifacts
install -d -m 700 -o root -g root /etc/spatial-artifacts/tls /etc/spatial-artifacts/issued
install -d -m 750 -o spatial-artifacts -g spatial-artifacts /var/lib/spatial-artifacts
install -d -m 755 /var/log/spatial-artifacts
if [[ ! -f /etc/spatial-artifacts/keys.json ]]; then
  printf '{"schemaVersion":1,"keys":[]}\n' > /etc/spatial-artifacts/keys.json
  chown root:spatial-artifacts /etc/spatial-artifacts/keys.json
  chmod 640 /etc/spatial-artifacts/keys.json
fi
if [[ ! -f /etc/spatial-artifacts/tls/server.key ]]; then
  openssl req -x509 -newkey rsa:3072 -sha256 -nodes -days 730 \
    -keyout /etc/spatial-artifacts/tls/server.key -out /etc/spatial-artifacts/tls/server.pem \
    -subj '/CN=SpatialStudio ArtifactStore' -addext "subjectAltName=IP:${artifact_ip}" \
    -addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,digitalSignature,keyEncipherment,keyCertSign' \
    >/dev/null 2>&1
  chmod 600 /etc/spatial-artifacts/tls/server.key
  chmod 644 /etc/spatial-artifacts/tls/server.pem
fi
cat > /etc/spatial-artifacts/server.json <<JSON
{"schemaVersion":1,"dataDir":"/var/lib/spatial-artifacts","keysPath":"/etc/spatial-artifacts/keys.json","backendPort":${artifact_backend},"quotaBytes":32212254720,"reserveBytes":2147483648,"maxFileBytes":21474836480}
JSON
chmod 640 /etc/spatial-artifacts/server.json
chown root:spatial-artifacts /etc/spatial-artifacts/server.json
cat > /etc/systemd/system/spatial-artifacts.service <<UNIT
[Unit]
Description=SpatialStudio developer artifact backend
After=network.target
[Service]
User=spatial-artifacts
Group=spatial-artifacts
ExecStart=/usr/bin/python3 -B /opt/spatial-artifacts/ArtifactStore/server/service.py --config /etc/spatial-artifacts/server.json
Restart=on-failure
RestartSec=3
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true
ReadWritePaths=/var/lib/spatial-artifacts
UMask=0077
MemoryMax=256M
TasksMax=64
StandardOutput=null
StandardError=journal
[Install]
WantedBy=multi-user.target
UNIT
cat > /etc/nginx/spatial-artifacts.conf <<NGINX
worker_processes 1;
pid /run/spatial-artifacts-nginx.pid;
error_log /var/log/spatial-artifacts/error.log warn;
events { worker_connections 256; }
http {
  log_format artifact_status '\$status \$request_time \$body_bytes_sent';
  access_log /var/log/spatial-artifacts/access.log artifact_status;
  server_tokens off;
  limit_conn_zone \$binary_remote_addr zone=artifact_ip:1m;
  limit_conn_zone \$server_name zone=artifact_all:1m;
  limit_req_zone \$binary_remote_addr zone=artifact_rate:1m rate=20r/s;
  server {
    listen ${artifact_port} ssl;
    server_name ${artifact_ip};
    ssl_certificate /etc/spatial-artifacts/tls/server.pem;
    ssl_certificate_key /etc/spatial-artifacts/tls/server.key;
    ssl_protocols TLSv1.2 TLSv1.3;
    client_max_body_size 8m;
    client_body_timeout 90s;
    client_header_timeout 15s;
    send_timeout 90s;
    keepalive_timeout 15s;
    limit_conn artifact_ip 8;
    limit_conn artifact_all 32;
    limit_req zone=artifact_rate burst=60 nodelay;
    location /v1/ {
      proxy_pass http://127.0.0.1:${artifact_backend};
      proxy_http_version 1.1;
      proxy_set_header Connection close;
      proxy_set_header Host localhost;
      proxy_request_buffering off;
      proxy_buffering off;
      proxy_max_temp_file_size 0;
      proxy_read_timeout 3600s;
      proxy_send_timeout 90s;
    }
    location / { return 404; }
  }
}
NGINX
cat > /etc/systemd/system/spatial-artifacts-nginx.service <<UNIT
[Unit]
Description=SpatialStudio artifact HTTPS gateway
After=network.target spatial-artifacts.service
Requires=spatial-artifacts.service
[Service]
Type=forking
PIDFile=/run/spatial-artifacts-nginx.pid
ExecStartPre=/usr/sbin/nginx -t -c /etc/nginx/spatial-artifacts.conf
ExecStart=/usr/sbin/nginx -c /etc/nginx/spatial-artifacts.conf
ExecReload=/usr/sbin/nginx -c /etc/nginx/spatial-artifacts.conf -s reload
ExecStop=/usr/sbin/nginx -c /etc/nginx/spatial-artifacts.conf -s quit
Restart=on-failure
RestartSec=3
[Install]
WantedBy=multi-user.target
UNIT
cat > /etc/logrotate.d/spatial-artifacts <<'ROTATE'
/var/log/spatial-artifacts/*.log {
  daily
  maxsize 5M
  rotate 4
  compress
  missingok
  notifempty
  sharedscripts
  postrotate
    /usr/sbin/nginx -c /etc/nginx/spatial-artifacts.conf -s reopen >/dev/null 2>&1 || true
  endscript
}
ROTATE
# Hourly rotation bounds bursts more closely than distro daily timer.
cat > /etc/systemd/system/spatial-artifacts-logrotate.service <<'UNIT'
[Unit]
Description=Rotate artifact status logs
[Service]
Type=oneshot
ExecStart=/usr/sbin/logrotate -s /var/lib/spatial-artifacts/logrotate.state /etc/logrotate.d/spatial-artifacts
UNIT
cat > /etc/systemd/system/spatial-artifacts-logrotate.timer <<'UNIT'
[Unit]
Description=Artifact hourly log rotation
[Timer]
OnCalendar=hourly
Persistent=true
[Install]
WantedBy=timers.target
UNIT
systemctl daemon-reload
/usr/sbin/nginx -t -c /etc/nginx/spatial-artifacts.conf
systemctl enable spatial-artifacts.service spatial-artifacts-nginx.service spatial-artifacts-logrotate.timer
systemctl restart spatial-artifacts.service spatial-artifacts-nginx.service
systemctl start spatial-artifacts-logrotate.timer
systemctl is-active spatial-artifacts.service spatial-artifacts-nginx.service
