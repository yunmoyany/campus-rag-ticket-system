#!/usr/bin/env bash
# One-off backup for the documented campus-app/campus-mysql deployment.
# Run on the server as root. Database and uploads are captured separately.
set -Eeuo pipefail
umask 077

base=/opt/campus-qa
backup_root="$base/backups"
data_dir="$base/data"
container=campus-mysql

test "$(id -u)" -eq 0 || { printf '%s\n' 'Run as root.' >&2; exit 1; }
test -d "$data_dir" || { printf '%s\n' 'Upload directory is missing.' >&2; exit 1; }
docker inspect "$container" >/dev/null
mkdir -p -m 700 "$backup_root"
chmod 700 "$backup_root"
stamp=$(date -u +%Y%m%dT%H%M%SZ)
work=$(mktemp -d "$backup_root/.partial-${stamp}-XXXXXX")
printf 'started_utc=%s\n' "$(date -u +%FT%TZ)" > "$work/manifest.txt"
printf '%s\n' 'Database snapshot and upload archive are taken separately; concurrent changes can cause mismatches.' >> "$work/manifest.txt"

docker exec "$container" sh -c 'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; exec mysqldump -uroot --single-transaction --quick --no-tablespaces --default-character-set=utf8mb4 campus_qa' | gzip -c > "$work/database.sql.gz"
gzip -t "$work/database.sql.gz"
tar -C "$data_dir" -czf "$work/uploads.tar.gz" .
tar -tzf "$work/uploads.tar.gz" >/dev/null
printf 'finished_utc=%s\n' "$(date -u +%FT%TZ)" >> "$work/manifest.txt"
(cd "$work" && sha256sum database.sql.gz uploads.tar.gz manifest.txt > SHA256SUMS && sha256sum -c SHA256SUMS >/dev/null)
result="$backup_root/backup-${stamp}-${work##*-}"
mv -T "$work" "$result"
printf 'Backup created: %s\n' "$result"
printf '%s\n' 'Archive checks passed. An isolated restore has not been performed.'
