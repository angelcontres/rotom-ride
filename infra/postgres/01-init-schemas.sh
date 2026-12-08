#!/bin/bash
# CBK-02 · Inicialización de PostgreSQL (ADR-004 / RNF-06)
#
# Lo ejecuta el entrypoint de la imagen postgres en el primer arranque
# (data dir vacío). Crea 1 rol y 1 esquema por servicio, aislados entre sí:
# cada rol es dueño solo de su esquema y no tiene acceso a los demás
# (ni vía PUBLIC). Las contraseñas se toman del entorno
# (RIDES_DB_PASSWORD, CONTRIBUTIONS_DB_PASSWORD, GEO_DB_PASSWORD...), nunca
# hardcodeadas. No crea tablas de negocio: eso llega con CBK-06/11/14.

set -euo pipefail

sql_escape() {
    printf "%s" "$1" | sed "s/'/''/g"
}

RIDES_PW="$(sql_escape "${RIDES_DB_PASSWORD:-CHANGE_ME_RIDES}")"
CONTRIBUTIONS_PW="$(sql_escape "${CONTRIBUTIONS_DB_PASSWORD:-CHANGE_ME_CONTRIBUTIONS}")"
GEO_PW="$(sql_escape "${GEO_DB_PASSWORD:-CHANGE_ME_GEO}")"
AUDIT_PW="$(sql_escape "${AUDIT_DB_PASSWORD:-CHANGE_ME_AUDIT}")"

psql -v ON_ERROR_STOP=1 \
    --username "$POSTGRES_USER" \
    --dbname "$POSTGRES_DB" <<EOSQL
-- Roles de servicio (login sin superusuario ni createdb)
CREATE ROLE rides_user LOGIN PASSWORD '${RIDES_PW}';
CREATE ROLE contributions_user LOGIN PASSWORD '${CONTRIBUTIONS_PW}';
CREATE ROLE geo_user LOGIN PASSWORD '${GEO_PW}';
CREATE ROLE audit_user LOGIN PASSWORD '${AUDIT_PW}';

-- Esquemas propiedad exclusiva de cada rol
CREATE SCHEMA rides_schema AUTHORIZATION rides_user;
CREATE SCHEMA contributions_schema AUTHORIZATION contributions_user;
CREATE SCHEMA geo_schema AUTHORIZATION geo_user;
CREATE SCHEMA audit_schema AUTHORIZATION audit_user;

-- Nadie accede a esquemas ajenos (ni vía PUBLIC)
REVOKE ALL ON SCHEMA public FROM PUBLIC;
REVOKE ALL ON SCHEMA rides_schema FROM PUBLIC, contributions_user, geo_user, audit_user;
REVOKE ALL ON SCHEMA contributions_schema FROM PUBLIC, rides_user, geo_user, audit_user;
REVOKE ALL ON SCHEMA geo_schema FROM PUBLIC, rides_user, contributions_user, audit_user;
REVOKE ALL ON SCHEMA audit_schema FROM PUBLIC, rides_user, contributions_user, geo_user;

-- Si un día el admin crea tablas, el servicio dueño ya tendrá permisos
ALTER DEFAULT PRIVILEGES IN SCHEMA rides_schema
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO rides_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA rides_schema
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO rides_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA contributions_schema
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO contributions_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA contributions_schema
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO contributions_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA geo_schema
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO geo_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA geo_schema
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO geo_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA audit_schema
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO audit_user;
ALTER DEFAULT PRIVILEGES IN SCHEMA audit_schema
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO audit_user;

-- Búsqueda por defecto acotada al esquema propio
ALTER ROLE rides_user SET search_path = rides_schema;
ALTER ROLE contributions_user SET search_path = contributions_schema;
ALTER ROLE geo_user SET search_path = geo_schema;
ALTER ROLE audit_user SET search_path = audit_schema;
EOSQL
