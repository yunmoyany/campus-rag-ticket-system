#!/bin/bash
set -e
export DEBIAN_FRONTEND=noninteractive

echo "=== 1. swap ==="
if ! swapon --show | grep -q swapfile; then
  fallocate -l 2G /swapfile || dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile >/dev/null
  swapon /swapfile
  grep -q '/swapfile' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  echo "swap created"
else
  echo "swap already exists"
fi
free -h | grep -E 'Mem|Swap'

echo "=== 2. apt update ==="
apt-get update -qq

echo "=== 3. install docker ==="
apt-get install -y -qq docker.io docker-compose-v2 curl ca-certificates
echo "docker : $(docker --version)"
echo "compose: $(docker compose version 2>/dev/null || echo none)"

echo "=== 4. enable docker ==="
systemctl enable --now docker
echo "active: $(systemctl is-active docker)"

echo "=== 5. registry mirror ==="
mkdir -p /etc/docker
if [ ! -f /etc/docker/daemon.json ]; then
cat > /etc/docker/daemon.json <<'DAEMONEOF'
{
  "registry-mirrors": [
    "https://docker.m.daocloud.io",
    "https://dockerproxy.com",
    "https://docker.1panel.live"
  ],
  "log-driver": "json-file",
  "log-opts": { "max-size": "20m", "max-file": "3" }
}
DAEMONEOF
  systemctl restart docker
  sleep 3
  echo "daemon.json written"
else
  echo "daemon.json already exists"
fi

echo "=== 6. verify ==="
docker info --format 'server={{.ServerVersion}} driver={{.Driver}}'
docker compose version
echo "=== DONE ==="
