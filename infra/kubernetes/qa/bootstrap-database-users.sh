#!/bin/sh
set -eu

export PGSSLMODE=require

bootstrap_app_database() {
  host="$1"
  database="$2"
  admin_user="$3"
  admin_password="$4"
  migration_user="$5"
  migration_password="$6"
  service_user="$7"
  service_password="$8"

  PGPASSWORD="$admin_password" psql \
    --set=ON_ERROR_STOP=1 \
    --set=migration_role="$migration_user" \
    --set=migration_password="$migration_password" \
    --set=service_role="$service_user" \
    --set=service_password="$service_password" \
    --host="$host" --username="$admin_user" --dbname="$database" \
    --file=/scripts/bootstrap-app-role.sql
}

bootstrap_keycloak_database() {
  PGPASSWORD="$KEYCLOAK_DB_ADMIN_PASSWORD" psql \
    --set=ON_ERROR_STOP=1 \
    --set=service_role=keycloak_app \
    --set=service_password="$QA_KEYCLOAK_DB_PASSWORD" \
    --host="$KEYCLOAK_DB_HOST" --username="$KEYCLOAK_DB_ADMIN_USERNAME" --dbname=keycloak \
    --file=/scripts/bootstrap-keycloak-role.sql
}

bootstrap_keycloak_database
bootstrap_app_database \
  "$IDENTITY_DB_HOST" identity_db \
  "$IDENTITY_DB_ADMIN_USERNAME" "$IDENTITY_DB_ADMIN_PASSWORD" \
  identity_migrator "$QA_IDENTITY_MIGRATION_PASSWORD" \
  identity_app "$QA_IDENTITY_DB_PASSWORD"
bootstrap_app_database \
  "$STORE_DB_HOST" store \
  "$STORE_DB_ADMIN_USERNAME" "$STORE_DB_ADMIN_PASSWORD" \
  store_migrator "$QA_STORE_MIGRATION_PASSWORD" \
  store_app "$QA_STORE_DB_PASSWORD"
bootstrap_app_database \
  "$CATALOG_DB_HOST" catalog \
  "$CATALOG_DB_ADMIN_USERNAME" "$CATALOG_DB_ADMIN_PASSWORD" \
  catalog_migrator "$QA_CATALOG_MIGRATION_PASSWORD" \
  catalog_app "$QA_CATALOG_DB_PASSWORD"
# Inventory's Aurora cluster exists only while enable_inventory_sales_data is on.
if [ -n "${INVENTORY_DB_HOST:-}" ]; then
  bootstrap_app_database \
    "$INVENTORY_DB_HOST" inventory \
    "$INVENTORY_DB_ADMIN_USERNAME" "$INVENTORY_DB_ADMIN_PASSWORD" \
    inventory_migrator "$QA_INVENTORY_MIGRATION_PASSWORD" \
    inventory_app "$QA_INVENTORY_DB_PASSWORD"
fi
