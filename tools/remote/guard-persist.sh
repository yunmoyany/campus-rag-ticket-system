#!/bin/bash
# 持久化 CAMPUS_GUARD（Docker 重启会重建 DOCKER-USER，需在 docker 之后恢复）
# 放行：22/80/443 给所有来源；3306/6379 只给 /etc/campus-guard/db-allow.list 白名单里的来源 IP。
set -e

mkdir -p /etc/iptables /etc/campus-guard
touch /etc/campus-guard/db-allow.list

cat > /usr/local/sbin/campus-guard.sh <<'SCRIPTEOF'
#!/bin/bash
# 保证 DOCKER-USER 中存在 CAMPUS_GUARD 链：
#   22/80/443 全放行；3306/6379 仅放行 /etc/campus-guard/db-allow.list 中列出的来源 IP；其余 DROP。
set -e
ALLOW_FILE=/etc/campus-guard/db-allow.list
for i in $(seq 1 30); do
  iptables -S DOCKER-USER >/dev/null 2>&1 && break
  sleep 1
done
iptables -S DOCKER-USER >/dev/null 2>&1 || exit 0
# 清掉历史遗留的散装放行规则（早期手工加的单个 IP）
iptables -S DOCKER-USER | grep -E -- '--dport (3306|6379)' | sed 's/^-A //' | while read -r rule; do
  iptables -D $rule 2>/dev/null || true
done
iptables -N CAMPUS_GUARD 2>/dev/null || true
iptables -F CAMPUS_GUARD
iptables -A CAMPUS_GUARD -m conntrack --ctstate ESTABLISHED,RELATED -j RETURN
iptables -A CAMPUS_GUARD -p tcp -m multiport --dports 22,80,443 -j RETURN
if [ -f "$ALLOW_FILE" ]; then
  while read -r src; do
    src="$(echo "$src" | tr -d '[:space:]')"
    [ -z "$src" ] && continue
    case "$src" in \#*) continue ;; esac
    iptables -A CAMPUS_GUARD -s "$src" -p tcp -m multiport --dports 3306,6379 -j RETURN
    echo "allow db ports for $src"
  done < "$ALLOW_FILE"
fi
iptables -A CAMPUS_GUARD -j DROP
iptables -C DOCKER-USER -j CAMPUS_GUARD 2>/dev/null || iptables -I DOCKER-USER 1 -j CAMPUS_GUARD
echo "campus-guard applied at $(date -Is)"
SCRIPTEOF
chmod 755 /usr/local/sbin/campus-guard.sh

cat > /etc/systemd/system/campus-guard.service <<'UNITEOF'
[Unit]
Description=Campus QA docker port guard (22/80/443 + db whitelist)
After=docker.service
Requires=docker.service

[Service]
Type=oneshot
ExecStart=/usr/local/sbin/campus-guard.sh
RemainAfterExit=yes

[Install]
WantedBy=multi-user.target
UNITEOF

systemctl daemon-reload
systemctl enable campus-guard.service >/dev/null 2>&1
systemctl restart campus-guard.service
systemctl is-enabled campus-guard.service
systemctl is-active campus-guard.service

echo "--- verify ---"
iptables -S DOCKER-USER
iptables -S CAMPUS_GUARD

echo "--- ufw persists itself; save snapshot for reference ---"
ufw status | head -2
iptables-save > /etc/iptables/rules.v4 && echo "rules.v4 saved: $(wc -l < /etc/iptables/rules.v4) lines"

echo "=== GUARD DONE ==="
