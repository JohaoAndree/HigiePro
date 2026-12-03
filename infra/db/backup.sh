#!/usr/bin/env bash
set -euo pipefail

# Backup automatizado de PostgreSQL 16 (Patrón 0.4.3, V-04).
# Genera respaldo comprimido (.dump), checksum SHA-256 y rotación de los últimos RETENCION_BACKUPS respaldos.

BACKUP_DIR="${BACKUP_DIR:-/backups}"
DB_NAME="${POSTGRES_DB:-higiepro}"
DB_USER="${POSTGRES_USER:-higiepro}"
RETENCION="${RETENCION_BACKUPS:-7}"
COMPOSE_FILE="${COMPOSE_FILE:-codigo/docker-compose.yml}"

mkdir -p "$BACKUP_DIR"

TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
DUMP_FILE="${BACKUP_DIR}/higiepro_${TIMESTAMP}.dump"

if command -v pg_dump >/dev/null 2>&1; then
    pg_dump -Fc -U "$DB_USER" -d "$DB_NAME" -f "$DUMP_FILE"
else
    docker compose -f "$COMPOSE_FILE" exec -T higiepro-db \
        pg_dump -Fc -U "$DB_USER" -d "$DB_NAME" > "$DUMP_FILE"
fi

if [ ! -s "$DUMP_FILE" ]; then
    echo "ERROR: El archivo de respaldo está vacío: $DUMP_FILE" >&2
    exit 1
fi

sha256sum "$DUMP_FILE" > "${DUMP_FILE}.sha256"

# Rotación: conservar únicamente los últimos $RETENCION respaldos.
mapfile -t DUMPS < <(ls -1t "${BACKUP_DIR}"/higiepro_*.dump 2>/dev/null || true)
if [ "${#DUMPS[@]}" -gt "$RETENCION" ]; then
    for OLD_DUMP in "${DUMPS[@]:$RETENCION}"; do
        rm -f "$OLD_DUMP" "${OLD_DUMP}.sha256"
    done
fi

echo "Backup completado: $DUMP_FILE (retención: $RETENCION)"
