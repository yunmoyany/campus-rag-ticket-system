#!/usr/bin/env bash
# Restore into a disposable, network-isolated MySQL container; never touch the live database.
set -Eeuo pipefail
umask 077
backup=${1:?Supply an existing backup directory under /opt/campus-qa/backups}
root=$(realpath /opt/campus-qa/backups)
backup=$(realpath "$backup")
case "$backup" in "$root"/backup-*) ;; *) printf '%s\n' 'Invalid backup path.' >&2; exit 1;; esac
test "$(id -u)" -eq 0 || { printf '%s\n' 'Run as root.' >&2; exit 1; }
(cd "$backup" && sha256sum -c SHA256SUMS >/dev/null)
gzip -t "$backup/database.sql.gz"
tar -tzf "$backup/uploads.tar.gz" >/dev/null
suffix=$(openssl rand -hex 8)
name="campus-restore-check-$suffix"
password=$(openssl rand -hex 24)
created=0
cleanup() { if [ "$created" = 1 ]; then docker rm -fv "$name" >/dev/null 2>&1 || true; fi; }
trap cleanup EXIT
docker run -d --name "$name" --network none --memory 384m \
  -e MYSQL_ROOT_PASSWORD="$password" -e MYSQL_DATABASE=campus_qa \
  mysql:8.0 --innodb-buffer-pool-size=64M --performance-schema=OFF >/dev/null
created=1
ready=0
for i in $(seq 1 60); do
  if docker exec "$name" sh -c 'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; mysql -uroot --batch --skip-column-names -e "SELECT 1"' >/dev/null 2>&1; then ready=1; break; fi
  sleep 1
done
test "$ready" = 1 || { printf '%s\n' 'Temporary MySQL did not become ready.' >&2; exit 1; }
gzip -dc "$backup/database.sql.gz" | docker exec -i "$name" sh -c 'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; exec mysql -uroot --default-character-set=utf8mb4 campus_qa'
docker exec "$name" sh -c 'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; exec mysql -uroot --batch --skip-column-names campus_qa -e "SELECT CONCAT(\"documents=\",COUNT(*)) FROM kb_document; SELECT CONCAT(\"chunks=\",COUNT(*)) FROM kb_chunk; SELECT CONCAT(\"users=\",COUNT(*)) FROM sys_user;"'
printf '%s\n' 'Database import and basic table queries passed in an isolated container. Upload archive was checked, not restored into an application.'
