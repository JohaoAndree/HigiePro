#!/usr/bin/env bash
set -euo pipefail

# Restore automatizado de PostgreSQL 16 (Patrón 0.4.3, V-04).
# Valida integridad SHA-256 antes de restaurar y verifica los 8 esquemas de HigiePro tras pg_restore.

if [ "$#" -lt 1 ]; then
    echo "Uso: $0 <ruta-al-archivo.dump>" >&2
    exit 1
fi

DUMP_FILE="$1"
CHECKSUM_FILE="${DUMP_FILE}.sha256"
DB_NAME="${POSTGRES_DB:-higiepro}"
DB_USER="${POSTGRES_USER:-higiepro}"
COMPOSE_FILE="${COMPOSE_FILE:-codigo/docker-compose.yml}"

if [ ! -f "$DUMP_FILE" ]; then
    echo "ERROR: No existe el archivo de respaldo: $DUMP_FILE" >&2
    exit 1
fi

if [ ! -f "$CHECKSUM_FILE" ]; then
    echo "ERROR: Falta el archivo de checksum: $CHECKSUM_FILE" >&2
    exit 1
fi

echo "Verificando integridad SHA-256..."
sha256sum -c "$CHECKSUM_FILE"

if command -v pg_restore >/dev/null 2>&1; then
    pg_restore --clean --if-exists --no-owner -U "$DB_USER" -d "$DB_NAME" "$DUMP_FILE"
    ESQUEMAS="$(psql -tAc "SELECT count(*) FROM information_schema.schemata WHERE schema_name IN ('seguridad','crm','pedidos','atencion','ecommerce','notificaciones','dashboard','integracion')" -U "$DB_USER" -d "$DB_NAME")"
else
    docker compose -f "$COMPOSE_FILE" exec -T higiepro-db \
        pg_restore --clean --if-exists --no-owner -U "$DB_USER" -d "$DB_NAME" < "$DUMP_FILE"
    ESQUEMAS="$(docker compose -f "$COMPOSE_FILE" exec -T higiepro-db \
        psql -tAc "SELECT count(*) FROM information_schema.schemata WHERE schema_name IN ('seguridad','crm','pedidos','atencion','ecommerce','notificaciones','dashboard','integracion')" -U "$DB_USER" -d "$DB_NAME")"
fi

ESQUEMAS_LIMPIO="$(echo "$ESQUEMAS" | tr -d '[:space:]')"
if [ "$ESQUEMAS_LIMPIO" != "8" ]; then
    echo "ERROR: Se esperaban 8 esquemas tras la restauración, encontrados: $ESQUEMAS_LIMPIO" >&2
    exit 1
fi

echo "Restore completado y verificado (8/8 esquemas presentes) desde $DUMP_FILE"
