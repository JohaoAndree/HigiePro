#!/bin/sh
# Se ejecuta solo en la primera inicialización del volumen higiepro-pgdata.
# Crea un rol de SOLO LECTURA usado por el laboratorio para las consultas de verificación
# (las escrituras de negocio siempre pasan por la API). Los esquemas y tablas los crea Flyway.
set -e
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-EOSQL
  CREATE ROLE higiepro_lectura LOGIN PASSWORD '${DB_LECTURA_PASSWORD}';
  GRANT CONNECT ON DATABASE higiepro TO higiepro_lectura;
  ALTER DEFAULT PRIVILEGES FOR ROLE higiepro GRANT USAGE ON SCHEMAS TO higiepro_lectura;
  ALTER DEFAULT PRIVILEGES FOR ROLE higiepro GRANT SELECT ON TABLES TO higiepro_lectura;
  ALTER DEFAULT PRIVILEGES FOR ROLE higiepro GRANT SELECT ON SEQUENCES TO higiepro_lectura;
  CREATE EXTENSION IF NOT EXISTS pg_trgm;
EOSQL
